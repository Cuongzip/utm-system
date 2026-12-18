import type * as CesiumType from "cesium";
import type { Cartesian3, Material, Polyline, PolylineCollection, Viewer } from "cesium";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import type { DroneTrackState, TrailSample } from "./types";

// Polyline._destroy() destroys its own Material, so each Polyline needs a fresh instance.
export function createTrailMaterial(
    Cesium: typeof CesiumType,
    colorHex: string,
    outlineColorHex: string,
    selected: boolean,
    dimmed = false
): Material {
    const actual = ROUTE_STYLE_TOKENS.actual;
    const fillAlpha = selected
        ? actual.alpha.selected
        : dimmed
          ? actual.alpha.dimmed
          : actual.alpha.default;
    return Cesium.Material.fromType(Cesium.Material.PolylineOutlineType, {
        color: Cesium.Color.fromCssColorString(colorHex).withAlpha(fillAlpha),
        outlineColor: Cesium.Color.fromCssColorString(outlineColorHex).withAlpha(
            dimmed ? actual.dimmedOutlineAlpha : actual.outlineAlpha
        ),
        outlineWidth: dimmed ? 1.0 : actual.outlineWidth,
    });
}

export function createTetherMaterial(
    Cesium: typeof CesiumType,
    colorHex: string,
    dimmed = false
): Material {
    return Cesium.Material.fromType(Cesium.Material.PolylineDashType, {
        color: Cesium.Color.fromCssColorString(colorHex).withAlpha(dimmed ? 0.22 : 0.55),
        dashLength: 10,
    });
}

// Initialize hidden 2-point polylines with two distinct points so toggling show never
// changes vertex count (which would mark POSITION_SIZE_INDEX dirty and reallocate VAOs).
export function makeInitialDistinctPair(
    Cesium: typeof CesiumType,
    basePos: Cartesian3
): Cartesian3[] {
    return [
        Cesium.Cartesian3.clone(basePos),
        new Cesium.Cartesian3(basePos.x + 1, basePos.y, basePos.z),
    ];
}

export function buildTrailCartesians(
    Cesium: typeof CesiumType,
    trail: readonly TrailSample[],
    is3D: boolean
): Cartesian3[] {
    if (trail.length === 0) return [];
    const altOffset = ROUTE_STYLE_TOKENS.actual.elevationOffsetM;
    const flatAlt = ROUTE_STYLE_TOKENS.actual.flatHeightM;
    const flat = new Array<number>(trail.length * 3);
    for (let i = 0; i < trail.length; i++) {
        const s = trail[i];
        const base = i * 3;
        flat[base] = s.lng;
        flat[base + 1] = s.lat;
        flat[base + 2] = is3D ? Math.max(2, s.alt) + altOffset : flatAlt;
    }
    return Cesium.Cartesian3.fromDegreesArrayHeights(flat);
}

export function syncStaticTrailPositions(
    Cesium: typeof CesiumType,
    stateRef: DroneTrackState,
    is3D: boolean
): void {
    stateRef.cachedTrailCartesians = buildTrailCartesians(Cesium, stateRef.trail, is3D);
    stateRef.cachedTrailIs3D = is3D;
    if (!stateRef.trailPolyline) return;
    if (stateRef.cachedTrailCartesians.length >= 2) {
        stateRef.trailPolyline.positions = stateRef.cachedTrailCartesians.slice();
        stateRef.trailPolyline.show = true;
    } else {
        stateRef.trailPolyline.show = false;
    }
}

export function createTrailPolylines(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    trailCollection: PolylineCollection,
    dynamicLineCollection: PolylineCollection,
    stateRef: DroneTrackState,
    colorHex: string,
    outlineColorHex: string,
    selected: boolean,
    dimmed = false
): { trailPolyline: Polyline; trailTipPolyline: Polyline } {
    const is3D = !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    stateRef.cachedTrailCartesians = buildTrailCartesians(Cesium, stateRef.trail, is3D);
    stateRef.cachedTrailIs3D = is3D;
    const width = selected
        ? ROUTE_STYLE_TOKENS.actual.width.selected
        : dimmed
          ? ROUTE_STYLE_TOKENS.actual.width.dimmed
          : ROUTE_STYLE_TOKENS.actual.width.default;
    const hasStaticTrail = stateRef.cachedTrailCartesians.length >= 2;
    const trailPolyline = trailCollection.add({
        positions: hasStaticTrail
            ? stateRef.cachedTrailCartesians.slice()
            : makeInitialDistinctPair(Cesium, stateRef.cachedTrailTipPos),
        width,
        material: createTrailMaterial(Cesium, colorHex, outlineColorHex, selected, dimmed),
        show: hasStaticTrail,
    });
    const trailTipPolyline = dynamicLineCollection.add({
        positions: makeInitialDistinctPair(Cesium, stateRef.cachedTrailTipPos),
        width,
        material: createTrailMaterial(Cesium, colorHex, outlineColorHex, selected, dimmed),
        show: false,
    });
    return { trailPolyline, trailTipPolyline };
}
