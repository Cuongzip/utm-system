import type * as CesiumType from "cesium";
import { formatSpeed } from "@/utils";
import { createTacticalLabel } from "../../mapLabels";

export function formatDroneLabelText(
    flightNumber: string | undefined,
    altitudeM: number,
    speedMs: number | undefined,
    isSelected: boolean,
    sectorCount: number
): string {
    const callsign = flightNumber || "DRONE";
    const roundedAlt = Math.round(altitudeM);
    if (isSelected) {
        return `${callsign} • ${roundedAlt}m • ${formatSpeed(speedMs)}`;
    }
    const clusterSuffix = sectorCount > 1 ? ` (+${sectorCount - 1})` : "";
    return `${callsign} • ${roundedAlt}m${clusterSuffix}`;
}

export function buildDroneLabelConfig(
    Cesium: typeof CesiumType,
    params: {
        text: string;
        isSelected: boolean;
        hasAlert: boolean;
        accentColor: string;
        maxDistance: number;
    }
) {
    return createTacticalLabel(Cesium, {
        text: params.text,
        isSelected: params.isSelected,
        variant: params.hasAlert ? "alert" : "aircraft",
        accentColor: params.accentColor,
        pixelOffset: new Cesium.Cartesian2(0, params.isSelected ? -32 : -26),
        eyeOffset: new Cesium.Cartesian3(0, 0, params.isSelected ? -55 : -32),
        maxDistance: params.maxDistance,
    });
}
