import type { Hub, ProfilePoint } from "@/types";
import { calculateDistance } from "@/utils";
import { buildTwoPhaseHubRouteEntries, type BaseAltitudeWaypoint } from "./twoPhaseRouteBuilder";

export {
    TAKEOFF_SAFE_CLEARANCE_M,
    SLANT_CLIMB_GRADIENT,
    MIN_SLANT_LEG_DISTANCE_M,
    buildTwoPhaseHubRouteEntries,
    type BaseAltitudeWaypoint,
    type TwoPhaseRouteEntry,
} from "./twoPhaseRouteBuilder";

export const CHART_PADDING = { top: 20, bottom: 22, left: 44, right: 20 } as const;
export const CHART_HEIGHT = 112;

export interface LiveAltitudeTracePoint {
    distanceM: number;
    altitudeM: number;
}

export interface LiveAltitudeProgress {
    distanceM: number;
    altitudeM: number;
    isReplay?: boolean;
    trace?: LiveAltitudeTracePoint[];
}

export interface ProfileSegment {
    point: ProfilePoint;
    distance: number;
    isSyntheticShaftCorner?: boolean;
    isTransitionPoint?: boolean;
}

interface ProfileGeometry {
    minAlt: number;
    maxAlt: number;
    totalDistance: number;
    segments: ProfileSegment[];
}

interface ComputeProfileGeometryInput {
    waypoints: BaseAltitudeWaypoint[];
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    cruisingAltitudeM?: number | null;
    liveProgress?: LiveAltitudeProgress | null;
    fullTrace?: LiveAltitudeTracePoint[];
}

export interface BaseProfileSegments {
    baseMinAlt: number;
    baseMaxAlt: number;
    totalDistance: number;
    segments: ProfileSegment[];
}

export function computeBaseProfileSegments({
    waypoints,
    departureHub,
    arrivalHub,
    cruisingAltitudeM,
}: Omit<ComputeProfileGeometryInput, "liveProgress" | "fullTrace">): BaseProfileSegments {
    const rawEntries = buildTwoPhaseHubRouteEntries({
        waypoints,
        departureHub,
        arrivalHub,
        cruisingAltitudeM,
    });

    if (rawEntries.length === 0) {
        return { baseMinAlt: 0, baseMaxAlt: 100, totalDistance: 0, segments: [] };
    }

    let cumDistance = 0;
    let baseMinAlt = 0;
    let baseMaxAlt = 120;
    const segs: ProfileSegment[] = rawEntries.map((entry, i) => {
        if (i > 0) {
            const prev = rawEntries[i - 1].point;
            cumDistance += calculateDistance(
                { lat: prev.latitude, lng: prev.longitude },
                { lat: entry.point.latitude, lng: entry.point.longitude }
            );
        }
        if (entry.point.altitude < baseMinAlt) baseMinAlt = entry.point.altitude;
        if (entry.point.altitude > baseMaxAlt) baseMaxAlt = entry.point.altitude;
        return {
            point: entry.point,
            distance: cumDistance,
            isSyntheticShaftCorner: entry.isSyntheticShaftCorner,
            isTransitionPoint: entry.isTransitionPoint,
        };
    });

    return { baseMinAlt, baseMaxAlt, totalDistance: cumDistance, segments: segs };
}

export function computeProfileGeometry({
    waypoints,
    departureHub,
    arrivalHub,
    cruisingAltitudeM,
    liveProgress,
    fullTrace,
}: ComputeProfileGeometryInput): ProfileGeometry {
    const base = computeBaseProfileSegments({
        waypoints,
        departureHub,
        arrivalHub,
        cruisingAltitudeM,
    });
    if (base.segments.length === 0) {
        return { minAlt: 0, maxAlt: 100, totalDistance: 0, segments: [] };
    }
    let minA = base.baseMinAlt;
    let maxA = base.baseMaxAlt;
    if (liveProgress) {
        if (liveProgress.altitudeM < minA) minA = liveProgress.altitudeM;
        if (liveProgress.altitudeM > maxA) maxA = liveProgress.altitudeM;
        if (liveProgress.trace) {
            for (const tp of liveProgress.trace) {
                if (tp.altitudeM < minA) minA = tp.altitudeM;
                if (tp.altitudeM > maxA) maxA = tp.altitudeM;
            }
        }
    }
    if (fullTrace) {
        for (const tp of fullTrace) {
            if (tp.altitudeM < minA) minA = tp.altitudeM;
            if (tp.altitudeM > maxA) maxA = tp.altitudeM;
        }
    }
    return {
        minAlt: minA,
        maxAlt: Math.ceil(maxA / 20) * 20,
        totalDistance: base.totalDistance,
        segments: base.segments,
    };
}

export function projectDistanceX(dist: number, totalDistance: number, innerW: number): number {
    if (totalDistance === 0) return CHART_PADDING.left;
    const clamped = Math.min(totalDistance, Math.max(0, dist));
    return CHART_PADDING.left + (clamped / totalDistance) * innerW;
}

export function projectAltitudeY(
    alt: number,
    minAlt: number,
    maxAlt: number,
    innerH: number
): number {
    const diff = maxAlt - minAlt;
    const range = diff === 0 ? 1 : diff;
    const clampedAlt = Math.min(maxAlt, Math.max(minAlt, alt));
    const ratio = (clampedAlt - minAlt) / range;
    return CHART_PADDING.top + innerH * (1 - ratio);
}

export function buildPlannedProfilePaths(
    segments: ProfileSegment[],
    getX: (dist: number) => number,
    getY: (alt: number) => number,
    innerH: number
): { pathD: string; areaD: string } {
    if (segments.length === 0) return { pathD: "", areaD: "" };
    const pathD = segments.reduce((acc, seg, i) => {
        const x = getX(seg.distance);
        const y = getY(seg.point.altitude);
        return i === 0 ? `M ${x} ${y}` : `${acc} L ${x} ${y}`;
    }, "");
    const baseY = CHART_PADDING.top + innerH;
    const firstX = getX(segments[0].distance);
    const lastX = getX(segments[segments.length - 1].distance);
    const areaD = `${pathD} L ${lastX} ${baseY} L ${firstX} ${baseY} Z`;
    return { pathD, areaD };
}

export function buildTracePath(
    trace: LiveAltitudeTracePoint[] | undefined,
    getX: (dist: number) => number,
    getY: (alt: number) => number
): string {
    if (!trace || trace.length < 2) return "";
    return trace.reduce((acc, pt, idx) => {
        const x = getX(pt.distanceM);
        const y = getY(pt.altitudeM);
        return idx === 0 ? `M ${x} ${y}` : `${acc} L ${x} ${y}`;
    }, "");
}

export function buildRemainingTracePath(
    fullTrace: LiveAltitudeTracePoint[] | undefined,
    playedLen: number,
    getX: (dist: number) => number,
    getY: (alt: number) => number
): string {
    if (!fullTrace || fullTrace.length < 2) return "";
    const startIdx = playedLen > 0 ? Math.max(0, playedLen - 1) : 0;
    const slice = fullTrace.slice(startIdx);
    return buildTracePath(slice, getX, getY);
}
