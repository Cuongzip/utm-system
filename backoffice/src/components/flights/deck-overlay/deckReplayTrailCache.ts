import type * as CesiumType from "cesium";
import type { Cartesian3, Entity, Viewer } from "cesium";
import { getLiveInterpolatedPosition } from "@/components/map/livePositionRegistry";
import { ROUTE_STYLE_TOKENS } from "@/components/map/mapTokens";
import { MIN_TRAIL_STEP_M, resolveTelemetryAlt } from "@/lib/telemetry/trailInterpolator";
import { isValidGeoPoint } from "@/utils";
import type { TelemetryRecord } from "@/types";

export const EMPTY_POSITIONS: Cartesian3[] = [];

export function mountDeckTrailEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    params: {
        flightId: string;
        isReplay: boolean;
        flownPositionsRef: { current: Cartesian3[] };
        remainingPositionsRef: { current: Cartesian3[] };
        liveTipScratchRef: { current: Cartesian3 | null };
        liveTipPairScratchRef: { current: Cartesian3[] };
        latestSampleCartesianRef: { current: Cartesian3 | null };
    }
): {
    remainingTrailEntity: Entity | null;
    trailEntity: Entity;
    trailTipEntity: Entity | null;
} {
    const {
        flightId,
        isReplay,
        flownPositionsRef,
        remainingPositionsRef,
        liveTipScratchRef,
        liveTipPairScratchRef,
        latestSampleCartesianRef,
    } = params;
    const arcType = Cesium.ArcType.NONE;
    const actualTokens = ROUTE_STYLE_TOKENS.actual;
    const remainingTokens = ROUTE_STYLE_TOKENS.replayRemaining;
    const trailHex = isReplay ? actualTokens.replayColor : actualTokens.liveColor;
    const outlineHex = isReplay ? actualTokens.replayOutlineColor : actualTokens.liveOutlineColor;
    if (!liveTipScratchRef.current) liveTipScratchRef.current = new Cesium.Cartesian3();
    const trailMaterial = new Cesium.PolylineOutlineMaterialProperty({
        color: Cesium.Color.fromCssColorString(trailHex).withAlpha(
            isReplay ? actualTokens.alpha.replay : actualTokens.alpha.selected
        ),
        outlineColor: Cesium.Color.fromCssColorString(outlineHex).withAlpha(
            actualTokens.outlineAlpha
        ),
        outlineWidth: actualTokens.outlineWidth,
    });

    if (isReplay) {
        const remainingTrailEntity = viewer.entities.add({
            id: `deck-remaining-trail-${flightId}`,
            polyline: {
                positions: new Cesium.CallbackProperty(() => {
                    const pts = remainingPositionsRef.current;
                    return pts.length >= 2 ? pts : EMPTY_POSITIONS;
                }, false),
                width: remainingTokens.width,
                arcType,
                material: new Cesium.PolylineDashMaterialProperty({
                    color: Cesium.Color.fromCssColorString(remainingTokens.color).withAlpha(
                        remainingTokens.alpha
                    ),
                    dashLength: remainingTokens.dashLength,
                    dashPattern: remainingTokens.dashPattern,
                }),
                clampToGround: false,
            },
        });
        const trailEntity = viewer.entities.add({
            id: `deck-history-trail-${flightId}`,
            polyline: {
                positions: new Cesium.CallbackProperty(() => {
                    const base = flownPositionsRef.current;
                    return base.length >= 2 ? base : EMPTY_POSITIONS;
                }, false),
                width: actualTokens.width.replay,
                arcType,
                material: trailMaterial,
                clampToGround: false,
            },
        });
        return { remainingTrailEntity, trailEntity, trailTipEntity: null };
    }

    const trailEntity = viewer.entities.add({
        id: `deck-history-trail-${flightId}`,
        polyline: {
            positions: new Cesium.ConstantProperty(
                flownPositionsRef.current.length >= 2
                    ? flownPositionsRef.current.slice()
                    : EMPTY_POSITIONS
            ),
            width: actualTokens.width.selected,
            arcType,
            material: trailMaterial,
            clampToGround: false,
        },
    });
    const trailTipEntity = viewer.entities.add({
        id: `deck-history-trail-tip-${flightId}`,
        polyline: {
            positions: new Cesium.CallbackProperty(() => {
                const base = flownPositionsRef.current;
                if (base.length === 0) return EMPTY_POSITIONS;
                const live = getLiveInterpolatedPosition(flightId);
                let tip: Cartesian3 | null = null;
                if (live) {
                    const tipAlt =
                        !viewer.isDestroyed() && viewer.scene.mode === Cesium.SceneMode.SCENE3D
                            ? Math.max(2, live.alt) + actualTokens.elevationOffsetM
                            : actualTokens.flatHeightM;
                    tip = Cesium.Cartesian3.fromDegrees(
                        live.lng,
                        live.lat,
                        tipAlt,
                        undefined,
                        liveTipScratchRef.current ?? undefined
                    );
                } else {
                    tip = latestSampleCartesianRef.current;
                }
                if (!tip) return EMPTY_POSITIONS;
                const tail = base[base.length - 1];
                if (Cesium.Cartesian3.equalsEpsilon(tail, tip, 0, 0.05)) return EMPTY_POSITIONS;
                const pair = liveTipPairScratchRef.current;
                pair.length = 2;
                pair[0] = tail;
                pair[1] = tip;
                return pair;
            }, false),
            width: actualTokens.width.selected,
            arcType,
            material: trailMaterial,
            clampToGround: false,
        },
    });
    return { remainingTrailEntity: null, trailEntity, trailTipEntity };
}

