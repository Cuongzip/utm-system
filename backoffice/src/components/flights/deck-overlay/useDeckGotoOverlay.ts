"use client";

import { useEffect, useRef } from "react";
import type { Cartesian2, Cartesian3, Entity, ScreenSpaceEventHandler, Viewer } from "cesium";
import { getCesium } from "@/components/map/cesiumLoader";
import { getTargetPinIconUri } from "@/components/map/mapIcons";
import { createTacticalLabel } from "@/components/map/mapLabels";
import { getLiveInterpolatedPosition } from "@/components/map/livePositionRegistry";
import { ROUTE_STYLE_TOKENS } from "@/components/map/mapTokens";
import { setViewerCanvasCursor } from "@/components/map/cesiumUtils";
import { isValidGeoPoint } from "@/utils";
import type { TelemetryRecord } from "@/types";

const EMPTY_POSITIONS: Cartesian3[] = [];

interface CachedCorridor {
    coords: [number, number, number][];
    cartesians: Cartesian3[];
    is3D: boolean;
}

function buildCorridorCartesians(
    Cesium: typeof import("cesium"),
    coords: readonly [number, number, number][],
    is3D: boolean
): Cartesian3[] {
    const flat = new Array<number>(coords.length * 3);
    for (let i = 0; i < coords.length; i++) {
        const wp = coords[i];
        const base = i * 3;
        flat[base] = wp[0];
        flat[base + 1] = wp[1];
        flat[base + 2] = is3D ? Math.max(0.5, wp[2]) : 8;
    }
    return Cesium.Cartesian3.fromDegreesArrayHeights(flat);
}

export interface GotoDraftTarget {
    latitude: number;
    longitude: number;
    altitude: number;
    label?: string;
}

interface UseDeckGotoOverlayParams {
    viewer: Viewer | null;
    isLoaded: boolean;
    cesiumRef: { current: typeof import("cesium") | null };
    flightId: string;
    visibleTrail: TelemetryRecord[];
    gotoPickMode: boolean;
    gotoDraft: GotoDraftTarget | null;
    activeC2Target: GotoDraftTarget | null;
    contingencyRouteCoords?: [number, number, number][] | null;
    onPickGotoCoordinate?: (latitude: number, longitude: number) => void;
    sceneRevision: number;
}

function findNearestSegmentIndex(
    coords: readonly [number, number, number][],
    lat: number,
    lng: number
): number {
    const cosLat = Math.max(1e-6, Math.cos((lat * Math.PI) / 180));
    let bestIdx = 0;
    let bestDistSq = Number.POSITIVE_INFINITY;
    for (let i = 0; i < coords.length - 1; i++) {
        const a = coords[i];
        const b = coords[i + 1];
        const ax = (a[0] - lng) * 111320 * cosLat;
        const ay = (a[1] - lat) * 111320;
        const bx = (b[0] - lng) * 111320 * cosLat;
        const by = (b[1] - lat) * 111320;
        const dx = bx - ax;
        const dy = by - ay;
        const lenSq = dx * dx + dy * dy;
        if (lenSq < 1) continue;
        const t = Math.max(0, Math.min(1, (-ax * dx + -ay * dy) / lenSq));
        const px = ax + t * dx;
        const py = ay + t * dy;
        const distSq = px * px + py * py;
        if (distSq < bestDistSq) {
            bestDistSq = distSq;
            bestIdx = i;
        }
    }
    return bestIdx;
}

