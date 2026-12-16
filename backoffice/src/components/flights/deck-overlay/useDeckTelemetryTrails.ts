import { useEffect, useRef } from "react";
import type { Cartesian3, Entity, Viewer } from "cesium";
import { getCesium } from "@/components/map/cesiumLoader";
import { ROUTE_STYLE_TOKENS } from "@/components/map/mapTokens";
import { resolveTelemetryAlt, sampleKey } from "@/lib/telemetry/trailInterpolator";
import { isValidGeoPoint } from "@/utils";
import type { TelemetryRecord } from "@/types";
import {
    buildDeckReplayTrailCache,
    buildRemainingTrailCartesians,
    buildTrailCartesianSlice,
    mountDeckTrailEntities,
    setPolylinePositions,
    sliceReplayCachePositions,
    type DeckReplayTrailCache,
    type TrailBufferCursor,
} from "./deckReplayTrailCache";

interface UseDeckTelemetryTrailsParams {
    viewer: Viewer | null;
    isLoaded: boolean;
    cesiumRef: { current: typeof import("cesium") | null };
    flightId: string;
    visibleTrail: TelemetryRecord[];
    fullTrail?: TelemetryRecord[];
    isReplay: boolean;
    sceneRevision: number;
}

export function useDeckTelemetryTrails({
    viewer,
    isLoaded,
    cesiumRef,
    flightId,
    visibleTrail,
    fullTrail,
    isReplay,
    sceneRevision,
}: UseDeckTelemetryTrailsParams) {
    const remainingTrailEntityRef = useRef<Entity | null>(null);
    const trailEntityRef = useRef<Entity | null>(null);
    const trailTipEntityRef = useRef<Entity | null>(null);

    const flownPositionsRef = useRef<Cartesian3[]>([]);
    const remainingPositionsRef = useRef<Cartesian3[]>([]);
    const liveTipPairScratchRef = useRef<Cartesian3[]>([]);
    const liveTipScratchRef = useRef<Cartesian3 | null>(null);
    const latestSampleCartesianRef = useRef<Cartesian3 | null>(null);
    const replayCacheRef = useRef<DeckReplayTrailCache | null>(null);
    const trailCursorRef = useRef<TrailBufferCursor>({
        flightId: "",
        isReplay: false,
        sceneRevision: -1,
        firstKey: "",
        lastCommittedKey: "",
        processedCount: 0,
        lastKeptLat: Number.NaN,
        lastKeptLng: Number.NaN,
        lastKeptAlt: Number.NaN,
    });

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        let cancelled = false;

        async function mountPersistentTrailEntities() {
            const Cesium = cesiumRef.current ?? (await getCesium());
            cesiumRef.current = Cesium;
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            viewer.entities.suspendEvents();
            try {
                const mounted = mountDeckTrailEntities(Cesium, viewer, {
                    flightId,
                    isReplay,
                    flownPositionsRef,
                    remainingPositionsRef,
                    liveTipScratchRef,
                    liveTipPairScratchRef,
                    latestSampleCartesianRef,
                });
                remainingTrailEntityRef.current = mounted.remainingTrailEntity;
                trailEntityRef.current = mounted.trailEntity;
                trailTipEntityRef.current = mounted.trailTipEntity;
            } finally {
                if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
            }
            viewer.scene.requestRender();
        }

        mountPersistentTrailEntities();

        return () => {
            cancelled = true;
            if (viewer && !viewer.isDestroyed()) {
                viewer.entities.suspendEvents();
                try {
                    if (remainingTrailEntityRef.current) {
                        viewer.entities.remove(remainingTrailEntityRef.current);
                        remainingTrailEntityRef.current = null;
                    }
                    if (trailEntityRef.current) {
                        viewer.entities.remove(trailEntityRef.current);
                        trailEntityRef.current = null;
                    }
                    if (trailTipEntityRef.current) {
                        viewer.entities.remove(trailTipEntityRef.current);
                        trailTipEntityRef.current = null;
                    }
                } finally {
                    if (!viewer.isDestroyed()) viewer.entities.resumeEvents();
                }
                viewer.scene.requestRender();
            }
        };
    }, [viewer, isLoaded, cesiumRef, flightId, isReplay, sceneRevision]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;
        let cancelled = false;

        async function updateTrailBuffers() {
            const Cesium = cesiumRef.current ?? (await getCesium());
            cesiumRef.current = Cesium;
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
            const commitEnd = isReplay ? visibleTrail.length : Math.max(0, visibleTrail.length - 1);

            if (!isReplay && visibleTrail.length >= 2) {
                const latest = visibleTrail[visibleTrail.length - 1];
                if (
                    latest &&
                    typeof latest.latitude === "number" &&
                    typeof latest.longitude === "number" &&
                    isValidGeoPoint(latest.latitude, latest.longitude)
                ) {
                    const latestAlt = is3D
                        ? Math.max(2, resolveTelemetryAlt(latest, 50)) +
                          ROUTE_STYLE_TOKENS.actual.elevationOffsetM
                        : ROUTE_STYLE_TOKENS.actual.flatHeightM;
                    latestSampleCartesianRef.current = Cesium.Cartesian3.fromDegrees(
                        latest.longitude,
                        latest.latitude,
                        latestAlt
                    );
                } else {
                    latestSampleCartesianRef.current = null;
                }
            } else {
                latestSampleCartesianRef.current = null;
            }

            if (
                isReplay &&
                fullTrail &&
                fullTrail.length > 0 &&
                commitEnd <= fullTrail.length &&
                (commitEnd === 0 ||
                    (visibleTrail[0] === fullTrail[0] &&
                        visibleTrail[commitEnd - 1] === fullTrail[commitEnd - 1]))
            ) {
                let cache = replayCacheRef.current;
                if (
                    !cache ||
                    cache.flightId !== flightId ||
                    cache.sceneRevision !== sceneRevision ||
                    cache.is3D !== is3D ||
                    cache.fullTrail !== fullTrail
                ) {
                    cache = buildDeckReplayTrailCache(
                        Cesium,
                        flightId,
                        sceneRevision,
                        is3D,
                        fullTrail
                    );
                    replayCacheRef.current = cache;
                }
                const sliced = sliceReplayCachePositions(cache, commitEnd);
                flownPositionsRef.current = sliced.flown;
                remainingPositionsRef.current = sliced.remaining;
                viewer.scene.requestRender();
                return;
            }

            const firstKey = sampleKey(visibleTrail[0]);
            const cur = trailCursorRef.current;
            const canAppend =
                !isReplay &&
                cur.flightId === flightId &&
                cur.isReplay === isReplay &&
                cur.sceneRevision === sceneRevision &&
                cur.firstKey === firstKey &&
                cur.processedCount > 0 &&
                commitEnd >= cur.processedCount &&
                sampleKey(visibleTrail[cur.processedCount - 1]) === cur.lastCommittedKey;

            let liveTrailDirty = false;
            if (canAppend) {
                const pts = flownPositionsRef.current;
                const prevLen = pts.length;
                buildTrailCartesianSlice(
                    Cesium,
                    visibleTrail,
                    cur.processedCount,
                    commitEnd,
                    is3D,
                    false,
                    cur,
                    pts
                );
                cur.processedCount = commitEnd;
                cur.lastCommittedKey = commitEnd > 0 ? sampleKey(visibleTrail[commitEnd - 1]) : "";
                liveTrailDirty = pts.length !== prevLen;
            } else {
                const nextPts: Cartesian3[] = [];
                const nextCursor = {
                    lastKeptLat: Number.NaN,
                    lastKeptLng: Number.NaN,
                    lastKeptAlt: Number.NaN,
                };
                buildTrailCartesianSlice(
                    Cesium,
                    visibleTrail,
                    0,
                    commitEnd,
                    is3D,
                    isReplay,
                    nextCursor,
                    nextPts
                );
                flownPositionsRef.current = nextPts;
                trailCursorRef.current = {
                    flightId,
                    isReplay,
                    sceneRevision,
                    firstKey,
                    lastCommittedKey: commitEnd > 0 ? sampleKey(visibleTrail[commitEnd - 1]) : "",
                    processedCount: commitEnd,
                    ...nextCursor,
                };
                liveTrailDirty = true;
            }

            if (!isReplay && liveTrailDirty) {
                setPolylinePositions(Cesium, trailEntityRef.current, flownPositionsRef.current);
            }

            remainingPositionsRef.current =
                isReplay && fullTrail && fullTrail.length > visibleTrail.length
                    ? buildRemainingTrailCartesians(
                          Cesium,
                          fullTrail,
                          Math.max(0, visibleTrail.length - 1),
                          is3D
                      )
                    : [];

            viewer.scene.requestRender();
        }

        updateTrailBuffers();

        return () => {
            cancelled = true;
        };
    }, [viewer, isLoaded, cesiumRef, flightId, visibleTrail, fullTrail, isReplay, sceneRevision]);
}
