import type { FlightStatus, LiveAlertsFeedResponse } from "@/types";

const EMPTY_ENTITY_MAP: ReadonlyMap<string, string> = new Map();
const EMPTY_FLIGHT_STATUS_MAP: ReadonlyMap<string, FlightStatus | undefined> = new Map();

export function buildLiveFeedEntityMap(
    feed?: LiveAlertsFeedResponse | null
): ReadonlyMap<string, string> {
    if (!feed) return EMPTY_ENTITY_MAP;
    const flightEntries = Object.values(feed.flights ?? {});
    const droneEntries = Object.values(feed.drones ?? {});
    const hubEntries = Object.values(feed.hubs ?? {});
    if (flightEntries.length === 0 && droneEntries.length === 0 && hubEntries.length === 0) {
        return EMPTY_ENTITY_MAP;
    }

    const map = new Map<string, string>();
    for (const entry of [...flightEntries, ...droneEntries, ...hubEntries]) {
        const label = entry.code || entry.name;
        if (entry.id && label) {
            map.set(entry.id, label);
            map.set(entry.id.toLowerCase(), label);
        }
    }
    return map;
}

export function buildLiveFeedFlightStatusMap(
    feed?: LiveAlertsFeedResponse | null
): ReadonlyMap<string, FlightStatus | undefined> {
    const entries = Object.values(feed?.flights ?? {});
    if (entries.length === 0) return EMPTY_FLIGHT_STATUS_MAP;

    const map = new Map<string, FlightStatus | undefined>();
    for (const entry of entries) {
        if (entry.id) {
            map.set(entry.id, (entry.status || undefined) as FlightStatus | undefined);
        }
    }
    return map;
}
