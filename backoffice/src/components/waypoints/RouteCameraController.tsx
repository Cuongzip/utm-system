"use client";

import { useEffect, useRef } from "react";
import { useCesium, fitCameraToBounds, getCesium } from "@/components/map";
import { TACTICAL_3D_PITCH_DEG } from "@/components/map/cesiumUtils";

interface RouteCameraControllerProps {
    targetLocation: { lat: number; lng: number; altitude?: number; key: number } | null;
    points: { lat: number; lng: number }[];
}

export function RouteCameraController({ targetLocation, points }: RouteCameraControllerProps) {
    const { viewer, isLoaded } = useCesium();
    const lastViewerRef = useRef<import("cesium").Viewer | null>(null);
    const hasInitialFittedRef = useRef(false);
    const lastPointCountRef = useRef(0);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        if (lastViewerRef.current !== viewer) {
            lastViewerRef.current = viewer;
            hasInitialFittedRef.current = false;
            lastPointCountRef.current = 0;
        }
        if (points.length === 0) return;
        if (hasInitialFittedRef.current && points.length <= lastPointCountRef.current) return;

        const timer = setTimeout(() => {
            if (!viewer || viewer.isDestroyed()) return;
            const success = fitCameraToBounds(viewer, points, {
                animate: true,
                duration: 0.8,
                minHeight: 1500,
            });
            if (success) {
                hasInitialFittedRef.current = true;
                lastPointCountRef.current = points.length;
            }
        }, 50);

        return () => clearTimeout(timer);
    }, [viewer, isLoaded, points]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed() || !targetLocation) return;

        let cancelled = false;

        async function flyToTarget() {
            const Cesium = await getCesium();
            if (cancelled || !viewer || viewer.isDestroyed()) return;

            if (viewer.scene.mode === Cesium.SceneMode.SCENE3D) {
                const targetPos = Cesium.Cartesian3.fromDegrees(
                    targetLocation!.lng,
                    targetLocation!.lat,
                    targetLocation!.altitude ?? 0
                );
                const sphere = new Cesium.BoundingSphere(targetPos, 60);
                const currentPitch = viewer.camera.pitch;
                const pitchRad = Number.isFinite(currentPitch)
                    ? currentPitch
                    : Cesium.Math.toRadians(TACTICAL_3D_PITCH_DEG);
                const pitchComp = 1 / Math.max(Math.sin(Math.abs(pitchRad)), 0.5);
                viewer.camera.flyToBoundingSphere(sphere, {
                    offset: new Cesium.HeadingPitchRange(
                        viewer.camera.heading,
                        pitchRad,
                        1500 * pitchComp
                    ),
                    duration: 0.8,
                    complete: () => {
                        if (!viewer.isDestroyed()) viewer.scene.requestRender();
                    },
                });
            } else {
                viewer.camera.flyTo({
                    destination: Cesium.Cartesian3.fromDegrees(
                        targetLocation!.lng,
                        targetLocation!.lat,
                        1500
                    ),
                    duration: 0.8,
                    complete: () => {
                        if (!viewer.isDestroyed()) viewer.scene.requestRender();
                    },
                });
            }
            viewer.scene.requestRender();
        }

        flyToTarget();

        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, targetLocation]);

    return null;
}
