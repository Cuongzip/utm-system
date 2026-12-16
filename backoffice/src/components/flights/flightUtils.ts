import {
    createFlightBody,
    updateFlightBody,
} from "@/generated/flight-ops/zod/flights-flight-plans/flights-flight-plans";
import { validateSchema } from "@/utils/validation/validateSchema";
import { calculatePathDistance } from "@/utils/geo";
import {
    FEASIBILITY_VERDICT,
    WAYPOINT_ACTION_TYPE,
    type CreateFlightPayload,
    type Drone,
    type FeasibilityVerdict,
    type FlightFormPayload,
    type Hub,
    type ProfilePoint,
    type UpdateFlightPayload,
} from "@/types";
import { buildTwoPhaseHubRouteEntries } from "@/components/map/altitude-profile/computeProfileGeometry";
import type { FlightWaypoint } from "./useFlightRoute";

function buildFlightRoutePoints(
    waypoints: FlightWaypoint[] = [],
    departureHub?: Hub | null,
    arrivalHub?: Hub | null,
    defaultAltitude = 120
): ProfilePoint[] {
    return buildTwoPhaseHubRouteEntries({
        waypoints,
        departureHub,
        arrivalHub,
        cruisingAltitudeM: defaultAltitude,
    }).map((entry) => entry.point);
}

export function calculateFlightDistance(
    waypoints: FlightWaypoint[] = [],
    departureHub?: Hub | null,
    arrivalHub?: Hub | null,
    defaultAltitude = 120
): number {
    const route = buildFlightRoutePoints(waypoints, departureHub, arrivalHub, defaultAltitude);
    return calculatePathDistance(route.map((p) => ({ lat: p.latitude, lng: p.longitude })));
}

export function convertWaypointsToLineString(
    waypoints: FlightWaypoint[],
    departureHub?: Hub | null,
    arrivalHub?: Hub | null,
    cruisingAltitude = 120
): { type: "LineString"; coordinates: number[][] } | null {
    const entries = buildTwoPhaseHubRouteEntries({
        waypoints,
        departureHub,
        arrivalHub,
        cruisingAltitudeM: cruisingAltitude,
    });

    const coords = entries.map((entry) => [
        entry.point.longitude,
        entry.point.latitude,
        entry.point.altitude,
    ]);

    if (coords.length < 2) return null;

    return {
        type: "LineString",
        coordinates: coords,
    };
}

function determineActiveTabFromFlightErrors(
    errors: Record<string, string>
): "details" | "waypoints" | "schedule" {
    if (
        errors.flightNumber ||
        errors.droneId ||
        errors.departureHubId ||
        errors.arrivalHubId ||
        errors.pilotId ||
        errors.cruisingAltitudeM ||
        errors.corridorRadiusM ||
        errors.altitudeBufferM ||
        errors.flightType ||
        errors.operationCategory ||
        errors.vlosMode ||
        errors.lostC2LinkProcedure ||
        errors.identificationTechnology ||
        errors.enduranceMinutes ||
        errors.operatorRegistrationNumber ||
        errors.aircraftSerialNumber ||
        errors.priority ||
        errors.populationDensityClass ||
        errors.groundMitigationScore ||
        errors.airspaceEncounterCategory ||
        errors.arcStrategicMitigation ||
        errors.executionId ||
        errors.notes
    ) {
        return "details";
    }
    if (errors.plannedRoute || errors["plannedRoute.coordinates"] || errors.route) {
        return "waypoints";
    }
    if (errors.scheduledDeparture || errors.scheduledArrival) {
        return "schedule";
    }
    return "details";
}

export interface RouteFeasibilityEstimate {
    distanceM: number;
    requiredWh: number;
    usableWh: number;
    marginPct: number;
    verdict: FeasibilityVerdict;
    estimatedDurationMin: number;
}

export interface RouteFeasibilityOptions {
    payloadKg?: number | null;
    windSpeedMs?: number | null;
    hoverTimeS?: number | null;
    expectedInitialBatteryPct?: number | null;
}

