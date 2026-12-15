package com.utm.registry.airspace.application;

import com.utm.registry.airspace.api.viewmodel.check.AirspaceCheckPointVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.commonlibrary.exception.BadRequestException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Unit Tests: SpatialCalculationService (Geometry & Sampling)")
class SpatialCalculationServiceTest {

    private final SpatialCalculationService spatialCalculationService = SpatialCalculationService.createDefault();

    private GeoJsonPolygonVm createSquarePolygon(double minLon, double maxLon, double minLat, double maxLat) {
        return new GeoJsonPolygonVm("Polygon", List.of(List.of(
                List.of(minLon, minLat),
                List.of(maxLon, minLat),
                List.of(maxLon, maxLat),
                List.of(minLon, maxLat),
                List.of(minLon, minLat))));
    }

    @Test
    @DisplayName("samplePolyline clamps non-positive spacingM safely to >= 1.0m")
    void samplePolyline_nonPositiveSpacing_clampsSafelyWithoutOverflow() {
        List<AirspaceCheckPointVm> pts = List.of(
                new AirspaceCheckPointVm(10.7700, 106.7000, 50.0),
                new AirspaceCheckPointVm(10.7701, 106.7000, 50.0));

        List<com.utm.registry.airspace.domain.model.SampledPathPoint> zeroSpacing = spatialCalculationService.samplePolyline(pts, 0.0);
        List<com.utm.registry.airspace.domain.model.SampledPathPoint> negativeSpacing = spatialCalculationService.samplePolyline(pts, -25.0);

        assertThat(zeroSpacing).isNotEmpty().hasSizeLessThan(50);
        assertThat(negativeSpacing).hasSameSizeAs(zeroSpacing);
    }

    @Test
    @DisplayName("doesSegmentIntersectPolygon detects narrow polygon crossing between segment endpoints")
    void doesSegmentIntersectPolygon_narrowZoneBetweenEndpoints_returnsTrue() {
        GeoJsonPolygonVm narrowZone = createSquarePolygon(106.7049, 106.7051, 10.7740, 10.7760);

        boolean intersects = spatialCalculationService.doesSegmentIntersectPolygon(
                10.7750, 106.7000,
                10.7750, 106.7100,
                narrowZone);

        boolean misses = spatialCalculationService.doesSegmentIntersectPolygon(
                10.7800, 106.7000,
                10.7800, 106.7100,
                narrowZone);

        assertThat(intersects).isTrue();
        assertThat(misses).isFalse();
    }

    @Test
    @DisplayName("isPointInPolygon excludes points located inside interior hole ring")
    void isPointInPolygon_pointInsideHole_returnsFalse() {
        GeoJsonPolygonVm polygonWithHole = new GeoJsonPolygonVm("Polygon", List.of(
                List.of(
                        List.of(106.69, 10.77),
                        List.of(106.71, 10.77),
                        List.of(106.71, 10.79),
                        List.of(106.69, 10.79),
                        List.of(106.69, 10.77)),
                List.of(
                        List.of(106.698, 10.778),
                        List.of(106.702, 10.778),
                        List.of(106.702, 10.782),
                        List.of(106.698, 10.782),
                        List.of(106.698, 10.778))));

        assertThat(spatialCalculationService.isPointInPolygon(10.775, 106.700, polygonWithHole)).isTrue();
        assertThat(spatialCalculationService.isPointInPolygon(10.780, 106.700, polygonWithHole)).isFalse();
    }

    @Test
    @DisplayName("validatePolygon rejects unclosed exterior rings")
    void validatePolygon_unclosedRing_throwsBadRequestException() {
        GeoJsonPolygonVm unclosed = new GeoJsonPolygonVm("Polygon", List.of(List.of(
                List.of(106.69, 10.77),
                List.of(106.70, 10.77),
                List.of(106.70, 10.78),
                List.of(106.69, 10.78))));

        assertThatThrownBy(() -> spatialCalculationService.validatePolygon(unclosed))
                .isInstanceOf(BadRequestException.class);
    }
    @Test
    @DisplayName("computeBoundingBox and AABB overloads reject points and segments outside polygon bounds")
    void boundingBoxOverloads_rejectOutsideGeometry() {
        GeoJsonPolygonVm sq = createSquarePolygon(106.69, 106.71, 10.77, 10.79);
        double[] bbox = spatialCalculationService.computeBoundingBox(sq);

        assertThat(bbox).containsExactly(10.77, 10.79, 106.69, 106.71);
        assertThat(spatialCalculationService.isPointInPolygon(10.78, 106.70, sq, bbox)).isTrue();
        assertThat(spatialCalculationService.isPointInPolygon(10.85, 106.70, sq, bbox)).isFalse();
        assertThat(spatialCalculationService.doesSegmentIntersectPolygon(10.80, 106.68, 10.82, 106.72, sq, bbox)).isFalse();
        assertThat(spatialCalculationService.doesSegmentIntersectPolygon(10.78, 106.68, 10.78, 106.72, sq, bbox)).isTrue();
    }

