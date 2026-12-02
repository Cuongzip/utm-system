"use client";

import { useEffect, useRef } from "react";
import type { Entity } from "cesium";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { useSceneMorphRevision } from "../useSceneMorphRevision";
import { getDroneIconUri, getConflictMarkerUri } from "../mapIcons";
import { createTacticalLabel } from "../mapLabels";
import { ROUTE_STYLE_TOKENS } from "../mapTokens";
import { resolveFlightColor, stripFlightPrefix, type FlightColorPair } from "../flightPalette";
import { getLiveInterpolatedPosition } from "../livePositionRegistry";
import {
    addAltitudeDropLine,
    buildClosedRingCartesian,
    generateGeodesicCircleRing,
} from "../cesiumOutlineUtils";
import type { ForesightPrediction } from "@/types";

interface ForesightLayerProps {
    prediction: ForesightPrediction | null;
    simulatedPrediction: ForesightPrediction | null;
    frameIndex: number;
    selectedConflictId?: string | null;
    flightColorMap?: ReadonlyMap<string, FlightColorPair>;
    previewTargetObjectId?: string | null;
    hideGhostAtZero?: boolean;
}

interface ForecastSample {
    lon: number;
    lat: number;
    alt: number;
    tSec: number;
}

interface TrackProjection {
    bestSegIdx: number;
    bestT: number;
    minDistM: number;
}

function horizontalDistMeters(lat1: number, lon1: number, lat2: number, lon2: number): number {
    const cosRef = Math.max(0.1, Math.cos((lat1 * Math.PI) / 180));
    return Math.hypot((lat2 - lat1) * 111320, (lon2 - lon1) * 111320 * cosRef);
}

function projectOntoForecastTrack(
    liveLng: number,
    liveLat: number,
    samples: readonly ForecastSample[]
): TrackProjection {
    const cosRef = Math.max(0.1, Math.cos((liveLat * Math.PI) / 180));
    let bestSegIdx = 0;
    let bestT = 0;
    let minDistM = Number.POSITIVE_INFINITY;

    for (let i = 0; i < samples.length - 1; i++) {
        const a = samples[i];
        const b = samples[i + 1];
        const ax = (a.lon - liveLng) * 111320 * cosRef;
        const ay = (a.lat - liveLat) * 111320;
        const bx = (b.lon - liveLng) * 111320 * cosRef;
        const by = (b.lat - liveLat) * 111320;
        const dx = bx - ax;
        const dy = by - ay;
        const lenSq = dx * dx + dy * dy;
        const t = lenSq < 1 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / lenSq));
        const distM = Math.hypot(ax + t * dx, ay + t * dy);
        if (distM < minDistM - 2 || (Math.abs(distM - minDistM) <= 2 && i > bestSegIdx)) {
            minDistM = distM;
            bestSegIdx = i;
            bestT = t;
        }
    }

    return { bestSegIdx, bestT, minDistM };
}

function samplesToCartesian(
    Cesium: typeof import("cesium"),
    samples: readonly ForecastSample[],
    is3D: boolean,
    altOffsetM: number,
    flatAltM: number
) {
    if (samples.length < 2) return [];
    const flat: number[] = [];
    for (const s of samples) {
        flat.push(s.lon, s.lat, is3D ? Math.max(2, s.alt) + altOffsetM : flatAltM);
    }
    return Cesium.Cartesian3.fromDegreesArrayHeights(flat);
}

