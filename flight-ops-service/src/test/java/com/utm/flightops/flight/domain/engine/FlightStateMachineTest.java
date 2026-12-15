package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.HubPadInterval;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: FlightStateMachine")
class FlightStateMachineTest {

    private final FlightStateMachine stateMachine = new FlightStateMachine();

    @Test
    @DisplayName("Enforces lifecycle guards across edit, authorize, start, divert, and abort transitions")
    void lifecycleGuards_enforceValidStateTransitions() {
        assertThat(stateMachine.canEdit(FlightStatus.PLANNED)).isTrue();
        assertThat(stateMachine.canEdit(FlightStatus.ACTIVE)).isFalse();
        assertThat(stateMachine.canAuthorize(FlightStatus.SCHEDULED, FlightAuthorizationStatus.PENDING)).isTrue();
        assertThat(stateMachine.canAuthorize(FlightStatus.ACTIVE, FlightAuthorizationStatus.PENDING)).isFalse();
        assertThat(stateMachine.canStart(FlightStatus.AUTHORIZED, FlightAuthorizationStatus.APPROVED)).isTrue();
        assertThat(stateMachine.canStart(FlightStatus.AUTHORIZED, FlightAuthorizationStatus.PENDING)).isFalse();
        assertThat(stateMachine.canDivert(FlightStatus.ACTIVE)).isTrue();
        assertThat(stateMachine.canDivert(FlightStatus.DIVERTED)).isTrue();
        assertThat(stateMachine.canDivert(FlightStatus.COMPLETED)).isFalse();
        assertThat(stateMachine.canAbort(FlightStatus.ACTIVE)).isTrue();
        assertThat(stateMachine.canAbort(FlightStatus.COMPLETED)).isFalse();
    }

    @Test
    @DisplayName("Validates strategic horizon, Annex IV mandatory fields, and effective priority floor")
    void strategicValidationAndPriority_enforceF3548Rules() {
        ZonedDateTime now = ZonedDateTime.parse("2026-12-14T10:00:00Z");
        assertThat(stateMachine.isWithinStrategicHorizon(now.plusDays(10), now.plusDays(10).plusHours(1), now)).isTrue();
        assertThat(stateMachine.isWithinStrategicHorizon(now.plusDays(31), now.plusDays(31).plusHours(1), now)).isFalse();
        assertThat(stateMachine.computeActivationDeadline(now, now.plusMinutes(10))).isEqualTo(now.plusMinutes(10));
        assertThat(stateMachine.computeActivationDeadline(now, now.plusMinutes(60))).isEqualTo(now.plusMinutes(15));

        assertThat(stateMachine.findMissingAnnexIvFields(null, null, null, 0.5, null))
                .containsExactly("operationCategory", "lostC2LinkProcedure", "identificationTechnology", "corridorRadiusM", "altitudeBufferM");
        assertThat(stateMachine.findMissingAnnexIvFields(
                OperationCategory.SPECIFIC, LostC2LinkProcedure.RETURN_TO_HOME,
                IdentificationTechnology.NETWORK_REMOTE_ID, 15.0, 10.0)).isEmpty();

        assertThat(stateMachine.resolveEffectivePriority(FlightType.EMERGENCY, false, 10)).isEqualTo(100);
        assertThat(stateMachine.resolveEffectivePriority(FlightType.DELIVERY, false, 40)).isEqualTo(40);
    }

    @Test
    @DisplayName("Computes sweep-line peak hub pad occupancy and ASTM operational intent state")
    void peakHubOccupancyAndOperationalIntent_computeAccurately() {
        Instant t0 = Instant.parse("2026-12-14T10:00:00Z");
        List<HubPadInterval> peers = List.of(
                new HubPadInterval(t0.plusSeconds(60), t0.plusSeconds(600)),
                new HubPadInterval(t0.plusSeconds(120), t0.plusSeconds(480)),
                new HubPadInterval(t0.plusSeconds(480), t0.plusSeconds(900)));

        assertThat(stateMachine.computePeakHubPadOccupancy(t0, t0.plusSeconds(1000), peers)).isEqualTo(2);
        assertThat(stateMachine.resolveDesiredOperationalIntentState(
                FlightStatus.DIVERTED, OperationalIntentState.CONTINGENT, ConformanceStatus.CONFORMANT))
                .isEqualTo(OperationalIntentState.CONTINGENT);
        assertThat(stateMachine.resolveDesiredOperationalIntentState(
                FlightStatus.ACTIVE, OperationalIntentState.ACTIVATED, ConformanceStatus.NON_CONFORMING))
                .isEqualTo(OperationalIntentState.NONCONFORMING);
    }
}
