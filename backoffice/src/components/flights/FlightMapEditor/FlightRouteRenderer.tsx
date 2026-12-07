"use client";

import { memo, useEffect, useRef } from "react";
import type { CustomDataSource } from "cesium";
import {
    useCesium,
    getCesium,
    getHubIconUri,
    getWaypointIconUri,
    createTacticalLabel,
    addAltitudeDropLine,
    addRouteCurtainWall,
    raiseMarkerDataSource,
    ROUTE_STYLE_TOKENS,
} from "@/components/map";
import { useSceneMorphRevision } from "@/components/map/useSceneMorphRevision";
import { buildTwoPhaseHubRouteEntries } from "@/components/map/altitude-profile/computeProfileGeometry";
import { calculateDistance } from "@/utils";
import type { Hub } from "@/types";
import type { FlightWaypoint } from "../useFlightRoute";

const FLIGHT_MARKER_DATASOURCE_NAME = "utm-flight-route-markers";
const EMPTY_WAYPOINTS: FlightWaypoint[] = [];

interface FlightRouteRendererProps {
    departureHub: Hub | null;
    arrivalHub: Hub | null;
    waypoints: FlightWaypoint[];
    selectedWaypointId: string | null;
    cruisingAltitude: number;
}

function isCoincidentWithHub(wp: FlightWaypoint, hub: Hub | null): boolean {
    if (!hub?.location || hub.location.latitude == null || hub.location.longitude == null) {
        return false;
    }
    return (
        Math.abs(wp.latitude - hub.location.latitude) < 0.00015 &&
        Math.abs(wp.longitude - hub.location.longitude) < 0.00015
    );
}

