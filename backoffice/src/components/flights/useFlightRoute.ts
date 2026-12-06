"use client";

import { useMemo, useCallback, useEffect, useRef } from "react";
import { useTranslations } from "next-intl";
import { WAYPOINT_ACTION_TYPE, type Hub, type FlightWaypoint } from "@/types";
import { calculateDistance } from "@/utils";
import { useWaypointManager } from "@/hooks/useWaypointManager";
import { extractIntermediateWaypoints } from "@/components/waypoints";
import {
    MIN_SLANT_LEG_DISTANCE_M,
    SLANT_CLIMB_GRADIENT,
    TAKEOFF_SAFE_CLEARANCE_M,
} from "@/components/map/altitude-profile/computeProfileGeometry";
import { calculateFlightDistance, convertWaypointsToLineString } from "./flightUtils";

export type { FlightWaypoint };

export interface FlightLineStringGeometry {
    type: string;
    coordinates: number[][];
}

interface UseFlightRouteOptions {
    initialWaypoints?: FlightWaypoint[];
    initialRoute?: FlightLineStringGeometry | string | null;
    departureHub?: Hub | null;
    arrivalHub?: Hub | null;
    cruisingAltitude?: number;
    isReadOnly?: boolean;
    onClearErrors?: () => void;
}

function isSyntheticSlantTransition(
    anchorLng: number,
    anchorLat: number,
    candidate: number[],
    targetLng: number,
    targetLat: number,
    targetAlt: number,
    hasIntermediates: boolean
): boolean {
    if (!Array.isArray(candidate) || candidate.length < 2) return false;
    const candLng = candidate[0];
    const candLat = candidate[1];
    const candAlt = candidate[2] ?? targetAlt;
    if (Math.abs(candAlt - targetAlt) > 1.5 || candAlt <= TAKEOFF_SAFE_CLEARANCE_M + 0.5) {
        return false;
    }
    const legDistM = calculateDistance(anchorLat, anchorLng, targetLat, targetLng);
    if (legDistM <= 2) return false;

    const hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, candAlt);
    let expectedFrac = 0.5;
    if (legDistM >= MIN_SLANT_LEG_DISTANCE_M) {
        const maxFrac = hasIntermediates ? 0.45 : 0.38;
        const desiredSlantM = (candAlt - hSafe) / SLANT_CLIMB_GRADIENT;
        expectedFrac = Math.min(desiredSlantM, legDistM * maxFrac) / legDistM;
    } else if (hasIntermediates) {
        return false;
    }

    const expectedLng = anchorLng + expectedFrac * (targetLng - anchorLng);
    const expectedLat = anchorLat + expectedFrac * (targetLat - anchorLat);
    return calculateDistance(candLat, candLng, expectedLat, expectedLng) <= 5;
}