function buildAnchoredForwardCartesian(
    Cesium: typeof import("cesium"),
    samples: readonly ForecastSample[],
    objId: string,
    is3D: boolean,
    altOffsetM: number,
    flatAltM: number,
    anchorLive: boolean
) {
    if (samples.length < 2) return [];
    if (!anchorLive || !objId.startsWith("flight:")) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }

    const flightId = stripFlightPrefix(objId);
    const live = flightId ? getLiveInterpolatedPosition(flightId) : undefined;
    if (!live) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }

    const proj = projectOntoForecastTrack(live.lng, live.lat, samples);
    if (proj.minDistM > 300) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }

    const lastSample = samples[samples.length - 1];
    if (
        proj.bestSegIdx >= samples.length - 2 &&
        proj.bestT >= 0.98 &&
        horizontalDistMeters(live.lat, live.lng, lastSample.lat, lastSample.lon) <= 15
    ) {
        return [];
    }

    const flat: number[] = [
        live.lng,
        live.lat,
        is3D ? Math.max(2, live.alt) + altOffsetM : flatAltM,
    ];
    for (let i = proj.bestSegIdx + 1; i < samples.length; i++) {
        const s = samples[i];
        if (
            i === proj.bestSegIdx + 1 &&
            horizontalDistMeters(live.lat, live.lng, s.lat, s.lon) < 3
        ) {
            continue;
        }
        flat.push(s.lon, s.lat, is3D ? Math.max(2, s.alt) + altOffsetM : flatAltM);
    }

    return flat.length >= 6 ? Cesium.Cartesian3.fromDegreesArrayHeights(flat) : [];
}

function buildAnchoredDangerCartesian(
    Cesium: typeof import("cesium"),
    samples: readonly ForecastSample[],
    objId: string,
    is3D: boolean,
    altOffsetM: number,
    flatAltM: number,
    anchorLive: boolean
) {
    if (samples.length < 2) return [];
    if (!anchorLive || !objId.startsWith("flight:")) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }

    const flightId = stripFlightPrefix(objId);
    const live = flightId ? getLiveInterpolatedPosition(flightId) : undefined;
    if (!live) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }

    const proj = projectOntoForecastTrack(live.lng, live.lat, samples);
    if (proj.bestSegIdx === 0 && proj.bestT <= 0.02) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }
    if (proj.minDistM > 300) {
        return samplesToCartesian(Cesium, samples, is3D, altOffsetM, flatAltM);
    }

    const lastSample = samples[samples.length - 1];
    if (
        proj.bestSegIdx >= samples.length - 2 &&
        proj.bestT >= 0.98 &&
        horizontalDistMeters(live.lat, live.lng, lastSample.lat, lastSample.lon) <= 15
    ) {
        return [];
    }

    const flat: number[] = [
        live.lng,
        live.lat,
        is3D ? Math.max(2, live.alt) + altOffsetM : flatAltM,
    ];
    for (let i = proj.bestSegIdx + 1; i < samples.length; i++) {
        const s = samples[i];
        if (
            i === proj.bestSegIdx + 1 &&
            horizontalDistMeters(live.lat, live.lng, s.lat, s.lon) < 3
        ) {
            continue;
        }
        flat.push(s.lon, s.lat, is3D ? Math.max(2, s.alt) + altOffsetM : flatAltM);
    }

    return flat.length >= 6 ? Cesium.Cartesian3.fromDegreesArrayHeights(flat) : [];
}

function collectTrackSamples(data: ForesightPrediction): Map<string, ForecastSample[]> {
    const trackMap = new Map<string, ForecastSample[]>();
    for (const frame of data.frames ?? []) {
        const tSec = frame.tOffsetSec ?? 0;
        for (const pt of frame.objects ?? []) {
            if (!pt.id || typeof pt.lat !== "number" || typeof pt.lon !== "number") {
                continue;
            }
            const samples = trackMap.get(pt.id) ?? [];
            samples.push({
                lon: pt.lon,
                lat: pt.lat,
                alt: pt.altitudeM ?? 80,
                tSec,
            });
            trackMap.set(pt.id, samples);
        }
    }
    return trackMap;
}

