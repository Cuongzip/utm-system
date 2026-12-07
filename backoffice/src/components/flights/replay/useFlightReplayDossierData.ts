"use client";

import { useMemo, useCallback } from "react";
import { useLocale, useTranslations } from "next-intl";
import type { LiveAltitudeProgress, LiveAltitudeTracePoint } from "@/components/map";
import {
    buildFlightFitBoundsPoints,
    buildRouteDistanceNodes,
    projectOntoRouteSegment,
    type RouteDistanceNode,
} from "../routeProgressUtils";
import {
    getRecordTimestampMs,
    useAirspaceAll,
    useConflictsAll,
    useEmergencyIncidents,
    useFlightCommands,
    useFlightConformance,
    useFlightDeckTelemetry,
} from "@/hooks";
import type { AppLocale } from "@/i18n";
import {
    calculateDistance,
    localizeAlertTypeTitle,
    localizeResponseAction,
    localizeServerText,
} from "@/utils";
import {
    AIRSPACE_ZONE_STATUS,
    EMERGENCY_TYPES,
    FLIGHT_STATUS,
    type Drone,
    type EmergencyType,
    type Flight,
    type Hub,
    type TelemetryRecord,
} from "@/types";

export type ReplayEventWindowStatus = "in_window" | "pre_flight" | "post_flight" | "unknown";

export interface ReplayTimelineMarker {
    id: string;
    ratio: number;
    kind: "cmd" | "hazard";
    label: string;
}

export interface ReplayDebriefMetrics {
    firstTs: number;
    lastTs: number;
    durationSec: number | null;
    elapsedSec: number;
    trackDistM: number | null;
    peakAltM: number | null;
    maxSpeedKmh: number | null;
    startSoc: number | null;
    endSoc: number | null;
}

interface UseFlightReplayDossierDataParams {
    flight: Flight;
    hubs: Hub[];
    drones: Drone[];
}