export interface DeckReplayTrailCache {
    flightId: string;
    sceneRevision: number;
    is3D: boolean;
    fullTrail: TelemetryRecord[];
    allFlown: Array<Cartesian3 | null>;
    keptFlown: Cartesian3[];
    keptFlownCountBySrcIdx: number[];
    keptFlownLastSrcIdx: number[];
    allRemaining: Cartesian3[];
    remainingOffsetBySrcIdx: number[];
}

export interface TrailBufferCursor {
    flightId: string;
    isReplay: boolean;
    sceneRevision: number;
    firstKey: string;
    lastCommittedKey: string;
    processedCount: number;
    lastKeptLat: number;
    lastKeptLng: number;
    lastKeptAlt: number;
}

export function buildDeckReplayTrailCache(
    Cesium: typeof CesiumType,
    flightId: string,
    sceneRevision: number,
    is3D: boolean,
    fullTrail: TelemetryRecord[]
): DeckReplayTrailCache {
    const len = fullTrail.length;
    const allFlown = new Array<Cartesian3 | null>(len);
    const keptFlown: Cartesian3[] = [];
    const keptFlownCountBySrcIdx = new Array<number>(len + 1);
    const keptFlownLastSrcIdx: number[] = [];
    const allRemaining: Cartesian3[] = [];
    const remainingOffsetBySrcIdx = new Array<number>(len + 1);
    let lastLat = Number.NaN;
    let lastLng = Number.NaN;
    let lastAlt = Number.NaN;
    keptFlownCountBySrcIdx[0] = 0;

    for (let i = 0; i < len; i++) {
        remainingOffsetBySrcIdx[i] = allRemaining.length;
        const rec = fullTrail[i];
        if (
            rec &&
            typeof rec.latitude === "number" &&
            typeof rec.longitude === "number" &&
            isValidGeoPoint(rec.latitude, rec.longitude)
        ) {
            const rawAlt = Math.max(2, resolveTelemetryAlt(rec, 50));
            const flownAlt = is3D
                ? rawAlt + ROUTE_STYLE_TOKENS.actual.elevationOffsetM
                : ROUTE_STYLE_TOKENS.actual.flatHeightM;
            const pt = Cesium.Cartesian3.fromDegrees(rec.longitude, rec.latitude, flownAlt);
            allFlown[i] = pt;
            const keep =
                !Number.isFinite(lastLat) ||
                Math.hypot((rec.latitude - lastLat) * 111320, (rec.longitude - lastLng) * 111320) +
                    Math.abs(flownAlt - lastAlt) >=
                    MIN_TRAIL_STEP_M;
            if (keep) {
                keptFlown.push(pt);
                keptFlownLastSrcIdx.push(i);
                lastLat = rec.latitude;
                lastLng = rec.longitude;
                lastAlt = flownAlt;
            }
            allRemaining.push(
                Cesium.Cartesian3.fromDegrees(rec.longitude, rec.latitude, is3D ? rawAlt : 5.5)
            );
        } else {
            allFlown[i] = null;
        }
        keptFlownCountBySrcIdx[i + 1] = keptFlown.length;
    }
    remainingOffsetBySrcIdx[len] = allRemaining.length;

    return {
        flightId,
        sceneRevision,
        is3D,
        fullTrail,
        allFlown,
        keptFlown,
        keptFlownCountBySrcIdx,
        keptFlownLastSrcIdx,
        allRemaining,
        remainingOffsetBySrcIdx,
    };
}