function collectDangerSegmentSamples(
    frames: ForesightPrediction["frames"],
    objectId: string,
    tcpaSec: number
): ForecastSample[] {
    if (!frames || frames.length < 2) return [];
    const samples: ForecastSample[] = [];
    for (const frame of frames) {
        const pt = (frame.objects ?? []).find((o) => o.id === objectId);
        if (pt && typeof pt.lat === "number" && typeof pt.lon === "number") {
            samples.push({
                tSec: frame.tOffsetSec ?? 0,
                lon: pt.lon,
                lat: pt.lat,
                alt: pt.altitudeM ?? 80,
            });
        }
    }
    if (samples.length < 2) return [];

    let selected = samples.filter((s) => Math.abs(s.tSec - tcpaSec) <= 25);
    if (selected.length < 2) {
        let closestIdx = 0;
        let closestDiff = Number.POSITIVE_INFINITY;
        samples.forEach((s, idx) => {
            const diff = Math.abs(s.tSec - tcpaSec);
            if (diff < closestDiff) {
                closestDiff = diff;
                closestIdx = idx;
            }
        });
        const fromIdx = Math.max(0, closestIdx - 1);
        const toIdx = Math.min(samples.length, closestIdx + 2);
        selected = samples.slice(fromIdx, toIdx);
    }

    return selected;
}

