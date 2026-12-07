"use client";

import { RouteCameraController } from "@/components/waypoints/RouteCameraController";

interface MissionCameraControllerProps {
    targetLocation: { lat: number; lng: number; altitude?: number; key: number } | null;
    missionPoints: { lat: number; lng: number }[];
    fallbackPoints?: { lat: number; lng: number }[];
    fitTrigger?: number;
}

export function MissionCameraController({
    targetLocation,
    missionPoints,
    fallbackPoints,
    fitTrigger,
}: MissionCameraControllerProps) {
    return (
        <RouteCameraController
            targetLocation={targetLocation}
            points={missionPoints}
            fallbackPoints={fallbackPoints}
            fitTrigger={fitTrigger}
        />
    );
}
