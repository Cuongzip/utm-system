import type * as CesiumType from "cesium";
import type { Viewer } from "cesium";
import { ROUTE_STYLE_TOKENS } from "@/components/map/mapTokens";
import {
    resolveFlightColor,
    stripFlightPrefix,
    type FlightColorPair,
} from "@/components/map/flightPalette";
import { getLiveInterpolatedPosition } from "@/components/map/livePositionRegistry";
import type { ForesightPrediction } from "@/types";
import {
    collectDangerSegmentSamples,
    collectTrackSamples,
    getAnchoredTrackPositions,
    horizontalDistMeters,
    prepareForecastTrack,
    projectTrackCached,
    type ForecastSample,
    type PreparedForecastTrack,
    type TrackProjection,
} from "./foresightTrackMath";

export {
    collectDangerSegmentSamples,
    collectTrackSamples,
    getAnchoredTrackPositions,
    horizontalDistMeters,
    prepareForecastTrack,
    projectTrackCached,
    type ForecastSample,
    type PreparedForecastTrack,
    type TrackProjection,
};

export function addForesightTrackEntities(
    Cesium: typeof CesiumType,
    viewer: Viewer,
    params: {
        activeData: ForesightPrediction;
        prediction: ForesightPrediction | null;
        isSimPreview: boolean;
        is3D: boolean;
        flightColorMap?: ReadonlyMap<string, FlightColorPair>;
        previewTargetObjectId?: string | null;
        trackMap: Map<string, ForecastSample[]>;
        nextStaticIds: string[];
    }
): void {
    const {
        activeData,
        prediction,
        isSimPreview,
        is3D,
        flightColorMap,
        previewTargetObjectId,
        trackMap,
        nextStaticIds,
    } = params;
    const arcType = Cesium.ArcType.NONE;
    const forecastTokens = ROUTE_STYLE_TOKENS.forecast;
    const previewTokens = ROUTE_STYLE_TOKENS.preview;

    if (isSimPreview && prediction) {
        const baselineTracks = collectTrackSamples(prediction);
        const baselineMaterialColor = Cesium.Color.fromCssColorString(
            previewTokens.baselineColor
        ).withAlpha(previewTokens.baselineAlpha);
        for (const [objId, samples] of baselineTracks.entries()) {
            if (previewTargetObjectId && objId !== previewTargetObjectId) continue;
            if (samples.length < 2) continue;
            const baseLineId = `foresight-base-track-${objId}`;
            const preparedBase = prepareForecastTrack(
                Cesium,
                samples,
                objId,
                is3D,
                forecastTokens.elevationOffsetM,
                forecastTokens.flatHeightM,
                true
            );
            viewer.entities.add({
                id: baseLineId,
                polyline: {
                    positions: new Cesium.CallbackProperty(
                        () => getAnchoredTrackPositions(Cesium, preparedBase, false),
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
                  color: Cesium.Color.fromCssColorString(trackHex).withAlpha(forecastTokens.alpha),
                  gapColor: Cesium.Color.fromCssColorString(forecastTokens.gapColor).withAlpha(
                      forecastTokens.gapAlpha
                  ),
                  dashLength: forecastTokens.dashLength,
                  dashPattern: forecastTokens.dashPattern,
              });
        const preparedTrack = prepareForecastTrack(
            Cesium,
            samples,
            objId,
            is3D,
            altOffset,
            flatAlt,
            !isSimPreview || isPreviewTarget
        );
        viewer.entities.add({
            id: lineId,
            polyline: {
                positions: new Cesium.CallbackProperty(
                    () => getAnchoredTrackPositions(Cesium, preparedTrack, false),
                    false
                ),
                arcType,
                width: isPreviewTarget ? previewTokens.width : forecastTokens.width,
                material,
            },
        });
        nextStaticIds.push(lineId);

        if (isSimPreview || isPreviewTarget) continue;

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
            if (horizontalDistMeters(prevTickLat, prevTickLon, sample.lat, sample.lon) < 25) {
                continue;
            }
            prevTickLat = sample.lat;
            prevTickLon = sample.lon;

            const nearConflict = conflictCenters.some(
                (cc) => horizontalDistMeters(cc.lat, cc.lon, sample.lat, sample.lon) < 40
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
                        const proj = projectTrackCached(preparedTrack, live.lng, live.lat);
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