export function useFlightReplayDossierData({
    flight,
    hubs,
    drones,
}: UseFlightReplayDossierDataParams) {
    const tEmergency = useTranslations("emergency");
    const tConflicts = useTranslations("conflicts");
    const locale = useLocale() as AppLocale;

    const { data: airspaceZones = [] } = useAirspaceAll();
    const isTerminal =
        flight.status === FLIGHT_STATUS.COMPLETED ||
        flight.status === FLIGHT_STATUS.EMERGENCY_LANDING ||
        flight.status === FLIGHT_STATUS.CANCELLED;
    const pollOverride = isTerminal ? false : undefined;
    const { data: conformance } = useFlightConformance(flight.id, Boolean(flight.id), pollOverride);
    const { data: flightCommands = [] } = useFlightCommands(
        flight.id,
        Boolean(flight.id),
        pollOverride
    );
    const { data: conflictsData } = useConflictsAll({ flightId: flight.id }, pollOverride);
    const { data: incidentsData } = useEmergencyIncidents(
        { droneId: flight.droneId ?? undefined, limit: 200 },
        Boolean(flight.id)
    );

    const {
        timeline,
        visibleTrail,
        activeRecord,
        isPlaying,
        playbackRate,
        setPlaybackRate,
        cursorIndex,
        totalFrames,
        seekTo,
        stepFrame,
        seekToTimestamp,
        togglePlay,
    } = useFlightDeckTelemetry(flight, true);

    const activeZones = useMemo(
        () => airspaceZones.filter((z) => z.status === AIRSPACE_ZONE_STATUS.ACTIVE),
        [airspaceZones]
    );

    const drone = useMemo(
        () => drones.find((d) => d.id === flight.droneId) ?? null,
        [drones, flight.droneId]
    );
    const departureHub = useMemo(
        () => hubs.find((h) => h.id === flight.departureHubId) ?? null,
        [hubs, flight.departureHubId]
    );
    const arrivalHub = useMemo(
        () => hubs.find((h) => h.id === flight.arrivalHubId) ?? null,
        [hubs, flight.arrivalHubId]
    );

    const relevantHubs = useMemo(() => {
        const ids = new Set<string>();
        if (flight.departureHubId) ids.add(flight.departureHubId);
        if (flight.arrivalHubId) ids.add(flight.arrivalHubId);
        return hubs.filter((h) => ids.has(h.id));
    }, [hubs, flight.departureHubId, flight.arrivalHubId]);

    const hubCodeMap = useMemo(() => {
        const m = new Map<string, string>();
        for (const h of hubs) {
            if (h.id) m.set(h.id, h.code || h.name || h.id);
        }
        return m;
    }, [hubs]);

    const flightCallsignMap = useMemo(() => {
        const m = new Map<string, string>(hubCodeMap);
        if (flight.id && flight.flightNumber) {
            m.set(flight.id, flight.flightNumber);
            m.set(flight.id.toLowerCase(), flight.flightNumber);
        }
        if (drone?.id && drone.registrationNumber) {
            m.set(drone.id, drone.registrationNumber);
            m.set(drone.id.toLowerCase(), drone.registrationNumber);
        }
        return m;
    }, [hubCodeMap, flight.id, flight.flightNumber, drone]);

    const humanizeAuditText = useCallback(
        (raw: string, data?: Record<string, unknown> | null): string => {
            return localizeServerText(raw, locale, { entityMap: flightCallsignMap, data });
        },
        [flightCallsignMap, locale]
    );

    const singleFlightList = useMemo(() => [flight], [flight]);
    const hasActiveRecord = Boolean(activeRecord);
    const telemetryFlights = useMemo(
        () => (hasActiveRecord ? singleFlightList : []),
        [hasActiveRecord, singleFlightList]
    );

    const telemetryMap = useMemo<Record<string, TelemetryRecord>>(() => {
        if (!activeRecord) return {};
        return { [flight.id]: activeRecord };
    }, [flight.id, activeRecord]);

    const fitBoundsPoints = useMemo(
        () => buildFlightFitBoundsPoints(flight, departureHub, arrivalHub, timeline[0] ?? null),
        [flight, departureHub, arrivalHub, timeline]
    );

    const routeDistanceNodes = useMemo(
        () => buildRouteDistanceNodes(flight, departureHub, arrivalHub),
        [flight, departureHub, arrivalHub]
    );

    const projectedTimeline = useMemo(() => {
        const empty = {
            trace: [] as LiveAltitudeTracePoint[],
            traceTimelineIndices: [] as number[],
            traceCountUpTo: [] as number[],
            distanceByIndex: [] as number[],
            isMonotonic: true,
        };
        if (timeline.length === 0) return empty;

        const fallbackNodes: RouteDistanceNode[] =
            routeDistanceNodes.length > 0
                ? routeDistanceNodes
                : timeline[0]?.latitude != null && timeline[0]?.longitude != null
                  ? [
                        {
                            lat: timeline[0].latitude,
                            lng: timeline[0].longitude,
                            cumDistM: 0,
                            label: "",
                            cosLat: 1,
                            bx: 0,
                            by: 0,
                            invDenom: 0,
                            segLenM: 0,
                        },
                    ]
                  : [];
        if (fallbackNodes.length === 0) return empty;

        const trace: LiveAltitudeTracePoint[] = [];
        const traceTimelineIndices: number[] = [];
        const traceCountUpTo: number[] = new Array(timeline.length);
        const distanceByIndex: number[] = new Array(timeline.length);
        let segCursor: number | undefined;
        let isMonotonic = true;
        let prevTraceDist = Number.NEGATIVE_INFINITY;

        for (let i = 0; i < timeline.length; i++) {
            const s = timeline[i];
            if (s.latitude != null && s.longitude != null) {
                const proj = projectOntoRouteSegment(
                    s.latitude,
                    s.longitude,
                    fallbackNodes,
                    segCursor
                );
                segCursor = proj.segIdx;
                distanceByIndex[i] = proj.alongM;
                const alt = s.altitudeAgl ?? s.altitude;
                if (alt != null) {
                    if (proj.alongM < prevTraceDist) {
                        isMonotonic = false;
                    }
                    prevTraceDist = proj.alongM;
                    trace.push({ distanceM: proj.alongM, altitudeM: alt });
                    traceTimelineIndices.push(i);
                }
            } else {
                distanceByIndex[i] = i > 0 ? distanceByIndex[i - 1] : 0;
            }
            traceCountUpTo[i] = trace.length;
        }

        return { trace, traceTimelineIndices, traceCountUpTo, distanceByIndex, isMonotonic };
    }, [timeline, routeDistanceNodes]);

    const fullAltitudeTrace = useMemo<LiveAltitudeTracePoint[]>(() => {
        if (timeline.length < 2 || routeDistanceNodes.length === 0) return [];
        return projectedTimeline.trace;
    }, [timeline.length, routeDistanceNodes.length, projectedTimeline.trace]);

    const liveAltitudeProgress = useMemo<LiveAltitudeProgress | null>(() => {
        if (
            !activeRecord ||
            activeRecord.latitude == null ||
            activeRecord.longitude == null ||
            projectedTimeline.distanceByIndex.length === 0
        ) {
            return null;
        }
        const safeIdx = Math.min(
            projectedTimeline.distanceByIndex.length - 1,
            Math.max(0, cursorIndex)
        );
        const count = projectedTimeline.traceCountUpTo[safeIdx] ?? 0;
        return {
            distanceM: projectedTimeline.distanceByIndex[safeIdx] ?? 0,
            altitudeM: activeRecord.altitudeAgl ?? activeRecord.altitude ?? 0,
            isReplay: true,
            trace: projectedTimeline.trace.slice(0, count),
        };
    }, [activeRecord, cursorIndex, projectedTimeline]);

    const handleSeekByDistance = useCallback(
        (targetDistanceM: number) => {
            if (timeline.length === 0 || routeDistanceNodes.length === 0) return;
            const { trace, traceTimelineIndices, distanceByIndex, isMonotonic } = projectedTimeline;

            if (trace.length > 0) {
                if (isMonotonic) {
                    let lo = 0;
                    let hi = trace.length - 1;
                    while (lo < hi) {
                        const mid = (lo + hi) >>> 1;
                        if (trace[mid].distanceM < targetDistanceM) {
                            lo = mid + 1;
                        } else {
                            hi = mid;
                        }
                    }
                    let bestTraceIdx = lo;
                    if (
                        lo > 0 &&
                        Math.abs(trace[lo - 1].distanceM - targetDistanceM) <
                            Math.abs(trace[lo].distanceM - targetDistanceM)
                    ) {
                        bestTraceIdx = lo - 1;
                    }
                    seekTo(traceTimelineIndices[bestTraceIdx]);
                    return;
                }

                let bestTraceIdx = 0;
                let bestDiff = Number.POSITIVE_INFINITY;
                for (let i = 0; i < trace.length; i++) {
                    const diff = Math.abs(trace[i].distanceM - targetDistanceM);
                    if (diff < bestDiff) {
                        bestDiff = diff;
                        bestTraceIdx = i;
                    }
                }
                seekTo(traceTimelineIndices[bestTraceIdx]);
                return;
            }

            let bestIdx = 0;
            let bestDiff = Number.POSITIVE_INFINITY;
            for (let i = 0; i < distanceByIndex.length; i++) {
                const diff = Math.abs(distanceByIndex[i] - targetDistanceM);
                if (diff < bestDiff) {
                    bestDiff = diff;
                    bestIdx = i;
                }
            }
            seekTo(bestIdx);
        },
        [timeline.length, routeDistanceNodes.length, projectedTimeline, seekTo]
    );

    const staticDebriefMetrics = useMemo<Omit<ReplayDebriefMetrics, "elapsedSec">>(() => {
        let trackDistM = 0;
        let peakAltM: number | null = null;
        let maxSpeedMs: number | null = null;
        let startSoc: number | null = null;
        let endSoc: number | null = null;

        for (let i = 0; i < timeline.length; i++) {
            const r = timeline[i];
            if (i > 0) {
                const prev = timeline[i - 1];
                if (
                    prev.latitude != null &&
                    prev.longitude != null &&
                    r.latitude != null &&
                    r.longitude != null
                ) {
                    trackDistM += calculateDistance(
                        prev.latitude,
                        prev.longitude,
                        r.latitude,
                        r.longitude
                    );
                }
            }
            const altVal = r.altitudeAgl ?? r.altitude;
            if (altVal != null) {
                peakAltM = peakAltM == null ? altVal : Math.max(peakAltM, altVal);
            }
            if (r.speed != null) {
                maxSpeedMs = maxSpeedMs == null ? r.speed : Math.max(maxSpeedMs, r.speed);
            }
            if (r.batteryPercentage != null) {
                if (startSoc == null) startSoc = r.batteryPercentage;
                endSoc = r.batteryPercentage;
            }
        }

        const firstTs = timeline.length > 0 ? getRecordTimestampMs(timeline[0]) : 0;
        const lastTs =
            timeline.length > 0 ? getRecordTimestampMs(timeline[timeline.length - 1]) : 0;
        const depTs = flight.actualDeparture ? Date.parse(flight.actualDeparture) : 0;
        const arrTs = flight.actualArrival ? Date.parse(flight.actualArrival) : 0;

        let durationSec: number | null = null;
        if (firstTs > 0 && lastTs > firstTs) {
            durationSec = (lastTs - firstTs) / 1000;
        } else if (depTs > 0 && arrTs > depTs) {
            durationSec = (arrTs - depTs) / 1000;
        }

        return {
            firstTs,
            lastTs,
            durationSec,
            trackDistM: trackDistM > 1 ? trackDistM : null,
            peakAltM,
            maxSpeedKmh: maxSpeedMs != null ? Math.round(maxSpeedMs * 3.6) : null,
            startSoc,
            endSoc,
        };
    }, [timeline, flight.actualDeparture, flight.actualArrival]);

    const debriefMetrics = useMemo<ReplayDebriefMetrics>(() => {
        const currentTs = activeRecord ? getRecordTimestampMs(activeRecord) : 0;
        const elapsedSec =
            staticDebriefMetrics.firstTs > 0 && currentTs >= staticDebriefMetrics.firstTs
                ? (currentTs - staticDebriefMetrics.firstTs) / 1000
                : 0;
        return { ...staticDebriefMetrics, elapsedSec };
    }, [staticDebriefMetrics, activeRecord]);

    const sortedCommands = useMemo(() => {
        return [...flightCommands].sort((a, b) => {
            const tA = Date.parse(a.issuedAt || a.createdOn || "") || 0;
            const tB = Date.parse(b.issuedAt || b.createdOn || "") || 0;
            return tB - tA;
        });
    }, [flightCommands]);

    const recordedConflicts = useMemo(() => {
        const list = conflictsData ?? [];
        return list.filter(
            (c) => c.primaryFlightId === flight.id || c.secondaryFlightId === flight.id
        );
    }, [conflictsData, flight.id]);

    const recordedIncidents = useMemo(() => {
        const list = incidentsData?.data ?? [];
        return list.filter((inc) => inc.flightId === flight.id);
    }, [incidentsData, flight.id]);

    const getEventWindowStatus = useCallback(
        (iso?: string | null): ReplayEventWindowStatus => {
            if (
                !iso ||
                staticDebriefMetrics.firstTs <= 0 ||
                staticDebriefMetrics.lastTs < staticDebriefMetrics.firstTs
            ) {
                return "unknown";
            }
            const ts = Date.parse(iso);
            if (Number.isNaN(ts)) return "unknown";
            if (ts < staticDebriefMetrics.firstTs - 5_000) return "pre_flight";
            if (ts > staticDebriefMetrics.lastTs + 5_000) return "post_flight";
            return "in_window";
        },
        [staticDebriefMetrics.firstTs, staticDebriefMetrics.lastTs]
    );

    const timelineMarkers = useMemo<ReplayTimelineMarker[]>(() => {
        const { firstTs, lastTs } = staticDebriefMetrics;
        if (firstTs <= 0 || lastTs <= firstTs || timeline.length < 2) return [];
        const span = lastTs - firstTs;
        const markers: ReplayTimelineMarker[] = [];

        for (const cmd of sortedCommands) {
            const ts = Date.parse(cmd.issuedAt || cmd.createdOn || "");
            if (!Number.isNaN(ts) && ts >= firstTs && ts <= lastTs) {
                markers.push({
                    id: `cmd-${cmd.id}`,
                    ratio: (ts - firstTs) / span,
                    kind: "cmd",
                    label: localizeResponseAction(cmd.commandType || "CMD", locale, true),
                });
            }
        }
        for (const inc of recordedIncidents) {
            const ts = Date.parse(inc.detectedAt || inc.createdOn || "");
            if (!Number.isNaN(ts) && ts >= firstTs && ts <= lastTs) {
                const incLabel =
                    inc.emergencyType &&
                    (EMERGENCY_TYPES as readonly string[]).includes(inc.emergencyType)
                        ? tEmergency(`types.${inc.emergencyType as EmergencyType}`).toUpperCase()
                        : localizeAlertTypeTitle(inc.emergencyType || "INCIDENT", locale);
                markers.push({
                    id: `inc-${inc.id}`,
                    ratio: (ts - firstTs) / span,
                    kind: "hazard",
                    label: incLabel,
                });
            }
        }
        for (const c of recordedConflicts) {
            const ts = Date.parse(c.detectedAt || c.createdOn || "");
            if (!Number.isNaN(ts) && ts >= firstTs && ts <= lastTs) {
                const cnfLabel =
                    c.conflictType && tConflicts.has(`types.${c.conflictType}`)
                        ? tConflicts(`types.${c.conflictType}`)
                        : localizeAlertTypeTitle(c.conflictType || "CONFLICT", locale);
                markers.push({
                    id: `cnf-${c.id}`,
                    ratio: (ts - firstTs) / span,
                    kind: "hazard",
                    label: cnfLabel,
                });
            }
        }
        return markers;
    }, [
        staticDebriefMetrics,
        timeline.length,
        sortedCommands,
        recordedIncidents,
        recordedConflicts,
        locale,
        tEmergency,
        tConflicts,
    ]);

    const auditBadgeCount = recordedConflicts.length + recordedIncidents.length;

    return {
        conformance,
        activeZones,
        drone,
        departureHub,
        arrivalHub,
        relevantHubs,
        hubCodeMap,
        humanizeAuditText,
        singleFlightList,
        telemetryFlights,
        telemetryMap,
        fitBoundsPoints,
        fullAltitudeTrace,
        liveAltitudeProgress,
        handleSeekByDistance,
        debriefMetrics,
        sortedCommands,
        recordedConflicts,
        recordedIncidents,
        getEventWindowStatus,
        timelineMarkers,
        auditBadgeCount,
        timeline,
        visibleTrail,
        activeRecord,
        isPlaying,
        playbackRate,
        setPlaybackRate,
        cursorIndex,
        totalFrames,
        seekTo,
        stepFrame,
        seekToTimestamp,
        togglePlay,
    };
}