export function useDeckGotoOverlay({
    viewer,
    isLoaded,
    cesiumRef,
    flightId,
    visibleTrail,
    gotoPickMode,
    gotoDraft,
    activeC2Target,
    contingencyRouteCoords = null,
    onPickGotoCoordinate,
    sceneRevision,
}: UseDeckGotoOverlayParams) {
    const gotoPinEntityRef = useRef<Entity | null>(null);
    const gotoTetherEntityRef = useRef<Entity | null>(null);
    const gotoVectorEntityRef = useRef<Entity | null>(null);
    const gotoStartScratchRef = useRef<Cartesian3 | null>(null);
    const gotoVectorScratchRef = useRef<Cartesian3[]>([]);
    const latestSampleRef = useRef<TelemetryRecord | null>(null);
    const corridorRef = useRef<[number, number, number][] | null>(null);
    const corridorCacheRef = useRef<CachedCorridor | null>(null);
    const didSetCursorRef = useRef(false);
    const onPickRef = useRef(onPickGotoCoordinate);

    const activeCorridor =
        !gotoDraft && contingencyRouteCoords && contingencyRouteCoords.length >= 2
            ? contingencyRouteCoords
            : null;

    useEffect(() => {
        corridorRef.current = activeCorridor;
        const Cesium = cesiumRef.current;
        if (activeCorridor && Cesium && viewer && !viewer.isDestroyed()) {
            const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
            corridorCacheRef.current = {
                coords: activeCorridor,
                cartesians: buildCorridorCartesians(Cesium, activeCorridor, is3D),
                is3D,
            };
        } else {
            corridorCacheRef.current = null;
        }
        if (viewer && !viewer.isDestroyed()) {
            viewer.scene.requestRender();
        }
    }, [activeCorridor, viewer, cesiumRef, sceneRevision]);

    useEffect(() => {
        onPickRef.current = onPickGotoCoordinate;
    }, [onPickGotoCoordinate]);

    useEffect(() => {
        latestSampleRef.current =
            visibleTrail.length > 0 ? (visibleTrail[visibleTrail.length - 1] ?? null) : null;
    }, [visibleTrail]);

    const targetPin = gotoDraft ?? activeC2Target;
    const hasValidTargetPin = Boolean(
        targetPin && isValidGeoPoint(targetPin.latitude, targetPin.longitude)
    );
    const targetLat = hasValidTargetPin ? targetPin!.latitude : Number.NaN;
    const targetLng = hasValidTargetPin ? targetPin!.longitude : Number.NaN;
    const targetAltInput = hasValidTargetPin ? (targetPin!.altitude ?? 60) : Number.NaN;
    const targetPinLabel = hasValidTargetPin
        ? (targetPin!.label ?? `GOTO • ${Math.round(targetAltInput)}m`)
        : "";

    // Mount GOTO pin, vertical tether, and live-tracking vector ONLY when the GOTO target
    // itself changes; never rebuilt per telemetry packet.
    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;

        async function syncGotoEntities() {
            const Cesium = cesiumRef.current ?? (await getCesium());
            cesiumRef.current = Cesium;
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            viewer.entities.suspendEvents();
            try {
                if (gotoPinEntityRef.current) {
                    viewer.entities.remove(gotoPinEntityRef.current);
                    gotoPinEntityRef.current = null;
                }
                if (gotoTetherEntityRef.current) {
                    viewer.entities.remove(gotoTetherEntityRef.current);
                    gotoTetherEntityRef.current = null;
                }
                if (gotoVectorEntityRef.current) {
                    viewer.entities.remove(gotoVectorEntityRef.current);
                    gotoVectorEntityRef.current = null;
                }

                if (!hasValidTargetPin) {
                    return;
                }

                const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
                const alt = is3D ? Math.max(5, targetAltInput) : 8;
                const targetPos = Cesium.Cartesian3.fromDegrees(targetLng, targetLat, alt);

                if (!gotoStartScratchRef.current) {
                    gotoStartScratchRef.current = new Cesium.Cartesian3();
                }

                const gotoTokens = ROUTE_STYLE_TOKENS.goto;
                gotoTetherEntityRef.current = viewer.entities.add({
                    id: `deck-goto-tether-${flightId}`,
                    polyline: {
                        positions: [
                            Cesium.Cartesian3.fromDegrees(targetLng, targetLat, 0),
                            targetPos,
                        ],
                        width: 1.8,
                        arcType: Cesium.ArcType.NONE,
                        material: new Cesium.PolylineDashMaterialProperty({
                            color: Cesium.Color.fromCssColorString(gotoTokens.color).withAlpha(0.9),
                            dashLength: 10,
                        }),
                    },
                });

                gotoVectorEntityRef.current = viewer.entities.add({
                    id: `deck-goto-vector-${flightId}`,
                    polyline: {
                        positions: new Cesium.CallbackProperty(() => {
                            const live = getLiveInterpolatedPosition(flightId);
                            let srcLng: number | undefined;
                            let srcLat: number | undefined;
                            let srcAlt: number;

                            if (live) {
                                srcLng = live.lng;
                                srcLat = live.lat;
                                srcAlt = is3D ? Math.max(2, live.alt) : 8;
                            } else {
                                const fallback = latestSampleRef.current;
                                if (
                                    fallback &&
                                    typeof fallback.latitude === "number" &&
                                    typeof fallback.longitude === "number" &&
                                    isValidGeoPoint(fallback.latitude, fallback.longitude)
                                ) {
                                    srcLng = fallback.longitude;
                                    srcLat = fallback.latitude;
                                    srcAlt = is3D
                                        ? Math.max(
                                              2,
                                              fallback.altitudeAgl ?? fallback.altitude ?? alt
                                          )
                                        : 8;
                                } else {
                                    return EMPTY_POSITIONS;
                                }
                            }

                            const start = Cesium.Cartesian3.fromDegrees(
                                srcLng,
                                srcLat,
                                srcAlt,
                                undefined,
                                gotoStartScratchRef.current ?? undefined
                            );
                            const corridor = corridorRef.current;
                            if (corridor && corridor.length >= 2) {
                                let cache = corridorCacheRef.current;
                                if (!cache || cache.coords !== corridor || cache.is3D !== is3D) {
                                    cache = {
                                        coords: corridor,
                                        cartesians: buildCorridorCartesians(Cesium, corridor, is3D),
                                        is3D,
                                    };
                                    corridorCacheRef.current = cache;
                                }
                                const segIdx = findNearestSegmentIndex(corridor, srcLat, srcLng);
                                const remaining = cache.cartesians.length - (segIdx + 1);
                                if (remaining >= 1) {
                                    const pts = gotoVectorScratchRef.current;
                                    pts.length = remaining + 1;
                                    pts[0] = start;
                                    for (let k = 0; k < remaining; k++) {
                                        pts[k + 1] = cache.cartesians[segIdx + 1 + k];
                                    }
                                    return pts;
                                }
                            }
                            const pair = gotoVectorScratchRef.current;
                            pair.length = 2;
                            pair[0] = start;
                            pair[1] = targetPos;
                            return pair;
                        }, false),
                        width: gotoTokens.width,
                        arcType: Cesium.ArcType.NONE,
                        material: new Cesium.PolylineDashMaterialProperty({
                            color: Cesium.Color.fromCssColorString(gotoTokens.color).withAlpha(
                                gotoTokens.alpha
                            ),
                            dashLength: gotoTokens.dashLength,
                            dashPattern: gotoTokens.dashPattern,
                        }),
                        clampToGround: false,
                    },
                });

                gotoPinEntityRef.current = viewer.entities.add({
                    id: `deck-goto-pin-${flightId}`,
                    position: targetPos,
                    billboard: {
                        image: getTargetPinIconUri(gotoTokens.color),
                        width: 30,
                        height: 30,
                        eyeOffset: new Cesium.Cartesian3(0, 0, -30),
                        disableDepthTestDistance: Number.POSITIVE_INFINITY,
                    },
                    label: createTacticalLabel(Cesium, {
                        text: targetPinLabel,
                        isSelected: true,
                        variant: "aircraft",
                        accentColor: gotoTokens.color,
                        pixelOffset: new Cesium.Cartesian2(0, -22),
                        eyeOffset: new Cesium.Cartesian3(0, 0, -30),
                        maxDistance: 250000,
                    }),
                });
            } finally {
                if (!viewer.isDestroyed()) {
                    viewer.entities.resumeEvents();
                }
            }

            viewer.scene.requestRender();
        }

        syncGotoEntities();

        return () => {
            cancelled = true;
            if (viewer && !viewer.isDestroyed()) {
                viewer.entities.suspendEvents();
                try {
                    if (gotoPinEntityRef.current) {
                        viewer.entities.remove(gotoPinEntityRef.current);
                        gotoPinEntityRef.current = null;
                    }
                    if (gotoTetherEntityRef.current) {
                        viewer.entities.remove(gotoTetherEntityRef.current);
                        gotoTetherEntityRef.current = null;
                    }
                    if (gotoVectorEntityRef.current) {
                        viewer.entities.remove(gotoVectorEntityRef.current);
                        gotoVectorEntityRef.current = null;
                    }
                } finally {
                    if (!viewer.isDestroyed()) {
                        viewer.entities.resumeEvents();
                    }
                }
                viewer.scene.requestRender();
            }
        };
    }, [
        viewer,
        isLoaded,
        cesiumRef,
        flightId,
        hasValidTargetPin,
        targetLat,
        targetLng,
        targetAltInput,
        targetPinLabel,
        sceneRevision,
    ]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed() || !gotoPickMode) {
            if (didSetCursorRef.current) {
                didSetCursorRef.current = false;
                setViewerCanvasCursor(viewer, "default");
            }
            return;
        }

        let cancelled = false;
        let handler: ScreenSpaceEventHandler | null = null;
        didSetCursorRef.current = true;
        setViewerCanvasCursor(viewer, "crosshair");

        async function attachPicker() {
            const Cesium = cesiumRef.current ?? (await getCesium());
            cesiumRef.current = Cesium;
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            handler = new Cesium.ScreenSpaceEventHandler(viewer.scene.canvas);
            handler.setInputAction((movement: { position: Cartesian2 }) => {
                if (!viewer || viewer.isDestroyed()) return;
                const picked =
                    viewer.scene.pickPosition(movement.position) ??
                    viewer.camera.pickEllipsoid(movement.position, viewer.scene.globe.ellipsoid);
                if (!picked) return;

                const carto = Cesium.Cartographic.fromCartesian(picked);
                const lat = Number(Cesium.Math.toDegrees(carto.latitude).toFixed(6));
                const lng = Number(Cesium.Math.toDegrees(carto.longitude).toFixed(6));
                if (isValidGeoPoint(lat, lng)) {
                    onPickRef.current?.(lat, lng);
                }
            }, Cesium.ScreenSpaceEventType.LEFT_CLICK);
        }

        attachPicker();

        return () => {
            cancelled = true;
            if (handler) {
                handler.destroy();
                handler = null;
            }
            if (didSetCursorRef.current) {
                didSetCursorRef.current = false;
                setViewerCanvasCursor(viewer, "default");
            }
        };
    }, [viewer, isLoaded, cesiumRef, gotoPickMode]);
}
