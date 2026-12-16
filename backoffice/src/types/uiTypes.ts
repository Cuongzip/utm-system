import { toLocalDateTimeInputValue } from "@/utils/format/toLocalDateTimeInputValue";
import {
    AIRSPACE_ENCOUNTER_CATEGORY,
    AIRSPACE_ZONE_STATUSES,
    AIRSPACE_ZONE_TYPES,
    DEFAULT_MISSION_SCHEDULE_TYPE,
    DEFAULT_VERTICAL_REFERENCE,
    FLIGHT_TYPE,
    IDENTIFICATION_TECHNOLOGY,
    LOST_C2_LINK_PROCEDURE,
    OPERATION_CATEGORY,
    POPULATION_DENSITY_CLASS,
    VLOS_MODE,
    getDefaultEd269ForZoneType,
    type LiveAlertSeverity,
} from "./domainConstants";
import type {
    AirspaceZone,
    AirspaceZoneAuthority,
    CreateAirspaceZonePayload,
    CreateDronePayload,
    CreateFlightPayload,
    CreateHubPayload,
    CreateMissionPayload,
    CreateOrganizationPayload,
    Flight,
    FlightWaypoint,
    HubStatus,
    Mission,
    UpdateDronePayload,
    UpdateHubPayload,
    UpdateOrganizationPayload,
    Waypoint,
} from "./index";

type LiveAlertSource = "alert" | "emergency";

export interface LiveAlertItem {
    id: string;
    source: LiveAlertSource;
    severity: LiveAlertSeverity;
    title: string;
    message: string;
    droneId?: string;
    flightId?: string;
    hubId?: string;
    status?: string;
    timestamp: string;
    actionUrl: string;
    actionLabel: string;
    raw?: unknown;
}

export interface HubOperationalMetrics {
    activeFlights: number;
    stationedDrones: number;
}

export interface HubDraftPreview {
    latitude: number;
    longitude: number;
    airspaceRadius: number;
    airspaceFloor?: number;
    airspaceCeiling?: number;
    code?: string;
    name?: string;
    status?: HubStatus;
}

export interface ProfilePoint {
    id: string;
    label: string;
    altitude: number;
    latitude: number;
    longitude: number;
    isDeparture?: boolean;
    isArrival?: boolean;
    waypoint?: Waypoint;
}

export type AirspaceZoneFormPayload = Omit<CreateAirspaceZonePayload, "geometry">;
export type DroneFormPayload = CreateDronePayload & Partial<Pick<UpdateDronePayload, "status">>;
export type HubFormPayload = CreateHubPayload & Pick<UpdateHubPayload, "status">;
export type MissionFormPayload = CreateMissionPayload;
export type OrganizationFormPayload = CreateOrganizationPayload &
    Partial<Pick<UpdateOrganizationPayload, "status">>;

export type FlightFormPayload = Omit<CreateFlightPayload, "plannedRoute"> & {
    cruisingAltitudeM?: number;
    feasibilityOverride?: string;
    waypoints?: FlightWaypoint[];
    plannedRoute?: Record<string, unknown> | null;
};

export function getInitialAirspaceFormPayload(
    initialData?: AirspaceZone | null
): AirspaceZoneFormPayload {
    const zoneType = initialData?.zoneType ?? AIRSPACE_ZONE_TYPES[0];
    const defaults = getDefaultEd269ForZoneType(zoneType);
    const rawAuth = initialData?.authority;
    const authority: AirspaceZoneAuthority | undefined = rawAuth
        ? {
              name: rawAuth.name ?? undefined,
              service: rawAuth.service ?? undefined,
              email: rawAuth.email ?? undefined,
              contactName: rawAuth.contactName ?? undefined,
              siteUrl: rawAuth.siteUrl ?? undefined,
              phone: rawAuth.phone ?? undefined,
              purpose: rawAuth.purpose ?? undefined,
              intervalBefore: rawAuth.intervalBefore ?? undefined,
          }
        : undefined;

    return {
        code: initialData?.code || undefined,
        name: initialData?.name || "",
        zoneType,
        restriction: initialData?.restriction ?? defaults.restriction,
        reason: initialData?.reason ?? defaults.reason,
        verticalReference: initialData?.verticalReference ?? DEFAULT_VERTICAL_REFERENCE,
        status: initialData?.status || AIRSPACE_ZONE_STATUSES[0],
        altitudeFloor: initialData?.altitudeFloor ?? 0,
        altitudeCeiling: initialData?.altitudeCeiling ?? 120,
        effectiveStart: toLocalDateTimeInputValue(initialData?.effectiveStart),
        effectiveEnd: toLocalDateTimeInputValue(initialData?.effectiveEnd),
        hubId: initialData?.hubId || "",
        description: initialData?.description || "",
        conditionExpression: initialData?.conditionExpression ?? "",
        authority,
    };
}