function parseInitialRouteWaypoints(
    initialRoute: unknown,
    departureHub?: Hub | null,
    arrivalHub?: Hub | null,
    cruisingAltitude = 120
): FlightWaypoint[] {
    let parsed: unknown = initialRoute;
    if (typeof parsed === "string") {
        try {
            parsed = JSON.parse(parsed);
        } catch {
            parsed = null;
        }
    }
    const route =
        parsed && typeof parsed === "object" ? (parsed as { coordinates?: unknown }) : null;
    if (
        !route?.coordinates ||
        !Array.isArray(route.coordinates) ||
        route.coordinates.length === 0
    ) {
        return [];
    }

    const coords = route.coordinates as number[][];
    const parsedWaypoints: FlightWaypoint[] = [];

    const hasDep =
        departureHub?.location?.longitude !== undefined &&
        departureHub?.location?.latitude !== undefined;
    const hasArr =
        arrivalHub?.location?.longitude !== undefined &&
        arrivalHub?.location?.latitude !== undefined;

    let startIndex = 0;
    while (
        hasDep &&
        startIndex < coords.length &&
        Array.isArray(coords[startIndex]) &&
        coords[startIndex].length >= 2 &&
        Math.abs(coords[startIndex][0] - departureHub!.location!.longitude) < 0.0002 &&
        Math.abs(coords[startIndex][1] - departureHub!.location!.latitude) < 0.0002
    ) {
        startIndex++;
    }

    let endIndex = coords.length;
    while (
        hasArr &&
        endIndex > startIndex &&
        Array.isArray(coords[endIndex - 1]) &&
        coords[endIndex - 1].length >= 2 &&
        Math.abs(coords[endIndex - 1][0] - arrivalHub!.location!.longitude) < 0.0002 &&
        Math.abs(coords[endIndex - 1][1] - arrivalHub!.location!.latitude) < 0.0002
    ) {
        endIndex--;
    }

    if (hasDep && startIndex > 0 && startIndex < endIndex) {
        const depLng = departureHub!.location!.longitude;
        const depLat = departureHub!.location!.latitude;
        const hasMoreBeforeArr = startIndex + 1 < endIndex;
        const nextPt = hasMoreBeforeArr ? coords[startIndex + 1] : null;
        if (
            hasArr &&
            endIndex - startIndex === 2 &&
            isSyntheticSlantTransition(
                depLng,
                depLat,
                coords[startIndex],
                arrivalHub!.location!.longitude,
                arrivalHub!.location!.latitude,
                coords[startIndex][2] ?? cruisingAltitude,
                false
            ) &&
            isSyntheticSlantTransition(
                arrivalHub!.location!.longitude,
                arrivalHub!.location!.latitude,
                coords[endIndex - 1],
                depLng,
                depLat,
                coords[endIndex - 1][2] ?? cruisingAltitude,
                false
            )
        ) {
            startIndex++;
            endIndex--;
        } else if (
            nextPt &&
            Array.isArray(nextPt) &&
            nextPt.length >= 2 &&
            isSyntheticSlantTransition(
                depLng,
                depLat,
                coords[startIndex],
                nextPt[0],
                nextPt[1],
                nextPt[2] ?? cruisingAltitude,
                true
            )
        ) {
            startIndex++;
        } else if (
            !hasMoreBeforeArr &&
            hasArr &&
            isSyntheticSlantTransition(
                depLng,
                depLat,
                coords[startIndex],
                arrivalHub!.location!.longitude,
                arrivalHub!.location!.latitude,
                coords[startIndex][2] ?? cruisingAltitude,
                false
            )
        ) {
            startIndex++;
        }
    }

    if (hasArr && endIndex < coords.length && endIndex > startIndex) {
        const arrLng = arrivalHub!.location!.longitude;
        const arrLat = arrivalHub!.location!.latitude;
        const prevPt = endIndex - 2 >= startIndex ? coords[endIndex - 2] : null;
        if (
            prevPt &&
            Array.isArray(prevPt) &&
            prevPt.length >= 2 &&
            isSyntheticSlantTransition(
                arrLng,
                arrLat,
                coords[endIndex - 1],
                prevPt[0],
                prevPt[1],
                prevPt[2] ?? cruisingAltitude,
                true
            )
        ) {
            endIndex--;
        }
    }

    for (let i = startIndex; i < endIndex; i++) {
        const pt = coords[i];
        if (Array.isArray(pt) && pt.length >= 2) {
            const seq = parsedWaypoints.length + 1;
            const idStr = `wp-init-${i}`;
            parsedWaypoints.push({
                id: idStr,
                tempId: idStr,
                sequence: seq,
                name: `Waypoint ${seq}`,
                latitude: pt[1],
                longitude: pt[0],
                altitude: pt[2] ?? cruisingAltitude,
                actions: { type: WAYPOINT_ACTION_TYPE.FLY_THROUGH },
            });
        }
    }

    return parsedWaypoints;
}