// Mirrors EnergyModelServiceImpl and FeasibilityConfig constants so Create/Update previews match backend checks.
export function estimateRouteFeasibility(
    distanceM: number,
    drone?: Drone | null,
    options?: RouteFeasibilityOptions
): RouteFeasibilityEstimate {
    const batteryCapacityWh =
        drone?.batteryCapacityWh != null && drone.batteryCapacityWh > 0
            ? drone.batteryCapacityWh
            : 500;
    const batteryHealthPct =
        drone?.batteryHealthPct != null && drone.batteryHealthPct > 0
            ? drone.batteryHealthPct
            : 100;
    const rawBatteryPct =
        options?.expectedInitialBatteryPct != null && options.expectedInitialBatteryPct > 0
            ? options.expectedInitialBatteryPct
            : drone?.currentBatteryPct;
    const currentBatteryPct =
        rawBatteryPct != null && rawBatteryPct > 0 ? Math.min(100, rawBatteryPct) : 100;
    const usableWh = batteryCapacityWh * (batteryHealthPct / 100) * (currentBatteryPct / 100) * 0.8;

    const hoverPowerW =
        drone?.hoverPowerW != null && drone.hoverPowerW > 0 ? drone.hoverPowerW : 250;
    const cruisePowerW =
        drone?.cruisePowerW != null && drone.cruisePowerW > 0 ? drone.cruisePowerW : 200;
    const cruiseSpeedMs =
        drone?.cruiseSpeedMs != null && drone.cruiseSpeedMs > 0 ? drone.cruiseSpeedMs : 12;
    const windToleranceMs =
        drone?.windToleranceMs != null && drone.windToleranceMs > 0 ? drone.windToleranceMs : 12;
    const maxPayloadKg = drone?.maxPayload != null && drone.maxPayload > 0 ? drone.maxPayload : 5;

    const payloadKg = options?.payloadKg != null && options.payloadKg > 0 ? options.payloadKg : 0;
    const hoverTimeS =
        options?.hoverTimeS != null && options.hoverTimeS >= 0 ? options.hoverTimeS : 60;
    const payloadFactor = 1 + 0.5 * (payloadKg / maxPayloadKg);

    const windSpeedMs =
        options?.windSpeedMs != null && options.windSpeedMs > 0 ? options.windSpeedMs : 0;
    const windFactor = windSpeedMs > 0 ? 1 + 0.4 * (windSpeedMs / windToleranceMs) : 1;
    const windExceeded = windSpeedMs > windToleranceMs;
    const payloadExceeded = payloadKg > maxPayloadKg;

    const cruiseTimeHours = distanceM / cruiseSpeedMs / 3600;
    const cruiseWh = cruisePowerW * cruiseTimeHours * payloadFactor * windFactor;
    const hoverTimeHours = hoverTimeS / 3600;
    const hoverWh = hoverPowerW * hoverTimeHours * payloadFactor;
    const climbWh = (cruiseWh + hoverWh) * 0.15;
    const requiredWh = cruiseWh + hoverWh + climbWh;

    const marginPct = usableWh > 0 ? ((usableWh - requiredWh) / usableWh) * 100 : -100;

    let verdict: FeasibilityVerdict = FEASIBILITY_VERDICT.GO;
    if (windExceeded || payloadExceeded || marginPct < 0) {
        verdict = FEASIBILITY_VERDICT.NO_GO;
    } else if (marginPct < 15) {
        verdict = FEASIBILITY_VERDICT.MARGINAL;
    }

    const estimatedDurationMin = Math.max(
        1,
        Math.round((distanceM / cruiseSpeedMs + hoverTimeS) / 60)
    );

    return {
        distanceM,
        requiredWh,
        usableWh,
        marginPct,
        verdict,
        estimatedDurationMin,
    };
}

function formatIsoSafe(val?: string): string {
    if (!val) return "";
    try {
        const d = new Date(val);
        return Number.isNaN(d.getTime()) ? "" : d.toISOString();
    } catch {
        return "";
    }
}

interface BuildFlightSavePayloadParams {
    mode: "create" | "edit";
    formData: FlightFormPayload;
    waypoints: FlightWaypoint[];
    computedGeoJsonLineString: { type: string; coordinates: number[][] } | null;
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    labels: {
        departureWpName: (hub: string) => string;
        arrivalWpName: (hub: string) => string;
        defaultWaypointName: (seq: number) => string;
    };
}

type BuildFlightSavePayloadResult =
    | {
          success: true;
          payload: CreateFlightPayload | UpdateFlightPayload;
      }
    | {
          success: false;
          errors: Record<string, string>;
          targetTab: "details" | "waypoints" | "schedule";
      };

