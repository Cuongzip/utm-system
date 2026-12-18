import type * as CesiumType from "cesium";
import type { Entity, EntityCollection, Polyline, PolylineCollection, Viewer } from "cesium";
import type { Flight, TelemetryRecord } from "@/types";
import { buildHydratedTrail, thinTrailPreservingOrigin } from "@/lib/telemetry/trailInterpolator";
import { setLiveInterpolatedPosition } from "../../livePositionRegistry";
import { syncDynamicTrackPolylines, syncTrackEcefPositions } from "./interpolationLoop";
import { buildDroneBillboardConfig } from "./droneBillboardFactory";
import { buildDroneLabelConfig } from "./droneLabelFormatter";
import {
    buildTrailCartesians,
    createTetherMaterial,
    createTrailMaterial,
    createTrailPolylines,
    makeInitialDistinctPair,
    syncStaticTrailPositions,
} from "./droneVectorLines";
import { DEFAULT_INTERP_MS, type DroneTrackState, type TrailSample } from "./types";

export {
    buildHydratedTrail,
    buildTrailCartesians,
    createTetherMaterial,
    createTrailMaterial,
    createTrailPolylines,
    syncStaticTrailPositions,
    thinTrailPreservingOrigin,
};

export interface ResolvedDroneVisuals {
    flight: Flight;
    droneLng: number;
    droneLat: number;
    droneAlt: number;
    droneHeading: number;
    isSelected: boolean;
    isDimmed: boolean;
    hasAlert: boolean;
    droneColor: string;
    trailColor: string;
    trailOutlineColor: string;
    labelAccentColor: string;
    iconUri: string;
    iconSize: number;
    showFullLabel: boolean;
    maxDistance: number;
    labelText: string;
    showTrail: boolean;
    interpolate: boolean;
    now: number;
    currentTimestampMs?: number;
    historyRecords?: TelemetryRecord[];
    historySignature: string;
    sceneRevision: number;
}

export function createDroneTrackEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    entities: EntityCollection,
    trailCollection: PolylineCollection,
    dynamicLineCollection: PolylineCollection,
    visuals: ResolvedDroneVisuals
): DroneTrackState {
    const {
        flight,
        droneLng,
        droneLat,
        droneAlt,
        droneHeading,
        isSelected,
        isDimmed,
        hasAlert,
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
        now,
        currentTimestampMs,
        historyRecords,
        historySignature,
        sceneRevision,
    } = visuals;

    const is3D = !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    const cachedWorldPos = new Cesium.Cartesian3();
    const cachedGroundPos = new Cesium.Cartesian3();
    const cachedTrailTipPos = new Cesium.Cartesian3();
    const scratchNormal = new Cesium.Cartesian3();

    const fallbackSample: TrailSample = {
        lng: droneLng,
        lat: droneLat,
        alt: droneAlt,
        tsMs: currentTimestampMs,
    };

    const newState: DroneTrackState = {
        flightId: flight.id,
        fromLng: droneLng,
        fromLat: droneLat,
        fromAlt: droneAlt,
        toLng: droneLng,
        toLat: droneLat,
        toAlt: droneAlt,
        toTimestampMs: currentTimestampMs,
        currentLng: droneLng,
        currentLat: droneLat,
        currentAlt: droneAlt,
        fromHeading: droneHeading,
        toHeading: droneHeading,
        currentHeading: droneHeading,
        updatedAtMs: now,
        avgIntervalMs: DEFAULT_INTERP_MS,
        durationMs: 0,
        settled: true,
        cachedPosIs3D: is3D,
        trail: showTrail ? buildHydratedTrail(historyRecords, [], fallbackSample) : [],
        droneEntity: null as unknown as Entity,
        trailPolyline: null,
        trailTipPolyline: null,
        tetherPolyline: null as unknown as Polyline,
        cachedTrailCartesians: [],
        cachedTrailIs3D: is3D,
        cachedWorldPos,
        cachedGroundPos,
        cachedTrailTipPos,
        scratchNormal,
        scratchFallbackTail: new Cesium.Cartesian3(),
        scratchTrailTip: [new Cesium.Cartesian3(), cachedTrailTipPos],
        scratchTether: [cachedGroundPos, cachedWorldPos],
        lastIconUri: iconUri,
        lastColor: droneColor,
        lastTrailColor: trailColor,
        lastTrailOutlineColor: trailOutlineColor,
        lastHistorySignature: historySignature,
        lastSceneRevision: sceneRevision,
        lastSelected: isSelected,
        lastDimmed: isDimmed,
        lastMaxDistance: maxDistance,
        lastLabelAccent: labelAccentColor,
        lastLabelText: labelText,
        lastShowFullLabel: showFullLabel,
    };

    syncTrackEcefPositions(Cesium, newState, is3D);
    setLiveInterpolatedPosition(flight.id, droneLng, droneLat, droneAlt, droneHeading);

    const dynamicPos = new Cesium.CallbackPositionProperty(() => newState.cachedWorldPos, false);

    const droneEntity = entities.add({
        id: `drone-live-${flight.id}`,
        name: flight.flightNumber || `Drone ${flight.droneId?.slice(0, 8) || "UAV"}`,
        position: dynamicPos,
        billboard: buildDroneBillboardConfig(
            Cesium,
            viewer,
            newState,
            iconUri,
            iconSize,
            isSelected,
            isDimmed
        ),
        label: buildDroneLabelConfig(Cesium, {
            text: labelText,
            isSelected,
            hasAlert,
            accentColor: labelAccentColor,
            maxDistance,
        }),
    });
    if (droneEntity.label) {
        droneEntity.label.show = new Cesium.ConstantProperty(showFullLabel);
    }

    const trailPolylines = showTrail
        ? createTrailPolylines(
              Cesium,
              viewer,
              trailCollection,
              dynamicLineCollection,
              newState,
              trailColor,
              trailOutlineColor,
              isSelected,
              isDimmed
          )
        : null;

    const tetherPolyline = dynamicLineCollection.add({
        positions: makeInitialDistinctPair(Cesium, cachedWorldPos),
        width: 1.4,
        material: createTetherMaterial(Cesium, droneColor, isDimmed),
        show: false,
    });

    newState.droneEntity = droneEntity;
    newState.trailPolyline = trailPolylines?.trailPolyline ?? null;
    newState.trailTipPolyline = trailPolylines?.trailTipPolyline ?? null;
    newState.tetherPolyline = tetherPolyline;
    syncDynamicTrackPolylines(Cesium, newState, is3D);
    return newState;
}
