import type * as CesiumType from "cesium";
import type { Viewer } from "cesium";
import { getLoadedCesium } from "../../cesiumLoader";
import { setLiveInterpolatedPosition } from "../../livePositionRegistry";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import type { DroneTrackState } from "./types";

function shortestAngleLerp(fromDeg: number, toDeg: number, t: number): number {
    const delta = ((((toDeg - fromDeg) % 360) + 540) % 360) - 180;
    return (fromDeg + delta * t + 360) % 360;
}

export function syncTrackEcefPositions(
    Cesium: typeof CesiumType,
    state: DroneTrackState,
    is3D: boolean
): void {
    const renderAlt = is3D ? Math.max(state.currentAlt, 2) : 25;
    const pos = Cesium.Cartesian3.fromDegrees(
        state.currentLng,
        state.currentLat,
        renderAlt,
        undefined,
        state.cachedWorldPos
    );
    const normal = Cesium.Ellipsoid.WGS84.geodeticSurfaceNormal(pos, state.scratchNormal);
    const tipDelta = is3D
        ? ROUTE_STYLE_TOKENS.actual.elevationOffsetM
        : ROUTE_STYLE_TOKENS.actual.flatHeightM - 25;

    state.cachedGroundPos.x = pos.x - normal.x * renderAlt;
    state.cachedGroundPos.y = pos.y - normal.y * renderAlt;
    state.cachedGroundPos.z = pos.z - normal.z * renderAlt;

    state.cachedTrailTipPos.x = pos.x + normal.x * tipDelta;
    state.cachedTrailTipPos.y = pos.y + normal.y * tipDelta;
    state.cachedTrailTipPos.z = pos.z + normal.z * tipDelta;

    state.cachedPosIs3D = is3D;
}

export function syncDynamicTrackPolylines(
    Cesium: typeof CesiumType,
    state: DroneTrackState,
    is3D: boolean
): void {
    const showTether =
        is3D &&
        state.currentAlt > 8 &&
        !Cesium.Cartesian3.equalsEpsilon(state.cachedGroundPos, state.cachedWorldPos, 0, 0.05);
    state.tetherPolyline.show = showTether;
    if (showTether) {
        state.scratchTether[0] = state.cachedGroundPos;
        state.scratchTether[1] = state.cachedWorldPos;
        state.tetherPolyline.positions = state.scratchTether;
    }

    const tipPolyline = state.trailTipPolyline;
    if (!tipPolyline) return;

    const cached = state.cachedTrailCartesians;
    const pts = state.trail;
    if (pts.length === 0 || cached.length === 0) {
        tipPolyline.show = false;
        return;
    }

    const lastPt = pts[pts.length - 1];
    const tailPos =
        state.cachedTrailIs3D === is3D
            ? cached[cached.length - 1]
            : Cesium.Cartesian3.fromDegrees(
                  lastPt.lng,
                  lastPt.lat,
                  is3D
                      ? Math.max(2, lastPt.alt) + ROUTE_STYLE_TOKENS.actual.elevationOffsetM
                      : ROUTE_STYLE_TOKENS.actual.flatHeightM,
                  undefined,
                  state.scratchFallbackTail
              );
    const nosePos = state.cachedTrailTipPos;
    if (Cesium.Cartesian3.equalsEpsilon(tailPos, nosePos, 0, 0.05)) {
        tipPolyline.show = false;
        return;
    }

    state.scratchTrailTip[0] = tailPos;
    state.scratchTrailTip[1] = nosePos;
    tipPolyline.positions = state.scratchTrailTip;
    tipPolyline.show = true;
}

// Advance interpolated UAV positions in preUpdate (before DataSourceDisplay & trackedEntity
// camera follow) and schedule the next frame directly in postRender so requestRenderMode
// runs at a smooth locked 60 FPS with zero Follow-UAV 1-frame lag.
export function bindPreUpdateInterpolation(
    viewer: Viewer,
    tracksMap: Map<string, DroneTrackState>,
    anyInterpolatingRef: { current: boolean }
): () => void {
    let disposed = false;
    const isTabHidden = () => typeof document !== "undefined" && document.hidden;

    const removePreUpdate = viewer.scene.preUpdate.addEventListener(() => {
        if (isTabHidden()) return;
        const Cesium = getLoadedCesium();
        if (!Cesium || viewer.isDestroyed() || tracksMap.size === 0) {
            anyInterpolatingRef.current = false;
            return;
        }

        const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
        const now = performance.now();
        let anyInterpolating = false;

        for (const state of tracksMap.values()) {
            if (state.settled && state.cachedPosIs3D === is3D) {
                continue;
            }

            if (state.durationMs <= 0) {
                state.currentLng = state.toLng;
                state.currentLat = state.toLat;
                state.currentAlt = state.toAlt;
                state.currentHeading = state.toHeading;
                state.settled = true;
            } else {
                const elapsed = now - state.updatedAtMs;
                const t = Math.min(1, Math.max(0, elapsed / state.durationMs));
                if (t < 1) {
                    anyInterpolating = true;
                } else {
                    state.settled = true;
                }
                state.currentLng = state.fromLng + (state.toLng - state.fromLng) * t;
                state.currentLat = state.fromLat + (state.toLat - state.fromLat) * t;
                state.currentAlt = state.fromAlt + (state.toAlt - state.fromAlt) * t;
                state.currentHeading = shortestAngleLerp(state.fromHeading, state.toHeading, t);
            }

            syncTrackEcefPositions(Cesium, state, is3D);
            syncDynamicTrackPolylines(Cesium, state, is3D);
            setLiveInterpolatedPosition(
                state.flightId,
                state.currentLng,
                state.currentLat,
                state.currentAlt,
                state.currentHeading
            );
        }

        anyInterpolatingRef.current = anyInterpolating;
    });

    const removePostRender = viewer.scene.postRender.addEventListener(() => {
        if (!disposed && anyInterpolatingRef.current && !isTabHidden() && !viewer.isDestroyed()) {
            viewer.scene.requestRender();
        }
    });

    const handleVisibilityChange = () => {
        if (!disposed && !document.hidden && tracksMap.size > 0 && !viewer.isDestroyed()) {
            viewer.scene.requestRender();
        }
    };
    if (typeof document !== "undefined") {
        document.addEventListener("visibilitychange", handleVisibilityChange);
    }

    return () => {
        disposed = true;
        anyInterpolatingRef.current = false;
        removePreUpdate();
        removePostRender();
        if (typeof document !== "undefined") {
            document.removeEventListener("visibilitychange", handleVisibilityChange);
        }
    };
}
