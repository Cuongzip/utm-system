import type { LiveAltitudeProgress, LiveAltitudeTracePoint } from "@/components/map";
import { projectOntoRouteSegment, type RouteDistanceNode } from "../routeProgressUtils";
import { getRecordTimestampMs } from "@/lib/telemetry/telemetryBuckets";
import { calculateDistance } from "@/utils";
import type {
    Conflict,
    Drone,
    DroneCommand,
    EmergencyIncidentVm,
    Flight,
    TelemetryRecord,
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

export interface ProjectedReplayTimeline {
    trace: LiveAltitudeTracePoint[];
    traceTimelineIndices: number[];
    traceCountUpTo: number[];
    distanceByIndex: number[];
    isMonotonic: boolean;
}

export function projectTimelineOntoRoute(
    timeline: readonly TelemetryRecord[],
    routeDistanceNodes: readonly RouteDistanceNode[]
): ProjectedReplayTimeline {
    const empty: ProjectedReplayTimeline = {
        trace: [],
        traceTimelineIndices: [],
        traceCountUpTo: [],
        distanceByIndex: [],
        isMonotonic: true,
    };
    if (timeline.length === 0) return empty;

    const fallbackNodes: readonly RouteDistanceNode[] =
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
            const proj = projectOntoRouteSegment(s.latitude, s.longitude, fallbackNodes, segCursor);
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
}

export function findTimelineIndexForDistance(
    projected: ProjectedReplayTimeline,
    targetDistanceM: number
): number {
    const { trace, traceTimelineIndices, distanceByIndex, isMonotonic } = projected;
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
            return traceTimelineIndices[bestTraceIdx];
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
        return traceTimelineIndices[bestTraceIdx];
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
    return bestIdx;
}

export function computeStaticDebriefMetrics(
    timeline: readonly TelemetryRecord[],
    actualDeparture?: string | null,
    actualArrival?: string | null
): Omit<ReplayDebriefMetrics, "elapsedSec"> {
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
    const lastTs = timeline.length > 0 ? getRecordTimestampMs(timeline[timeline.length - 1]) : 0;
    const depTs = actualDeparture ? Date.parse(actualDeparture) : 0;
    const arrTs = actualArrival ? Date.parse(actualArrival) : 0;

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
}

export function classifyEventWindowStatus(
    iso: string | null | undefined,
    firstTs: number,
    lastTs: number
): ReplayEventWindowStatus {
    if (!iso || firstTs <= 0 || lastTs < firstTs) {
        return "unknown";
    }
    const ts = Date.parse(iso);
    if (Number.isNaN(ts)) return "unknown";
    if (ts < firstTs - 5_000) return "pre_flight";
    if (ts > lastTs + 5_000) return "post_flight";
    return "in_window";
}

export interface ReplayMarkerLabelers {
    formatCommand: (cmd: DroneCommand) => string;
    formatIncident: (inc: EmergencyIncidentVm) => string;
    formatConflict: (conflict: Conflict) => string;
}

export function buildReplayTimelineMarkers(
    firstTs: number,
    lastTs: number,
    timelineLength: number,
    commands: readonly DroneCommand[],
    incidents: readonly EmergencyIncidentVm[],
    conflicts: readonly Conflict[],
    labelers: ReplayMarkerLabelers
): ReplayTimelineMarker[] {
    if (firstTs <= 0 || lastTs <= firstTs || timelineLength < 2) return [];
    const span = lastTs - firstTs;
    const markers: ReplayTimelineMarker[] = [];

    for (const cmd of commands) {
        const ts = Date.parse(cmd.issuedAt || cmd.createdOn || "");
        if (!Number.isNaN(ts) && ts >= firstTs && ts <= lastTs) {
            markers.push({
                id: `cmd-${cmd.id}`,
                ratio: (ts - firstTs) / span,
                kind: "cmd",
                label: labelers.formatCommand(cmd),
            });
        }
    }
    for (const inc of incidents) {
        const ts = Date.parse(inc.detectedAt || inc.createdOn || "");
        if (!Number.isNaN(ts) && ts >= firstTs && ts <= lastTs) {
            markers.push({
                id: `inc-${inc.id}`,
                ratio: (ts - firstTs) / span,
                kind: "hazard",
                label: labelers.formatIncident(inc),
            });
        }
    }
    for (const c of conflicts) {
        const ts = Date.parse(c.detectedAt || c.createdOn || "");
        if (!Number.isNaN(ts) && ts >= firstTs && ts <= lastTs) {
            markers.push({
                id: `cnf-${c.id}`,
                ratio: (ts - firstTs) / span,
                kind: "hazard",
                label: labelers.formatConflict(c),
            });
        }
    }
    return markers;
}

export function buildFlightCallsignMap(
    hubCodeMap: ReadonlyMap<string, string>,
    flight: Pick<Flight, "id" | "flightNumber">,
    drone: Pick<Drone, "id" | "registrationNumber"> | null
): Map<string, string> {
    const map = new Map<string, string>(hubCodeMap);
    if (flight.id && flight.flightNumber) {
        map.set(flight.id, flight.flightNumber);
        map.set(flight.id.toLowerCase(), flight.flightNumber);
    }
    if (drone?.id && drone.registrationNumber) {
        map.set(drone.id, drone.registrationNumber);
        map.set(drone.id.toLowerCase(), drone.registrationNumber);
    }
    return map;
}

export function buildLiveAltitudeProgress(
    activeRecord: TelemetryRecord | null,
    cursorIndex: number,
    projected: ProjectedReplayTimeline
): LiveAltitudeProgress | null {
    if (
        !activeRecord ||
        activeRecord.latitude == null ||
        activeRecord.longitude == null ||
        projected.distanceByIndex.length === 0
    ) {
        return null;
    }
    const safeIdx = Math.min(projected.distanceByIndex.length - 1, Math.max(0, cursorIndex));
    const count = projected.traceCountUpTo[safeIdx] ?? 0;
    return {
        distanceM: projected.distanceByIndex[safeIdx] ?? 0,
        altitudeM: activeRecord.altitudeAgl ?? activeRecord.altitude ?? 0,
        isReplay: true,
        trace: projected.trace.slice(0, count),
    };
}

export function withReplayElapsedSec(
    staticMetrics: Omit<ReplayDebriefMetrics, "elapsedSec">,
    activeRecord: TelemetryRecord | null
): ReplayDebriefMetrics {
    const currentTs = activeRecord ? getRecordTimestampMs(activeRecord) : 0;
    const elapsedSec =
        staticMetrics.firstTs > 0 && currentTs >= staticMetrics.firstTs
            ? (currentTs - staticMetrics.firstTs) / 1000
            : 0;
    return { ...staticMetrics, elapsedSec };
}