export function getInitialFlightFormPayload(initialData?: Flight | null): FlightFormPayload {
    const now = new Date();
    const depTime = new Date(now.getTime() + 30 * 60 * 1000);
    const arrTime = new Date(now.getTime() + 90 * 60 * 1000);

    return {
        flightNumber: initialData?.flightNumber || undefined,
        droneId: initialData?.droneId || "",
        departureHubId: initialData?.departureHubId || "",
        arrivalHubId: initialData?.arrivalHubId || "",
        pilotId: initialData?.pilotId || "",
        scheduledDeparture: toLocalDateTimeInputValue(initialData?.scheduledDeparture ?? depTime),
        scheduledArrival: toLocalDateTimeInputValue(initialData?.scheduledArrival ?? arrTime),
        cruisingAltitudeM: initialData?.cruisingAltitudeM ?? 120,
        corridorRadiusM: initialData?.corridorRadiusM ?? 15,
        altitudeBufferM: initialData?.altitudeBufferM ?? 10,
        flightType: initialData?.flightType ?? FLIGHT_TYPE.DELIVERY,
        operationCategory: initialData?.operationCategory ?? OPERATION_CATEGORY.SPECIFIC,
        vlosMode: initialData?.vlosMode ?? VLOS_MODE.BVLOS,
        lostC2LinkProcedure:
            initialData?.lostC2LinkProcedure ?? LOST_C2_LINK_PROCEDURE.RETURN_TO_HOME,
        identificationTechnology:
            initialData?.identificationTechnology ?? IDENTIFICATION_TECHNOLOGY.NETWORK_REMOTE_ID,
        enduranceMinutes: initialData?.enduranceMinutes ?? undefined,
        operatorRegistrationNumber: initialData?.operatorRegistrationNumber ?? "",
        aircraftSerialNumber: initialData?.aircraftSerialNumber ?? "",
        priority: initialData?.priority ?? 0,
        specialOperation: initialData?.specialOperation ?? false,
        populationDensityClass:
            initialData?.populationDensityClass ?? POPULATION_DENSITY_CLASS.SUBURBAN_UNDER_500,
        groundMitigationScore: initialData?.groundMitigationScore ?? 0,
        airspaceEncounterCategory:
            initialData?.airspaceEncounterCategory ?? AIRSPACE_ENCOUNTER_CATEGORY.AEC_10,
        arcStrategicMitigation: initialData?.arcStrategicMitigation ?? 0,
        notes: initialData?.notes || "",
        executionId: initialData?.executionId || "",
        feasibilityOverride: initialData?.feasibilityOverride || "",
    };
}

export function getInitialMissionFormPayload(initialData?: Mission | null): MissionFormPayload {
    return {
        code: initialData?.code || undefined,
        name: initialData?.name || "",
        description: initialData?.description || "",
        departureHubId: initialData?.departureHubId || "",
        arrivalHubId: initialData?.arrivalHubId || "",
        scheduleType: initialData?.scheduleType || DEFAULT_MISSION_SCHEDULE_TYPE,
        scheduledAt: toLocalDateTimeInputValue(initialData?.scheduledAt),
        flightType: initialData?.flightType ?? "delivery",
        operationCategory: initialData?.operationCategory ?? "specific",
        vlosMode: initialData?.vlosMode ?? "bvlos",
        lostC2LinkProcedure: initialData?.lostC2LinkProcedure ?? "return_to_home",
        priority: initialData?.priority ?? 0,
        specialOperation: initialData?.specialOperation ?? false,
    };
}
