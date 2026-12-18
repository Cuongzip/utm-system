import type * as CesiumType from "cesium";
import type { Viewer } from "cesium";
import { computeScreenHeadingRotation } from "../../cesiumUtils";
import type { DroneTrackState } from "./types";

export function buildDroneBillboardConfig(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    state: DroneTrackState,
    iconUri: string,
    iconSize: number,
    isSelected: boolean,
    isDimmed = false
) {
    const dynamicRotation = new Cesium.CallbackProperty(() => {
        if (viewer.isDestroyed()) return 0;
        return computeScreenHeadingRotation(
            Cesium,
            viewer,
            state.cachedWorldPos,
            state.currentHeading
        );
    }, false);

    return {
        image: iconUri,
        width: iconSize,
        height: iconSize,
        color: Cesium.Color.WHITE.withAlpha(isDimmed ? 0.6 : 1.0),
        rotation: dynamicRotation,
        eyeOffset: new Cesium.Cartesian3(0, 0, isSelected ? -50 : -30),
        disableDepthTestDistance: Number.POSITIVE_INFINITY,
    };
}
