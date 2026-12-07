import type * as CesiumType from "cesium";
import type {
    Cartesian3,
    Entity,
    EntityCollection,
    Material,
    Polyline,
    PolylineCollection,
    Viewer,
} from "cesium";
import type { Flight, TelemetryRecord } from "@/types";
import { isValidGeoPoint } from "@/utils";
import { createTacticalLabel } from "../../mapLabels";
import { computeScreenHeadingRotation } from "../../cesiumUtils";
import { ROUTE_STYLE_TOKENS } from "../../mapTokens";
import { setLiveInterpolatedPosition } from "../../livePositionRegistry";
import { syncDynamicTrackPolylines, syncTrackEcefPositions } from "./interpolationLoop";
import {
    DEFAULT_INTERP_MS,
    MAX_TRAIL_POINTS,
    MIN_TRAIL_STEP_M,
    TRAIL_COMPACT_TARGET,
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

interface RdpSegment {
    start: number;
    end: number;
    splitIdx: number;
    maxDistSq: number;
}

function sampleDistanceMeters(a: TrailSample, b: TrailSample): number {
    const cosLat = Math.cos(((a.lat + b.lat) * 0.5 * Math.PI) / 180);
    return (
        Math.hypot((b.lat - a.lat) * 111320, (b.lng - a.lng) * 111320 * cosLat) +
        Math.abs(b.alt - a.alt)
    );
}

function heapPush(heap: RdpSegment[], item: RdpSegment): void {
    let idx = heap.length;
    heap.push(item);
    while (idx > 0) {
        const parent = (idx - 1) >> 1;
        if (heap[parent].maxDistSq >= item.maxDistSq) break;
        heap[idx] = heap[parent];
        idx = parent;
    }
    heap[idx] = item;
}

function heapPop(heap: RdpSegment[]): RdpSegment | undefined {
    if (heap.length === 0) return undefined;
    const top = heap[0];
    const last = heap.pop()!;
    if (heap.length > 0) {
        let idx = 0;
        const len = heap.length;
        while (true) {
            const left = (idx << 1) + 1;
            if (left >= len) break;
            const right = left + 1;
            let best = left;
            if (right < len && heap[right].maxDistSq > heap[left].maxDistSq) {
                best = right;
            }
            if (heap[best].maxDistSq <= last.maxDistSq) break;
            heap[idx] = heap[best];
            idx = best;
        }
        heap[idx] = last;
    }
    return top;
}

// Hysteresis-banded 3D Ramer-Douglas-Peucker compaction: only triggers at maxPoints
// and compacts the older prefix down to ~75% target budget while strictly pinning
// index 0 (takeoff origin) and preserving the full-fidelity recent tail.
export function thinTrailPreservingOrigin(
    samples: readonly TrailSample[],
    maxPoints: number = MAX_TRAIL_POINTS
): TrailSample[] {
    if (samples.length < maxPoints) {
        return samples.slice();
    }
    if (maxPoints <= 1) {
        return samples.length > 0 ? [samples[0]] : [];
    }
    if (maxPoints === 2) {
        return [samples[0], samples[samples.length - 1]];
    }

    const targetPoints =
        maxPoints === MAX_TRAIL_POINTS
            ? TRAIL_COMPACT_TARGET
            : Math.max(2, Math.floor(maxPoints * 0.75));
    if (samples.length <= targetPoints) {
        return samples.slice();
    }

    const recentTailCount = Math.min(
        samples.length - 2,
        Math.max(1, Math.floor(targetPoints * 0.45))
    );
    const tailStart = samples.length - 1 - recentTailCount;
    const olderBudget = Math.max(2, targetPoints - recentTailCount);
    const olderCount = tailStart + 1;

    if (olderCount <= olderBudget) {
        return samples.slice();
    }

    const originLat = samples[0].lat;
    const originLng = samples[0].lng;
    const originAlt = samples[0].alt;
    const metersPerDegLng = 111320 * Math.cos((originLat * Math.PI) / 180);

    const xs = new Float64Array(olderCount);
    const ys = new Float64Array(olderCount);
    const zs = new Float64Array(olderCount);
    for (let i = 0; i < olderCount; i++) {
        const s = samples[i];
        xs[i] = (s.lng - originLng) * metersPerDegLng;
        ys[i] = (s.lat - originLat) * 111320;
        zs[i] = s.alt - originAlt;
    }

    const findMaxDeviation = (start: number, end: number): RdpSegment | null => {
        if (end - start <= 1) return null;
        const ax = xs[start];
        const ay = ys[start];
        const az = zs[start];
        const abx = xs[end] - ax;
        const aby = ys[end] - ay;
        const abz = zs[end] - az;
        const abLenSq = abx * abx + aby * aby + abz * abz;

        let maxDistSq = -1;
        let splitIdx = start + 1;
        for (let i = start + 1; i < end; i++) {
            const apx = xs[i] - ax;
            const apy = ys[i] - ay;
            const apz = zs[i] - az;
            let distSq: number;
            if (abLenSq <= 1e-9) {
                distSq = apx * apx + apy * apy + apz * apz;
            } else {
                const t = Math.min(1, Math.max(0, (apx * abx + apy * aby + apz * abz) / abLenSq));
                const dx = apx - t * abx;
                const dy = apy - t * aby;
                const dz = apz - t * abz;
                distSq = dx * dx + dy * dy + dz * dz;
            }
            if (distSq > maxDistSq) {
                maxDistSq = distSq;
                splitIdx = i;
            }
        }
        return { start, end, splitIdx, maxDistSq };
    };

    const keep = new Uint8Array(olderCount);
    keep[0] = 1;
    keep[tailStart] = 1;
    let keptCount = 2;

    const heap: RdpSegment[] = [];
    const root = findMaxDeviation(0, tailStart);
    if (root && root.maxDistSq > 1e-6) {
        heapPush(heap, root);
    }

    while (keptCount < olderBudget && heap.length > 0) {
        const seg = heapPop(heap)!;
        if (seg.maxDistSq <= 1e-6) break;
        keep[seg.splitIdx] = 1;
        keptCount++;

        const leftSeg = findMaxDeviation(seg.start, seg.splitIdx);
        if (leftSeg && leftSeg.maxDistSq > 1e-6) {
            heapPush(heap, leftSeg);
        }
        const rightSeg = findMaxDeviation(seg.splitIdx, seg.end);
        if (rightSeg && rightSeg.maxDistSq > 1e-6) {
            heapPush(heap, rightSeg);
        }
    }

    const thinned: TrailSample[] = [];
    for (let i = 0; i < olderCount; i++) {
        if (keep[i] === 1) {
            thinned.push(samples[i]);
        }
    }
    for (let i = tailStart + 1; i < samples.length; i++) {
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
                    typeof recAlt === "number" && Number.isFinite(recAlt)
                        ? Math.max(0, recAlt)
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

// Polyline._destroy() destroys its own Material, so each Polyline needs a fresh instance.
export function createTrailMaterial(
    Cesium: typeof CesiumType,
    colorHex: string,
    outlineColorHex: string,
    selected: boolean
): Material {
    const actual = ROUTE_STYLE_TOKENS.actual;
    return Cesium.Material.fromType(Cesium.Material.PolylineOutlineType, {
        color: Cesium.Color.fromCssColorString(colorHex).withAlpha(
            selected ? actual.alpha.selected : actual.alpha.default
        ),
        outlineColor: Cesium.Color.fromCssColorString(outlineColorHex).withAlpha(
            actual.outlineAlpha
        ),
        outlineWidth: actual.outlineWidth,
    });
}

export function createTetherMaterial(Cesium: typeof CesiumType, colorHex: string): Material {
    return Cesium.Material.fromType(Cesium.Material.PolylineDashType, {
        color: Cesium.Color.fromCssColorString(colorHex).withAlpha(0.55),
        dashLength: 10,
    });
}

// Initialize hidden 2-point polylines with two distinct points so toggling show never
// changes vertex count (which would mark POSITION_SIZE_INDEX dirty and reallocate VAOs).
function makeInitialDistinctPair(Cesium: typeof CesiumType, basePos: Cartesian3): Cartesian3[] {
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
    selected: boolean
): { trailPolyline: Polyline; trailTipPolyline: Polyline } {
    const is3D = !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    stateRef.cachedTrailCartesians = buildTrailCartesians(Cesium, stateRef.trail, is3D);
    stateRef.cachedTrailIs3D = is3D;
    const width = selected
        ? ROUTE_STYLE_TOKENS.actual.width.selected
        : ROUTE_STYLE_TOKENS.actual.width.default;
    const hasStaticTrail = stateRef.cachedTrailCartesians.length >= 2;
    const trailPolyline = trailCollection.add({
        positions: hasStaticTrail
            ? stateRef.cachedTrailCartesians.slice()
            : makeInitialDistinctPair(Cesium, stateRef.cachedTrailTipPos),
        width,
        material: createTrailMaterial(Cesium, colorHex, outlineColorHex, selected),
        show: hasStaticTrail,
    });
    const trailTipPolyline = dynamicLineCollection.add({
        positions: makeInitialDistinctPair(Cesium, stateRef.cachedTrailTipPos),
        width,
        material: createTrailMaterial(Cesium, colorHex, outlineColorHex, selected),
        show: false,
    });
    return { trailPolyline, trailTipPolyline };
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
        lastMaxDistance: maxDistance,
        lastLabelAccent: labelAccentColor,
        lastLabelText: labelText,
        lastShowFullLabel: showFullLabel,
    };

    syncTrackEcefPositions(Cesium, newState, is3D);
    setLiveInterpolatedPosition(flight.id, droneLng, droneLat, droneAlt, droneHeading);

    const dynamicPos = new Cesium.CallbackPositionProperty(() => newState.cachedWorldPos, false);

    const dynamicRotation = new Cesium.CallbackProperty(() => {
        if (viewer.isDestroyed()) return 0;
        return computeScreenHeadingRotation(
            Cesium,
            viewer,
            newState.cachedWorldPos,
            newState.currentHeading
        );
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

    const trailPolylines = showTrail
        ? createTrailPolylines(
              Cesium,
              viewer,
              trailCollection,
              dynamicLineCollection,
              newState,
              trailColor,
              trailOutlineColor,
              isSelected
          )
        : null;

    const tetherPolyline = dynamicLineCollection.add({
        positions: makeInitialDistinctPair(Cesium, cachedWorldPos),
        width: 1.4,
        material: createTetherMaterial(Cesium, droneColor),
        show: false,
    });

    newState.droneEntity = droneEntity;
    newState.trailPolyline = trailPolylines?.trailPolyline ?? null;
    newState.trailTipPolyline = trailPolylines?.trailTipPolyline ?? null;
    newState.tetherPolyline = tetherPolyline;
    syncDynamicTrackPolylines(Cesium, newState, is3D);
    return newState;
}
