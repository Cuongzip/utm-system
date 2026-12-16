import { memo, useEffect, useRef } from "react";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { useMarkerDataSource } from "../useMarkerDataSource";
import {
    isCoordCoincidentWithHub,
    renderRouteEndpointHubMarkers,
    renderTwoPhaseCorridorEntities,
} from "../routeEditorEntities";
import { WAYPOINT_TYPE, type Waypoint, type Hub } from "@/types";
import { getHubIconUri, getWaypointIconUri } from "../mapIcons";
import { ROUTE_STYLE_TOKENS } from "../mapTokens";
import { createTacticalLabel } from "../mapLabels";
import { addAltitudeDropLine } from "../cesiumOutlineUtils";
import { raiseMarkerDataSource } from "../cesiumUtils";
import { buildTwoPhaseHubRouteEntries } from "../altitude-profile/computeProfileGeometry";

const MISSION_MARKER_DATASOURCE_NAME = "utm-mission-markers";

interface MissionLayerProps {
    waypoints?: Waypoint[];
    selectedWaypointId?: string | null;
    departureHub?: Hub | null;
    arrivalHub?: Hub | null;
    defaultAltitude?: number;
}

const EMPTY_WAYPOINTS: Waypoint[] = [];

export const MissionLayer = memo(function MissionLayer({
    waypoints = EMPTY_WAYPOINTS,
    selectedWaypointId,
    departureHub,
    arrivalHub,
    defaultAltitude = 120,
}: MissionLayerProps) {
    const routeColor = ROUTE_STYLE_TOKENS.editor.color;
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const { ensureMarkerDataSource, clearMarkerEntities } = useMarkerDataSource(
        viewer,
        isLoaded,
        MISSION_MARKER_DATASOURCE_NAME
    );
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        let cancelled = false;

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

                renderTwoPhaseCorridorEntities(Cesium, viewer, {
                    twoPhaseEntries,
                    is3D,
                    polylineId: "mission-polyline",
                    polylineName: "Mission Flight Path",
                    arrowIdPrefix: "mission-dir",
                    curtainId: "mission-route-curtain",
                    transitionDropPrefix: "mission-drop-transition",
                    transitionDropColorCss: routeColor,
                    newEntityIds,
                });

                markerDs.entities.suspendEvents();
                try {
                    markerDs.entities.removeAll();
                    renderRouteEndpointHubMarkers(Cesium, markerDs, {
                        departureHub,
                        arrivalHub,
                        depEntityId: "hub-dep-marker",
                        arrEntityId: "hub-arr-marker",
                    });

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
                            (isCoordCoincidentWithHub(wp.latitude, wp.longitude, departureHub) ||
                                isCoordCoincidentWithHub(wp.latitude, wp.longitude, arrivalHub))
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
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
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
                    if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
                }
                clearMarkerEntities();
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
        routeColor,
        sceneRevision,
        ensureMarkerDataSource,
        clearMarkerEntities,
    ]);

    return null;
});
