"use client";

import { useState, useEffect, useRef, useCallback, useMemo } from "react";
import { useQueries } from "@tanstack/react-query";
import { telemetryService } from "@/services";
import { useStomp, useTelemetryStream } from "./useStomp";
import { QUERY_KEYS } from "./useQueryKeys";
import { ACTIVE_FLIGHT_STATUSES, type Flight, type TelemetryRecord } from "@/types";

const POLL_INTERVAL_MS = 1000;
const DEFAULT_FRESH_TELEMETRY_MS = 15000;

export function isTelemetryFresh(
    record?: TelemetryRecord | null,
    maxAgeMs = DEFAULT_FRESH_TELEMETRY_MS
): boolean {
    if (!record?.timestamp) return false;
    const ts = Date.parse(record.timestamp);
    if (Number.isNaN(ts)) return false;
    return Date.now() - ts <= maxAgeMs;
}

export function useLiveTelemetry(flights: Flight[]) {
    const [telemetryMap, setTelemetryMap] = useState<Record<string, TelemetryRecord>>({});
    const isPollingRef = useRef(false);

    const airborneFlights = useMemo(
        () => flights.filter((f) => f.status && ACTIVE_FLIGHT_STATUSES.includes(f.status)),
        [flights]
    );
    const airborneFlightIds = useMemo(() => airborneFlights.map((f) => f.id), [airborneFlights]);
    const hasAirborneFlights = airborneFlights.length > 0;
    const { isConnected: isSocketConnected } = useStomp({ autoConnect: hasAirborneFlights });

    const historyQueries = useQueries({
        queries: airborneFlightIds.map((flightId) => ({
            queryKey: QUERY_KEYS.flightTelemetryHistory(flightId),
            queryFn: () => telemetryService.getHistoryByFlightId(flightId),
            staleTime: 10_000,
            refetchOnWindowFocus: false,
        })),
    });

    const trailHistoryMap = useMemo<Record<string, TelemetryRecord[]>>(() => {
        const map: Record<string, TelemetryRecord[]> = {};
        airborneFlightIds.forEach((flightId, idx) => {
            const records = historyQueries[idx]?.data;
            if (records && records.length > 0) {
                map[flightId] = records;
            }
        });
        return map;
    }, [airborneFlightIds, historyQueries]);

    const handleIncomingTelemetry = useCallback(
        (record: TelemetryRecord) => {
            if (!record) return;

            let targetFlightId = record.flightId;
            if (!targetFlightId && record.droneId) {
                const matched = airborneFlights.find((f) => f.droneId === record.droneId);
                if (matched) {
                    targetFlightId = matched.id;
                }
            }

            if (!targetFlightId) return;

            setTelemetryMap((prev) => ({
                ...prev,
                [targetFlightId!]: record,
            }));
        },
        [airborneFlights]
    );

    useTelemetryStream(handleIncomingTelemetry, undefined, hasAirborneFlights);

    useEffect(() => {
        if (airborneFlights.length === 0) return;

        let alive = true;

        const pollTelemetry = async () => {
            if (isPollingRef.current) return;
            isPollingRef.current = true;

            try {
                const activeRecords = await telemetryService.getActive();
                if (!alive) return;

                const byFlightId = new Map<string, TelemetryRecord>();
                const byDroneId = new Map<string, TelemetryRecord>();
                for (const rec of activeRecords) {
                    if (!rec) continue;
                    if (rec.flightId && !byFlightId.has(rec.flightId)) {
                        byFlightId.set(rec.flightId, rec);
                    }
                    if (rec.droneId && !byDroneId.has(rec.droneId)) {
                        byDroneId.set(rec.droneId, rec);
                    }
                }

                const newTelemetryMap: Record<string, TelemetryRecord> = {};
                for (const flight of airborneFlights) {
                    const flightLatest = byFlightId.get(flight.id);
                    if (flightLatest) {
                        newTelemetryMap[flight.id] = flightLatest;
                        continue;
                    }
                    if (flight.droneId) {
                        const droneLatest = byDroneId.get(flight.droneId);
                        if (
                            droneLatest &&
                            (!droneLatest.flightId || droneLatest.flightId === flight.id) &&
                            isTelemetryFresh(droneLatest, 30000)
                        ) {
                            newTelemetryMap[flight.id] = droneLatest;
                        }
                    }
                }

                setTelemetryMap((prev) =>
                    Object.keys(newTelemetryMap).length > 0 ? { ...prev, ...newTelemetryMap } : prev
                );
            } catch (err) {
                console.error("Error polling telemetry records:", err);
            } finally {
                isPollingRef.current = false;
            }
        };

        pollTelemetry();

        const activeInterval = isSocketConnected ? 5000 : POLL_INTERVAL_MS;
        const intervalId = setInterval(pollTelemetry, activeInterval);

        return () => {
            alive = false;
            clearInterval(intervalId);
        };
    }, [airborneFlights, isSocketConnected]);

    const activeTelemetryCount = Object.keys(telemetryMap).length;

    return {
        telemetryMap,
        trailHistoryMap,
        isSocketConnected,
        activeTelemetryCount,
    };
}
