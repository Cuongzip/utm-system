import type * as CesiumType from "cesium";
import type { Entity, Viewer } from "cesium";
import { getConflictMarkerUri, getDroneIconUri } from "@/components/map/mapIcons";
import { createTacticalLabel } from "@/components/map/mapLabels";
import { ROUTE_STYLE_TOKENS } from "@/components/map/mapTokens";
import { resolveFlightColor, type FlightColorPair } from "@/components/map/flightPalette";
import {
    addAltitudeDropLine,
    buildClosedRingCartesian,
    generateGeodesicCircleRing,
} from "@/components/map/cesiumOutlineUtils";
import type { ForesightPrediction } from "@/types";
import {
    collectDangerSegmentSamples,
    getAnchoredTrackPositions,
    prepareForecastTrack,
    type ForecastSample,
} from "./foresightPrimitives";

export interface ConflictMarkerMeta {
    entity: Entity;
    labelText: string;
}

export function addForesightConflictEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    params: {
        activeData: ForesightPrediction;
        isSimPreview: boolean;
        is3D: boolean;
        selectedConflictId: string | null | undefined;
        trackMap: Map<string, ForecastSample[]>;
        conflictMarkerMetaMap: Map<string, ConflictMarkerMeta>;
        nextStaticIds: string[];
    }
): void {
    const {
        activeData,
        isSimPreview,
        is3D,
        selectedConflictId,
        trackMap,
        conflictMarkerMetaMap,
        nextStaticIds,
    } = params;
    const arcType = Cesium.ArcType.NONE;
    const cpaTokens = ROUTE_STYLE_TOKENS.cpa;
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
            const dangerSamples = collectDangerSegmentSamples(trackMap.get(objId), tcpa);
            if (dangerSamples.length < 2) continue;
            const dangerId = `foresight-danger-${c.id || nextStaticIds.length}-${objId}`;
            const preparedDanger = prepareForecastTrack(
                Cesium,
                dangerSamples,
                objId,
                is3D,
                cpaTokens.elevationOffsetM,
                cpaTokens.flatHeightM,
                !isSimPreview
            );
            viewer.entities.add({
                id: dangerId,
                polyline: {
                    positions: new Cesium.CallbackProperty(
                        () => getAnchoredTrackPositions(Cesium, preparedDanger, true),
                        false
                    ),
                    arcType,
                    width: cpaTokens.width,
                    material: dangerMaterial,
                },
            });
            nextStaticIds.push(dangerId);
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
            position: Cesium.Cartesian3.fromDegrees(c.location.lon, c.location.lat, ringHeight),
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
        const labelText = `CPA T+${Math.round(c.timeToConflictSec ?? 0)}s · ${Math.round(c.minSeparationM ?? 0)}m`;
        const conflictEntity = viewer.entities.add({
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
                text: labelText,
                isSelected,
                variant: "alert",
                accentColor: "#fca5a5",
                pixelOffset: new Cesium.Cartesian2(0, -24),
                eyeOffset: new Cesium.Cartesian3(0, 0, -45),
                maxDistance: 300000,
            }),
        });
        if (c.id) {
            conflictMarkerMetaMap.set(c.id, { entity: conflictEntity, labelText });
        }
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
}

export function reconcileForesightGhostMarkers(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    params: {
        activeData: ForesightPrediction | null;
        isSimPreview: boolean;
        frameIndex: number;
        flightColorMap?: ReadonlyMap<string, FlightColorPair>;
        previewTargetObjectId?: string | null;
        hideGhostAtZero: boolean;
        ghostMap: Map<string, Entity>;
        ghostColorMap: Map<string, string>;
    }
): void {
    const {
        activeData,
        isSimPreview,
        frameIndex,
        flightColorMap,
        previewTargetObjectId,
        hideGhostAtZero,
        ghostMap,
        ghostColorMap,
    } = params;
    const frames = activeData?.frames ?? [];
    if (!activeData || frames.length === 0) {
        for (const ghost of ghostMap.values()) viewer.entities.remove(ghost);
        ghostMap.clear();
        ghostColorMap.clear();
        return;
    }

    const objectLabelMap = new Map<string, string>();
    for (const obj of activeData.objects ?? []) {
        if (obj.id) objectLabelMap.set(obj.id, obj.label || obj.id.slice(0, 8));
    }

    const safeIdx = Math.min(Math.max(frameIndex, 0), frames.length - 1);
    const currentFrame = frames[safeIdx];
    const isZeroFrame = (currentFrame?.tOffsetSec ?? 0) === 0;
    const is3D = viewer.scene.mode === Cesium.SceneMode.SCENE3D;
    const seenIds = new Set<string>();

    for (const pt of currentFrame?.objects ?? []) {
        if (!pt.id || typeof pt.lat !== "number" || typeof pt.lon !== "number") continue;
        if (hideGhostAtZero && isZeroFrame && pt.id.startsWith("flight:")) continue;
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
        const prevHex = ghostColorMap.get(pt.id);
        if (existing) {
            if (existing.position instanceof Cesium.ConstantPositionProperty) {
                existing.position.setValue(nextPos);
            } else {
                existing.position = new Cesium.ConstantPositionProperty(nextPos);
            }
            if (existing.billboard && prevHex !== ghostHex) {
                if (existing.billboard.image instanceof Cesium.ConstantProperty) {
                    existing.billboard.image.setValue(ghostIcon);
                } else {
                    existing.billboard.image = new Cesium.ConstantProperty(ghostIcon);
                }
            }
            if (existing.label) {
                if (existing.label.text instanceof Cesium.ConstantProperty) {
                    existing.label.text.setValue(labelText);
                } else {
                    existing.label.text = new Cesium.ConstantProperty(labelText);
                }
                if (prevHex !== ghostHex) {
                    const nextColor = Cesium.Color.fromCssColorString(ghostHex);
                    if (existing.label.fillColor instanceof Cesium.ConstantProperty) {
                        existing.label.fillColor.setValue(nextColor);
                    } else {
                        existing.label.fillColor = new Cesium.ConstantProperty(nextColor);
                    }
                }
            }
            ghostColorMap.set(pt.id, ghostHex);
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
            ghostColorMap.set(pt.id, ghostHex);
        }
    }

    for (const [objId, stale] of ghostMap.entries()) {
        if (!seenIds.has(objId)) {
            viewer.entities.remove(stale);
            ghostMap.delete(objId);
            ghostColorMap.delete(objId);
        }
    }
}
