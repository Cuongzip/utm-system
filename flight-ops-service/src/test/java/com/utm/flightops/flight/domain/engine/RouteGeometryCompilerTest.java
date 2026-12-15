package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CrossTrackResult;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.RouteFingerprint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: RouteGeometryCompiler")
class RouteGeometryCompilerTest {

    private final RouteGeometryCompiler compiler = new RouteGeometryCompiler();

    @Test
    @DisplayName("Compiles 3D ENU route with deterministic fingerprint and evaluates zero cross-track on centerline")
    void compileAndEvaluate_onCenterline_returnsNearZeroErrorAndValidRemainingDistance() {
        List<List<Double>> coords = List.of(
                List.of(106.7000, 10.7700, 0.0),
                List.of(106.7000, 10.7700, 100.0),
                List.of(106.7100, 10.7700, 100.0),
                List.of(106.7100, 10.7700, 0.0));

        RouteFingerprint fp1 = compiler.fingerprintRoute(coords, 100.0);
        RouteFingerprint fp2 = compiler.fingerprintRoute(coords, 100.0);
        assertThat(fp1).isEqualTo(fp2);

        CompiledRoute compiled = compiler.compileRoute(coords, 100.0);
        assertThat(compiled).isNotNull();
        assertThat(compiled.segments()).hasSize(3);

        CrossTrackResult midCruise = compiler.evaluateCrossTrackError(
                compiled, null, 10.7700, 106.7050, 100.0, 15.0, 10.0);
        assertThat(midCruise.crossTrackDistanceM()).isLessThan(0.5);
        assertThat(midCruise.verticalErrorM()).isLessThan(0.5);
        assertThat(midCruise.matchedSegmentIndex()).isEqualTo(1);
        assertThat(midCruise.remainingDistanceM()).isGreaterThan(500.0);

        CrossTrackResult verticalClimb = compiler.evaluateCrossTrackError(
                compiled, 0, 10.7700, 106.7000, 40.0, 15.0, 10.0);
        assertThat(verticalClimb.crossTrackDistanceM()).isLessThan(0.5);
        assertThat(verticalClimb.verticalErrorM()).isEqualTo(0.0);
        assertThat(verticalClimb.matchedSegmentIndex()).isEqualTo(0);
    }
}
