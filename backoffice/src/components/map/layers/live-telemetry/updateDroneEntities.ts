import type * as CesiumType from "cesium";
import type { EntityCollection, Viewer } from "cesium";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import { setLiveInterpolatedPosition } from "../../livePositionRegistry";
import {
    buildHydratedTrail,
    createTrailEntity,
    createTrailMaterial,
    thinTrailPreservingOrigin,
    type ResolvedDroneVisuals,
} from "./createDroneEntities";
import {
    type DroneTrackState,
    MAX_TRAIL_POINTS,
    MIN_TRAIL_STEP_M,
    MONO_FONT_FAMILY,
} from "./types";

export function updateDroneTrackEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    entities: EntityCollection,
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

    const movedMeters =
        Math.hypot((droneLat - state.toLat) * 111320, (droneLng - state.toLng) * 111320) +
        Math.abs(droneAlt - state.toAlt);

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
        setLiveInterpolatedPosition(flight.id, droneLng, droneLat, droneAlt, droneHeading);
    } else if (movedMeters > 0.15 || Math.abs(droneHeading - state.toHeading) > 0.4) {
        const rawDt = Math.min(Math.max(now - state.updatedAtMs, 60), 2400);
        state.avgIntervalMs = state.avgIntervalMs * 0.55 + rawDt * 0.45;
        if (showTrail && movedMeters > MIN_TRAIL_STEP_M) {
            state.trail.push({
                lng: state.toLng,
                lat: state.toLat,
                alt: state.toAlt,
                tsMs: state.toTimestampMs,
            });
            if (state.trail.length > MAX_TRAIL_POINTS) {
                state.trail = thinTrailPreservingOrigin(state.trail, MAX_TRAIL_POINTS);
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
        anyInterpolatingRef.current = true;
    }

    if (!showTrail && state.trailEntity) {
        entities.remove(state.trailEntity);
        state.trailEntity = null;
        state.trail = [];
    } else if (showTrail && !state.trailEntity) {
        state.trail = buildHydratedTrail(historyRecords, [], {
            lng: droneLng,
            lat: droneLat,
            alt: droneAlt,
            tsMs: currentTimestampMs,
        });
        state.trailEntity = createTrailEntity(
            Cesium,
            viewer,
            entities,
            flight.id,
            state,
            trailColor,
            trailOutlineColor,
            isSelected
        );
        state.lastHistorySignature = historySignature;
    } else if (showTrail && historySignature !== state.lastHistorySignature) {
        if (historyRecords && historyRecords.length > 0) {
            state.trail = buildHydratedTrail(historyRecords, state.trail, {
                lng: droneLng,
                lat: droneLat,
                alt: droneAlt,
                tsMs: currentTimestampMs,
            });
        }
        state.lastHistorySignature = historySignature;
    }

    const selectionChanged = state.lastSelected !== isSelected;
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
        if (selectionChanged) {
            state.droneEntity.billboard.width = new Cesium.ConstantProperty(iconSize);
            state.droneEntity.billboard.height = new Cesium.ConstantProperty(iconSize);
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

    if (selectionChanged || trailColorChanged) {
        if (state.trailEntity?.polyline) {
            state.trailEntity.polyline.width = new Cesium.ConstantProperty(
                isSelected
                    ? ROUTE_STYLE_TOKENS.actual.width.selected
                    : ROUTE_STYLE_TOKENS.actual.width.default
            );
            state.trailEntity.polyline.material = createTrailMaterial(
                Cesium,
                trailColor,
                trailOutlineColor,
                isSelected
            );
        }
    }

    if (colorChanged && state.tetherEntity.polyline) {
        state.tetherEntity.polyline.material = new Cesium.PolylineDashMaterialProperty({
            color: Cesium.Color.fromCssColorString(droneColor).withAlpha(0.55),
            dashLength: 10,
        });
    }

    if (sceneChanged && state.trailEntity?.polyline && !viewer.isDestroyed()) {
        const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
        state.trailEntity.polyline.arcType = new Cesium.ConstantProperty(
            is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC
        );
    }

    state.lastSelected = isSelected;
    state.lastColor = droneColor;
    state.lastTrailColor = trailColor;
    state.lastTrailOutlineColor = trailOutlineColor;
    state.lastSceneRevision = sceneRevision;
    state.lastMaxDistance = maxDistance;
    state.lastLabelAccent = labelAccentColor;
}
