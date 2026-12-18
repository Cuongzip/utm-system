import type * as CesiumType from "cesium";
import type { Material, Polyline, PolylineCollection, Viewer } from "cesium";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import { setLiveInterpolatedPosition } from "../../livePositionRegistry";
import {
    buildHydratedTrail,
    createTetherMaterial,
    createTrailMaterial,
    createTrailPolylines,
    syncStaticTrailPositions,
    thinTrailPreservingOrigin,
    type ResolvedDroneVisuals,
} from "./createDroneEntities";
import { syncDynamicTrackPolylines, syncTrackEcefPositions } from "./interpolationLoop";
import {
    type DroneTrackState,
    type TrailSample,
    MAX_TRAIL_POINTS,
    MIN_TRAIL_STEP_M,
    MONO_FONT_FAMILY,
} from "./types";

function replacePolylineMaterial(polyline: Polyline, nextMaterial: Material): void {
    const prev = polyline.material;
    polyline.material = nextMaterial;
    if (prev && !prev.isDestroyed()) {
        prev.destroy();
    }
}

export function updateDroneTrackEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    trailCollection: PolylineCollection,
    dynamicLineCollection: PolylineCollection,
    state: DroneTrackState,
    visuals: ResolvedDroneVisuals,
    anyInterpolatingRef: { current: boolean }
): void {
    const {
        flight,
        droneLng,
        droneLat,
        droneAlt,
        droneHeading,
        isSelected,
        isDimmed,
        droneColor,
        trailColor,
        trailOutlineColor,
        labelAccentColor,
        iconUri,
        iconSize,
        showFullLabel,
        maxDistance,
        labelText,
        showTrail,
        interpolate,
        now,
        currentTimestampMs,
        historyRecords,
        historySignature,
        sceneRevision,
    } = visuals;

    const is3D = !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    const cosLat = Math.cos(((droneLat + state.toLat) * 0.5 * Math.PI) / 180);
    const movedMeters =
        Math.hypot((droneLat - state.toLat) * 111320, (droneLng - state.toLng) * 111320 * cosLat) +
        Math.abs(droneAlt - state.toAlt);
    const headingDelta = Math.abs(((((droneHeading - state.toHeading) % 360) + 540) % 360) - 180);
    let trailNeedsFullSync = false;
    let appendedSample: TrailSample | null = null;
    let dynamicLinesDirty = false;

    if (!interpolate) {
        state.fromLng = droneLng;
        state.fromLat = droneLat;
        state.fromAlt = droneAlt;
        state.toLng = droneLng;
        state.toLat = droneLat;
        state.toAlt = droneAlt;
        state.toTimestampMs = currentTimestampMs;
        state.currentLng = droneLng;
        state.currentLat = droneLat;
        state.currentAlt = droneAlt;
        state.fromHeading = droneHeading;
        state.toHeading = droneHeading;
        state.currentHeading = droneHeading;
        state.durationMs = 0;
        state.updatedAtMs = now;
        state.settled = true;
        syncTrackEcefPositions(Cesium, state, is3D);
        dynamicLinesDirty = true;
        setLiveInterpolatedPosition(flight.id, droneLng, droneLat, droneAlt, droneHeading);
    } else if (movedMeters > 0.15 || headingDelta > 0.4) {
        const elapsedMs = now - state.updatedAtMs;
        if (elapsedMs <= state.avgIntervalMs * 3) {
            const rawDt = Math.min(Math.max(elapsedMs, 60), 2400);
            state.avgIntervalMs = state.avgIntervalMs * 0.55 + rawDt * 0.45;
        }
        if (showTrail && movedMeters > MIN_TRAIL_STEP_M) {
            const nextSample: TrailSample = {
                lng: state.toLng,
                lat: state.toLat,
                alt: state.toAlt,
                tsMs: state.toTimestampMs,
            };
            state.trail.push(nextSample);
            if (state.trail.length >= MAX_TRAIL_POINTS) {
                state.trail = thinTrailPreservingOrigin(state.trail, MAX_TRAIL_POINTS);
                trailNeedsFullSync = true;
                appendedSample = null;
            } else {
                appendedSample = nextSample;
            }
        }
        state.fromLng = state.currentLng;
        state.fromLat = state.currentLat;
        state.fromAlt = state.currentAlt;
        state.fromHeading = state.currentHeading;
        state.toLng = droneLng;
        state.toLat = droneLat;
        state.toAlt = droneAlt;
        state.toTimestampMs = currentTimestampMs;
        state.toHeading = droneHeading;
        state.durationMs = Math.min(Math.max(state.avgIntervalMs * 1.06, 85), 2200);
        state.updatedAtMs = now;
        state.settled = false;
        anyInterpolatingRef.current = true;
    } else if (state.cachedPosIs3D !== is3D) {
        syncTrackEcefPositions(Cesium, state, is3D);
        dynamicLinesDirty = true;
    }

    if (!showTrail && (state.trailPolyline || state.trailTipPolyline)) {
        if (state.trailPolyline) trailCollection.remove(state.trailPolyline);
        if (state.trailTipPolyline) dynamicLineCollection.remove(state.trailTipPolyline);
        state.trailPolyline = null;
        state.trailTipPolyline = null;
        state.trail = [];
        state.cachedTrailCartesians = [];
    } else if (showTrail && !state.trailPolyline) {
        state.trail = buildHydratedTrail(historyRecords, [], {
            lng: droneLng,
            lat: droneLat,
            alt: droneAlt,
            tsMs: currentTimestampMs,
        });
        const created = createTrailPolylines(
            Cesium,
            viewer,
            trailCollection,
            dynamicLineCollection,
            state,
            trailColor,
            trailOutlineColor,
            isSelected,
            isDimmed
        );
        state.trailPolyline = created.trailPolyline;
        state.trailTipPolyline = created.trailTipPolyline;
        state.lastHistorySignature = historySignature;
        trailNeedsFullSync = false;
        appendedSample = null;
        dynamicLinesDirty = true;
    } else if (showTrail && historySignature !== state.lastHistorySignature) {
        if (historyRecords && historyRecords.length > 0) {
            state.trail = buildHydratedTrail(historyRecords, state.trail, {
                lng: droneLng,
                lat: droneLat,
                alt: droneAlt,
                tsMs: currentTimestampMs,
            });
            trailNeedsFullSync = true;
            appendedSample = null;
        }
        state.lastHistorySignature = historySignature;
    }

    const selectionChanged = state.lastSelected !== isSelected;
    const dimmedChanged = state.lastDimmed !== isDimmed;
    const colorChanged = state.lastColor !== droneColor;
    const trailColorChanged =
        state.lastTrailColor !== trailColor || state.lastTrailOutlineColor !== trailOutlineColor;
    const maxDistChanged = state.lastMaxDistance !== maxDistance;
    const accentChanged = state.lastLabelAccent !== labelAccentColor;
    const sceneChanged = state.lastSceneRevision !== sceneRevision;

    if (state.droneEntity.billboard) {
        if (state.lastIconUri !== iconUri) {
            state.droneEntity.billboard.image = new Cesium.ConstantProperty(iconUri);
            state.lastIconUri = iconUri;
        }
        if (selectionChanged || dimmedChanged) {
            state.droneEntity.billboard.width = new Cesium.ConstantProperty(iconSize);
            state.droneEntity.billboard.height = new Cesium.ConstantProperty(iconSize);
            state.droneEntity.billboard.color = new Cesium.ConstantProperty(
                Cesium.Color.WHITE.withAlpha(isDimmed ? 0.6 : 1.0)
            );
            state.droneEntity.billboard.eyeOffset = new Cesium.ConstantProperty(
                new Cesium.Cartesian3(0, 0, isSelected ? -50 : -30)
            );
        }
    }

    if (state.droneEntity.label) {
        if (state.lastShowFullLabel !== showFullLabel) {
            state.droneEntity.label.show = new Cesium.ConstantProperty(showFullLabel);
            state.lastShowFullLabel = showFullLabel;
        }
        if (state.lastLabelText !== labelText) {
            state.droneEntity.label.text = new Cesium.ConstantProperty(labelText);
            state.lastLabelText = labelText;
        }
        if (selectionChanged) {
            state.droneEntity.label.pixelOffset = new Cesium.ConstantProperty(
                new Cesium.Cartesian2(0, isSelected ? -32 : -26)
            );
        }

        if (selectionChanged || maxDistChanged || accentChanged) {
            const fadeStart = Math.max(2500, maxDistance * 0.62);
            state.droneEntity.label.font = new Cesium.ConstantProperty(
                `${isSelected ? "700" : "600"} 11px ${MONO_FONT_FAMILY}`
            );
            state.droneEntity.label.fillColor = new Cesium.ConstantProperty(
                isSelected ? Cesium.Color.fromCssColorString(labelAccentColor) : Cesium.Color.WHITE
            );
            state.droneEntity.label.backgroundColor = new Cesium.ConstantProperty(
                isSelected
                    ? new Cesium.Color(0.02, 0.14, 0.25, 0.94)
                    : new Cesium.Color(0.04, 0.08, 0.16, 0.88)
            );
            state.droneEntity.label.eyeOffset = new Cesium.ConstantProperty(
                new Cesium.Cartesian3(0, 0, isSelected ? -55 : -32)
            );
            state.droneEntity.label.scaleByDistance = new Cesium.ConstantProperty(
                isSelected
                    ? new Cesium.NearFarScalar(1500, 1.04, maxDistance, 0.88)
                    : new Cesium.NearFarScalar(1500, 1.0, maxDistance, 0.78)
            );
            state.droneEntity.label.translucencyByDistance = isSelected
                ? undefined
                : new Cesium.ConstantProperty(
                      new Cesium.NearFarScalar(fadeStart, 1.0, maxDistance, 0.0)
                  );
            state.droneEntity.label.distanceDisplayCondition = new Cesium.ConstantProperty(
                new Cesium.DistanceDisplayCondition(0, maxDistance)
            );
        }
    }

    if (showTrail && state.trailPolyline) {
        if (trailNeedsFullSync || sceneChanged || state.cachedTrailIs3D !== is3D) {
            syncStaticTrailPositions(Cesium, state, is3D);
            dynamicLinesDirty = true;
        } else if (appendedSample) {
            const altOffset = ROUTE_STYLE_TOKENS.actual.elevationOffsetM;
            const flatAlt = ROUTE_STYLE_TOKENS.actual.flatHeightM;
            state.cachedTrailCartesians.push(
                Cesium.Cartesian3.fromDegrees(
                    appendedSample.lng,
                    appendedSample.lat,
                    is3D ? Math.max(2, appendedSample.alt) + altOffset : flatAlt
                )
            );
            if (state.cachedTrailCartesians.length >= 2) {
                state.trailPolyline.positions = state.cachedTrailCartesians.slice();
                state.trailPolyline.show = true;
            }
            dynamicLinesDirty = true;
        }
    }

    if (dynamicLinesDirty || sceneChanged) {
        syncDynamicTrackPolylines(Cesium, state, is3D);
    }

    if (selectionChanged || dimmedChanged || trailColorChanged) {
        const width = isSelected
            ? ROUTE_STYLE_TOKENS.actual.width.selected
            : isDimmed
              ? ROUTE_STYLE_TOKENS.actual.width.dimmed
              : ROUTE_STYLE_TOKENS.actual.width.default;
        if (state.trailPolyline) {
            state.trailPolyline.width = width;
            replacePolylineMaterial(
                state.trailPolyline,
                createTrailMaterial(Cesium, trailColor, trailOutlineColor, isSelected, isDimmed)
            );
        }
        if (state.trailTipPolyline) {
            state.trailTipPolyline.width = width;
            replacePolylineMaterial(
                state.trailTipPolyline,
                createTrailMaterial(Cesium, trailColor, trailOutlineColor, isSelected, isDimmed)
            );
        }
    }

    if (colorChanged || dimmedChanged) {
        replacePolylineMaterial(
            state.tetherPolyline,
            createTetherMaterial(Cesium, droneColor, isDimmed)
        );
    }

    state.lastSelected = isSelected;
    state.lastDimmed = isDimmed;
    state.lastColor = droneColor;
    state.lastTrailColor = trailColor;
    state.lastTrailOutlineColor = trailOutlineColor;
    state.lastSceneRevision = sceneRevision;
    state.lastMaxDistance = maxDistance;
    state.lastLabelAccent = labelAccentColor;
}