export function ForesightLayer({
    prediction,
    simulatedPrediction,
    frameIndex,
    selectedConflictId,
    flightColorMap,
    previewTargetObjectId,
    hideGhostAtZero = false,
}: ForesightLayerProps) {
    const { viewer, isLoaded } = useCesium();
    const staticEntityIdsRef = useRef<string[]>([]);
    const ghostEntitiesRef = useRef<Map<string, Entity>>(new Map());
    const ghostColorRef = useRef<Map<string, string>>(new Map());
    const sceneRevision = useSceneMorphRevision(viewer, isLoaded);

    const activeData = simulatedPrediction ?? prediction;
    const isSimPreview = Boolean(simulatedPrediction);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;
        const ghostMap = ghostEntitiesRef.current;

        async function renderStaticTracksAndConflicts() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            for (const id of staticEntityIdsRef.current) {
                const entity = viewer.entities.getById(id);
                if (entity) viewer.entities.remove(entity);
            }
            staticEntityIdsRef.current = [];

            if (!activeData) {
                for (const ghost of ghostMap.values()) {
                    viewer.entities.remove(ghost);
                }
                ghostMap.clear();
                viewer.scene.requestRender();
                return;
            }

            const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
            const arcType = is3D ? Cesium.ArcType.NONE : Cesium.ArcType.GEODESIC;
            const nextStaticIds: string[] = [];
            const forecastTokens = ROUTE_STYLE_TOKENS.forecast;
            const previewTokens = ROUTE_STYLE_TOKENS.preview;
            const cpaTokens = ROUTE_STYLE_TOKENS.cpa;

            if (isSimPreview && prediction) {
                const baselineTracks = collectTrackSamples(prediction);
                const baselineMaterialColor = Cesium.Color.fromCssColorString(
                    previewTokens.baselineColor
                ).withAlpha(previewTokens.baselineAlpha);
                for (const [objId, samples] of baselineTracks.entries()) {
                    if (previewTargetObjectId && objId !== previewTargetObjectId) continue;
                    if (samples.length < 2) continue;
                    const baseLineId = `foresight-base-track-${objId}`;
                    viewer.entities.add({
                        id: baseLineId,
                        polyline: {
                            positions: new Cesium.CallbackProperty(
                                () =>
                                    buildAnchoredForwardCartesian(
                                        Cesium,
                                        samples,
                                        objId,
                                        is3D,
                                        forecastTokens.elevationOffsetM,
                                        forecastTokens.flatHeightM,
                                        true
                                    ),
                                false
                            ),
                            arcType,
                            width: previewTokens.baselineWidth,
                            material: new Cesium.PolylineDashMaterialProperty({
                                color: baselineMaterialColor,
                                dashLength: previewTokens.baselineDashLength,
                                dashPattern: previewTokens.baselineDashPattern,
                            }),
                        },
                    });
                    nextStaticIds.push(baseLineId);
                }
            }

            const trackMap = collectTrackSamples(activeData);
            const conflictCenters = (activeData.predictedConflicts ?? [])
                .filter(
                    (c): c is typeof c & { location: { lat: number; lon: number } } =>
                        typeof c.location?.lat === "number" && typeof c.location?.lon === "number"
                )
                .map((c) => ({ lat: c.location.lat, lon: c.location.lon }));

            for (const [objId, samples] of trackMap.entries()) {
                if (samples.length < 2) continue;
                const isPreviewTarget =
                    isSimPreview && (!previewTargetObjectId || objId === previewTargetObjectId);
                const lineId = `foresight-track-${objId}`;
                const trackHex =
                    resolveFlightColor(flightColorMap, objId)?.base ?? forecastTokens.fallbackColor;
                const altOffset = isPreviewTarget
                    ? forecastTokens.elevationOffsetM + 0.4
                    : forecastTokens.elevationOffsetM;
                const flatAlt = isPreviewTarget
                    ? forecastTokens.flatHeightM + 0.4
                    : forecastTokens.flatHeightM;
                const material = isPreviewTarget
                    ? new Cesium.PolylineOutlineMaterialProperty({
                          color: Cesium.Color.fromCssColorString(previewTokens.color).withAlpha(
                              previewTokens.alpha
                          ),
                          outlineColor: Cesium.Color.fromCssColorString(
                              previewTokens.outlineColor
                          ).withAlpha(previewTokens.outlineAlpha),
                          outlineWidth: previewTokens.outlineWidth,
                      })
                    : new Cesium.PolylineDashMaterialProperty({
                          color: Cesium.Color.fromCssColorString(trackHex).withAlpha(
                              forecastTokens.alpha
                          ),
                          gapColor: Cesium.Color.fromCssColorString(
                              forecastTokens.gapColor
                          ).withAlpha(forecastTokens.gapAlpha),
                          dashLength: forecastTokens.dashLength,
                          dashPattern: forecastTokens.dashPattern,
                      });
                viewer.entities.add({
                    id: lineId,
                    polyline: {
                        positions: new Cesium.CallbackProperty(
                            () =>
                                buildAnchoredForwardCartesian(
                                    Cesium,
                                    samples,
                                    objId,
                                    is3D,
                                    altOffset,
                                    flatAlt,
                                    !isSimPreview || isPreviewTarget
                                ),
                            false
                        ),
                        arcType,
                        width: isPreviewTarget ? previewTokens.width : forecastTokens.width,
                        material,
                    },
                });
                nextStaticIds.push(lineId);

                if (!isSimPreview && !isPreviewTarget) {
                    const flightId = stripFlightPrefix(objId);
                    let prevTickLat = samples[0].lat;
                    let prevTickLon = samples[0].lon;
                    for (let idx = 1; idx < samples.length; idx++) {
                        const sample = samples[idx];
                        if (
                            sample.tSec <= 0 ||
                            sample.tSec > forecastTokens.tickMaxSec ||
                            sample.tSec % forecastTokens.tickIntervalSec !== 0
                        ) {
                            continue;
                        }
                        if (
                            horizontalDistMeters(prevTickLat, prevTickLon, sample.lat, sample.lon) <
                            25
                        ) {
                            continue;
                        }
                        prevTickLat = sample.lat;
                        prevTickLon = sample.lon;

                        const nearConflict = conflictCenters.some(
                            (cc) =>
                                horizontalDistMeters(cc.lat, cc.lon, sample.lat, sample.lon) < 40
                        );
                        if (nearConflict) continue;

                        const tickId = `foresight-tick-${objId}-${sample.tSec}`;
                        const tickIdx = idx;
                        viewer.entities.add({
                            id: tickId,
                            position: Cesium.Cartesian3.fromDegrees(
                                sample.lon,
                                sample.lat,
                                is3D
                                    ? Math.max(2, sample.alt) + forecastTokens.elevationOffsetM
                                    : forecastTokens.flatHeightM
                            ),
                            point: {
                                show: new Cesium.CallbackProperty(() => {
                                    if (!flightId) return true;
                                    const live = getLiveInterpolatedPosition(flightId);
                                    if (!live) return true;
                                    const proj = projectOntoForecastTrack(
                                        live.lng,
                                        live.lat,
                                        samples
                                    );
                                    if (proj.minDistM > 300) return true;
                                    return proj.bestSegIdx + proj.bestT < tickIdx - 0.05;
                                }, false),
                                pixelSize: forecastTokens.tickPixelSize,
                                color: Cesium.Color.fromCssColorString(trackHex).withAlpha(0.96),
                                outlineColor: Cesium.Color.fromCssColorString(
                                    forecastTokens.tickOutlineColor
                                ).withAlpha(0.95),
                                outlineWidth: forecastTokens.tickOutlineWidth,
                                disableDepthTestDistance: Number.POSITIVE_INFINITY,
                            },
                        });
                        nextStaticIds.push(tickId);
                    }
                }
            }

            const dangerMaterial = new Cesium.PolylineOutlineMaterialProperty({
                color: Cesium.Color.fromCssColorString(cpaTokens.color).withAlpha(cpaTokens.alpha),
                outlineColor: Cesium.Color.fromCssColorString(cpaTokens.outlineColor).withAlpha(
                    cpaTokens.outlineAlpha
                ),
                outlineWidth: cpaTokens.outlineWidth,
            });
            const conflictIcon = getConflictMarkerUri("high");
            for (const c of activeData.predictedConflicts ?? []) {
                if (typeof c.location?.lat !== "number" || typeof c.location?.lon !== "number") {
                    continue;
                }
                const tcpa = c.timeToConflictSec ?? 0;
                for (const objId of [c.primary?.id, c.secondary?.id]) {
                    if (!objId) continue;
                    const dangerSamples = collectDangerSegmentSamples(
                        activeData.frames,
                        objId,
                        tcpa
                    );
                    if (dangerSamples.length >= 2) {
                        const dangerId = `foresight-danger-${c.id || nextStaticIds.length}-${objId}`;
                        viewer.entities.add({
                            id: dangerId,
                            polyline: {
                                positions: new Cesium.CallbackProperty(
                                    () =>
                                        buildAnchoredDangerCartesian(
                                            Cesium,
                                            dangerSamples,
                                            objId,
                                            is3D,
                                            cpaTokens.elevationOffsetM,
                                            cpaTokens.flatHeightM,
                                            !isSimPreview
                                        ),
                                    false
                                ),
                                arcType,
                                width: cpaTokens.width,
                                material: dangerMaterial,
                            },
                        });
                        nextStaticIds.push(dangerId);
                    }
                }

                const cpaAlt = c.altitudeM ?? 80;
                const ringHeight = is3D ? Math.max(2, cpaAlt) : 4;
                const ringDegrees = generateGeodesicCircleRing(
                    c.location.lat,
                    c.location.lon,
                    cpaTokens.bufferRadiusM,
                    48
                );
                const ringPositions = buildClosedRingCartesian(Cesium, ringDegrees, ringHeight);
                const ringId = `foresight-conflict-ring-${c.id || nextStaticIds.length}`;
                viewer.entities.add({
                    id: ringId,
                    position: Cesium.Cartesian3.fromDegrees(
                        c.location.lon,
                        c.location.lat,
                        ringHeight
                    ),
                    ellipse: {
                        semiMajorAxis: cpaTokens.bufferRadiusM,
                        semiMinorAxis: cpaTokens.bufferRadiusM,
                        height: ringHeight,
                        material: Cesium.Color.fromCssColorString(cpaTokens.color).withAlpha(
                            cpaTokens.bufferFillAlpha
                        ),
                        outline: false,
                    },
                    polyline:
                        ringPositions.length >= 2
                            ? {
                                  positions: ringPositions,
                                  width: cpaTokens.bufferRingWidth,
                                  material: Cesium.Color.fromCssColorString(
                                      cpaTokens.bufferRingColor
                                  ).withAlpha(cpaTokens.bufferRingAlpha),
                                  clampToGround: false,
                              }
                            : undefined,
                });
                nextStaticIds.push(ringId);

                const cId = `foresight-conflict-${c.id || nextStaticIds.length}`;
                const isSelected = Boolean(c.id && selectedConflictId === c.id);
                viewer.entities.add({
                    id: cId,
                    name: `Predicted CPA: ${c.primary?.label || "UAV 1"} / ${c.secondary?.label || "UAV 2"}`,
                    position: Cesium.Cartesian3.fromDegrees(
                        c.location.lon,
                        c.location.lat,
                        is3D ? Math.max(2, cpaAlt) : 25
                    ),
                    billboard: {
                        image: conflictIcon,
                        width: isSelected ? 38 : 32,
                        height: isSelected ? 38 : 32,
                        eyeOffset: new Cesium.Cartesian3(0, 0, -45),
                        disableDepthTestDistance: Number.POSITIVE_INFINITY,
                    },
                    label: createTacticalLabel(Cesium, {
                        text: `CPA T+${Math.round(c.timeToConflictSec ?? 0)}s · ${Math.round(c.minSeparationM ?? 0)}m`,
                        isSelected,
                        variant: "alert",
                        accentColor: "#fca5a5",
                        pixelOffset: new Cesium.Cartesian2(0, -24),
                        eyeOffset: new Cesium.Cartesian3(0, 0, -45),
                        maxDistance: 300000,
                    }),
                });
                nextStaticIds.push(cId);

                const dropId = addAltitudeDropLine(Cesium, viewer, {
                    id: `foresight-conflict-drop-${c.id || nextStaticIds.length}`,
                    lng: c.location.lon,
                    lat: c.location.lat,
                    altitudeM: Math.max(2, cpaAlt),
                    colorCss: cpaTokens.color,
                    alpha: 0.45,
                    showGroundDot: true,
                });
                if (dropId) nextStaticIds.push(dropId);
            }

            staticEntityIdsRef.current = nextStaticIds;
            viewer.scene.requestRender();
        }

        renderStaticTracksAndConflicts();

        return () => {
            cancelled = true;
            if (viewer && !viewer.isDestroyed()) {
                for (const id of staticEntityIdsRef.current) {
                    const entity = viewer.entities.getById(id);
                    if (entity) viewer.entities.remove(entity);
                }
                viewer.scene.requestRender();
            }
            staticEntityIdsRef.current = [];
        };
    }, [
        viewer,
        isLoaded,
        activeData,
        prediction,
        isSimPreview,
        selectedConflictId,
        flightColorMap,
        previewTargetObjectId,
        sceneRevision,
    ]);

    useEffect(() => {
        if (!viewer || !isLoaded || viewer.isDestroyed()) return;

        let cancelled = false;
        const ghostMap = ghostEntitiesRef.current;

        async function updateGhostMarkers() {
            const Cesium = await getCesium();
            if (!viewer || viewer.isDestroyed() || cancelled) return;

            const frames = activeData?.frames ?? [];
            if (!activeData || frames.length === 0) {
                for (const ghost of ghostMap.values()) {
                    viewer.entities.remove(ghost);
                }
                ghostMap.clear();
                ghostColorRef.current.clear();
                viewer.scene.requestRender();
                return;
            }

            const objectLabelMap = new Map<string, string>();
            for (const obj of activeData.objects ?? []) {
                if (obj.id) {
                    objectLabelMap.set(obj.id, obj.label || obj.id.slice(0, 8));
                }
            }

            const safeIdx = Math.min(Math.max(frameIndex, 0), frames.length - 1);
            const currentFrame = frames[safeIdx];
            const isZeroFrame = (currentFrame?.tOffsetSec ?? 0) === 0;
            const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
            const seenIds = new Set<string>();

            for (const pt of currentFrame?.objects ?? []) {
                if (!pt.id || typeof pt.lat !== "number" || typeof pt.lon !== "number") {
                    continue;
                }
                if (hideGhostAtZero && isZeroFrame && pt.id.startsWith("flight:")) {
                    continue;
                }
                seenIds.add(pt.id);
                const isPreviewTarget =
                    isSimPreview && (!previewTargetObjectId || pt.id === previewTargetObjectId);
                const ghostHex = isPreviewTarget
                    ? ROUTE_STYLE_TOKENS.preview.color
                    : (resolveFlightColor(flightColorMap, pt.id)?.base ??
                      ROUTE_STYLE_TOKENS.forecast.fallbackColor);
                const ghostRingHex = isPreviewTarget ? "#d9f99d" : ghostHex;
                const ghostIcon = getDroneIconUri(ghostHex, ghostRingHex, { variant: "ghost" });

                const labelBase = objectLabelMap.get(pt.id) ?? pt.id.slice(0, 8);
                const labelText = `${labelBase} · T+${currentFrame.tOffsetSec ?? 0}s`;
                const nextPos = Cesium.Cartesian3.fromDegrees(
                    pt.lon,
                    pt.lat,
                    is3D ? Math.max(2, pt.altitudeM ?? 80) : 25
                );

                const existing = ghostMap.get(pt.id);
                const prevHex = ghostColorRef.current.get(pt.id);
                if (existing) {
                    existing.position = new Cesium.ConstantPositionProperty(nextPos);
                    if (existing.billboard && prevHex !== ghostHex) {
                        existing.billboard.image = new Cesium.ConstantProperty(ghostIcon);
                    }
                    if (existing.label) {
                        existing.label.text = new Cesium.ConstantProperty(labelText);
                        if (prevHex !== ghostHex) {
                            existing.label.fillColor = new Cesium.ConstantProperty(
                                Cesium.Color.fromCssColorString(ghostHex)
                            );
                        }
                    }
                    ghostColorRef.current.set(pt.id, ghostHex);
                } else {
                    const created = viewer.entities.add({
                        id: `foresight-ghost-${pt.id}`,
                        name: `Predicted: ${labelBase}`,
                        position: nextPos,
                        billboard: {
                            image: ghostIcon,
                            width: 32,
                            height: 32,
                            eyeOffset: new Cesium.Cartesian3(0, 0, -35),
                            disableDepthTestDistance: Number.POSITIVE_INFINITY,
                        },
                        label: createTacticalLabel(Cesium, {
                            text: labelText,
                            isSelected: false,
                            variant: "aircraft",
                            accentColor: ghostHex,
                            pixelOffset: new Cesium.Cartesian2(0, -22),
                            eyeOffset: new Cesium.Cartesian3(0, 0, -35),
                            maxDistance: 300000,
                        }),
                    });
                    ghostMap.set(pt.id, created);
                    ghostColorRef.current.set(pt.id, ghostHex);
                }
            }

            for (const [objId, stale] of ghostMap.entries()) {
                if (!seenIds.has(objId)) {
                    viewer.entities.remove(stale);
                    ghostMap.delete(objId);
                    ghostColorRef.current.delete(objId);
                }
            }

            viewer.scene.requestRender();
        }

        updateGhostMarkers();

        return () => {
            cancelled = true;
        };
    }, [
        viewer,
        isLoaded,
        activeData,
        isSimPreview,
        frameIndex,
        flightColorMap,
        previewTargetObjectId,
        hideGhostAtZero,
        sceneRevision,
    ]);

    useEffect(() => {
        const ghostMap = ghostEntitiesRef.current;
        const ghostColors = ghostColorRef.current;
        return () => {
            if (viewer && !viewer.isDestroyed()) {
                for (const ghost of ghostMap.values()) {
                    viewer.entities.remove(ghost);
                }
                viewer.scene.requestRender();
            }
            ghostMap.clear();
            ghostColors.clear();
        };
    }, [viewer]);

    return null;
}
