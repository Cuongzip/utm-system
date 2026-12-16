import { useState, useEffect, useCallback, useMemo, useRef } from "react";
import { useQuery } from "@tanstack/react-query";
import {
    getFlightTelemetryHistory,
    getLatestFlightTelemetry,
} from "@/generated/telemetry-gateway/api/telemetry/telemetry";
import { ensureArray } from "@/services/apiClient";
import {
    EMPTY_BUCKET,
    appendToSortedBucket,
    buildHistoryBucket,
    getRecordDedupKey,
    getRecordTimestampMs,
    mergeSortedTelemetryBuckets,
    type SortedTelemetryBucket,
} from "@/lib/telemetry/telemetryBuckets";
import { useStomp, useTelemetryStream } from "./useStomp";
import { isTelemetryFresh } from "./useLiveTelemetry";
import { QUERY_KEYS } from "./useQueries";
import { ACTIVE_FLIGHT_STATUSES, FLIGHT_STATUS, type Flight, type TelemetryRecord } from "@/types";

export { getRecordTimestampMs };

type FlightDeckStreamMode = "live" | "replay";
export type PlaybackSpeed = 0.5 | 1 | 2 | 4 | 8;

const MAX_LIVE_FRAMES = 800;
const STOMP_FLUSH_INTERVAL_MS = 150;

export interface UseFlightDeckTelemetryOptions {
    externalHistory?: TelemetryRecord[];
    skipHistoryFetch?: boolean;
}