    @Test
    @DisplayName("samplePolyline caps total points at MAX_SAMPLED_POINTS while preserving exact vertices")
    void samplePolyline_longPath_capsAtMaxAndPreservesVertices() {
        AirspaceCheckPointVm start = new AirspaceCheckPointVm(10.70, 106.60, 50.0);
        AirspaceCheckPointVm mid = new AirspaceCheckPointVm(10.80, 106.70, 80.0);
        AirspaceCheckPointVm end = new AirspaceCheckPointVm(10.90, 106.80, 60.0);

        List<com.utm.registry.airspace.domain.model.SampledPathPoint> sampled = spatialCalculationService.samplePolyline(List.of(start, mid, end), 1.0);

        assertThat(sampled).hasSizeLessThanOrEqualTo(SpatialCalculationService.MAX_SAMPLED_POINTS);
        assertThat(sampled.getFirst().lat()).isEqualTo(10.70);
        assertThat(sampled.getFirst().lon()).isEqualTo(106.60);
        assertThat(sampled.getLast().lat()).isEqualTo(10.90);
        assertThat(sampled.getLast().lon()).isEqualTo(106.80);
        assertThat(sampled).anyMatch(p -> p.lat() == 10.80 && p.lon() == 106.70 && p.alt() == 80.0);
    }

    @Test
    @DisplayName("doesSegmentIntersectPolygon respects interior holes and unclosed ring closing edges")
    void doesSegmentIntersectPolygon_interiorHoleAndUnclosedRing_handlesAccurately() {
        GeoJsonPolygonVm polygonWithHole = new GeoJsonPolygonVm("Polygon", List.of(
                List.of(
                        List.of(106.690, 10.770),
                        List.of(106.710, 10.770),
                        List.of(106.710, 10.790),
                        List.of(106.690, 10.790),
                        List.of(106.690, 10.770)),
                List.of(
                        List.of(106.696, 10.776),
                        List.of(106.704, 10.776),
                        List.of(106.704, 10.784),
                        List.of(106.696, 10.784),
                        List.of(106.696, 10.776))));

        assertThat(spatialCalculationService.doesSegmentIntersectPolygon(
                10.780, 106.698, 10.780, 106.702, polygonWithHole)).isFalse();
        assertThat(spatialCalculationService.doesSegmentIntersectPolygon(
                10.780, 106.700, 10.780, 106.708, polygonWithHole)).isTrue();

        GeoJsonPolygonVm unclosedSquare = new GeoJsonPolygonVm("Polygon", List.of(List.of(
                List.of(106.690, 10.770),
                List.of(106.710, 10.770),
                List.of(106.710, 10.790),
                List.of(106.690, 10.790))));
        assertThat(spatialCalculationService.doesSegmentIntersectPolygon(
                10.780, 106.685, 10.780, 106.695, unclosedSquare)).isTrue();
    }

    @Test
    @DisplayName("clipSegmentToPolygon and solveLinearAltitudeInterval return exact parametric intervals")
    void clipSegmentToPolygon_withHoleAndAltitudeInterval_returnsExactSubIntervals() {
        GeoJsonPolygonVm polygonWithHole = new GeoJsonPolygonVm("Polygon", List.of(
                List.of(
                        List.of(106.690, 10.770),
                        List.of(106.710, 10.770),
                        List.of(106.710, 10.790),
                        List.of(106.690, 10.790),
                        List.of(106.690, 10.770)),
                List.of(
                        List.of(106.696, 10.776),
                        List.of(106.704, 10.776),
                        List.of(106.704, 10.784),
                        List.of(106.696, 10.784),
                        List.of(106.696, 10.776))));

        com.utm.registry.airspace.domain.model.FlattenedPolygon flat = spatialCalculationService.flattenPolygon(polygonWithHole);
        assertThat(flat).isNotNull();
        assertThat(flat.holes()).hasSize(1);

        List<com.utm.registry.airspace.domain.model.ParametricInterval> clipped = SpatialCalculationService.clipSegmentToPolygon(
                10.780, 106.685, 10.780, 106.715, 0.0, 1.0, flat);
        assertThat(clipped).hasSize(2);
        assertThat(clipped.get(0).start()).isBetween(0.166, 0.167);
        assertThat(clipped.get(0).end()).isBetween(0.366, 0.367);
        assertThat(clipped.get(1).start()).isBetween(0.633, 0.634);
        assertThat(clipped.get(1).end()).isBetween(0.833, 0.834);

        com.utm.registry.airspace.domain.model.ParametricInterval altInterval = SpatialCalculationService.solveLinearAltitudeInterval(
                50.0, 150.0, 0.0, 120.0, false, false);
        assertThat(altInterval).isNotNull();
        assertThat(altInterval.start()).isEqualTo(0.0);
        assertThat(altInterval.end()).isBetween(0.6999, 0.7001);
    }

}
