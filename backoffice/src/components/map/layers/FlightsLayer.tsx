"use client";

import { memo, useEffect, useMemo, useRef } from "react";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { ACTIVE_FLIGHT_STATUSES, type Flight, type Hub } from "@/types";
import { ROUTE_STYLE_TOKENS } from "../mapTokens";
import { createTacticalLabel } from "../mapLabels";
import { fitCameraToBounds } from "../cesiumUtils";
import { addRouteCurtainWall } from "../cesiumOutlineUtils";
import { calculateDistance, isValidGeoPoint } from "@/utils";

interface FlightHubCoord {
    lat: number;
    lng: number;
    name?: string;
    code?: string;
}

type RouteLabelVisibility = "all" | "focused" | "none";
type FlightRouteStyle = "primary" | "reference";

interface FlightsLayerProps {
    flights: Flight[];
    selectedFlightId?: string | null;
    highlightedFlightIds?: ReadonlySet<string>;
    foresightTrackedIds?: ReadonlySet<string>;
    dimUnselected?: boolean;
    showRouteLabels?: RouteLabelVisibility;
    routeStyle?: FlightRouteStyle;
    hubs?: Hub[];
    activeOnly?: boolean;
}

const EMPTY_FLIGHTS: Flight[] = [];

function formatRoutePt(pt: unknown): string {
    return Array.isArray(pt) ? `${pt[0]},${pt[1]},${pt[2] ?? ""}` : "";
}

function buildRouteSignature(route: unknown): string {
    if (!route) return "";
    if (typeof route === "string") {
        return `s:${route.length}:${route.slice(0, 24)}:${route.slice(-24)}`;
    }
    if (typeof route === "object" && "coordinates" in route) {
        const coords = (route as { coordinates?: unknown }).coordinates;
        if (Array.isArray(coords)) {
            const len = coords.length;
            if (len === 0) return "a:0";
            let sLng = 0;
            let sLat = 0;
            let sAlt = 0;
            for (let i = 0; i < len; i++) {
                const pt = coords[i];
                if (Array.isArray(pt)) {
                    const lng = Number(pt[0]);
                    const lat = Number(pt[1]);
                    const alt = Number(pt[2]);
                    if (Number.isFinite(lng)) sLng += lng * (i + 1);
                    if (Number.isFinite(lat)) sLat += lat * (i + 1);
                    if (Number.isFinite(alt)) sAlt += alt * (i + 1);
                }
            }
            return `a:${len}:${formatRoutePt(coords[0])}:${formatRoutePt(coords[len - 1])}:${sLng.toFixed(5)}:${sLat.toFixed(5)}:${sAlt.toFixed(2)}`;
        }
    }
    return "o";
}

function serializeIdSet(ids?: ReadonlySet<string>): string {
    if (!ids || ids.size === 0) return "";
    return Array.from(ids).sort().join(",");
}

