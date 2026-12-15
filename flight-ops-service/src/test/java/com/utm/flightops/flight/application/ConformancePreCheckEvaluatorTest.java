package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ConflictNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EmergencyNotice;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ConformancePreCheckEvaluator")
class ConformancePreCheckEvaluatorTest {

    @Mock
    private FlightConformanceRepository conformanceRepository;

    @Mock
    private ConformanceStateStore stateStore;

    @Mock
    private ConformanceSlaCoordinator slaCoordinator;

    private final ConformanceEnvelopeEvaluator envelopeEvaluator = new ConformanceEnvelopeEvaluator();

    @Test
    @DisplayName("Skips rapid descent motor_failure check when effectiveAltitude is null")
    void evaluateCriticalPreChecks_nullEffectiveAltitude_skipsRapidDescentCheck() {
        ZonedDateTime now = ZonedDateTime.now();
        Flight flight = Flight.builder().id("flt-null-alt").status(FlightStatus.ACTIVE).build();
        FlightConformance conformance = FlightConformance.builder().flight(flight).build();
        TelemetryBriefVm telemetry = new TelemetryBriefVm(
                10.77, 106.70, null, 12.0, 90.0, 80.0, now, "MISSION", -9.5);
        List<ConflictNotice> conflicts = new ArrayList<>();
        List<EmergencyNotice> emergencies = new ArrayList<>();

        EvaluationOutcome outcome = ConformancePreCheckEvaluator.evaluateCriticalPreChecks(
                conformanceRepository, stateStore, envelopeEvaluator, slaCoordinator,
                flight, conformance, telemetry, telemetry, "AIRBORNE", null,
                60.0, now.minusSeconds(2), 2L, now, ConformanceTuningConfig.defaults(),
                conflicts, emergencies);

        assertThat(outcome).isNull();
        assertThat(emergencies).isEmpty();
        verify(stateStore, never()).markEmergencyReported("flt-null-alt", "motor_failure");
    }

    @Test
    @DisplayName("Triggers motor_failure with non-null currentAltitude when effectiveAltitude is present and descent is rapid")
    void evaluateCriticalPreChecks_presentEffectiveAltitudeRapidDescent_reportsMotorFailureWithAltitude() {
        ZonedDateTime now = ZonedDateTime.now();
        Flight flight = Flight.builder().id("flt-rapid").status(FlightStatus.ACTIVE).build();
        FlightConformance conformance = FlightConformance.builder().flight(flight).build();
        TelemetryBriefVm telemetry = new TelemetryBriefVm(
                10.77, 106.70, 42.0, 12.0, 90.0, 80.0, now, "MISSION", -9.5, 42.0);
        when(stateStore.markEmergencyReported("flt-rapid", "motor_failure")).thenReturn(true);
        when(conformanceRepository.save(any(FlightConformance.class))).thenReturn(conformance);

        List<ConflictNotice> conflicts = new ArrayList<>();
        List<EmergencyNotice> emergencies = new ArrayList<>();

        EvaluationOutcome outcome = ConformancePreCheckEvaluator.evaluateCriticalPreChecks(
                conformanceRepository, stateStore, envelopeEvaluator, slaCoordinator,
                flight, conformance, telemetry, telemetry, "AIRBORNE", 42.0,
                60.0, now.minusSeconds(2), 2L, now, ConformanceTuningConfig.defaults(),
                conflicts, emergencies);

        assertThat(outcome).isNotNull();
        assertThat(emergencies).hasSize(1);
        assertThat(emergencies.getFirst().emergencyType()).isEqualTo("motor_failure");
        assertThat(emergencies.getFirst().detectionData())
                .containsEntry("currentAltitude", 42.0)
                .containsEntry("previousAltitude", 60.0)
                .containsEntry("descentRateMs", -9.5);
    }
}