export function useFlightRoute({
    initialWaypoints,
    initialRoute,
    departureHub,
    arrivalHub,
    cruisingAltitude = 120,
    isReadOnly = false,
    onClearErrors,
}: UseFlightRouteOptions) {
    const t = useTranslations("waypoints");
    const parsedInitial = useMemo(() => {
        if (initialWaypoints && Array.isArray(initialWaypoints) && initialWaypoints.length > 0) {
            const list = initialWaypoints.map((wp, idx) => ({
                ...wp,
                id: wp.id || `wp-init-${idx}`,
                tempId: wp.tempId || wp.id || `wp-init-${idx}`,
                sequence: wp.sequence ?? idx + 1,
                altitude: wp.altitude ?? cruisingAltitude,
                actions: wp.actions || { type: WAYPOINT_ACTION_TYPE.FLY_THROUGH },
            }));
            return extractIntermediateWaypoints(list, departureHub, arrivalHub);
        }
        const parsed = parseInitialRouteWaypoints(
            initialRoute,
            departureHub,
            arrivalHub,
            cruisingAltitude
        );
        return extractIntermediateWaypoints(parsed, departureHub, arrivalHub);
    }, [initialWaypoints, initialRoute, departureHub, arrivalHub, cruisingAltitude]);

    const {
        waypoints,
        setWaypoints,
        selectedWaypointId,
        setSelectedWaypointId,
        selectedWaypoint,
        removeWaypoint,
        reorderWaypoints: moveWaypointOrder,
        undoWaypoint,
        clearWaypoints,
        matchesId,
    } = useWaypointManager<FlightWaypoint>({
        initialWaypoints: parsedInitial,
        isReadOnly,
        onClearErrors,
    });

    const initializedRouteRef = useRef(false);

    useEffect(() => {
        if (initializedRouteRef.current) return;
        if (parsedInitial.length > 0) {
            initializedRouteRef.current = true;
            setWaypoints(parsedInitial);
        }
    }, [parsedInitial, setWaypoints]);

    const addWaypoint = useCallback(
        (lat: number, lng: number, altitude?: number) => {
            if (isReadOnly) return;
            const seq = (departureHub ? 2 : 1) + waypoints.length;
            const idStr = `wp-${Date.now()}-${Math.random().toString(36).slice(2, 6)}`;
            const newWp: FlightWaypoint = {
                id: idStr,
                tempId: idStr,
                sequence: seq,
                name: t("defaultWaypointName", { seq }),
                latitude: lat,
                longitude: lng,
                altitude: altitude ?? cruisingAltitude,
                actions: { type: WAYPOINT_ACTION_TYPE.FLY_THROUGH },
            };
            setWaypoints((prev) => [...prev, newWp]);
            setSelectedWaypointId(idStr);
            onClearErrors?.();
        },
        [
            isReadOnly,
            departureHub,
            waypoints.length,
            cruisingAltitude,
            onClearErrors,
            setWaypoints,
            setSelectedWaypointId,
            t,
        ]
    );

    const updateWaypoint = useCallback(
        (wpOrId: string | FlightWaypoint, updates?: Partial<FlightWaypoint>) => {
            if (isReadOnly) return;
            if (typeof wpOrId === "object") {
                const updated = wpOrId;
                setWaypoints((prev) =>
                    prev.map((w) => {
                        const match =
                            (w.id && w.id === updated.id) ||
                            (w.tempId && w.tempId === updated.tempId);
                        return match ? updated : w;
                    })
                );
            } else {
                const id = wpOrId;
                setWaypoints((prev) =>
                    prev.map((wp) => (matchesId(wp, id) ? { ...wp, ...updates } : wp))
                );
            }
            onClearErrors?.();
        },
        [isReadOnly, matchesId, onClearErrors, setWaypoints]
    );

    const moveWaypoint = useCallback(
        (id: string, lat: number, lng: number) => {
            if (isReadOnly) return;
            setWaypoints((prev) =>
                prev.map((wp) =>
                    matchesId(wp, id) ? { ...wp, latitude: lat, longitude: lng } : wp
                )
            );
        },
        [isReadOnly, matchesId, setWaypoints]
    );

    const totalDistanceM = useMemo(() => {
        return calculateFlightDistance(waypoints, departureHub, arrivalHub, cruisingAltitude);
    }, [waypoints, departureHub, arrivalHub, cruisingAltitude]);

    const computedGeoJsonLineString = useMemo(() => {
        return convertWaypointsToLineString(waypoints, departureHub, arrivalHub, cruisingAltitude);
    }, [waypoints, departureHub, arrivalHub, cruisingAltitude]);

    const isRouteModified = useMemo(() => {
        if (waypoints.length !== parsedInitial.length) {
            return true;
        }
        return waypoints.some((wp, idx) => {
            const initWp = parsedInitial[idx];
            if (!initWp) return true;
            return (
                Math.abs(wp.latitude - initWp.latitude) > 1e-6 ||
                Math.abs(wp.longitude - initWp.longitude) > 1e-6 ||
                Math.abs(
                    (wp.altitude ?? cruisingAltitude) - (initWp.altitude ?? cruisingAltitude)
                ) > 0.1
            );
        });
    }, [waypoints, parsedInitial, cruisingAltitude]);

    return {
        waypoints,
        setWaypoints,
        selectedWaypointId,
        setSelectedWaypointId,
        selectedWaypoint,
        addWaypoint,
        updateWaypoint,
        moveWaypoint,
        deleteWaypoint: removeWaypoint,
        moveWaypointOrder,
        undoWaypoint,
        clearWaypoints,
        totalDistanceM,
        computedGeoJsonLineString,
        isRouteModified,
    };
}
