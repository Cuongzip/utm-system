"use client";

import { useEffect, useRef } from "react";
import { useCesium, getCesium } from "@/components/map";

const DRAG_THRESHOLD_PX = 5;

interface RouteWaypointInteractionControllerProps<T extends { id?: string; tempId?: string }> {
    entityPrefix: string;
    ignoredEntityIds: readonly string[];
    isAddActive: boolean;
    defaultAltitude: number;
    waypoints: T[];
    isReadOnly: boolean;
    onAddWaypoint: (lat: number, lng: number, altitude: number) => void;
    onMoveWaypoint: (id: string, lat: number, lng: number) => void;
    onSelectWaypoint: (waypoint: T | null) => void;
}

export function RouteWaypointInteractionController<T extends { id?: string; tempId?: string }>({
    entityPrefix,
    ignoredEntityIds,
    isAddActive,
    defaultAltitude,
    waypoints,
    isReadOnly = false,
    onAddWaypoint,
    onMoveWaypoint,
    onSelectWaypoint,
}: RouteWaypointInteractionControllerProps<T>) {
    const { viewer, isLoaded } = useCesium();
    const waypointsRef = useRef(waypoints);
    const onMoveWaypointRef = useRef(onMoveWaypoint);
    const onAddWaypointRef = useRef(onAddWaypoint);
    const onSelectWaypointRef = useRef(onSelectWaypoint);
    const isAddActiveRef = useRef(isAddActive);
    const altRef = useRef(defaultAltitude);
    const isReadOnlyRef = useRef(isReadOnly);

    const isDraggingRef = useRef(false);
    const draggedWpIdRef = useRef<string | null>(null);
    const dragStartPosRef = useRef<{ x: number; y: number } | null>(null);
    const hasMovedRef = useRef(false);

    useEffect(() => {
        waypointsRef.current = waypoints;
        onMoveWaypointRef.current = onMoveWaypoint;
        onAddWaypointRef.current = onAddWaypoint;
        onSelectWaypointRef.current = onSelectWaypoint;
        isAddActiveRef.current = isAddActive;
        altRef.current = defaultAltitude;
        isReadOnlyRef.current = isReadOnly;
    }, [
        waypoints,
        onMoveWaypoint,
        onAddWaypoint,
        onSelectWaypoint,
        isAddActive,
        defaultAltitude,
        isReadOnly,
    ]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;
        let handler: import("cesium").ScreenSpaceEventHandler | null = null;

        async function setupHandler() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            const eventHandler = new Cesium.ScreenSpaceEventHandler(viewer.scene.canvas);
            handler = eventHandler;

            eventHandler.setInputAction((event: { position: import("cesium").Cartesian2 }) => {
                if (!viewer || viewer.isDestroyed()) return;
                hasMovedRef.current = false;
                dragStartPosRef.current = null;
                if (isReadOnlyRef.current) return;

                const picked = viewer.scene.pick(event.position);
                if (Cesium.defined(picked) && picked.id && picked.id.id) {
                    const idStr = String(picked.id.id);
                    if (idStr.startsWith(entityPrefix)) {
                        const rawId = idStr.slice(entityPrefix.length);
                        const found = waypointsRef.current.find(
                            (w) => String(w.id || w.tempId) === rawId
                        );
                        if (found) {
                            isDraggingRef.current = true;
                            draggedWpIdRef.current = rawId;
                            dragStartPosRef.current = { x: event.position.x, y: event.position.y };
                            hasMovedRef.current = false;
                            viewer.scene.screenSpaceCameraController.enableRotate = false;
                            viewer.scene.screenSpaceCameraController.enableTranslate = false;
                            viewer.scene.screenSpaceCameraController.enableZoom = false;
                            viewer.scene.screenSpaceCameraController.enableTilt = false;
                            viewer.scene.screenSpaceCameraController.enableLook = false;
                            viewer.scene.canvas.style.cursor = "grabbing";
                        }
                    }
                }
            }, Cesium.ScreenSpaceEventType.LEFT_DOWN);

            eventHandler.setInputAction(
                (movement: {
                    startPosition: import("cesium").Cartesian2;
                    endPosition: import("cesium").Cartesian2;
                }) => {
                    if (!viewer || viewer.isDestroyed()) return;

                    if (isReadOnlyRef.current) {
                        const picked = viewer.scene.pick(movement.endPosition);
                        if (
                            Cesium.defined(picked) &&
                            picked.id &&
                            picked.id.id &&
                            String(picked.id.id).startsWith(entityPrefix)
                        ) {
                            viewer.scene.canvas.style.cursor = "pointer";
                        } else {
                            viewer.scene.canvas.style.cursor = "default";
                        }
                        return;
                    }

                    if (isDraggingRef.current && draggedWpIdRef.current) {
                        if (!hasMovedRef.current && dragStartPosRef.current) {
                            const distance = Math.hypot(
                                movement.endPosition.x - dragStartPosRef.current.x,
                                movement.endPosition.y - dragStartPosRef.current.y
                            );
                            if (distance < DRAG_THRESHOLD_PX) {
                                return;
                            }
                            hasMovedRef.current = true;
                        }
                        const ray = viewer.camera.getPickRay(movement.endPosition);
                        const cartesian =
                            (ray ? viewer.scene.globe.pick(ray, viewer.scene) : undefined) ??
                            viewer.camera.pickEllipsoid(
                                movement.endPosition,
                                viewer.scene.globe.ellipsoid
                            );
                        if (cartesian) {
                            const carto = Cesium.Cartographic.fromCartesian(cartesian);
                            const lat = Number(Cesium.Math.toDegrees(carto.latitude).toFixed(6));
                            const lng = Number(Cesium.Math.toDegrees(carto.longitude).toFixed(6));
                            onMoveWaypointRef.current(draggedWpIdRef.current, lat, lng);
                            viewer.scene.requestRender();
                        }
                        return;
                    }

                    const picked = viewer.scene.pick(movement.endPosition);
                    if (
                        Cesium.defined(picked) &&
                        picked.id &&
                        picked.id.id &&
                        String(picked.id.id).startsWith(entityPrefix)
                    ) {
                        viewer.scene.canvas.style.cursor = "grab";
                    } else {
                        viewer.scene.canvas.style.cursor = isAddActiveRef.current
                            ? "crosshair"
                            : "default";
                    }
                },
                Cesium.ScreenSpaceEventType.MOUSE_MOVE
            );

            eventHandler.setInputAction((event: { position?: import("cesium").Cartesian2 }) => {
                if (!viewer || viewer.isDestroyed()) return;
                if (isDraggingRef.current) {
                    isDraggingRef.current = false;
                    draggedWpIdRef.current = null;
                    dragStartPosRef.current = null;
                    viewer.scene.screenSpaceCameraController.enableRotate = true;
                    viewer.scene.screenSpaceCameraController.enableTranslate = true;
                    viewer.scene.screenSpaceCameraController.enableZoom = true;
                    viewer.scene.screenSpaceCameraController.enableTilt = true;
                    viewer.scene.screenSpaceCameraController.enableLook = true;
                    const picked = event?.position ? viewer.scene.pick(event.position) : undefined;
                    if (
                        Cesium.defined(picked) &&
                        picked.id &&
                        picked.id.id &&
                        String(picked.id.id).startsWith(entityPrefix)
                    ) {
                        viewer.scene.canvas.style.cursor = "grab";
                    } else {
                        viewer.scene.canvas.style.cursor = isAddActiveRef.current
                            ? "crosshair"
                            : "default";
                    }
                    viewer.scene.requestRender();
                }
            }, Cesium.ScreenSpaceEventType.LEFT_UP);

            eventHandler.setInputAction((click: { position: import("cesium").Cartesian2 }) => {
                if (!viewer || viewer.isDestroyed()) return;

                if (hasMovedRef.current) {
                    hasMovedRef.current = false;
                    return;
                }

                const picked = viewer.scene.pick(click.position);
                if (Cesium.defined(picked) && picked.id && picked.id.id) {
                    const idStr = String(picked.id.id).replace(/^drop-/, "");
                    if (idStr.startsWith(entityPrefix)) {
                        const rawId = idStr.slice(entityPrefix.length);
                        const found = waypointsRef.current.find(
                            (w) => String(w.id || w.tempId) === rawId
                        );
                        if (found) {
                            onSelectWaypointRef.current(found);
                            return;
                        }
                    }
                    if (ignoredEntityIds.includes(idStr)) {
                        return;
                    }
                }

                if (isReadOnlyRef.current) return;

                if (isAddActiveRef.current) {
                    const ray = viewer.camera.getPickRay(click.position);
                    const cartesian =
                        (ray ? viewer.scene.globe.pick(ray, viewer.scene) : undefined) ??
                        viewer.camera.pickEllipsoid(click.position, viewer.scene.globe.ellipsoid);
                    if (cartesian) {
                        const carto = Cesium.Cartographic.fromCartesian(cartesian);
                        const lat = Cesium.Math.toDegrees(carto.latitude);
                        const lng = Cesium.Math.toDegrees(carto.longitude);
                        onAddWaypointRef.current(
                            Number(lat.toFixed(6)),
                            Number(lng.toFixed(6)),
                            altRef.current
                        );
                        viewer.scene.requestRender();
                    }
                }
            }, Cesium.ScreenSpaceEventType.LEFT_CLICK);
        }

        setupHandler();

        return () => {
            cancelled = true;
            isDraggingRef.current = false;
            draggedWpIdRef.current = null;
            dragStartPosRef.current = null;
            hasMovedRef.current = false;
            if (handler && !handler.isDestroyed()) {
                handler.destroy();
            }
            if (viewer && !viewer.isDestroyed() && viewer.scene?.canvas) {
                viewer.scene.canvas.style.cursor = "default";
                viewer.scene.screenSpaceCameraController.enableRotate = true;
                viewer.scene.screenSpaceCameraController.enableTranslate = true;
                viewer.scene.screenSpaceCameraController.enableZoom = true;
                viewer.scene.screenSpaceCameraController.enableTilt = true;
                viewer.scene.screenSpaceCameraController.enableLook = true;
            }
        };
    }, [viewer, isLoaded, entityPrefix, ignoredEntityIds]);

    return null;
}
