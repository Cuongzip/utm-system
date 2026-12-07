"use client";

import { useEffect, useRef } from "react";
import { useCesium } from "@/components/map";
import { fitCameraToBounds } from "@/components/map/cesiumUtils";
import type { GeometryMode, GeoPoint } from "../useAirspaceGeometry";

interface AirspaceCameraControllerProps {
    geometryMode: GeometryMode;
    center: GeoPoint;
    radiusMeters: number;
    polygonPoints: GeoPoint[];
    fitTrigger?: number;
}

export function AirspaceCameraController({
    geometryMode,
    center,
    radiusMeters,
    polygonPoints,
    fitTrigger,
}: AirspaceCameraControllerProps) {
    const { viewer, isLoaded } = useCesium();
    const hasInitialFittedRef = useRef(false);
    const lastFitTriggerRef = useRef(fitTrigger ?? 0);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        const isExplicitFit = fitTrigger !== undefined && fitTrigger !== lastFitTriggerRef.current;
        if (isExplicitFit) {
            lastFitTriggerRef.current = fitTrigger;
        } else if (hasInitialFittedRef.current) {
            return;
        }

        let pointsToFit: { lat: number; lng: number }[] = [];
        let minHeight = 1500;

        if (geometryMode === "radius") {
            if (
                Number.isFinite(center?.lat) &&
                Number.isFinite(center?.lng) &&
                (center.lat !== 0 || center.lng !== 0)
            ) {
                pointsToFit = [{ lat: center.lat, lng: center.lng }];
                minHeight = Math.max(radiusMeters * 2.8, 1500);
            }
        } else if (polygonPoints && polygonPoints.length > 0) {
            pointsToFit = polygonPoints;
            minHeight = 1200;
        }

        if (pointsToFit.length === 0) return;

        const timer = setTimeout(() => {
            if (!viewer || viewer.isDestroyed()) return;
            const success = fitCameraToBounds(viewer, pointsToFit, {
                animate: true,
                duration: 0.8,
                minHeight,
            });
            if (success) {
                hasInitialFittedRef.current = true;
            }
        }, 50);

        return () => clearTimeout(timer);
    }, [viewer, isLoaded, geometryMode, center, radiusMeters, polygonPoints, fitTrigger]);

    return null;
}