export function buildFlightSavePayload({
    mode,
    formData,
    waypoints,
    computedGeoJsonLineString,
    departureHub,
    arrivalHub,
    labels,
}: BuildFlightSavePayloadParams): BuildFlightSavePayloadResult {
    const alt = formData.cruisingAltitudeM ?? 120;

    let plannedRoute = computedGeoJsonLineString;
    if (!plannedRoute && departureHub?.location && arrivalHub?.location) {
        plannedRoute = convertWaypointsToLineString(waypoints, departureHub, arrivalHub, alt);
    }

    const basePayload: Record<string, unknown> = {
        droneId: formData.droneId?.trim() || undefined,
        departureHubId: formData.departureHubId?.trim() || undefined,
        arrivalHubId: formData.arrivalHubId?.trim() || undefined,
        pilotId: formData.pilotId?.trim() || undefined,
        cruisingAltitudeM: alt,
        corridorRadiusM: formData.corridorRadiusM ?? 15,
        altitudeBufferM: formData.altitudeBufferM ?? 10,
        flightType: formData.flightType || undefined,
        operationCategory: formData.operationCategory || undefined,
        vlosMode: formData.vlosMode || undefined,
        lostC2LinkProcedure: formData.lostC2LinkProcedure || undefined,
        identificationTechnology: formData.identificationTechnology || undefined,
        enduranceMinutes:
            formData.enduranceMinutes != null && Number.isFinite(formData.enduranceMinutes)
                ? formData.enduranceMinutes
                : undefined,
        operatorRegistrationNumber: formData.operatorRegistrationNumber?.trim() || undefined,
        aircraftSerialNumber: formData.aircraftSerialNumber?.trim() || undefined,
        priority: formData.specialOperation
            ? Math.max(100, formData.priority ?? 100)
            : (formData.priority ?? 0),
        specialOperation: Boolean(formData.specialOperation),
        populationDensityClass: formData.populationDensityClass || undefined,
        groundMitigationScore: formData.groundMitigationScore ?? 0,
        airspaceEncounterCategory: formData.airspaceEncounterCategory || undefined,
        arcStrategicMitigation: formData.arcStrategicMitigation ?? 0,
        notes: formData.notes?.trim() || undefined,
        scheduledDeparture: formatIsoSafe(formData.scheduledDeparture) || undefined,
        scheduledArrival: formatIsoSafe(formData.scheduledArrival) || undefined,
        plannedRoute: plannedRoute ?? undefined,
    };

    const isCreate = mode === "create";
    const rawPayload: Record<string, unknown> = isCreate
        ? {
              ...basePayload,
              flightNumber: formData.flightNumber?.toUpperCase(),
              executionId: formData.executionId?.trim() || undefined,
          }
        : basePayload;

    const schema = isCreate ? createFlightBody : updateFlightBody;
    const validation = validateSchema(schema, rawPayload);
    if (!validation.success) {
        return {
            success: false,
            errors: validation.errors,
            targetTab: determineActiveTabFromFlightErrors(validation.errors),
        };
    }

    const validated = validation.data as Record<string, unknown>;
    const flightWaypoints: FlightWaypoint[] = [
        ...(departureHub?.location
            ? [
                  {
                      sequence: 1,
                      name: labels.departureWpName(departureHub.name || departureHub.code || "Hub"),
                      latitude: departureHub.location.latitude,
                      longitude: departureHub.location.longitude,
                      altitude: departureHub.altitudeMsl ?? 0,
                      actions: { type: WAYPOINT_ACTION_TYPE.TAKEOFF },
                  },
              ]
            : []),
        ...waypoints.map((wp, idx) => ({
            sequence: (departureHub?.location ? 2 : 1) + idx,
            name:
                wp.name?.trim() ||
                labels.defaultWaypointName((departureHub?.location ? 2 : 1) + idx),
            latitude: wp.latitude,
            longitude: wp.longitude,
            altitude: wp.altitude ?? alt,
            actions: wp.actions || { type: WAYPOINT_ACTION_TYPE.FLY_THROUGH },
            conditions: wp.conditions || undefined,
        })),
        ...(arrivalHub?.location
            ? [
                  {
                      sequence: (departureHub?.location ? 2 : 1) + waypoints.length,
                      name: labels.arrivalWpName(arrivalHub.name || arrivalHub.code || "Hub"),
                      latitude: arrivalHub.location.latitude,
                      longitude: arrivalHub.location.longitude,
                      altitude: arrivalHub.altitudeMsl ?? 0,
                      actions: { type: WAYPOINT_ACTION_TYPE.LAND },
                  },
              ]
            : []),
    ];

    return {
        success: true,
        payload: {
            ...validated,
            waypoints: flightWaypoints,
        } as CreateFlightPayload | UpdateFlightPayload,
    };
}
