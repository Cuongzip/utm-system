import type { Hub, ProfilePoint } from "@/types";
import { calculateDistance } from "@/utils";
import { isDuplicateCoord } from "@/utils/geo";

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

export interface TwoPhaseRouteEntry {
    point: ProfilePoint;
    isSyntheticShaftCorner?: boolean;
    isTransitionPoint?: boolean;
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
