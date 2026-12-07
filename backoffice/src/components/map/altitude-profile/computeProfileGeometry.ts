import type { Hub, ProfilePoint } from "@/types";
import { calculateDistance } from "@/utils";
import { isDuplicateCoord } from "@/utils/geo";

export const CHART_PADDING = { top: 20, bottom: 22, left: 44, right: 20 } as const;
export const CHART_HEIGHT = 112;

export const TAKEOFF_SAFE_CLEARANCE_M = 20;
export const SLANT_CLIMB_GRADIENT = 0.3;
export const MIN_SLANT_LEG_DISTANCE_M = 80;
const MAX_WAYPOINT_SLANT_FRACTION = 0.45;
const MAX_DIRECT_HUB_SLANT_FRACTION = 0.38;

export interface BaseAltitudeWaypoint {
    id?: string;
    tempId?: string;
    sequence?: number;
    name?: string;
    latitude?: number;
    longitude?: number;
    altitude?: number;
}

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

export interface TwoPhaseRouteEntry {
    point: ProfilePoint;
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

function roundCoord(value: number): number {
    return Math.round(value * 1e7) / 1e7;
}

export function buildTwoPhaseHubRouteEntries({
    waypoints,
    departureHub,
    arrivalHub,
    cruisingAltitudeM,
}: {
    waypoints: BaseAltitudeWaypoint[];
    departureHub?: Hub | null;
    arrivalHub?: Hub | null;
    cruisingAltitudeM?: number | null;
}): TwoPhaseRouteEntry[] {
    const sorted = [...waypoints].sort((a, b) => (a.sequence ?? 0) - (b.sequence ?? 0));
    const entries: TwoPhaseRouteEntry[] = [];

    const hasDep =
        departureHub?.location?.latitude !== undefined &&
        departureHub?.location?.longitude !== undefined;
    const rawHasArr =
        arrivalHub?.location?.latitude !== undefined &&
        arrivalHub?.location?.longitude !== undefined;

    const defaultCruise = Math.max(TAKEOFF_SAFE_CLEARANCE_M, cruisingAltitudeM ?? 120);

    const filteredWps: Array<{
        wp: BaseAltitudeWaypoint;
        idx: number;
        lat: number;
        lng: number;
        alt: number;
    }> = [];

    sorted.forEach((wp, idx) => {
        if (wp.latitude === undefined || wp.longitude === undefined) return;
        const lat = wp.latitude;
        const lng = wp.longitude;
        const alt = wp.altitude ?? defaultCruise;

        const isAtDep =
            hasDep && isDuplicateCoord(departureHub!.location!, { latitude: lat, longitude: lng });
        const isAtArr =
            rawHasArr && isDuplicateCoord(arrivalHub!.location!, { latitude: lat, longitude: lng });

        const isBoundaryDep = idx <= 1 && isAtDep;
        const isBoundaryArr = idx >= sorted.length - 2 && isAtArr;

        if ((isBoundaryDep || isBoundaryArr) && alt <= TAKEOFF_SAFE_CLEARANCE_M) {
            return;
        }
        filteredWps.push({ wp, idx, lat, lng, alt });
    });

    const hasArr = rawHasArr && (arrivalHub!.id !== departureHub?.id || filteredWps.length > 0);
    const hasIntermediates = filteredWps.length > 0;

    const firstAirborne = filteredWps.find((item) => item.alt > 0);
    const lastAirborne = [...filteredWps].reverse().find((item) => item.alt > 0);
    const firstCruiseAlt = firstAirborne?.alt ?? defaultCruise;
    const lastCruiseAlt = lastAirborne?.alt ?? firstCruiseAlt;

    if (hasDep) {
        const depLat = departureHub!.location!.latitude;
        const depLng = departureHub!.location!.longitude;
        const hSafeDep = Math.min(TAKEOFF_SAFE_CLEARANCE_M, firstCruiseAlt);

        entries.push({
            point: {
                id: "hub-dep",
                label: departureHub!.code || departureHub!.name || "DEP",
                altitude: 0,
                latitude: depLat,
                longitude: depLng,
                isDeparture: true,
            },
        });
        entries.push({
            point: {
                id: "hub-dep-safe",
                label: "",
                altitude: hSafeDep,
                latitude: depLat,
                longitude: depLng,
            },
            isSyntheticShaftCorner: true,
        });

        const targetLat = hasIntermediates
            ? filteredWps[0].lat
            : hasArr
              ? arrivalHub!.location!.latitude
              : undefined;
        const targetLng = hasIntermediates
            ? filteredWps[0].lng
            : hasArr
              ? arrivalHub!.location!.longitude
              : undefined;

        if (targetLat !== undefined && targetLng !== undefined) {
            const distToTarget = calculateDistance(
                { lat: depLat, lng: depLng },
                { lat: targetLat, lng: targetLng }
            );
            if (distToTarget <= 2) {
                if (firstCruiseAlt > hSafeDep + 0.5) {
                    entries.push({
                        point: {
                            id: "hub-dep-top",
                            label: "",
                            altitude: firstCruiseAlt,
                            latitude: depLat,
                            longitude: depLng,
                        },
                        isSyntheticShaftCorner: true,
                    });
                }
            } else if (
                firstCruiseAlt > hSafeDep + 0.5 &&
                distToTarget >= MIN_SLANT_LEG_DISTANCE_M
            ) {
                const maxFrac = hasIntermediates
                    ? MAX_WAYPOINT_SLANT_FRACTION
                    : MAX_DIRECT_HUB_SLANT_FRACTION;
                const desiredSlantM = (firstCruiseAlt - hSafeDep) / SLANT_CLIMB_GRADIENT;
                const tocDistM = Math.min(desiredSlantM, distToTarget * maxFrac);
                const frac = tocDistM / distToTarget;
                entries.push({
                    point: {
                        id: "hub-dep-toc",
                        label: "TOC",
                        altitude: firstCruiseAlt,
                        latitude: roundCoord(depLat + frac * (targetLat - depLat)),
                        longitude: roundCoord(depLng + frac * (targetLng - depLng)),
                    },
                    isTransitionPoint: true,
                });
            } else if (!hasIntermediates && firstCruiseAlt > hSafeDep + 0.5) {
                entries.push({
                    point: {
                        id: "hub-dep-toc",
                        label: "TOC",
                        altitude: firstCruiseAlt,
                        latitude: roundCoord((depLat + targetLat) / 2),
                        longitude: roundCoord((depLng + targetLng) / 2),
                    },
                    isTransitionPoint: true,
                });
            }
        } else if (firstCruiseAlt > hSafeDep + 0.5) {
            entries.push({
                point: {
                    id: "hub-dep-top",
                    label: "",
                    altitude: firstCruiseAlt,
                    latitude: depLat,
                    longitude: depLng,
                },
                isSyntheticShaftCorner: true,
            });
        }
    }

    filteredWps.forEach(({ wp, idx, lat, lng, alt }) => {
        const last = entries[entries.length - 1]?.point;
        const isDupSameAlt =
            last &&
            isDuplicateCoord(last, { latitude: lat, longitude: lng }) &&
            Math.abs(last.altitude - alt) < 2;

        if (!isDupSameAlt) {
            entries.push({
                point: {
                    id: String(wp.id || wp.tempId || idx),
                    label: String(wp.sequence ?? idx + 1),
                    altitude: alt,
                    latitude: lat,
                    longitude: lng,
                    waypoint: wp as unknown as ProfilePoint["waypoint"],
                },
            });
        }
    });

    if (hasArr) {
        const arrLat = arrivalHub!.location!.latitude;
        const arrLng = arrivalHub!.location!.longitude;
        const hSafeArr = Math.min(TAKEOFF_SAFE_CLEARANCE_M, lastCruiseAlt);

        const originLat = hasIntermediates
            ? filteredWps[filteredWps.length - 1].lat
            : hasDep
              ? departureHub!.location!.latitude
              : undefined;
        const originLng = hasIntermediates
            ? filteredWps[filteredWps.length - 1].lng
            : hasDep
              ? departureHub!.location!.longitude
              : undefined;

        if (originLat !== undefined && originLng !== undefined) {
            const distFromOrigin = calculateDistance(
                { lat: originLat, lng: originLng },
                { lat: arrLat, lng: arrLng }
            );
            if (distFromOrigin <= 2) {
                if (lastCruiseAlt > hSafeArr + 0.5) {
                    entries.push({
                        point: {
                            id: "hub-arr-top",
                            label: "",
                            altitude: lastCruiseAlt,
                            latitude: arrLat,
                            longitude: arrLng,
                        },
                        isSyntheticShaftCorner: true,
                    });
                }
            } else if (
                lastCruiseAlt > hSafeArr + 0.5 &&
                distFromOrigin >= MIN_SLANT_LEG_DISTANCE_M
            ) {
                const maxFrac = hasIntermediates
                    ? MAX_WAYPOINT_SLANT_FRACTION
                    : MAX_DIRECT_HUB_SLANT_FRACTION;
                const desiredSlantM = (lastCruiseAlt - hSafeArr) / SLANT_CLIMB_GRADIENT;
                const todDistFromArrM = Math.min(desiredSlantM, distFromOrigin * maxFrac);
                const fracFromArr = todDistFromArrM / distFromOrigin;
                entries.push({
                    point: {
                        id: "hub-arr-tod",
                        label: "TOD",
                        altitude: lastCruiseAlt,
                        latitude: roundCoord(arrLat + fracFromArr * (originLat - arrLat)),
                        longitude: roundCoord(arrLng + fracFromArr * (originLng - arrLng)),
                    },
                    isTransitionPoint: true,
                });
            }
        } else if (lastCruiseAlt > hSafeArr + 0.5) {
            entries.push({
                point: {
                    id: "hub-arr-top",
                    label: "",
                    altitude: lastCruiseAlt,
                    latitude: arrLat,
                    longitude: arrLng,
                },
                isSyntheticShaftCorner: true,
            });
        }

        entries.push({
            point: {
                id: "hub-arr-safe",
                label: "",
                altitude: hSafeArr,
                latitude: arrLat,
                longitude: arrLng,
            },
            isSyntheticShaftCorner: true,
        });
        entries.push({
            point: {
                id: "hub-arr",
                label: arrivalHub!.code || arrivalHub!.name || "ARR",
                altitude: 0,
                latitude: arrLat,
                longitude: arrLng,
                isArrival: true,
            },
        });
    }

    return entries;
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
