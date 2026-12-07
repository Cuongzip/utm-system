"use client";

import { memo, useEffect, useRef } from "react";
import type { CustomDataSource } from "cesium";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { WAYPOINT_TYPE, type Waypoint, type Hub } from "@/types";
import { getHubIconUri, getWaypointIconUri } from "../mapIcons";
import { ROUTE_STYLE_TOKENS } from "../mapTokens";
import { createTacticalLabel } from "../mapLabels";
import { addAltitudeDropLine, addRouteCurtainWall } from "../cesiumOutlineUtils";
import { raiseMarkerDataSource } from "../cesiumUtils";
import { buildTwoPhaseHubRouteEntries } from "../altitude-profile/computeProfileGeometry";
import { calculateDistance } from "@/utils";

const MISSION_MARKER_DATASOURCE_NAME = "utm-mission-markers";

interface MissionLayerProps {
    waypoints?: Waypoint[];
    selectedWaypointId?: string | null;
    departureHub?: Hub | null;
    arrivalHub?: Hub | null;
    defaultAltitude?: number;
}

const EMPTY_WAYPOINTS: Waypoint[] = [];

function isCoincidentWithHub(wp: Waypoint, hub?: Hub | null): boolean {
    if (
        !hub?.location ||
        hub.location.latitude == null ||
        hub.location.longitude == null ||
        wp.latitude == null ||
        wp.longitude == null
    ) {
        return false;
    }
    return (
        Math.abs(wp.latitude - hub.location.latitude) < 0.00015 &&
        Math.abs(wp.longitude - hub.location.longitude) < 0.00015
    );
}

