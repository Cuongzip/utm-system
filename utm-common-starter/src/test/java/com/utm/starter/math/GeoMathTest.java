package com.utm.starter.math;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Unit Tests: GeoMath")
class GeoMathTest {

    @Test
    @DisplayName("Should calculate Haversine distance accurately for zero and one-degree latitude spans")
    void haversineMeters_knownCoordinates_returnsExpectedDistance() {
        assertThat(GeoMath.haversineMeters(10.77, 106.70, 10.77, 106.70)).isCloseTo(0.0, within(1e-6));

        double oneDegLat = GeoMath.haversineMeters(10.0, 106.0, 11.0, 106.0);
        assertThat(oneDegLat).isCloseTo(111_195.0, within(100.0));
    }

    @Test
    @DisplayName("Should calculate 3D Euclidean-Haversine distance including altitude delta")
    void distance3DMeters_horizontalAndVerticalOffset_combinesPythagoreanDistance() {
        double dist3D = GeoMath.distance3DMeters(10.77, 106.70, 50.0, 10.77, 106.70, 80.0);
        assertThat(dist3D).isCloseTo(30.0, within(1e-6));

        GeoMath.GeoPoint east40m = GeoMath.destinationPoint(10.77, 106.70, 90.0, 40.0);
        double diagonal = GeoMath.distance3DMeters(10.77, 106.70, 50.0, east40m.lat(), east40m.lon(), 80.0);
        assertThat(diagonal).isCloseTo(50.0, within(0.2));
    }

    @Test
    @DisplayName("Should calculate cardinal initial bearings in [0, 360) range")
    void initialBearingDegrees_cardinalDirections_returnsExpectedBearings() {
        assertThat(GeoMath.initialBearingDegrees(10.0, 106.0, 11.0, 106.0)).isCloseTo(0.0, within(0.01));
        assertThat(GeoMath.initialBearingDegrees(10.0, 106.0, 10.0, 107.0)).isCloseTo(90.0, within(0.5));
        assertThat(GeoMath.initialBearingDegrees(11.0, 106.0, 10.0, 106.0)).isCloseTo(180.0, within(0.01));
        assertThat(GeoMath.initialBearingDegrees(10.0, 107.0, 10.0, 106.0)).isCloseTo(270.0, within(0.5));
    }

    @Test
    @DisplayName("Should project to local ENU meters and convert back within sub-meter accuracy")
    void enuRoundTrip_localCoordinates_preservesPosition() {
        double refLat = 10.7769;
        double refLon = 106.7009;
        double refAlt = 10.0;

        GeoMath.GeoPoint3D shifted = GeoMath.fromEnuMeters(250.0, -120.0, 45.0, refLat, refLon, refAlt);
        GeoMath.EnuVector back = GeoMath.toEnuMeters(
                shifted.lat(), shifted.lon(), shifted.altitudeM(), refLat, refLon, refAlt);

        assertThat(back.eastM()).isCloseTo(250.0, within(1e-3));
        assertThat(back.northM()).isCloseTo(-120.0, within(1e-3));
        assertThat(back.upM()).isCloseTo(45.0, within(1e-6));
        assertThat(back.horizontalNorm()).isCloseTo(Math.hypot(250.0, -120.0), within(1e-3));
    }

    @Test
    @DisplayName("Should normalize antimeridian longitude deltas and sum polyline distances")
    void normalizeAndPolyline_multiSegmentRoute_returnsConsistentTotalDistance() {
        assertThat(GeoMath.normalizeLongitudeDelta(359.0)).isCloseTo(-1.0, within(1e-6));
        assertThat(GeoMath.normalizeLongitudeDelta(-358.0)).isCloseTo(2.0, within(1e-6));

        GeoMath.GeoPoint p1 = new GeoMath.GeoPoint(10.77, 106.70);
        GeoMath.GeoPoint p2 = GeoMath.destinationPoint(p1.lat(), p1.lon(), 0.0, 500.0);
        GeoMath.GeoPoint p3 = GeoMath.destinationPoint(p2.lat(), p2.lon(), 90.0, 500.0);
        assertThat(GeoMath.polylineDistanceMeters(List.of(p1, p2, p3))).isCloseTo(1000.0, within(1.0));
        assertThat(GeoMath.polylineDistanceMeters(List.of(p1))).isEqualTo(0.0);
    }
}
