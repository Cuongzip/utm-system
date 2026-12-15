package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SpatialEnvelopeEvaluation;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SpatialEnvelopeInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: ConformanceEnvelopeEvaluator")
class ConformanceEnvelopeEvaluatorTest {

    private final ConformanceEnvelopeEvaluator evaluator = new ConformanceEnvelopeEvaluator();
    private final ConformanceHysteresisPolicy hysteresis = new ConformanceHysteresisPolicy();

    @Test
    @DisplayName("Classifies nominal flight as CONFORMANT and severe lateral deviation as CONTINGENT")
    void evaluateSpatialEnvelope_nominalAndSevereBreach_classifyAccurately() {
        SpatialEnvelopeEvaluation nominal = evaluator.evaluateSpatialEnvelope(new SpatialEnvelopeInput(
                3.0, 1.0, 100.0, 1.0, 101.0, 15.0, 10.0, 25.0, 150.0,
                false, false, false, null, false, false, 0.2, false, false, 85.0), hysteresis);
        assertThat(nominal.tentativeStatus()).isEqualTo(ConformanceStatus.CONFORMANT);
        assertThat(nominal.violations()).isEmpty();
        assertThat(nominal.hasTrajectoryBreach()).isFalse();

        SpatialEnvelopeEvaluation severe = evaluator.evaluateSpatialEnvelope(new SpatialEnvelopeInput(
                60.0, 2.0, 100.0, 2.0, 102.0, 15.0, 10.0, 25.0, 150.0,
                false, false, false, new BreachHysteresisState(false, false), false, false, 0.1, false, false, 80.0),
                hysteresis);
        assertThat(severe.tentativeStatus()).isEqualTo(ConformanceStatus.CONTINGENT);
        assertThat(severe.lateralEmergencyBreach()).isTrue();
        assertThat(severe.conflictType()).isEqualTo("geofence_violation");
        assertThat(severe.alertType()).isEqualTo("LATERAL_CORRIDOR_BREACH");
    }

    @Test
    @DisplayName("Detects rapid uncommanded descent while suppressing commanded landing descent")
    void verticalSpeedAndRapidDescent_distinguishCommandedVsEmergency() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-12-14T10:00:00Z");
        Double derivedVz = evaluator.computeVerticalSpeedMs(null, 60.0, 100.0, t0, t0.plusSeconds(4));
        assertThat(derivedVz).isEqualTo(-10.0);
        assertThat(evaluator.isRapidDescent(false, derivedVz)).isTrue();
        assertThat(evaluator.isRapidDescent(true, derivedVz)).isFalse();
        assertThat(evaluator.isTakeoffOrLandingPhase("GROUND", "AUTO_LAND")).isTrue();
    }
}
