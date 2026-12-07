"use client";

import { useMemo } from "react";
import { useDronesAll, useFlightsAll, useHubsAll } from "./useQueries";

const EMPTY_ENTITY_MAP: ReadonlyMap<string, string> = new Map();

export function useEntityCodeMap(enabled = true): ReadonlyMap<string, string> {
    const { data: flights } = useFlightsAll(undefined, enabled);
    const { data: drones } = useDronesAll(enabled);
    const { data: hubs } = useHubsAll(enabled);

    return useMemo(() => {
        if (!enabled) return EMPTY_ENTITY_MAP;
        if (!flights?.length && !drones?.length && !hubs?.length) return EMPTY_ENTITY_MAP;
        const map = new Map<string, string>();
        for (const f of flights ?? []) {
            if (f.id && f.flightNumber) {
                map.set(f.id, f.flightNumber);
                map.set(f.id.toLowerCase(), f.flightNumber);
            }
        }
        for (const d of drones ?? []) {
            const label = d.registrationNumber || d.model;
            if (d.id && label) {
                map.set(d.id, label);
                map.set(d.id.toLowerCase(), label);
            }
        }
        for (const h of hubs ?? []) {
            const label = h.code || h.name;
            if (h.id && label) {
                map.set(h.id, label);
                map.set(h.id.toLowerCase(), label);
            }
        }
        return map;
    }, [enabled, flights, drones, hubs]);
}