export function useFlightDeckTelemetry(
    flight: Flight | null,
    enabled = true,
    options?: UseFlightDeckTelemetryOptions
) {
    const flightId = flight?.id ?? "";
    const skipHistoryFetch = options?.skipHistoryFetch ?? false;
    const externalHistory = options?.externalHistory;
    const isAirborne = Boolean(flight?.status && ACTIVE_FLIGHT_STATUSES.includes(flight.status));
    const isTerminal = Boolean(
        flight?.status &&
        (flight.status === FLIGHT_STATUS.COMPLETED ||
            flight.status === FLIGHT_STATUS.EMERGENCY_LANDING ||
            flight.status === FLIGHT_STATUS.CANCELLED)
    );
    const { isConnected: isSocketConnected } = useStomp({
        service: "telemetry",
        autoConnect: enabled && isAirborne,
    });

    const [liveBucket, setLiveBucket] = useState<SortedTelemetryBucket>(EMPTY_BUCKET);
    const [prevFlightId, setPrevFlightId] = useState(flightId);
    const [manualReplay, setManualReplay] = useState(false);
    const [cursorIndex, setCursorIndex] = useState<number | null>(null);
    const [isPlaying, setIsPlaying] = useState(false);
    const [playbackRate, setPlaybackRate] = useState<PlaybackSpeed>(1);
    const pollingRef = useRef(false);
    const isMountedRef = useRef(true);
    const activeFlightIdRef = useRef(flightId);
    const lastPolledFlightIdRef = useRef("");
    const pendingRecordsRef = useRef<TelemetryRecord[]>([]);
    const flushTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
    const liveKeySetRef = useRef<Set<string>>(new Set());

    if (flightId !== prevFlightId) {
        setPrevFlightId(flightId);
        setLiveBucket(EMPTY_BUCKET);
        setManualReplay(false);
        setCursorIndex(null);
        setIsPlaying(false);
    }

    useEffect(() => {
        activeFlightIdRef.current = flightId;
        liveKeySetRef.current = new Set();
        pendingRecordsRef.current = [];
        if (flushTimerRef.current !== null) {
            clearTimeout(flushTimerRef.current);
            flushTimerRef.current = null;
        }
    }, [flightId]);

    const historyQuery = useQuery({
        queryKey: QUERY_KEYS.flightTelemetryHistory(flightId),
        queryFn: async () => ensureArray(await getFlightTelemetryHistory(flightId)),
        enabled: Boolean(flightId) && enabled && !skipHistoryFetch,
        staleTime: isAirborne ? 30_000 : 60_000,
        refetchOnWindowFocus: false,
    });

    const resolvedHistory = skipHistoryFetch ? externalHistory : historyQuery.data;

    const historyBucket = useMemo<SortedTelemetryBucket>(
        () => buildHistoryBucket(resolvedHistory),
        [resolvedHistory]
    );

    const appendRecords = useCallback((records: TelemetryRecord[]) => {
        if (records.length === 0) return;
        const seen = liveKeySetRef.current;

        const incoming: Array<{ key: string; ts: number; record: TelemetryRecord }> = [];
        for (const rec of records) {
            if (!rec || rec.latitude == null || rec.longitude == null) continue;
            const key = getRecordDedupKey(rec);
            if (seen.has(key)) continue;
            seen.add(key);
            incoming.push({ key, ts: getRecordTimestampMs(rec), record: rec });
        }
        if (incoming.length === 0) return;

        setLiveBucket((prev) => appendToSortedBucket(prev, incoming, seen, MAX_LIVE_FRAMES));
    }, []);

    const flushPendingRecords = useCallback(() => {
        if (flushTimerRef.current !== null) {
            clearTimeout(flushTimerRef.current);
            flushTimerRef.current = null;
        }
        if (typeof document !== "undefined" && document.hidden) return;
        const batch = pendingRecordsRef.current;
        if (batch.length === 0) return;
        pendingRecordsRef.current = [];
        appendRecords(batch);
    }, [appendRecords]);

    useEffect(() => {
        isMountedRef.current = true;
        const handleVisibilityChange = () => {
            if (!document.hidden) {
                flushPendingRecords();
            }
        };
        if (typeof document !== "undefined") {
            document.addEventListener("visibilitychange", handleVisibilityChange);
        }
        return () => {
            isMountedRef.current = false;
            lastPolledFlightIdRef.current = "";
            if (typeof document !== "undefined") {
                document.removeEventListener("visibilitychange", handleVisibilityChange);
            }
            if (flushTimerRef.current !== null) {
                clearTimeout(flushTimerRef.current);
                flushTimerRef.current = null;
            }
            pendingRecordsRef.current = [];
        };
    }, [flushPendingRecords]);

    const queueIncomingRecord = useCallback(
        (record: TelemetryRecord | null) => {
            if (!record) return;
            const queue = pendingRecordsRef.current;
            queue.push(record);
            if (queue.length > MAX_LIVE_FRAMES) {
                queue.splice(0, queue.length - MAX_LIVE_FRAMES);
            }
            if (typeof document !== "undefined" && document.hidden) return;
            if (flushTimerRef.current === null) {
                flushTimerRef.current = setTimeout(flushPendingRecords, STOMP_FLUSH_INTERVAL_MS);
            }
        },
        [flushPendingRecords]
    );

    useTelemetryStream(
        queueIncomingRecord,
        flightId || null,
        Boolean(flightId) && enabled && isAirborne
    );

    useEffect(() => {
        if (!flightId || !enabled || !isAirborne) {
            lastPolledFlightIdRef.current = "";
            return;
        }
        const targetFlightId = flightId;

        const pollOnce = async () => {
            if (pollingRef.current) return;
            pollingRef.current = true;
            try {
                const latest = await getLatestFlightTelemetry(targetFlightId);
                if (
                    isMountedRef.current &&
                    activeFlightIdRef.current === targetFlightId &&
                    latest
                ) {
                    appendRecords([latest]);
                }
            } catch {
                if (lastPolledFlightIdRef.current === targetFlightId) {
                    lastPolledFlightIdRef.current = "";
                }
            } finally {
                pollingRef.current = false;
            }
        };

        if (lastPolledFlightIdRef.current !== targetFlightId) {
            lastPolledFlightIdRef.current = targetFlightId;
            pollOnce();
        }
        const intervalMs = isSocketConnected ? 15_000 : 2_500;
        const timer = setInterval(pollOnce, intervalMs);
        return () => {
            clearInterval(timer);
        };
    }, [flightId, enabled, isAirborne, isSocketConnected, appendRecords]);

    const timeline = useMemo<TelemetryRecord[]>(
        () => mergeSortedTelemetryBuckets(historyBucket, liveBucket),
        [historyBucket, liveBucket]
    );

    const mode: FlightDeckStreamMode = isTerminal || manualReplay ? "replay" : "live";
    const lastIdx = Math.max(0, timeline.length - 1);
    const effectiveIndex =
        mode === "live" || cursorIndex == null
            ? lastIdx
            : Math.min(lastIdx, Math.max(0, cursorIndex));

    const effectiveIndexRef = useRef(effectiveIndex);
    useEffect(() => {
        effectiveIndexRef.current = effectiveIndex;
    }, [effectiveIndex]);

    useEffect(() => {
        if (!isPlaying || timeline.length <= 1) return;
        const stepMs = Math.max(80, Math.round(640 / playbackRate));
        const timer = setInterval(() => {
            setCursorIndex((prev) => {
                const cur = prev ?? effectiveIndexRef.current;
                if (cur >= timeline.length - 1) {
                    setIsPlaying(false);
                    return timeline.length - 1;
                }
                return cur + 1;
            });
        }, stepMs);
        return () => clearInterval(timer);
    }, [isPlaying, playbackRate, timeline.length]);

    const activeRecord: TelemetryRecord | null =
        timeline.length > 0 ? (timeline[effectiveIndex] ?? null) : null;

    const visibleTrail = useMemo(() => {
        if (timeline.length === 0) return [];
        return mode === "live" ? timeline : timeline.slice(0, effectiveIndex + 1);
    }, [timeline, mode, effectiveIndex]);

    const seekTo = useCallback(
        (index: number) => {
            const clamped = Math.min(Math.max(0, index), Math.max(0, timeline.length - 1));
            setManualReplay(true);
            setIsPlaying(false);
            setCursorIndex(clamped);
        },
        [timeline.length]
    );

    const stepFrame = useCallback(
        (delta: number) => {
            if (timeline.length === 0) return;
            setManualReplay(true);
            setIsPlaying(false);
            setCursorIndex((prev) => {
                const base = prev ?? effectiveIndex;
                return Math.min(Math.max(0, base + delta), timeline.length - 1);
            });
        },
        [timeline.length, effectiveIndex]
    );

    const seekToTimestamp = useCallback(
        (targetIsoOrMs?: string | number | null) => {
            if (targetIsoOrMs == null || timeline.length === 0) return;
            const targetMs =
                typeof targetIsoOrMs === "number" ? targetIsoOrMs : Date.parse(targetIsoOrMs);
            if (Number.isNaN(targetMs)) return;

            let bestIdx = 0;
            let bestDiff = Number.POSITIVE_INFINITY;
            for (let i = 0; i < timeline.length; i++) {
                const diff = Math.abs(getRecordTimestampMs(timeline[i]) - targetMs);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = i;
                }
            }
            seekTo(bestIdx);
        },
        [timeline, seekTo]
    );

    const togglePlay = useCallback(() => {
        if (timeline.length <= 1) return;
        setManualReplay(true);
        setIsPlaying((prev) => {
            if (!prev) {
                setCursorIndex((cur) => {
                    const resolved = cur ?? effectiveIndex;
                    return resolved >= lastIdx ? 0 : resolved;
                });
            }
            return !prev;
        });
    }, [timeline.length, effectiveIndex, lastIdx]);

    const returnToLive = useCallback(() => {
        setIsPlaying(false);
        setManualReplay(false);
        setCursorIndex(null);
    }, []);

    const isFresh = mode === "live" && isAirborne && isTelemetryFresh(activeRecord);

    return {
        timeline,
        visibleTrail,
        activeRecord,
        isFresh,
        isSocketConnected,
        isLoadingHistory: historyQuery.isLoading,
        refetchHistory: historyQuery.refetch,
        mode,
        isPlaying,
        playbackRate,
        setPlaybackRate,
        cursorIndex: effectiveIndex,
        totalFrames: timeline.length,
        seekTo,
        stepFrame,
        seekToTimestamp,
        togglePlay,
        returnToLive,
    };
}
