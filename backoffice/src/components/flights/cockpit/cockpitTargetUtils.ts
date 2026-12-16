import type { GotoDraftTarget } from "../FlightDeckMapOverlay";
import { isValidGeoPoint } from "@/utils";
import {
    FLIGHT_STATUS,
    IN_PROGRESS_COMMAND_STATUSES,
    type DroneCommand,
    type Flight,
    type Hub,
} from "@/types";

export function parseActiveC2Target(
    flightCommands: readonly DroneCommand[],
    flight: Pick<Flight, "status" | "cruisingAltitudeM" | "departureHubId">,
    hubs: readonly Hub[]
): GotoDraftTarget | null {
    const latestCmd = flightCommands[0];
    if (!latestCmd || !latestCmd.commandType) return null;
    const cmdUpper = latestCmd.commandType.toUpperCase();
    if (cmdUpper !== "GOTO" && cmdUpper !== "RTL" && cmdUpper !== "RTH") return null;

    const cmdStatus = (latestCmd.status ?? "").toLowerCase();
    const isInProgress = IN_PROGRESS_COMMAND_STATUSES.includes(cmdStatus);
    const isHoldingDiverted = cmdStatus === "completed" && flight.status === FLIGHT_STATUS.DIVERTED;
    if (!isInProgress && !isHoldingDiverted) return null;

    let parsedLat = Number.NaN;
    let parsedLng = Number.NaN;
    let parsedAlt = Number.NaN;
    let parsedTargetHubId = "";
    const rawParams = latestCmd.parameters;
    if (rawParams) {
        try {
            const parsed =
                typeof rawParams === "string"
                    ? (JSON.parse(rawParams) as Record<string, unknown>)
                    : (rawParams as Record<string, unknown>);
            parsedLat = Number(parsed.latitude ?? parsed.lat);
            parsedLng = Number(parsed.longitude ?? parsed.lon ?? parsed.lng);
            parsedAlt = Number(parsed.altitude ?? parsed.alt);
            if (typeof parsed.targetHubId === "string") {
                parsedTargetHubId = parsed.targetHubId.trim();
            }
        } catch {
            // Fall back to hub metadata when parameters are non-JSON
        }
    }

    const defaultAlt = flight.cruisingAltitudeM ?? 80;
    const resolvedAlt = Number.isFinite(parsedAlt) ? parsedAlt : defaultAlt;

    if (cmdUpper === "RTL" || cmdUpper === "RTH") {
        const depHub =
            hubs.find((h) => h.id === (parsedTargetHubId || flight.departureHubId)) ?? null;
        const lat = isValidGeoPoint(parsedLat, parsedLng) ? parsedLat : depHub?.location?.latitude;
        const lng = isValidGeoPoint(parsedLat, parsedLng) ? parsedLng : depHub?.location?.longitude;
        if (lat !== undefined && lng !== undefined && isValidGeoPoint(lat, lng)) {
            return {
                latitude: lat,
                longitude: lng,
                altitude: Math.min(20, resolvedAlt),
                label: `RTH • ${depHub?.code || depHub?.name || "HOME"}`,
            };
        }
        return null;
    }

    if (parsedTargetHubId.length > 0) {
        const divertHub = hubs.find((h) => h.id === parsedTargetHubId) ?? null;
        const lat = isValidGeoPoint(parsedLat, parsedLng)
            ? parsedLat
            : divertHub?.location?.latitude;
        const lng = isValidGeoPoint(parsedLat, parsedLng)
            ? parsedLng
            : divertHub?.location?.longitude;
        if (lat !== undefined && lng !== undefined && isValidGeoPoint(lat, lng)) {
            return {
                latitude: lat,
                longitude: lng,
                altitude: Math.min(20, resolvedAlt),
                label: `DIVERT • ${divertHub?.code || divertHub?.name || "HUB"}`,
            };
        }
        return null;
    }

    if (isValidGeoPoint(parsedLat, parsedLng)) {
        return {
            latitude: parsedLat,
            longitude: parsedLng,
            altitude: Number.isFinite(parsedAlt) ? parsedAlt : 80,
        };
    }
    return null;
}

export function parseContingencyRouteCoords(
    contingencyRoute: unknown,
    cruisingAltitudeM?: number | null
): [number, number, number][] | null {
    const raw = (contingencyRoute as { coordinates?: number[][] } | null | undefined)?.coordinates;
    if (!Array.isArray(raw) || raw.length < 2) return null;
    const defaultAlt = cruisingAltitudeM ?? 80;
    const parsed: [number, number, number][] = [];
    for (const pt of raw) {
        if (Array.isArray(pt) && pt.length >= 2 && isValidGeoPoint(pt[1], pt[0])) {
            const alt = typeof pt[2] === "number" && Number.isFinite(pt[2]) ? pt[2] : defaultAlt;
            parsed.push([pt[0], pt[1], alt]);
        }
    }
    return parsed.length >= 2 ? parsed : null;
}
