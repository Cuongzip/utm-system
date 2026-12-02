import type { Flight, ForesightPredictedConflict } from "@/types";

export interface FlightColorPair {
    base: string;
    trail: string;
}

export const FLIGHT_IDENTITY_PALETTE: readonly FlightColorPair[] = [
    { base: "#22d3ee", trail: "#67e8f9" },
    { base: "#d8b4fe", trail: "#f3e8ff" },
    { base: "#fb923c", trail: "#fed7aa" },
    { base: "#60a5fa", trail: "#bfdbfe" },
    { base: "#f472b6", trail: "#fbcfe8" },
] as const;

export function stripFlightPrefix(idOrPrefixed?: string | null): string | null {
    if (!idOrPrefixed) return null;
    const trimmed = idOrPrefixed.trim();
    if (!trimmed) return null;
    return trimmed.startsWith("flight:") ? trimmed.slice("flight:".length) : trimmed;
}

function registerIdentityColor(
    map: Map<string, FlightColorPair>,
    rawId: string | null | undefined,
    pair: FlightColorPair
) {
    if (!rawId) return;
    const clean = stripFlightPrefix(rawId);
    if (!clean) return;
    map.set(clean, pair);
    map.set(`flight:${clean}`, pair);
    if (rawId !== clean && rawId !== `flight:${clean}`) {
        map.set(rawId, pair);
    }
}

export function buildFlightColorMap(
    flights: readonly Flight[] = [],
    conflicts?: readonly ForesightPredictedConflict[] | null
): Map<string, FlightColorPair> {
    const map = new Map<string, FlightColorPair>();
    const assignedRawIds = new Set<string>();
    let nextIdx = 0;

    const assignNext = (idOrPrefixed?: string | null) => {
        const clean = stripFlightPrefix(idOrPrefixed);
        if (!clean || assignedRawIds.has(clean)) return;
        const pair = FLIGHT_IDENTITY_PALETTE[nextIdx % FLIGHT_IDENTITY_PALETTE.length];
        nextIdx += 1;
        assignedRawIds.add(clean);
        registerIdentityColor(map, idOrPrefixed, pair);
    };

    const primaryConflict = conflicts?.[0];
    if (primaryConflict) {
        assignNext(primaryConflict.primary?.id);
        assignNext(primaryConflict.secondary?.id);
    }

    const sortedFlights = [...flights].sort((a, b) =>
        (a.flightNumber || a.id).localeCompare(b.flightNumber || b.id)
    );
    for (const f of sortedFlights) {
        assignNext(f.id);
    }

    return map;
}

export function resolveFlightColor(
    colorMap: ReadonlyMap<string, FlightColorPair> | undefined,
    idOrPrefixed?: string | null
): FlightColorPair | undefined {
    if (!colorMap || !idOrPrefixed) return undefined;
    const direct = colorMap.get(idOrPrefixed);
    if (direct) return direct;
    const clean = stripFlightPrefix(idOrPrefixed);
    if (!clean) return undefined;
    return colorMap.get(clean) ?? colorMap.get(`flight:${clean}`);
}
