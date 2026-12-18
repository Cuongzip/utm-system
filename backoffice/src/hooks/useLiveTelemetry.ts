import { useState, useEffect, useRef, useCallback, useMemo } from "react";
import { useQueries, type UseQueryResult } from "@tanstack/react-query";
import {
    getActiveTelemetry,
    getFlightTelemetryHistory,
} from "@/generated/telemetry-gateway/api/telemetry/telemetry";
import { ensureArray } from "@/services/apiClient";
import { useStomp, useTelemetryStream } from "./useStomp";
import { QUERY_KEYS } from "./useQueryKeys";
import { ACTIVE_FLIGHT_STATUSES, type Flight, type TelemetryRecord } from "@/types";

const FALLBACK_POLL_INTERVAL_MS = 2_000;
const CONNECTED_POLL_INTERVAL_MS = 30_000;
const STOMP_FLUSH_INTERVAL_MS = 150;
const HISTORY_STALE_TIME_MS = 60_000;
const DEFAULT_FRESH_TELEMETRY_MS = 15000;
const MAX_CONCURRENT_HISTORY_REQUESTS = 4;

let activeHistoryRequests = 0;
const historyRequestQueue: Array<() => void> = [];

function runWithHistoryConcurrencyLimit<T>(task: () => Promise<T>): Promise<T> {
    return new Promise<T>((resolve, reject) => {
        const execute = () => {
            activeHistoryRequests += 1;
            Promise.resolve()
                .then(task)
                .then(resolve, reject)
                .finally(() => {
                    activeHistoryRequests -= 1;
                    const next = historyRequestQueue.shift();
                    if (next) next();
                });
        };
        if (activeHistoryRequests < MAX_CONCURRENT_HISTORY_REQUESTS) {
            execute();
        } else {
            historyRequestQueue.push(execute);
        }
    });
}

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
    const isMountedRef = useRef(true);
    const lastPolledIdsKeyRef = useRef("");
    const pendingUpdatesRef = useRef<Record<string, TelemetryRecord>>({});
    const flushTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

    const airborneFlights = useMemo(
        () => flights.filter((f) => f.status && ACTIVE_FLIGHT_STATUSES.includes(f.status)),
        [flights]
    );
    const airborneFlightsRef = useRef<Flight[]>(airborneFlights);
    useEffect(() => {
        airborneFlightsRef.current = airborneFlights;
    }, [airborneFlights]);

    const airborneFlightIdsKey = useMemo(
        () => airborneFlights.map((f) => f.id).join(","),
        [airborneFlights]
    );
    const airborneFlightIds = useMemo(
        () => (airborneFlightIdsKey ? airborneFlightIdsKey.split(",") : []),
        [airborneFlightIdsKey]
    );
    const hasAirborneFlights = airborneFlightIds.length > 0;
    const { isConnected: isSocketConnected } = useStomp({ autoConnect: hasAirborneFlights });

    const historyQueriesConfig = useMemo(
        () =>
            airborneFlightIds.map((flightId) => ({
                queryKey: QUERY_KEYS.flightTelemetryHistory(flightId),
                queryFn: () =>
                    runWithHistoryConcurrencyLimit(async () =>
                        ensureArray(await getFlightTelemetryHistory(flightId))
                    ),
                staleTime: HISTORY_STALE_TIME_MS,
                refetchOnWindowFocus: false,
            })),
        [airborneFlightIds]
    );

    const combineHistory = useCallback(
        (results: UseQueryResult<TelemetryRecord[]>[]) => {
            const map: Record<string, TelemetryRecord[]> = {};
            for (let idx = 0; idx < airborneFlightIds.length; idx++) {
                const records = results[idx]?.data;
                if (records && records.length > 0) {
                    map[airborneFlightIds[idx]] = records;
                }
            }
            return map;
        },
        [airborneFlightIds]
    );

    const trailHistoryMap = useQueries({
        queries: historyQueriesConfig,
        combine: combineHistory,
    });

    const flushPendingUpdates = useCallback(() => {
        if (flushTimerRef.current !== null) {
            clearTimeout(flushTimerRef.current);
            flushTimerRef.current = null;
        }
        if (typeof document !== "undefined" && document.hidden) return;
        const batch = pendingUpdatesRef.current;
        pendingUpdatesRef.current = {};
        if (Object.keys(batch).length > 0) {
            setTelemetryMap((prev) => ({ ...prev, ...batch }));
        }
    }, []);

    useEffect(() => {
        isMountedRef.current = true;
        const handleVisibilityChange = () => {
            if (!document.hidden) {
                flushPendingUpdates();
            }
        };
        if (typeof document !== "undefined") {
            document.addEventListener("visibilitychange", handleVisibilityChange);
        }
        return () => {
            isMountedRef.current = false;
            lastPolledIdsKeyRef.current = "";
            if (typeof document !== "undefined") {
                document.removeEventListener("visibilitychange", handleVisibilityChange);
            }
            if (flushTimerRef.current !== null) {
                clearTimeout(flushTimerRef.current);
                flushTimerRef.current = null;
            }
            pendingUpdatesRef.current = {};
        };
    }, [flushPendingUpdates]);

    const handleIncomingTelemetry = useCallback(
        (record: TelemetryRecord) => {
            if (!record) return;

            let targetFlightId = record.flightId;
            if (!targetFlightId && record.droneId) {
                const matched = airborneFlightsRef.current.find(
                    (f) => f.droneId === record.droneId
                );
                if (matched) {
                    targetFlightId = matched.id;
                }
            }

            if (!targetFlightId) return;
            if (!airborneFlightsRef.current.some((f) => f.id === targetFlightId)) {
                return;
            }

            pendingUpdatesRef.current[targetFlightId] = record;
            if (typeof document !== "undefined" && document.hidden) return;
            if (flushTimerRef.current === null) {
                flushTimerRef.current = setTimeout(flushPendingUpdates, STOMP_FLUSH_INTERVAL_MS);
            }
        },
        [flushPendingUpdates]
    );

    useTelemetryStream(handleIncomingTelemetry, undefined, hasAirborneFlights);

    useEffect(() => {
        if (!airborneFlightIdsKey) {
            lastPolledIdsKeyRef.current = "";
            return;
        }

        const polledKey = airborneFlightIdsKey;

        const pollTelemetry = async () => {
            if (isPollingRef.current) return;
            isPollingRef.current = true;

            try {
                const activeRecords = ensureArray(await getActiveTelemetry());
                if (!isMountedRef.current) return;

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
                for (const flight of airborneFlightsRef.current) {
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
                if (lastPolledIdsKeyRef.current === polledKey) {
                    lastPolledIdsKeyRef.current = "";
                }
                console.error("Error polling telemetry records:", err);
            } finally {
                isPollingRef.current = false;
            }
        };

        if (lastPolledIdsKeyRef.current !== polledKey) {
            lastPolledIdsKeyRef.current = polledKey;
            pollTelemetry();
        }

        const activeInterval = isSocketConnected
            ? CONNECTED_POLL_INTERVAL_MS
            : FALLBACK_POLL_INTERVAL_MS;
        const intervalId = setInterval(pollTelemetry, activeInterval);

        return () => {
            clearInterval(intervalId);
        };
    }, [airborneFlightIdsKey, isSocketConnected]);

    const activeTelemetryMap = useMemo(() => {
        const filtered: Record<string, TelemetryRecord> = {};
        for (const id of airborneFlightIds) {
            const rec = telemetryMap[id];
            if (rec) {
                filtered[id] = rec;
            }
        }
        return filtered;
    }, [airborneFlightIds, telemetryMap]);

    const activeTelemetryCount = Object.keys(activeTelemetryMap).length;

    return {
        telemetryMap: activeTelemetryMap,
        trailHistoryMap,
        isSocketConnected,
        activeTelemetryCount,
    };
}
