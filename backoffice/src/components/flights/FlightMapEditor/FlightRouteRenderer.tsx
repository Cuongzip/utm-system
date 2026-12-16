import { memo, useEffect, useRef } from "react";
import {
    useCesium,
    getCesium,
    getWaypointIconUri,
    createTacticalLabel,
    addAltitudeDropLine,
    raiseMarkerDataSource,
} from "@/components/map";
import { useSceneMorphRevision } from "@/components/map/useSceneMorphRevision";
import { useMarkerDataSource } from "@/components/map/useMarkerDataSource";
import {
    isCoordCoincidentWithHub,
    renderRouteEndpointHubMarkers,
    renderTwoPhaseCorridorEntities,
} from "@/components/map/routeEditorEntities";
import { buildTwoPhaseHubRouteEntries } from "@/components/map/altitude-profile/computeProfileGeometry";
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

export const FlightRouteRenderer = memo(function FlightRouteRenderer({
    departureHub,
    arrivalHub,
    waypoints = EMPTY_WAYPOINTS,
    selectedWaypointId,
    cruisingAltitude = 120,
}: FlightRouteRendererProps) {
    const { viewer, isLoaded } = useCesium();
    const entityIdsRef = useRef<string[]>([]);
    const { ensureMarkerDataSource, clearMarkerEntities } = useMarkerDataSource(
        viewer,
        isLoaded,
        FLIGHT_MARKER_DATASOURCE_NAME
    );
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        let cancelled = false;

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
                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const twoPhaseEntries = buildTwoPhaseHubRouteEntries({
                    waypoints,
                    departureHub,
                    arrivalHub,
                    cruisingAltitudeM: cruisingAltitude,
                });

                renderTwoPhaseCorridorEntities(Cesium, viewer, {
                    twoPhaseEntries,
                    is3D,
                    polylineId: "flight-planned-corridor",
                    arrowIdPrefix: "flight-planned-dir",
                    curtainId: "flight-planned-curtain",
                    transitionDropPrefix: "drop-transition",
                    transitionDropColorCss: "#06b6d4",
                    newEntityIds,
                });

                markerDs.entities.suspendEvents();
                try {
                    markerDs.entities.removeAll();
                    renderRouteEndpointHubMarkers(Cesium, markerDs, {
                        departureHub,
                        arrivalHub,
                        depEntityId: "flight-dep-hub",
                        arrEntityId: "flight-arr-hub",
                    });

                    waypoints.forEach((wp, index) => {
                        const isSelected =
                            selectedWaypointId === wp.id ||
                            selectedWaypointId === wp.tempId ||
                            selectedWaypointId === `wp-${wp.id}`;

                        if (
                            !isSelected &&
                            (isCoordCoincidentWithHub(wp.latitude, wp.longitude, departureHub) ||
                                isCoordCoincidentWithHub(wp.latitude, wp.longitude, arrivalHub))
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
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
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
        departureHub,
        arrivalHub,
        waypoints,
        selectedWaypointId,
        cruisingAltitude,
        sceneRevision,
        ensureMarkerDataSource,
        clearMarkerEntities,
    ]);

    return null;
});