export const FlightsLayer = memo(function FlightsLayer({
    flights = EMPTY_FLIGHTS,
    selectedFlightId,
    highlightedFlightIds,
    foresightTrackedIds,
    dimUnselected = false,
    showRouteLabels = "all",
    routeStyle = "primary",
    hubs,
    activeOnly = false,
}: FlightsLayerProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const lastFocusedFlightIdRef = useRef<string | null>(null);
    const lastSignatureRef = useRef<string>("");
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    const targetFlights = useMemo(
        () =>
            activeOnly
                ? flights.filter(
                      (f) =>
                          f.status &&
                          (ACTIVE_FLIGHT_STATUSES as readonly string[]).includes(
                              f.status.toLowerCase()
                          )
                  )
                : flights,
        [flights, activeOnly]
    );

    const renderSignature = useMemo(() => {
        const hubSigMap = new Map<string, string>();
        if (hubs && hubs.length > 0) {
            for (const h of hubs) {
                if (h.location?.latitude !== undefined && h.location?.longitude !== undefined) {
                    hubSigMap.set(h.id, `${h.location.latitude},${h.location.longitude}`);
                }
            }
        }
        const parts: string[] = [
            String(sceneRevision),
            activeOnly ? "1" : "0",
            dimUnselected ? "1" : "0",
            showRouteLabels,
            routeStyle,
            selectedFlightId ?? "",
            serializeIdSet(highlightedFlightIds),
            serializeIdSet(foresightTrackedIds),
        ];
        for (const f of targetFlights) {
            const depSig = f.departureHubId ? (hubSigMap.get(f.departureHubId) ?? "") : "";
            const arrSig = f.arrivalHubId ? (hubSigMap.get(f.arrivalHubId) ?? "") : "";
            parts.push(
                `${f.id}|${f.flightNumber ?? ""}|${f.status ?? ""}|${f.cruisingAltitudeM ?? ""}|${f.departureHubId ?? ""}:${depSig}|${f.arrivalHubId ?? ""}:${arrSig}|${buildRouteSignature(f.plannedRoute)}`
            );
        }
        return parts.join(";");
    }, [
        targetFlights,
        hubs,
        sceneRevision,
        activeOnly,
        dimUnselected,
        showRouteLabels,
        routeStyle,
        selectedFlightId,
        highlightedFlightIds,
        foresightTrackedIds,
    ]);

    useEffect(() => {
        return () => {
            lastSignatureRef.current = "";
            if (viewer && !viewer.isDestroyed()) {
                viewer.entities.suspendEvents();
                try {
                    entityIdsRef.current.forEach((id) => {
                        const entity = viewer.entities.getById(id);
                        if (entity) viewer.entities.remove(entity);
                    });
                } finally {
                    if (!viewer.isDestroyed()) {
                        viewer.entities.resumeEvents();
                    }
                }
                viewer.scene.requestRender();
            }
            entityIdsRef.current = [];
        };
    }, [viewer, isLoaded]);

    useEffect(() => {
        if (!selectedFlightId) {
            lastFocusedFlightIdRef.current = null;
        }
    }, [selectedFlightId]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (lastSignatureRef.current === renderSignature) return;

        let cancelled = false;

        async function renderFlights() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;
            lastSignatureRef.current = renderSignature;

            viewer.entities.suspendEvents();
            let selectedCoords: number[][] | null = null;
            try {
                entityIdsRef.current.forEach((id) => {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                });
                entityIdsRef.current = [];

                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const effectiveHubMap = new Map<string, FlightHubCoord>();
                if (hubs && hubs.length > 0) {
                    hubs.forEach((h) => {
                        if (
                            h.location?.latitude !== undefined &&
                            h.location?.longitude !== undefined
                        ) {
                            effectiveHubMap.set(h.id, {
                                lat: h.location.latitude,
                                lng: h.location.longitude,
                                name: h.name,
                                code: h.code,
                            });
                        }
                    });
                }

                const newEntityIds: string[] = [];
                const midpointStackCounter: Record<string, number> = {};

                const hasActiveFocus =
                    Boolean(selectedFlightId) ||
                    Boolean(highlightedFlightIds && highlightedFlightIds.size > 0);

                for (const flight of targetFlights) {
                    let coordinates: number[][] = [];

                    let parsedRoute: unknown = flight.plannedRoute;
                    if (typeof parsedRoute === "string") {
                        try {
                            parsedRoute = JSON.parse(parsedRoute);
                        } catch {
                            parsedRoute = null;
                        }
                    }
                    const plannedRoute =
                        parsedRoute && typeof parsedRoute === "object"
                            ? (parsedRoute as { coordinates?: unknown })
                            : null;

                    const dep = flight.departureHubId
                        ? effectiveHubMap.get(flight.departureHubId)
                        : null;
                    const arr = flight.arrivalHubId
                        ? effectiveHubMap.get(flight.arrivalHubId)
                        : null;

                    if (plannedRoute?.coordinates && Array.isArray(plannedRoute.coordinates)) {
                        const sanitizedCoords = (plannedRoute.coordinates as number[][])
                            .filter(
                                (pt) =>
                                    Array.isArray(pt) &&
                                    pt.length >= 2 &&
                                    isValidGeoPoint(Number(pt[1]), Number(pt[0]))
                            )
                            .map((pt) => [...pt]);

                        if (sanitizedCoords.length >= 2) {
                            coordinates = sanitizedCoords;
                            if (
                                dep &&
                                isValidGeoPoint(dep.lat, dep.lng) &&
                                calculateDistance(
                                    Number(coordinates[0][1]),
                                    Number(coordinates[0][0]),
                                    dep.lat,
                                    dep.lng
                                ) <= 60
                            ) {
                                coordinates[0] = [dep.lng, dep.lat, coordinates[0][2] ?? 10];
                            }
                            const lastIdx = coordinates.length - 1;
                            if (
                                arr &&
                                isValidGeoPoint(arr.lat, arr.lng) &&
                                calculateDistance(
                                    Number(coordinates[lastIdx][1]),
                                    Number(coordinates[lastIdx][0]),
                                    arr.lat,
                                    arr.lng
                                ) <= 60
                            ) {
                                coordinates[lastIdx] = [
                                    arr.lng,
                                    arr.lat,
                                    coordinates[lastIdx][2] ?? 10,
                                ];
                            }
                        }
                    }

                    if (
                        coordinates.length < 2 &&
                        dep &&
                        arr &&
                        isValidGeoPoint(dep.lat, dep.lng) &&
                        isValidGeoPoint(arr.lat, arr.lng)
                    ) {
                        coordinates = [
                            [dep.lng, dep.lat, 10],
                            [arr.lng, arr.lat, 10],
                        ];
                    }

                    if (coordinates.length < 2) continue;

                    const isSelected = selectedFlightId === flight.id;
                    const isConflictHighlighted = Boolean(highlightedFlightIds?.has(flight.id));
                    const isFocused = isSelected || isConflictHighlighted;

                    if (isSelected) {
                        selectedCoords = coordinates;
                    }

                    const isForesightTracked = Boolean(foresightTrackedIds?.has(flight.id));
                    const defaultAlt = flight.cruisingAltitudeM ?? 120;

                    const parsedPoints: Array<{ lng: number; lat: number; alt: number }> = [];
                    coordinates.forEach((pt) => {
                        if (Array.isArray(pt) && pt.length >= 2) {
                            const lng = Number(pt[0]);
                            const lat = Number(pt[1]);
                            const alt =
                                pt.length >= 3 && typeof pt[2] === "number" ? pt[2] : defaultAlt;
                            if (
                                !isNaN(lng) &&
                                !isNaN(lat) &&
                                lng >= -180 &&
                                lng <= 180 &&
                                lat >= -90 &&
                                lat <= 90
                            ) {
                                const prev = parsedPoints[parsedPoints.length - 1];
                                const sameHorizontal =
                                    prev &&
                                    Math.abs(prev.lng - lng) < 1e-6 &&
                                    Math.abs(prev.lat - lat) < 1e-6;
                                if (!is3D && sameHorizontal) {
                                    prev.alt = Math.max(prev.alt, alt);
                                    return;
                                }
                                if (is3D && sameHorizontal && Math.abs(prev.alt - alt) < 0.5) {
                                    return;
                                }
                                parsedPoints.push({ lng, lat, alt });
                            }
                        }
                    });

                    const cartesianPositions = parsedPoints.map((p) =>
                        Cesium.Cartesian3.fromDegrees(p.lng, p.lat, is3D ? p.alt : 5)
                    );

                    if (cartesianPositions.length < 2) continue;

                    const isDimmed = dimUnselected && hasActiveFocus && !isFocused;
                    const isReference = routeStyle === "reference";
                    const planned = ROUTE_STYLE_TOKENS.planned;
                    const activeHex = planned.color;
                    const routeArcType = is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC;

                    const routeWidth = isDimmed
                        ? planned.width.dimmed
                        : isReference
                          ? planned.width.default
                          : isSelected
                            ? planned.width.selected
                            : isConflictHighlighted
                              ? planned.width.highlighted
                              : isForesightTracked
                                ? planned.width.foresight
                                : planned.width.default;

                    const routeAlpha = isDimmed
                        ? planned.alpha.dimmed
                        : isReference
                          ? planned.alpha.default
                          : isSelected
                            ? planned.alpha.selected
                            : isConflictHighlighted
                              ? planned.alpha.highlighted
                              : isForesightTracked
                                ? planned.alpha.foresight
                                : planned.alpha.default;

                    const routeEntityId = `flight-route-${flight.id}`;
                    const polylineMaterial = new Cesium.PolylineDashMaterialProperty({
                        color: Cesium.Color.fromCssColorString(activeHex).withAlpha(routeAlpha),
                        dashLength: planned.dashLength,
                        dashPattern: planned.dashPattern,
                    });

                    viewer.entities.add({
                        id: routeEntityId,
                        name: flight.flightNumber || `Flight ${flight.id.slice(0, 8)}`,
                        polyline: {
                            positions: cartesianPositions,
                            arcType: routeArcType,
                            width: routeWidth,
                            material: polylineMaterial,
                            clampToGround: false,
                        },
                    });
                    newEntityIds.push(routeEntityId);

                    if (!isDimmed) {
                        const horizontalLegs = parsedPoints
                            .slice(0, -1)
                            .map((p, idx) => ({ pStart: p, pEnd: parsedPoints[idx + 1] }))
                            .filter(
                                ({ pStart, pEnd }) =>
                                    calculateDistance(pStart.lat, pStart.lng, pEnd.lat, pEnd.lng) >
                                    160
                            );
                        const chosenLeg =
                            horizontalLegs[Math.floor(horizontalLegs.length / 2)] ?? null;
                        if (chosenLeg) {
                            const { pStart, pEnd } = chosenLeg;
                            const arrowFrom = Cesium.Cartesian3.fromDegrees(
                                pStart.lng + (pEnd.lng - pStart.lng) * 0.42,
                                pStart.lat + (pEnd.lat - pStart.lat) * 0.42,
                                is3D ? pStart.alt + (pEnd.alt - pStart.alt) * 0.42 + 0.5 : 6
                            );
                            const arrowTo = Cesium.Cartesian3.fromDegrees(
                                pStart.lng + (pEnd.lng - pStart.lng) * 0.62,
                                pStart.lat + (pEnd.lat - pStart.lat) * 0.62,
                                is3D ? pStart.alt + (pEnd.alt - pStart.alt) * 0.62 + 0.5 : 6
                            );
                            const arrowWidth =
                                isFocused && !isReference
                                    ? planned.arrowWidth.selected
                                    : isForesightTracked
                                      ? planned.arrowWidth.foresight
                                      : planned.arrowWidth.default;
                            const arrowAlpha =
                                isFocused && !isReference
                                    ? planned.arrowAlpha.selected
                                    : isForesightTracked
                                      ? planned.arrowAlpha.foresight
                                      : planned.arrowAlpha.default;
                            const arrowId = `flight-heading-${flight.id}`;
                            viewer.entities.add({
                                id: arrowId,
                                polyline: {
                                    positions: [arrowFrom, arrowTo],
                                    arcType: routeArcType,
                                    width: arrowWidth,
                                    material: new Cesium.PolylineArrowMaterialProperty(
                                        Cesium.Color.fromCssColorString(activeHex).withAlpha(
                                            arrowAlpha
                                        )
                                    ),
                                },
                            });
                            newEntityIds.push(arrowId);
                        }
                    }

                    if (isFocused) {
                        const curtainId = addRouteCurtainWall(Cesium, viewer, {
                            id: `flight-curtain-${flight.id}`,
                            points: parsedPoints,
                            colorCss: activeHex,
                            alpha: planned.curtainAlpha,
                        });
                        if (curtainId) newEntityIds.push(curtainId);
                    }

                    const shouldRenderLabel =
                        showRouteLabels === "all"
                            ? true
                            : showRouteLabels === "focused"
                              ? isFocused
                              : false;

                    if (shouldRenderLabel) {
                        const midIdx = Math.floor(parsedPoints.length / 2);
                        const midCoord = parsedPoints[midIdx];
                        const midPos = cartesianPositions[midIdx];
                        const bucketKey = `${midCoord.lat.toFixed(2)}_${midCoord.lng.toFixed(2)}`;
                        const stackIdx = midpointStackCounter[bucketKey] ?? 0;
                        midpointStackCounter[bucketKey] = stackIdx + 1;

                        if (isFocused || stackIdx === 0) {
                            const labelId = `flight-label-${flight.id}`;
                            viewer.entities.add({
                                id: labelId,
                                position: midPos,
                                label: createTacticalLabel(Cesium, {
                                    text: flight.flightNumber || "FLIGHT",
                                    isSelected: isFocused,
                                    accentColor: "#00e5ff",
                                    pixelOffset: new Cesium.Cartesian2(0, -10 - stackIdx * 22),
                                    maxDistance: isFocused ? 120000 : 16000,
                                }),
                            });
                            newEntityIds.push(labelId);
                        }
                    }
                }

                entityIdsRef.current = newEntityIds;
            } finally {
                if (!viewer.isDestroyed()) {
                    viewer.entities.resumeEvents();
                }
            }

            if (
                selectedFlightId &&
                lastFocusedFlightIdRef.current !== selectedFlightId &&
                selectedCoords &&
                selectedCoords.length >= 2
            ) {
                lastFocusedFlightIdRef.current = selectedFlightId;
                const pts = selectedCoords
                    .filter((pt) => Array.isArray(pt) && pt.length >= 2)
                    .map((pt) => ({ lng: Number(pt[0]), lat: Number(pt[1]) }));
                fitCameraToBounds(viewer, pts, {
                    animate: true,
                    duration: 0.8,
                    minHeight: 1500,
                    paddingMultiplier: 1.5,
                });
            }

            viewer.scene.requestRender();
        }

        renderFlights();

        return () => {
            cancelled = true;
        };
    }, [
        viewer,
        isLoaded,
        renderSignature,
        targetFlights,
        selectedFlightId,
        highlightedFlightIds,
        foresightTrackedIds,
        dimUnselected,
        showRouteLabels,
        routeStyle,
        hubs,
    ]);

    return null;
});
