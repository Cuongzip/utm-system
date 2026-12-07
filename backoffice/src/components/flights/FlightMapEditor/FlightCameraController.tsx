"use client";

import { RouteCameraController } from "@/components/waypoints/RouteCameraController";

interface FlightCameraControllerProps {
    targetLocation: { lat: number; lng: number; altitude?: number; key: number } | null;
    routePoints: { lat: number; lng: number }[];
    fallbackPoints?: { lat: number; lng: number }[];
    fitTrigger?: number;
}

export function FlightCameraController({
    targetLocation,
    routePoints,
    fallbackPoints,
    fitTrigger,
}: FlightCameraControllerProps) {
    return (
        <RouteCameraController
            targetLocation={targetLocation}
            points={routePoints}
            fallbackPoints={fallbackPoints}
            fitTrigger={fitTrigger}
        />
    );
}
