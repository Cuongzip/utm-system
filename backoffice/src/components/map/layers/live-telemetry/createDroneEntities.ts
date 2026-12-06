import type * as CesiumType from "cesium";
import type { Entity, EntityCollection, Viewer } from "cesium";
import type { Flight, TelemetryRecord } from "@/types";
import { isValidGeoPoint } from "@/utils";
import { createTacticalLabel } from "../../mapLabels";
import { computeScreenHeadingRotation } from "../../cesiumUtils";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import { setLiveInterpolatedPosition } from "../../livePositionRegistry";
import {
    DEFAULT_INTERP_MS,
    MAX_TRAIL_POINTS,
    MIN_TRAIL_STEP_M,
    type DroneTrackState,
    type TrailSample,
} from "./types";

export interface ResolvedDroneVisuals {
    flight: Flight;
    droneLng: number;
    droneLat: number;
    droneAlt: number;
    droneHeading: number;
    isSelected: boolean;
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

function sampleDistanceMeters(a: TrailSample, b: TrailSample): number {
    return Math.hypot((b.lat - a.lat) * 111320, (b.lng - a.lng) * 111320) + Math.abs(b.alt - a.alt);
}

// Keep takeoff origin (index 0) and full recent tail intact when capping long tracks.
export function thinTrailPreservingOrigin(
    samples: readonly TrailSample[],
    maxPoints: number = MAX_TRAIL_POINTS
): TrailSample[] {
    if (samples.length <= maxPoints) {
        return samples.slice();
    }
    const tailCount = Math.max(1, Math.floor(maxPoints * 0.6));
    const tailStart = Math.max(1, samples.length - tailCount);
    const middleBudget = maxPoints - 1 - (samples.length - tailStart);

    const thinned: TrailSample[] = [samples[0]];
    if (middleBudget > 0 && tailStart > 1) {
        const middleCount = tailStart - 1;
        const step = middleCount / middleBudget;
        for (let i = 0; i < middleBudget; i++) {
            const srcIdx = 1 + Math.min(middleCount - 1, Math.floor(i * step));
            thinned.push(samples[srcIdx]);
        }
    }
    for (let i = tailStart; i < samples.length; i++) {
        thinned.push(samples[i]);
    }
    return thinned;
}

export function buildHydratedTrail(
    historyRecords: readonly TelemetryRecord[] | undefined,
    existingTrail: readonly TrailSample[],
    fallbackSample: TrailSample
): TrailSample[] {
    const merged: TrailSample[] = [];
    let lastHistoryTsMs: number | undefined;

    if (historyRecords && historyRecords.length > 0) {
        const validSorted = historyRecords
            .filter((r): r is TelemetryRecord & { latitude: number; longitude: number } =>
                Boolean(
                    r &&
                    typeof r.latitude === "number" &&
                    typeof r.longitude === "number" &&
                    isValidGeoPoint(r.latitude, r.longitude)
                )
            )
            .map((r, idx) => {
                const parsed = r.timestamp ? Date.parse(r.timestamp) : Number.NaN;
                return {
                    rec: r,
                    tsMs: Number.isFinite(parsed) ? parsed : undefined,
                    idx,
                };
            });

        validSorted.sort((a, b) => {
            if (a.tsMs !== undefined && b.tsMs !== undefined && a.tsMs !== b.tsMs) {
                return a.tsMs - b.tsMs;
            }
            return a.idx - b.idx;
        });

        for (const item of validSorted) {
            if (item.tsMs !== undefined) {
                lastHistoryTsMs =
                    lastHistoryTsMs === undefined
                        ? item.tsMs
                        : Math.max(lastHistoryTsMs, item.tsMs);
            }
            const recAlt = item.rec.altitudeAgl ?? item.rec.altitude;
            const candidate: TrailSample = {
                lng: item.rec.longitude,
                lat: item.rec.latitude,
                alt:
                    typeof recAlt === "number" && recAlt >= 0
                        ? recAlt
                        : fallbackSample.alt,
                tsMs: item.tsMs,
            };
            const prev = merged[merged.length - 1];
            if (prev && sampleDistanceMeters(prev, candidate) < MIN_TRAIL_STEP_M) {
                continue;
            }
            merged.push(candidate);
        }
    }

    for (const liveSample of existingTrail) {
        if (lastHistoryTsMs !== undefined) {
            if (liveSample.tsMs !== undefined) {
                if (liveSample.tsMs <= lastHistoryTsMs) continue;
            } else if (merged.length > 0) {
                continue;
            }
        }
        const prev = merged[merged.length - 1];
        if (prev && sampleDistanceMeters(prev, liveSample) < MIN_TRAIL_STEP_M) {
            continue;
        }
        merged.push(liveSample);
    }

    if (merged.length === 0) {
        merged.push(fallbackSample);
    }

    return thinTrailPreservingOrigin(merged, MAX_TRAIL_POINTS);
}

export function createTrailMaterial(
    Cesium: typeof CesiumType,
    colorHex: string,
    outlineColorHex: string,
    selected: boolean
) {
    const actual = ROUTE_STYLE_TOKENS.actual;
    return new Cesium.PolylineOutlineMaterialProperty({
        color: Cesium.Color.fromCssColorString(colorHex).withAlpha(
            selected ? actual.alpha.selected : actual.alpha.default
        ),
        outlineColor: Cesium.Color.fromCssColorString(outlineColorHex).withAlpha(
            actual.outlineAlpha
        ),
        outlineWidth: actual.outlineWidth,
    });
}

export function createTrailEntity(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    entities: EntityCollection,
    flightId: string,
    stateRef: DroneTrackState,
    colorHex: string,
    outlineColorHex: string,
    selected: boolean
): Entity {
    const is3D = !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    return entities.add({
        id: `drone-trail-${flightId}`,
        polyline: {
            positions: new Cesium.CallbackProperty(() => {
                const pts = stateRef.trail;
                const render3D =
                    !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const altOffset = ROUTE_STYLE_TOKENS.actual.elevationOffsetM;
                const flatAlt = ROUTE_STYLE_TOKENS.actual.flatHeightM;
                const flat: number[] = [];
                for (const s of pts) {
                    flat.push(s.lng, s.lat, render3D ? Math.max(2, s.alt) + altOffset : flatAlt);
                }
                flat.push(
                    stateRef.currentLng,
                    stateRef.currentLat,
                    render3D ? Math.max(2, stateRef.currentAlt) + altOffset : flatAlt
                );
                return flat.length >= 6 ? Cesium.Cartesian3.fromDegreesArrayHeights(flat) : [];
            }, false),
            arcType: is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC,
            width: selected
                ? ROUTE_STYLE_TOKENS.actual.width.selected
                : ROUTE_STYLE_TOKENS.actual.width.default,
            material: createTrailMaterial(Cesium, colorHex, outlineColorHex, selected),
            clampToGround: false,
        },
    });
}

export function createDroneTrackEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    entities: EntityCollection,
    visuals: ResolvedDroneVisuals
): DroneTrackState {
    const {
        flight,
        droneLng,
        droneLat,
        droneAlt,
        droneHeading,
        isSelected,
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
        interpolate,
        now,
        currentTimestampMs,
        historyRecords,
        historySignature,
        sceneRevision,
    } = visuals;

    const initialRenderAlt =
        viewer.scene.mode === Cesium.SceneMode.SCENE3D ? Math.max(droneAlt, 2) : 25;
    const scratchPosition = Cesium.Cartesian3.fromDegrees(droneLng, droneLat, initialRenderAlt);
    const scratchTether = [
        Cesium.Cartesian3.fromDegrees(droneLng, droneLat, 0),
        Cesium.Cartesian3.fromDegrees(droneLng, droneLat, droneAlt),
    ];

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
        durationMs: interpolate ? DEFAULT_INTERP_MS : 0,
        trail: showTrail ? buildHydratedTrail(historyRecords, [], fallbackSample) : [],
        droneEntity: null as unknown as Entity,
        trailEntity: null,
        tetherEntity: null as unknown as Entity,
        scratchPosition,
        scratchTether,
        lastIconUri: iconUri,
        lastColor: droneColor,
        lastTrailColor: trailColor,
        lastTrailOutlineColor: trailOutlineColor,
        lastHistorySignature: historySignature,
        lastSceneRevision: sceneRevision,
        lastSelected: isSelected,
        lastMaxDistance: maxDistance,
        lastLabelAccent: labelAccentColor,
        lastLabelText: labelText,
        lastShowFullLabel: showFullLabel,
    };

    setLiveInterpolatedPosition(flight.id, droneLng, droneLat, droneAlt, droneHeading);

    const dynamicPos = new Cesium.CallbackPositionProperty(() => {
        const is3D = !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
        const renderAlt = is3D ? Math.max(newState.currentAlt, 2) : 25;
        return Cesium.Cartesian3.fromDegrees(
            newState.currentLng,
            newState.currentLat,
            renderAlt,
            undefined,
            newState.scratchPosition
        );
    }, false);

    const scratchHeadingPos = new Cesium.Cartesian3();
    const dynamicRotation = new Cesium.CallbackProperty(() => {
        if (viewer.isDestroyed()) return 0;
        const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
        const renderAlt = is3D ? Math.max(newState.currentAlt, 2) : 25;
        const worldPos = Cesium.Cartesian3.fromDegrees(
            newState.currentLng,
            newState.currentLat,
            renderAlt,
            undefined,
            scratchHeadingPos
        );
        return computeScreenHeadingRotation(Cesium, viewer, worldPos, newState.currentHeading);
    }, false);

    const droneEntity = entities.add({
        id: `drone-live-${flight.id}`,
        name: flight.flightNumber || `Drone ${flight.droneId?.slice(0, 8) || "UAV"}`,
        position: dynamicPos,
        billboard: {
            image: iconUri,
            width: iconSize,
            height: iconSize,
            rotation: dynamicRotation,
            eyeOffset: new Cesium.Cartesian3(0, 0, isSelected ? -50 : -30),
            disableDepthTestDistance: Number.POSITIVE_INFINITY,
        },
        label: createTacticalLabel(Cesium, {
            text: labelText,
            isSelected,
            variant: hasAlert ? "alert" : "aircraft",
            accentColor: labelAccentColor,
            pixelOffset: new Cesium.Cartesian2(0, isSelected ? -32 : -26),
            eyeOffset: new Cesium.Cartesian3(0, 0, isSelected ? -55 : -32),
            maxDistance,
        }),
    });
    if (droneEntity.label) {
        droneEntity.label.show = new Cesium.ConstantProperty(showFullLabel);
    }

    const trailEntity = showTrail
        ? createTrailEntity(
              Cesium,
              viewer,
              entities,
              flight.id,
              newState,
              trailColor,
              trailOutlineColor,
              isSelected
          )
        : null;

    const tetherEntity = entities.add({
        id: `drone-tether-${flight.id}`,
        polyline: {
            show: new Cesium.CallbackProperty(
                () =>
                    !viewer.isDestroyed() &&
                    viewer.scene.mode === Cesium.SceneMode.SCENE3D &&
                    newState.currentAlt > 8,
                false
            ),
            positions: new Cesium.CallbackProperty(() => {
                Cesium.Cartesian3.fromDegrees(
                    newState.currentLng,
                    newState.currentLat,
                    0,
                    undefined,
                    newState.scratchTether[0]
                );
                Cesium.Cartesian3.fromDegrees(
                    newState.currentLng,
                    newState.currentLat,
                    newState.currentAlt,
                    undefined,
                    newState.scratchTether[1]
                );
                return newState.scratchTether;
            }, false),
            width: 1.4,
            material: new Cesium.PolylineDashMaterialProperty({
                color: Cesium.Color.fromCssColorString(droneColor).withAlpha(0.55),
                dashLength: 10,
            }),
        },
    });

    newState.droneEntity = droneEntity;
    newState.trailEntity = trailEntity;
    newState.tetherEntity = tetherEntity;
    return newState;
}