export function sliceReplayCachePositions(
    cache: DeckReplayTrailCache,
    commitEnd: number
): { flown: Cartesian3[]; remaining: Cartesian3[] } {
    const keptCount = cache.keptFlownCountBySrcIdx[commitEnd];
    const flown = cache.keptFlown.slice(0, keptCount);
    const lastIdx = commitEnd - 1;
    if (lastIdx >= 0) {
        const endPt = cache.allFlown[lastIdx];
        const lastKeptSrc = keptCount > 0 ? cache.keptFlownLastSrcIdx[keptCount - 1] : -1;
        if (endPt && lastKeptSrc !== lastIdx) {
            flown.push(endPt);
        }
    }
    const remaining =
        cache.fullTrail.length > commitEnd
            ? cache.allRemaining.slice(cache.remainingOffsetBySrcIdx[Math.max(0, commitEnd - 1)])
            : [];
    return { flown, remaining };
}

export function buildTrailCartesianSlice(
    Cesium: typeof CesiumType,
    records: readonly TelemetryRecord[],
    startIdx: number,
    endIdx: number,
    is3D: boolean,
    isReplay: boolean,
    cursor: { lastKeptLat: number; lastKeptLng: number; lastKeptAlt: number },
    out: Cartesian3[]
): void {
    for (let i = startIdx; i < endIdx; i++) {
        const s = records[i];
        if (
            typeof s.latitude !== "number" ||
            typeof s.longitude !== "number" ||
            !isValidGeoPoint(s.latitude, s.longitude)
        ) {
            continue;
        }
        const alt = is3D
            ? Math.max(2, resolveTelemetryAlt(s, 50)) + ROUTE_STYLE_TOKENS.actual.elevationOffsetM
            : ROUTE_STYLE_TOKENS.actual.flatHeightM;
        const isReplayEnd = isReplay && i === endIdx - 1;
        if (!isReplayEnd && Number.isFinite(cursor.lastKeptLat)) {
            const distM =
                Math.hypot(
                    (s.latitude - cursor.lastKeptLat) * 111320,
                    (s.longitude - cursor.lastKeptLng) * 111320
                ) + Math.abs(alt - cursor.lastKeptAlt);
            if (distM < MIN_TRAIL_STEP_M) continue;
        }
        out.push(Cesium.Cartesian3.fromDegrees(s.longitude, s.latitude, alt));
        cursor.lastKeptLat = s.latitude;
        cursor.lastKeptLng = s.longitude;
        cursor.lastKeptAlt = alt;
    }
}

export function buildRemainingTrailCartesians(
    Cesium: typeof CesiumType,
    fullTrail: readonly TelemetryRecord[],
    startIdx: number,
    is3D: boolean
): Cartesian3[] {
    const nextRemaining: Cartesian3[] = [];
    for (let i = startIdx; i < fullTrail.length; i++) {
        const s = fullTrail[i];
        if (
            typeof s.latitude !== "number" ||
            typeof s.longitude !== "number" ||
            !isValidGeoPoint(s.latitude, s.longitude)
        ) {
            continue;
        }
        nextRemaining.push(
            Cesium.Cartesian3.fromDegrees(
                s.longitude,
                s.latitude,
                is3D ? Math.max(2, resolveTelemetryAlt(s, 50)) : 5.5
            )
        );
    }
    return nextRemaining;
}

export function setPolylinePositions(
    Cesium: typeof CesiumType,
    entity: Entity | null,
    positions: Cartesian3[]
): void {
    const polyline = entity?.polyline;
    if (!polyline) return;
    const next = positions.length >= 2 ? positions.slice() : EMPTY_POSITIONS;
    if (polyline.positions instanceof Cesium.ConstantProperty) {
        polyline.positions.setValue(next);
    } else {
        polyline.positions = new Cesium.ConstantProperty(next);
    }
}
