package com.utm.safety.conflict.application;

import com.utm.safety.conflict.ConflictTestAssembler;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.policy.AcasVerticalCoordinator;
import com.utm.safety.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClient;
import com.utm.safety.conflict.infrastructure.client.ConflictDroneCommandClient;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.safety.emergency.api.EmergencyCommandPort;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.contracts.common.DegradedData;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Altitude-AGL-Only Telemetry Null-Safety Across Conflict Scan & Airspace Breach")
class ConflictScanAltitudeSafetyTest {

    @Mock
    private ConflictRepository conflictRepository;

    @Mock
    private ConflictSnapshotService conflictSnapshotService;

    @Mock
    private ConflictFlightClient flightClient;

    @Mock
    private ConflictTelemetryClient telemetryClient;

    @Mock
    private ConflictAirspaceClient airspaceClient;

    @Mock
    private AlertCommandPort alertClient;

    @Mock
    private EmergencyCommandPort emergencyClient;

    @Mock
    private ConflictDroneCommandClient droneCommandClient;

    @Test
    @DisplayName("runConflictScan handles altitudeAgl-only telemetry during NMAC emergency audit and airspace breach without NPE")
    void runConflictScan_altitudeAglOnlyTelemetry_handlesNmacAuditAndAirspaceBreachWithoutNpe() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
        ConflictDetectionMapper mapper = Mappers.getMapper(ConflictDetectionMapper.class);
        ConflictThresholdsProperties thresholds = new ConflictThresholdsProperties();
        SeraPriorityPolicy seraPolicy = new SeraPriorityPolicy();
        LiveSeparationEvaluator separationEvaluator = new LiveSeparationEvaluator(
                new Trajectory4DEngine(), seraPolicy, new AcasVerticalCoordinator());
        PairPersistencePolicy persistencePolicy = new PairPersistencePolicy();
        AirspaceBreachClassifier breachClassifier = new AirspaceBreachClassifier(separationEvaluator);
        ResolutionRuleAdvisor resolutionRuleAdvisor = new ResolutionRuleAdvisor(separationEvaluator);
        ConflictDomainAdapter domainAdapter = new ConflictDomainAdapter();
        RedisConflictStateStore stateStore = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(null), ConflictTestAssembler.providerOf(null), clock);

        ActiveFlightSnapshotProvider snapshotProvider = new ActiveFlightSnapshotProvider(flightClient, clock);
        AirspaceBreachUseCase airspaceBreachUseCase = new AirspaceBreachUseCase(
                conflictRepository, conflictSnapshotService, mapper, airspaceClient, alertClient,
                stateStore, domainAdapter, breachClassifier, resolutionRuleAdvisor, ConflictTestAssembler.providerOf(null));
        PairConflictSideEffectDispatcher sideEffectDispatcher = new PairConflictSideEffectDispatcher(
                droneCommandClient, alertClient, emergencyClient, domainAdapter, resolutionRuleAdvisor);
        PairConflictResolutionHandler resolutionHandler = new PairConflictResolutionHandler(
                conflictRepository, mapper, stateStore, separationEvaluator, persistencePolicy,
                sideEffectDispatcher, ConflictTestAssembler.providerOf(null), clock);
        PairConflictPersistenceHandler persistenceHandler = new PairConflictPersistenceHandler(
                conflictRepository, conflictSnapshotService, mapper, stateStore, domainAdapter,
                separationEvaluator, persistencePolicy, resolutionHandler, ConflictTestAssembler.providerOf(null), clock);
        ConflictScanUseCase scanUseCase = new ConflictScanUseCase(
                conflictRepository, mapper, telemetryClient, alertClient, snapshotProvider,
                airspaceBreachUseCase, persistenceHandler, resolutionHandler, sideEffectDispatcher,
                stateStore, domainAdapter, separationEvaluator, seraPolicy, persistencePolicy, thresholds, clock);

        FlightBriefVm f1 = new FlightBriefVm("fl-agl-1", "FL-AGL-1", "dr-1", "hub-1", "hub-2", "active", 80.0, null, null, null);
        FlightBriefVm f2 = new FlightBriefVm("fl-agl-2", "FL-AGL-2", "dr-2", "hub-1", "hub-2", "active", 80.0, null, null, null);
        TelemetryBriefVm t1 = new TelemetryBriefVm(
                "fl-agl-1", "dr-1", 10.77000, 106.70000, null, 12.0, 90.0, 0.0, "AUTO",
                null, null, 85.0, null, null, null, ZonedDateTime.now(clock));
        TelemetryBriefVm t2 = new TelemetryBriefVm(
                "fl-agl-2", "dr-2", 10.77005, 106.70005, null, 12.0, 270.0, 0.0, "AUTO",
                null, null, 87.0, null, null, null, ZonedDateTime.now(clock));

        when(flightClient.fetchActiveFlights()).thenReturn(DegradedData.live(List.of(f1, f2)));
        when(telemetryClient.getActiveTelemetryByFlight()).thenReturn(Map.of("fl-agl-1", t1, "fl-agl-2", t2));
        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(any())).thenReturn(List.of());
        AirspaceCheckResponseVm restricted = new AirspaceCheckResponseVm(false, List.of("Restricted Zone A"));
        when(airspaceClient.checkPointsBatch(any())).thenReturn(List.of(restricted, restricted));
        when(conflictRepository.save(any(Conflict.class))).thenAnswer(inv -> {
            Conflict saved = inv.getArgument(0);
            if (saved.getId() == null) {
                saved.setId("conf-" + saved.getPrimaryFlightId() + "-" + saved.getConflictType());
            }
            return saved;
        });

        var result = scanUseCase.runConflictScan();

        assertThat(result.activeFlightsCount()).isEqualTo(2);
        assertThat(result.newConflictsDetected()).isGreaterThanOrEqualTo(3);

        ArgumentCaptor<Double> primaryAltCaptor = ArgumentCaptor.forClass(Double.class);
        verify(conflictSnapshotService, atLeastOnce()).recordSnapshot(
                any(Conflict.class), anyDouble(), anyDouble(), primaryAltCaptor.capture(),
                any(), any(), any(), anyDouble(), anyDouble(), anyInt(), any(ConflictSeverity.class));
        assertThat(primaryAltCaptor.getAllValues()).contains(85.0);
        verify(emergencyClient, atLeastOnce()).reportCollisionIncident(any());
    }
}
