package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.model.FlattenedPolygon;
import com.utm.registry.airspace.domain.model.GeoCoordinate3D;
import com.utm.registry.airspace.domain.model.ParametricInterval;
import com.utm.registry.airspace.domain.model.SampledPathPoint;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Pure Domain Tests: PolygonSpatialEngine & PolylineSampler")
class PolygonSpatialEngineTest {

    private final PolygonSpatialEngine engine = new PolygonSpatialEngine();
    private final PolylineSampler sampler = new PolylineSampler();

    @Test
    @DisplayName("calculateDistanceMeters delegates cleanly to shared GeoMath.haversineMeters")
    void calculateDistanceMeters_matchesGeoMath() {
        double dist = engine.calculateDistanceMeters(10.7700, 106.6900, 10.7800, 106.7100);
        double expected = GeoMath.haversineMeters(10.7700, 106.6900, 10.7800, 106.7100);
        assertThat(dist).isCloseTo(expected, within(1e-9));
    }

    @Test
    @DisplayName("validatePolygon accepts closed WGS84 polygon and rejects invalid coordinates or unclosed ring")
    void validatePolygon_enforcesClosedWgs84Rings() {
        List<List<List<Double>>> valid = List.of(List.of(
                List.of(106.69, 10.77),
                List.of(106.71, 10.77),
                List.of(106.71, 10.79),
                List.of(106.69, 10.77)));
        List<List<List<Double>>> unclosed = List.of(List.of(
                List.of(106.69, 10.77),
                List.of(106.71, 10.77),
                List.of(106.71, 10.79),
                List.of(106.69, 10.79)));
        List<List<List<Double>>> outOfRange = List.of(List.of(
                List.of(190.0, 10.77),
                List.of(106.71, 10.77),
                List.of(106.71, 10.79),
                List.of(190.0, 10.77)));

        assertThat(engine.validatePolygon("Polygon", valid)).isEmpty();
        assertThat(engine.validatePolygon("LineString", valid)).isPresent();
        assertThat(engine.validatePolygon("Polygon", unclosed)).isPresent();
        assertThat(engine.validatePolygon("Polygon", outOfRange)).isPresent();
    }

    @Test
    @DisplayName("clipSegmentToPolygon handles hollow ring and subtractIntervals splits intervals accurately")
    void clipAndSubtract_splitsIntervalsAroundHole() {
        List<List<List<Double>>> hollow = List.of(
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
                        List.of(106.696, 10.776)));
        FlattenedPolygon flat = engine.flattenPolygon(hollow);

        List<ParametricInterval> clipped = engine.clipSegmentToPolygon(10.780, 106.685, 10.780, 106.715, 0.0, 1.0, flat);
        assertThat(clipped).hasSize(2);

        List<ParametricInterval> remaining = engine.subtractIntervals(
                List.of(new ParametricInterval(0.0, 1.0)),
                List.of(new ParametricInterval(0.25, 0.75)));
        assertThat(remaining).containsExactly(
                new ParametricInterval(0.0, 0.25),
                new ParametricInterval(0.75, 1.0));
    }

    @Test
    @DisplayName("samplePolyline respects MAX_SAMPLED_POINTS budget and preserves endpoints")
    void samplePolyline_capsBudgetAndPreservesEndpoints() {
        List<SampledPathPoint> pts = sampler.samplePolyline(List.of(
                new GeoCoordinate3D(10.70, 106.60, 50.0),
                new GeoCoordinate3D(10.90, 106.80, 100.0)), 1.0);
        assertThat(pts).hasSizeLessThanOrEqualTo(PolylineSampler.MAX_SAMPLED_POINTS);
        assertThat(pts.getFirst().lat()).isEqualTo(10.70);
        assertThat(pts.getLast().lat()).isEqualTo(10.90);
        assertThat(pts.getLast().alt()).isEqualTo(100.0);
    }
}