export const FlightRouteRenderer = memo(function FlightRouteRenderer({
    departureHub,
    arrivalHub,
    waypoints = EMPTY_WAYPOINTS,
    selectedWaypointId,
    cruisingAltitude = 120,
}: FlightRouteRendererProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const markerDataSourceRef = useRef<CustomDataSource | null>(null);
    const markerDataSourcePromiseRef = useRef<Promise<CustomDataSource | null> | null>(null);
    const mountTokenRef = useRef<{ active: boolean }>({ active: false });
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        const token = { active: true };
        mountTokenRef.current = token;

        return () => {
            token.active = false;
            markerDataSourcePromiseRef.current = null;
            const ds = markerDataSourceRef.current;
            markerDataSourceRef.current = null;
            if (ds && !viewer.isDestroyed() && viewer.dataSources.contains(ds)) {
                viewer.dataSources.remove(ds, true);
                viewer.scene.requestRender();
            }
        };
    }, [viewer, isLoaded]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;

        async function ensureMarkerDataSource(
            Cesium: typeof import("cesium")
        ): Promise<CustomDataSource | null> {
            if (!viewer || viewer.isDestroyed()) return null;
            if (
                markerDataSourceRef.current &&
                viewer.dataSources.contains(markerDataSourceRef.current)
            ) {
                return markerDataSourceRef.current;
            }
            if (markerDataSourcePromiseRef.current) {
                return markerDataSourcePromiseRef.current;
            }

            const token = mountTokenRef.current;
            const pending = (async () => {
                const ds = new Cesium.CustomDataSource(FLIGHT_MARKER_DATASOURCE_NAME);
                await viewer.dataSources.add(ds);
                if (viewer.isDestroyed()) {
                    return null;
                }
                if (
                    !token.active ||
                    mountTokenRef.current !== token ||
                    markerDataSourceRef.current
                ) {
                    if (viewer.dataSources.contains(ds)) {
                        viewer.dataSources.remove(ds, true);
                    }
                    return token.active && mountTokenRef.current === token
                        ? markerDataSourceRef.current
                        : null;
                }
                markerDataSourceRef.current = ds;
                return ds;
            })();

            markerDataSourcePromiseRef.current = pending;
            try {
                return await pending;
            } finally {
                if (markerDataSourcePromiseRef.current === pending) {
                    markerDataSourcePromiseRef.current = null;
                }
            }
        }

        async function renderRoute() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            const markerDs = await ensureMarkerDataSource(Cesium);
            if (!viewer || viewer.isDestroyed() || cancelled || !markerDs) return;

            viewer.entities.suspendEvents();
            try {
                entityIdsRef.current.forEach((id) => {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                });
                entityIdsRef.current = [];

                const newEntityIds: string[] = [];
                const routePositions: import("cesium").Cartesian3[] = [];
                const routeCoordList: Array<{ lng: number; lat: number; alt: number }> = [];

                let depPos: import("cesium").Cartesian3 | null = null;
                if (
                    departureHub?.location?.latitude !== undefined &&
                    departureHub?.location?.longitude !== undefined
                ) {
                    depPos = Cesium.Cartesian3.fromDegrees(
                        departureHub.location.longitude,
                        departureHub.location.latitude,
                        0
                    );
                }

                let arrPos: import("cesium").Cartesian3 | null = null;
                if (
                    arrivalHub?.location?.latitude !== undefined &&
                    arrivalHub?.location?.longitude !== undefined &&
                    arrivalHub.id !== departureHub?.id
                ) {
                    arrPos = Cesium.Cartesian3.fromDegrees(
                        arrivalHub.location.longitude,
                        arrivalHub.location.latitude,
                        0
                    );
                }

                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const twoPhaseEntries = buildTwoPhaseHubRouteEntries({
                    waypoints,
                    departureHub,
                    arrivalHub,
                    cruisingAltitudeM: cruisingAltitude,
                });

                twoPhaseEntries.forEach((entry, idx) => {
                    const { longitude, latitude, altitude, id } = entry.point;
                    const prev = routeCoordList[routeCoordList.length - 1];
                    const sameHorizontal =
                        prev &&
                        Math.abs(prev.lng - longitude) < 1e-6 &&
                        Math.abs(prev.lat - latitude) < 1e-6;

                    if (!is3D && sameHorizontal) {
                        prev.alt = Math.max(prev.alt, altitude);
                    } else if (!is3D || !sameHorizontal || Math.abs(prev.alt - altitude) >= 0.5) {
                        routePositions.push(
                            Cesium.Cartesian3.fromDegrees(longitude, latitude, is3D ? altitude : 5)
                        );
                        routeCoordList.push({ lng: longitude, lat: latitude, alt: altitude });
                    }

                    if (entry.isTransitionPoint && altitude > 0) {
                        const transDropId = addAltitudeDropLine(Cesium, viewer, {
                            id: `drop-transition-${id || idx}`,
                            lng: longitude,
                            lat: latitude,
                            altitudeM: altitude,
                            colorCss: "#06b6d4",
                            alpha: 0.28,
                            showGroundDot: false,
                        });
                        if (transDropId) newEntityIds.push(transDropId);
                    }
                });

                if (routePositions.length >= 2) {
                    const editorTokens = ROUTE_STYLE_TOKENS.editor;
                    const routeArcType = is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC;
                    const lineId = "flight-planned-corridor";
                    viewer.entities.add({
                        id: lineId,
                        polyline: {
                            positions: routePositions,
                            arcType: routeArcType,
                            width: editorTokens.width,
                            material: new Cesium.PolylineOutlineMaterialProperty({
                                color: Cesium.Color.fromCssColorString(editorTokens.color),
                                outlineColor: Cesium.Color.fromCssColorString(
                                    editorTokens.outlineColor
                                ),
                                outlineWidth: editorTokens.outlineWidth,
                            }),
                            clampToGround: false,
                        },
                    });
                    newEntityIds.push(lineId);

                    for (let i = 0; i < routeCoordList.length - 1; i++) {
                        const pStart = routeCoordList[i];
                        const pEnd = routeCoordList[i + 1];
                        if (calculateDistance(pStart.lat, pStart.lng, pEnd.lat, pEnd.lng) > 140) {
                            const arrowId = `flight-planned-dir-${i}`;
                            viewer.entities.add({
                                id: arrowId,
                                polyline: {
                                    positions: [
                                        Cesium.Cartesian3.fromDegrees(
                                            pStart.lng + (pEnd.lng - pStart.lng) * 0.42,
                                            pStart.lat + (pEnd.lat - pStart.lat) * 0.42,
                                            is3D
                                                ? pStart.alt + (pEnd.alt - pStart.alt) * 0.42 + 0.5
                                                : 6
                                        ),
                                        Cesium.Cartesian3.fromDegrees(
                                            pStart.lng + (pEnd.lng - pStart.lng) * 0.62,
                                            pStart.lat + (pEnd.lat - pStart.lat) * 0.62,
                                            is3D
                                                ? pStart.alt + (pEnd.alt - pStart.alt) * 0.62 + 0.5
                                                : 6
                                        ),
                                    ],
                                    arcType: routeArcType,
                                    width: 8,
                                    material: new Cesium.PolylineArrowMaterialProperty(
                                        Cesium.Color.fromCssColorString(
                                            editorTokens.arrowColor
                                        ).withAlpha(0.95)
                                    ),
                                },
                            });
                            newEntityIds.push(arrowId);
                        }
                    }

                    const curtainId = addRouteCurtainWall(Cesium, viewer, {
                        id: "flight-planned-curtain",
                        points: routeCoordList,
                        colorCss: editorTokens.color,
                        alpha: editorTokens.curtainAlpha,
                    });
                    if (curtainId) newEntityIds.push(curtainId);
                }

                markerDs.entities.suspendEvents();
                try {
                    markerDs.entities.removeAll();

                    if (depPos && departureHub) {
                        const depId = "flight-dep-hub";
                        const isSameHub = arrivalHub?.id === departureHub.id;
                        markerDs.entities.add({
                            id: depId,
                            position: depPos,
                            billboard: {
                                image: getHubIconUri(
                                    isSameHub ? "#06b6d4" : "#10b981",
                                    false,
                                    isSameHub ? "default" : "departure"
                                ),
                                width: 32,
                                height: 32,
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                                disableDepthTestDistance: Number.POSITIVE_INFINITY,
                            },
                            label: createTacticalLabel(Cesium, {
                                text: isSameHub
                                    ? `HUB: ${departureHub.code || departureHub.name}`
                                    : `DEP: ${departureHub.code || departureHub.name}`,
                                variant: "hub",
                                accentColor: isSameHub ? "#06b6d4" : "#10b981",
                                pixelOffset: new Cesium.Cartesian2(0, -22),
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            }),
                        });
                    }

                    if (arrPos && arrivalHub && arrivalHub.id !== departureHub?.id) {
                        const arrId = "flight-arr-hub";
                        markerDs.entities.add({
                            id: arrId,
                            position: arrPos,
                            billboard: {
                                image: getHubIconUri("#06b6d4", false, "arrival"),
                                width: 32,
                                height: 32,
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                                disableDepthTestDistance: Number.POSITIVE_INFINITY,
                            },
                            label: createTacticalLabel(Cesium, {
                                text: `ARR: ${arrivalHub.code || arrivalHub.name}`,
                                variant: "hub",
                                accentColor: "#06b6d4",
                                pixelOffset: new Cesium.Cartesian2(0, -22),
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            }),
                        });
                    }

                    waypoints.forEach((wp, index) => {
                        const isSelected =
                            selectedWaypointId === wp.id ||
                            selectedWaypointId === wp.tempId ||
                            selectedWaypointId === `wp-${wp.id}`;

                        if (
                            !isSelected &&
                            (isCoincidentWithHub(wp, departureHub) ||
                                isCoincidentWithHub(wp, arrivalHub))
                        ) {
                            return;
                        }

                        const alt = wp.altitude ?? cruisingAltitude;
                        const pos = Cesium.Cartesian3.fromDegrees(wp.longitude, wp.latitude, alt);
                        const wpId = `flight-wp-${wp.id || wp.tempId || index}`;

                        markerDs.entities.add({
                            id: wpId,
                            position: pos,
                            billboard: {
                                image: getWaypointIconUri(wp.sequence ?? index + 1, isSelected),
                                width: isSelected ? 32 : 26,
                                height: isSelected ? 32 : 26,
                                verticalOrigin: Cesium.VerticalOrigin.CENTER,
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                                disableDepthTestDistance: Number.POSITIVE_INFINITY,
                            },
                            label: createTacticalLabel(Cesium, {
                                text: `WP${wp.sequence ?? index + 1} (${alt}m)`,
                                isSelected,
                                accentColor: "#00e5ff",
                                pixelOffset: new Cesium.Cartesian2(0, isSelected ? -22 : -18),
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            }),
                        });

                        const dropId = addAltitudeDropLine(Cesium, viewer, {
                            id: `drop-${wpId}`,
                            lng: wp.longitude,
                            lat: wp.latitude,
                            altitudeM: alt,
                            colorCss: isSelected ? "#00e5ff" : "#38bdf8",
                            alpha: isSelected ? 0.65 : 0.42,
                        });
                        if (dropId) newEntityIds.push(dropId);
                    });
                } finally {
                    markerDs.entities.resumeEvents();
                }

                entityIdsRef.current = newEntityIds;
            } finally {
                if (!viewer.isDestroyed()) {
                    viewer.entities.resumeEvents();
                }
            }

            raiseMarkerDataSource(viewer, markerDs);
            viewer.scene.requestRender();
        }

        renderRoute();

        return () => {
            cancelled = true;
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
                if (markerDataSourceRef.current) {
                    markerDataSourceRef.current.entities.removeAll();
                }
                viewer.scene.requestRender();
            }
            entityIdsRef.current = [];
        };
    }, [
        viewer,
        isLoaded,
        departureHub,
        arrivalHub,
        waypoints,
        selectedWaypointId,
        cruisingAltitude,
        sceneRevision,
    ]);

    return null;
});