export const MissionLayer = memo(function MissionLayer({
    waypoints = EMPTY_WAYPOINTS,
    selectedWaypointId,
    departureHub,
    arrivalHub,
    defaultAltitude = 120,
}: MissionLayerProps) {
    const editorTokens = ROUTE_STYLE_TOKENS.editor;
    const routeColor = editorTokens.color;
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
                const ds = new Cesium.CustomDataSource(MISSION_MARKER_DATASOURCE_NAME);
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

        async function renderMissionRoute() {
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

                const sortedWaypoints = [...waypoints].sort(
                    (a, b) => (a.sequence ?? 0) - (b.sequence ?? 0)
                );

                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const twoPhaseEntries = buildTwoPhaseHubRouteEntries({
                    waypoints,
                    departureHub,
                    arrivalHub,
                    cruisingAltitudeM: defaultAltitude,
                });

                const routePositions: import("cesium").Cartesian3[] = [];
                const routeCoords: Array<{ lng: number; lat: number; alt: number }> = [];

                twoPhaseEntries.forEach((entry, idx) => {
                    const { longitude, latitude, altitude, id } = entry.point;
                    const prev = routeCoords[routeCoords.length - 1];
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
                        routeCoords.push({ lng: longitude, lat: latitude, alt: altitude });
                    }

                    if (entry.isTransitionPoint && altitude > 0) {
                        const transDropId = addAltitudeDropLine(Cesium, viewer, {
                            id: `mission-drop-transition-${id || idx}`,
                            lng: longitude,
                            lat: latitude,
                            altitudeM: altitude,
                            colorCss: routeColor,
                            alpha: 0.28,
                            showGroundDot: false,
                        });
                        if (transDropId) newEntityIds.push(transDropId);
                    }
                });

                if (routePositions.length >= 2) {
                    const routeArcType = is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC;
                    const polylineId = "mission-polyline";

                    const entity = viewer.entities.add({
                        id: polylineId,
                        name: "Mission Flight Path",
                        polyline: {
                            positions: routePositions,
                            arcType: routeArcType,
                            width: editorTokens.width,
                            material: new Cesium.PolylineOutlineMaterialProperty({
                                color: Cesium.Color.fromCssColorString(routeColor),
                                outlineColor: Cesium.Color.fromCssColorString(
                                    editorTokens.outlineColor
                                ),
                                outlineWidth: editorTokens.outlineWidth,
                            }),
                            clampToGround: false,
                        },
                    });
                    newEntityIds.push(entity.id);

                    for (let i = 0; i < routeCoords.length - 1; i++) {
                        const pStart = routeCoords[i];
                        const pEnd = routeCoords[i + 1];
                        if (calculateDistance(pStart.lat, pStart.lng, pEnd.lat, pEnd.lng) > 140) {
                            const arrowEntity = viewer.entities.add({
                                id: `mission-dir-${i}`,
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
                            newEntityIds.push(arrowEntity.id);
                        }
                    }

                    const curtainId = addRouteCurtainWall(Cesium, viewer, {
                        id: "mission-route-curtain",
                        points: routeCoords,
                        colorCss: routeColor,
                        alpha: editorTokens.curtainAlpha,
                    });
                    if (curtainId) newEntityIds.push(curtainId);
                }

                markerDs.entities.suspendEvents();
                try {
                    markerDs.entities.removeAll();

                    if (
                        departureHub?.location?.latitude !== undefined &&
                        departureHub.location?.longitude !== undefined
                    ) {
                        const depId = "hub-dep-marker";
                        const lng = departureHub.location.longitude;
                        const lat = departureHub.location.latitude;

                        const isSameHub = arrivalHub?.id === departureHub.id;
                        const labelText = isSameHub
                            ? `HUB: ${departureHub.code || departureHub.name}`
                            : `DEP: ${departureHub.code || departureHub.name}`;

                        markerDs.entities.add({
                            id: depId,
                            name: `Departure: ${departureHub.name}`,
                            position: Cesium.Cartesian3.fromDegrees(lng, lat, 0),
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
                                text: labelText,
                                variant: "hub",
                                accentColor: isSameHub ? "#06b6d4" : "#10b981",
                                pixelOffset: new Cesium.Cartesian2(0, -22),
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            }),
                        });
                    }

                    if (
                        arrivalHub?.location?.latitude !== undefined &&
                        arrivalHub.location?.longitude !== undefined &&
                        arrivalHub.id !== departureHub?.id
                    ) {
                        const arrId = "hub-arr-marker";
                        const lng = arrivalHub.location.longitude;
                        const lat = arrivalHub.location.latitude;

                        markerDs.entities.add({
                            id: arrId,
                            name: `Arrival: ${arrivalHub.name}`,
                            position: Cesium.Cartesian3.fromDegrees(lng, lat, 0),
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

                    sortedWaypoints.forEach((wp, idx) => {
                        const isHubNode =
                            wp.waypointType === WAYPOINT_TYPE.HUB || Boolean(wp.hubId);
                        if (
                            isHubNode &&
                            ((idx === 0 && departureHub?.id && wp.hubId === departureHub.id) ||
                                (idx === sortedWaypoints.length - 1 &&
                                    arrivalHub?.id &&
                                    wp.hubId === arrivalHub.id))
                        ) {
                            return;
                        }

                        const wpId = `wp-${wp.id || wp.tempId || idx}`;
                        const isSelected = Boolean(
                            (selectedWaypointId && wp.id === selectedWaypointId) ||
                            (selectedWaypointId && wp.tempId === selectedWaypointId) ||
                            selectedWaypointId === wpId
                        );

                        if (
                            !isHubNode &&
                            !isSelected &&
                            (isCoincidentWithHub(wp, departureHub) ||
                                isCoincidentWithHub(wp, arrivalHub))
                        ) {
                            return;
                        }

                        const seqNum = wp.sequence ?? idx + 1;
                        const altVal = isHubNode
                            ? (wp.altitude ?? 0)
                            : (wp.altitude ?? defaultAltitude);
                        const compactHubLabel = wp.hub?.code || wp.name || "HUB";
                        const labelText = isHubNode
                            ? `STOP #${seqNum}: ${compactHubLabel}`
                            : `WP${seqNum} (${altVal}m)`;

                        const wpLng = wp.longitude ?? 0;
                        const wpLat = wp.latitude ?? 0;

                        markerDs.entities.add({
                            id: wpId,
                            name: wp.name || `Waypoint ${seqNum}`,
                            position: Cesium.Cartesian3.fromDegrees(wpLng, wpLat, altVal),
                            billboard: {
                                image: isHubNode
                                    ? getHubIconUri("#f59e0b", isSelected, "stop")
                                    : getWaypointIconUri(seqNum, isSelected),
                                width: isSelected ? (isHubNode ? 34 : 32) : isHubNode ? 30 : 26,
                                height: isSelected ? (isHubNode ? 34 : 32) : isHubNode ? 30 : 26,
                                verticalOrigin: Cesium.VerticalOrigin.CENTER,
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                                disableDepthTestDistance: Number.POSITIVE_INFINITY,
                            },
                            label: createTacticalLabel(Cesium, {
                                text: labelText,
                                isSelected,
                                variant: isHubNode ? "hub" : "default",
                                accentColor: isHubNode
                                    ? isSelected
                                        ? "#00e5ff"
                                        : "#f59e0b"
                                    : "#00e5ff",
                                pixelOffset: new Cesium.Cartesian2(0, isSelected ? -22 : -18),
                                eyeOffset: new Cesium.Cartesian3(0, 0, -25),
                            }),
                        });

                        if (!isHubNode) {
                            const dropId = addAltitudeDropLine(Cesium, viewer, {
                                id: `drop-${wpId}`,
                                lng: wpLng,
                                lat: wpLat,
                                altitudeM: altVal,
                                colorCss: isSelected ? "#00e5ff" : "#38bdf8",
                                alpha: isSelected ? 0.65 : 0.42,
                            });
                            if (dropId) newEntityIds.push(dropId);
                        }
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

        renderMissionRoute();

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
        waypoints,
        selectedWaypointId,
        departureHub,
        arrivalHub,
        defaultAltitude,
        editorTokens,
        routeColor,
        sceneRevision,
    ]);

    return null;
});
