"use client";

import { useEffect, useRef } from "react";
import type { Entity } from "cesium";
import { useCesium } from "../CesiumContext";
import { getCesium } from "../cesiumLoader";
import { getDroneIconUri, getConflictMarkerUri } from "../mapIcons";
import { createTacticalLabel } from "../mapLabels";
import { resolveFlightColor, type FlightColorPair } from "../flightPalette";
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

function collectTrackCoords(data: ForesightPrediction): Map<string, number[]> {
    const trackMap = new Map<string, number[]>();
    for (const frame of data.frames ?? []) {
        for (const pt of frame.objects ?? []) {
            if (!pt.id || typeof pt.lat !== "number" || typeof pt.lon !== "number") {
                continue;
            }
            const coords = trackMap.get(pt.id) ?? [];
            coords.push(pt.lon, pt.lat, pt.altitudeM ?? 80);
            trackMap.set(pt.id, coords);
        }
    }
    return trackMap;
}

function collectDangerSegmentCoords(
    frames: ForesightPrediction["frames"],
    objectId: string,
    tcpaSec: number
): number[] {
    if (!frames || frames.length < 2) return [];
    const samples: Array<{ tSec: number; lon: number; lat: number; alt: number }> = [];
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

    const flat: number[] = [];
    for (const s of selected) {
        flat.push(s.lon, s.lat, s.alt);
    }
    return flat;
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

            const nextStaticIds: string[] = [];

            if (isSimPreview && prediction) {
                const baselineTracks = collectTrackCoords(prediction);
                const baselineColor = Cesium.Color.fromCssColorString("#94a3b8").withAlpha(0.3);
                for (const [objId, flatCoords] of baselineTracks.entries()) {
                    if (previewTargetObjectId && objId !== previewTargetObjectId) continue;
                    if (flatCoords.length < 6) continue;
                    const baseLineId = `foresight-base-track-${objId}`;
                    viewer.entities.add({
                        id: baseLineId,
                        polyline: {
                            positions: Cesium.Cartesian3.fromDegreesArrayHeights(flatCoords),
                            width: 1.6,
                            material: new Cesium.PolylineDashMaterialProperty({
                                color: baselineColor,
                                dashLength: 8,
                            }),
                        },
                    });
                    nextStaticIds.push(baseLineId);
                }
            }

            const trackMap = collectTrackCoords(activeData);

            for (const [objId, flatCoords] of trackMap.entries()) {
                if (flatCoords.length < 6) continue;
                const isPreviewTarget =
                    isSimPreview && (!previewTargetObjectId || objId === previewTargetObjectId);
                const trackHex = isPreviewTarget
                    ? "#10b981"
                    : (resolveFlightColor(flightColorMap, objId)?.base ?? "#38bdf8");
                const lineId = `foresight-track-${objId}`;
                viewer.entities.add({
                    id: lineId,
                    polyline: {
                        positions: Cesium.Cartesian3.fromDegreesArrayHeights(flatCoords),
                        width: isPreviewTarget ? 3.6 : 2.4,
                        material: new Cesium.PolylineDashMaterialProperty({
                            color: Cesium.Color.fromCssColorString(trackHex).withAlpha(
                                isPreviewTarget ? 0.96 : 0.8
                            ),
                            dashLength: 14,
                        }),
                    },
                });
                nextStaticIds.push(lineId);
            }

            const dangerColor = Cesium.Color.fromCssColorString("#fb7185").withAlpha(0.95);
            const conflictIcon = getConflictMarkerUri("high");
            for (const c of activeData.predictedConflicts ?? []) {
                if (typeof c.location?.lat !== "number" || typeof c.location?.lon !== "number") {
                    continue;
                }
                const tcpa = c.timeToConflictSec ?? 0;
                for (const objId of [c.primary?.id, c.secondary?.id]) {
                    if (!objId) continue;
                    const dangerCoords = collectDangerSegmentCoords(activeData.frames, objId, tcpa);
                    if (dangerCoords.length >= 6) {
                        const dangerId = `foresight-danger-${c.id || nextStaticIds.length}-${objId}`;
                        viewer.entities.add({
                            id: dangerId,
                            polyline: {
                                positions: Cesium.Cartesian3.fromDegreesArrayHeights(dangerCoords),
                                width: 3.4,
                                material: new Cesium.PolylineDashMaterialProperty({
                                    color: dangerColor,
                                    dashLength: 12,
                                }),
                            },
                        });
                        nextStaticIds.push(dangerId);
                    }
                }
                const cId = `foresight-conflict-${c.id || nextStaticIds.length}`;
                const isSelected = Boolean(c.id && selectedConflictId === c.id);
                viewer.entities.add({
                    id: cId,
                    name: `Predicted CPA: ${c.primary?.label || "UAV 1"} / ${c.secondary?.label || "UAV 2"}`,
                    position: Cesium.Cartesian3.fromDegrees(
                        c.location.lon,
                        c.location.lat,
                        c.altitudeM ?? 80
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
                    ? "#10b981"
                    : (resolveFlightColor(flightColorMap, pt.id)?.base ?? "#38bdf8");
                const ghostRingHex = isPreviewTarget ? "#6ee7b7" : ghostHex;
                const ghostIcon = getDroneIconUri(ghostHex, ghostRingHex, { variant: "ghost" });

                const labelBase = objectLabelMap.get(pt.id) ?? pt.id.slice(0, 8);
                const labelText = `${labelBase} · T+${currentFrame.tOffsetSec ?? 0}s`;
                const nextPos = Cesium.Cartesian3.fromDegrees(pt.lon, pt.lat, pt.altitudeM ?? 80);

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
