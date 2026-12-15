package com.utm.safety;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AdsbLiveSnapshot.AdsbAircraftSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.MetarFeedSnapshot;
import com.utm.contracts.ais.MetarFeedSnapshot.MetarStationSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertVm;
import com.utm.safety.alert.application.AlertCommandPortAdapter;
import com.utm.safety.alert.application.AlertLifecycleUseCase;
import com.utm.safety.alert.application.AlertNotificationBroadcaster;
import com.utm.safety.alert.domain.model.AlertSeverity;
import com.utm.safety.alert.domain.model.AlertStatus;
import com.utm.safety.alert.domain.model.AlertType;
import com.utm.safety.alert.infrastructure.kafka.AlertEventsConsumer;
import com.utm.safety.alert.infrastructure.mapper.AlertMapper;
import com.utm.safety.alert.infrastructure.persistence.entity.Alert;
import com.utm.safety.alert.infrastructure.persistence.repository.AlertRepository;
import com.utm.safety.conflict.ConflictTestAssembler;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolvePostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictVm;
import com.utm.safety.conflict.application.ConflictAutoResumeCoordinator;
import com.utm.safety.conflict.application.ConflictCoordinationPortAdapter;
import com.utm.safety.conflict.application.ConflictLifecycleUseCase;
import com.utm.safety.conflict.application.ConflictResolutionUseCase;
import com.utm.safety.conflict.application.ConflictService;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.mapper.ConflictMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.api.CollisionIncidentCommand;
import com.utm.safety.emergency.api.EmergencyCommandPort;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.application.DecisionEngineService;
import com.utm.safety.emergency.application.EmergencyCommandPortAdapter;
import com.utm.safety.emergency.application.EmergencyIncidentAnalyticsUseCase;
import com.utm.safety.emergency.application.EmergencyIncidentLifecycleUseCase;
import com.utm.safety.emergency.application.EmergencyIncidentServiceImpl;
import com.utm.safety.emergency.application.EmergencyNotificationBroadcaster;
import com.utm.safety.emergency.application.EmergencyTransactionSupport;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.foresight.infrastructure.client.ForesightInteropAdapter;
import com.utm.safety.foresight.infrastructure.client.ForesightTierHttpClient;
import com.utm.safety.foresight.infrastructure.client.ForesightUpstreamDegradationTracker;
import com.utm.safety.foresight.infrastructure.redis.RedisForesightAisReader;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.TransactionRequiredException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("In-Process Orchestration Tests: Conflict <-> Emergency <-> Alert <-> Foresight Zero-HTTP & JPA Transaction Isolation")
class SafetyInProcessOrchestrationTest {

    @Test
    @DisplayName("JpaTransactionManager isolates ConflictLifecycleUseCase -> AlertCommandPort and ConflictResolutionUseCase -> Alert + Emergency on clean virtual-thread REQUIRES_NEW transactions")
    void jpaTransactionManager_conflictCreateAndResolve_executesCrossSubmoduleWritesInCleanRequiresNewTransactions() {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        ConflictRepository conflictRepository = mock(ConflictRepository.class);
        AlertRepository alertRepository = mock(AlertRepository.class);
        EmergencyIncidentRepository incidentRepository = mock(EmergencyIncidentRepository.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);

        AlertMapper alertMapper = Mappers.getMapper(AlertMapper.class);
        ConflictMapper conflictMapper = Mappers.getMapper(ConflictMapper.class);
        EmergencyIncidentMapper incidentMapper = Mappers.getMapper(EmergencyIncidentMapper.class);

        Alert storedAlert = new Alert();
        storedAlert.setId("alrt-inproc-1");
        storedAlert.setAlertType(AlertType.CONFLICT_PROXIMITY);
        storedAlert.setSeverity(AlertSeverity.CRITICAL);
        storedAlert.setStatus(AlertStatus.ACTIVE);
        storedAlert.setConflictId("cnf-inproc-1");
        storedAlert.setMessage("Separation conflict detected");

        EmergencyIncident linkedIncident = EmergencyIncident.builder()
                .id("inc-inproc-1")
                .incidentNumber("INC-INPROC-1")
                .droneId("drn-1")
                .flightId("flt-1")
                .emergencyType(EmergencyType.COLLISION_AIRCRAFT)
                .severity(EmergencySeverity.CRITICAL)
                .status(IncidentStatus.ACTIVE)
                .message("NMAC collision risk")
                .detectionData(Map.of("conflictId", "cnf-inproc-1"))
                .detectedAt(ZonedDateTime.now())
                .build();

        when(conflictRepository.save(any(Conflict.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("conflict.save");
            Conflict c = inv.getArgument(0);
            if (c.getId() == null) {
                c.setId("cnf-inproc-1");
            }
            return c;
        });
        when(conflictRepository.findById("cnf-inproc-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("conflict.findById");
            return Optional.of(Conflict.builder()
                    .id("cnf-inproc-1")
                    .conflictType(ConflictType.LOSS_OF_SEPARATION)
                    .severity(ConflictSeverity.CRITICAL)
                    .status(ConflictStatus.DETECTED)
                    .primaryFlightId("flt-1")
                    .secondaryFlightId("flt-2")
                    .hubId("hub-1")
                    .detectedAt(ZonedDateTime.now())
                    .build());
        });

        Thread callerThread = Thread.currentThread();
        AtomicBoolean alertWriteRanOnVirtualThread = new AtomicBoolean(false);
        AtomicReference<String> alertWritePrincipal = new AtomicReference<>();
        AtomicReference<Object> outerResourceBeforeAlertTx = new AtomicReference<>("UNSET");

        when(alertRepository.findByConflictIdAndStatusIn(eq("cnf-inproc-1"), anyList())).thenAnswer(inv -> {
            harness.requireActiveTransaction("alert.findByConflictIdAndStatusIn");
            return List.of(storedAlert);
        });
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("alert.save");
            alertWriteRanOnVirtualThread.set(Thread.currentThread().isVirtual() && Thread.currentThread() != callerThread);
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            alertWritePrincipal.set(auth != null ? auth.getName() : null);
            return inv.getArgument(0);
        });
        when(alertRepository.saveAll(anyList())).thenAnswer(inv -> {
            harness.requireActiveTransaction("alert.saveAll");
            return inv.getArgument(0);
        });
        when(incidentRepository.findByStatusInOrderByDetectedAtDesc(anyList())).thenAnswer(inv -> {
            harness.requireActiveTransaction("incident.findByStatusInOrderByDetectedAtDesc");
            return List.of(linkedIncident);
        });
        when(incidentRepository.save(any(EmergencyIncident.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("incident.save");
            return inv.getArgument(0);
        });

        AlertLifecycleUseCase alertLifecycleUseCase = new AlertLifecycleUseCase(
                alertRepository, alertMapper, new AlertNotificationBroadcaster(messagingTemplate));
        AlertCommandPort rawAlertPort = AlertCommandPortAdapter.createForTest(
                alertLifecycleUseCase, harness.transactionManager);
        AlertCommandPort inspectingAlertPort = new AlertCommandPort() {
            @Override
            public void triggerAlert(AlertTriggerCommand command) {
                outerResourceBeforeAlertTx.set(TransactionSynchronizationManager.getResource(harness.emf));
                rawAlertPort.triggerAlert(command);
            }

            @Override
            public int resolveByConflictId(String conflictId, String resolutionNotes) {
                return rawAlertPort.resolveByConflictId(conflictId, resolutionNotes);
            }

            @Override
            public int resolveByIncidentId(String incidentId, String resolutionNotes) {
                return rawAlertPort.resolveByIncidentId(incidentId, resolutionNotes);
            }
        };

        EmergencyTransactionSupport emergencyTxSupport = new EmergencyTransactionSupport(
                EmergencyTestAssembler.providerOf(harness.txTemplate));
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        EmergencyNotificationBroadcaster emergencyBroadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, EmergencyTestAssembler.providerOf(null), emergencyTxSupport);
        EmergencyIncidentLifecycleUseCase incidentLifecycle = new EmergencyIncidentLifecycleUseCase(
                incidentRepository, incidentMapper, mock(DecisionEngineService.class), rawAlertPort,
                matcher, emergencyBroadcaster, emergencyTxSupport);
        EmergencyIncidentServiceImpl incidentService = new EmergencyIncidentServiceImpl(
                incidentLifecycle, new EmergencyIncidentAnalyticsUseCase(incidentRepository));
        EmergencyCommandPort emergencyPort = EmergencyCommandPortAdapter.createForTest(
                incidentService, harness.transactionManager);

        ResolutionRuleAdvisor advisor = new ResolutionRuleAdvisor(
                new LiveSeparationEvaluator(new Trajectory4DEngine(), new SeraPriorityPolicy()));
        ConflictLifecycleUseCase conflictLifecycle = new ConflictLifecycleUseCase(
                conflictRepository, conflictMapper, null, inspectingAlertPort,
                advisor, ConflictTestAssembler.providerOf(null));
        ConflictResolutionUseCase conflictResolution = new ConflictResolutionUseCase(
                conflictRepository, conflictMapper, rawAlertPort, emergencyPort,
                mock(ConflictAutoResumeCoordinator.class), advisor, ConflictTestAssembler.providerOf(null));

        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContextHolder.setContext(SecurityContextHolder.createEmptyContext());
        SecurityContextHolder.getContext().setAuthentication(
                new TestingAuthenticationToken("atc-controller", "n/a", "ROLE_atc"));
        try {
            ConflictVm created = harness.txTemplate.execute(status -> conflictLifecycle.createConflict(
                    new ConflictPostVm(
                            "flt-1", "flt-2", "loss_of_separation", "critical", "hub-1",
                            10.77, 106.70, 90.0, 25.0, 5.0, 12, "Loss of separation"),
                    "atc-controller"));
            assertThat(created).isNotNull();
            assertThat(created.id()).isEqualTo("cnf-inproc-1");

            ConflictVm resolved = harness.txTemplate.execute(status -> conflictResolution.resolveConflict(
                    "cnf-inproc-1",
                    new ConflictResolvePostVm("altitude_change", Map.of("targetAltitude", 130.0)),
                    "atc-controller"));
            assertThat(resolved).isNotNull();
            assertThat(resolved.status()).isEqualTo(ConflictStatus.RESOLVED);
        } finally {
            if (previous == null || previous.getAuthentication() == null) {
                SecurityContextHolder.clearContext();
            } else {
                SecurityContextHolder.setContext(previous);
            }
        }

        assertThat(alertWriteRanOnVirtualThread).isTrue();
        assertThat(outerResourceBeforeAlertTx.get()).isNull();
        assertThat(alertWritePrincipal.get()).isEqualTo("atc-controller");
        assertThat(storedAlert.getStatus()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(linkedIncident.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(harness.commitCount.get()).isGreaterThanOrEqualTo(5);
    }

    @Test
    @DisplayName("JpaTransactionManager isolates EmergencyIncidentLifecycleUseCase.resolveIncident -> AlertCommandPort on clean virtual-thread REQUIRES_NEW transaction")
    void jpaTransactionManager_emergencyResolve_resolvesLinkedAlertsInCleanRequiresNewTransaction() {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        EmergencyIncidentRepository incidentRepository = mock(EmergencyIncidentRepository.class);
        AlertRepository alertRepository = mock(AlertRepository.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);

        EmergencyIncident incident = EmergencyIncident.builder()
                .id("inc-jpa-1")
                .incidentNumber("INC-JPA-1")
                .droneId("drn-1")
                .flightId("flt-1")
                .emergencyType(EmergencyType.BATTERY_CRITICAL)
                .severity(EmergencySeverity.CRITICAL)
                .status(IncidentStatus.ACTIVE)
                .message("Critical battery")
                .detectedAt(ZonedDateTime.now())
                .build();
        Alert openAlert = new Alert();
        openAlert.setId("alrt-inc-1");
        openAlert.setIncidentId("inc-jpa-1");
        openAlert.setAlertType(AlertType.BATTERY_LOW);
        openAlert.setSeverity(AlertSeverity.CRITICAL);
        openAlert.setStatus(AlertStatus.ACTIVE);
        openAlert.setMessage("Critical battery alert");

        when(incidentRepository.findById("inc-jpa-1")).thenAnswer(inv -> {
            harness.requireActiveTransaction("incident.findById");
            return Optional.of(incident);
        });
        when(incidentRepository.save(any(EmergencyIncident.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("incident.save");
            return inv.getArgument(0);
        });

        Thread callerThread = Thread.currentThread();
        AtomicBoolean ranOnVirtualThread = new AtomicBoolean(false);
        AtomicReference<Object> outerResourceSeen = new AtomicReference<>("UNSET");
        when(alertRepository.findByIncidentIdAndStatusIn(eq("inc-jpa-1"), anyList())).thenAnswer(inv -> {
            harness.requireActiveTransaction("alert.findByIncidentIdAndStatusIn");
            ranOnVirtualThread.set(Thread.currentThread().isVirtual() && Thread.currentThread() != callerThread);
            return List.of(openAlert);
        });
        when(alertRepository.saveAll(anyList())).thenAnswer(inv -> {
            harness.requireActiveTransaction("alert.saveAll");
            return inv.getArgument(0);
        });

        AlertLifecycleUseCase alertLifecycle = new AlertLifecycleUseCase(
                alertRepository, Mappers.getMapper(AlertMapper.class), new AlertNotificationBroadcaster(messagingTemplate));
        AlertCommandPort rawAlertPort = AlertCommandPortAdapter.createForTest(alertLifecycle, harness.transactionManager);
        AlertCommandPort inspectingAlertPort = new AlertCommandPort() {
            @Override
            public void triggerAlert(AlertTriggerCommand command) {
                rawAlertPort.triggerAlert(command);
            }

            @Override
            public int resolveByConflictId(String conflictId, String resolutionNotes) {
                return rawAlertPort.resolveByConflictId(conflictId, resolutionNotes);
            }

            @Override
            public int resolveByIncidentId(String incidentId, String resolutionNotes) {
                outerResourceSeen.set(TransactionSynchronizationManager.getResource(harness.emf));
                return rawAlertPort.resolveByIncidentId(incidentId, resolutionNotes);
            }
        };

        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(
                EmergencyTestAssembler.providerOf(harness.txTemplate));
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        EmergencyIncidentMapper incidentMapper = Mappers.getMapper(EmergencyIncidentMapper.class);
        EmergencyNotificationBroadcaster broadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, EmergencyTestAssembler.providerOf(null), txSupport);
        EmergencyIncidentLifecycleUseCase lifecycleUseCase = new EmergencyIncidentLifecycleUseCase(
                incidentRepository, incidentMapper, mock(DecisionEngineService.class), inspectingAlertPort,
                matcher, broadcaster, txSupport);

        EmergencyIncidentVm resolved = harness.txTemplate.execute(
                status -> lifecycleUseCase.resolveIncident("inc-jpa-1", "atc-1", "Landed safely"));

        assertThat(resolved).isNotNull();
        assertThat(resolved.status()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(ranOnVirtualThread).isTrue();
        assertThat(outerResourceSeen.get()).isNull();
        assertThat(openAlert.getStatus()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(harness.commitCount.get()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("ForesightInteropAdapter resolves pairwise conflicts in-process via ConflictCoordinationPort and reads ADS-B + METAR from Redis with zero HTTP")
    @SuppressWarnings("unchecked")
    void foresightInteropAdapter_resolvesConflictsInProcessAndReadsRedisAisFeeds() throws Exception {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        ConflictService conflictService = mock(ConflictService.class);
        ConflictVm target = new ConflictVm(
                "cnf-pair-1", ConflictType.HEAD_ON, ConflictSeverity.CRITICAL, ConflictStatus.DETECTED,
                "flt-1", "flt-2", "hub-1", ZonedDateTime.now(), "telemetry", null, 100.0, 20.0, 20.0, 5.0,
                ConflictSeverity.CRITICAL, 10, "Pair conflict", null, Map.of(), null, null, null, null, null, null);
        ConflictVm other = new ConflictVm(
                "cnf-pair-2", ConflictType.HEAD_ON, ConflictSeverity.HIGH, ConflictStatus.DETECTED,
                "flt-1", "flt-3", "hub-1", ZonedDateTime.now(), "telemetry", null, 100.0, 80.0, 80.0, 10.0,
                ConflictSeverity.HIGH, 25, "Other pair", null, Map.of(), null, null, null, null, null, null);
        when(conflictService.getActiveConflicts()).thenReturn(List.of(target, other));
        when(conflictService.resolveConflict(eq("cnf-pair-1"), any(), eq("foresight_4d"))).thenAnswer(inv -> {
            harness.requireActiveTransaction("conflictService.resolveConflict");
            return target;
        });

        ConflictCoordinationPortAdapter coordAdapter = ConflictCoordinationPortAdapter.createForTest(
                conflictService, harness.transactionManager);

        ObjectMapper mapper = CommonJacksonConfig.SHARED_MAPPER;
        Instant now = Instant.parse("2026-12-16T02:00:00Z");
        Clock fixedClock = Clock.fixed(now, ZoneOffset.UTC);

        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(AisRedisKeys.ADSB_LIVE)).thenReturn(mapper.writeValueAsString(
                AisSnapshotEnvelope.fresh(
                        new AdsbLiveSnapshot(1, now, List.of(
                                new AdsbAircraftSnapshot("888123", "HVN214", 10.82, 106.66, 914.4, 3000.0, false, 250.0, 180.0, -500.0))),
                        now, AisRedisKeys.ADSB_FRESHNESS, "weather-ais-adsb-redis")));
        when(valueOps.get(AisRedisKeys.WEATHER_METAR)).thenReturn(mapper.writeValueAsString(
                AisSnapshotEnvelope.fresh(
                        new MetarFeedSnapshot(1, now, List.of(
                                new MetarStationSnapshot("VVTS", "Tan Son Nhat", 10.8188, 106.6520, 6.5, 9.0, 180, "VFR"))),
                        now, AisRedisKeys.WEATHER_METAR_FRESHNESS, "weather-ais-metar-redis")));

        RedisForesightAisReader aisReader = new RedisForesightAisReader(
                ConflictTestAssembler.providerOf(redisTemplate),
                ConflictTestAssembler.providerOf(mapper),
                new ForesightUpstreamDegradationTracker(null),
                fixedClock);

        ForesightTierHttpClient tierHttpClient = mock(ForesightTierHttpClient.class);
        ForesightInteropAdapter adapter = new ForesightInteropAdapter(tierHttpClient, aisReader, coordAdapter);

        var aircraft = adapter.getAdsbAircraft();
        assertThat(aircraft).hasSize(1);
        assertThat(aircraft.getFirst().callsign()).isEqualTo("HVN214");
        assertThat(aircraft.getFirst().trackDeg()).isEqualTo(250.0);
        assertThat(aircraft.getFirst().groundSpeedKt()).isEqualTo(180.0);

        DegradedData<List<com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm>> metars =
                adapter.fetchMetarReports();
        assertThat(metars.isLive()).isTrue();
        assertThat(metars.data()).hasSize(1);
        assertThat(metars.data().getFirst().icaoId()).isEqualTo("VVTS");
        assertThat(metars.data().getFirst().windSpeedMs()).isEqualTo(6.5);

        adapter.resolveConflictsForFlight("flt-1", "flt-2", "altitude_change", Map.of("targetAltitude", 130.0));

        verify(conflictService).resolveConflict(eq("cnf-pair-1"), any(), eq("foresight_4d"));
        assertThat(harness.commitCount.get()).isGreaterThanOrEqualTo(1);
    }

    @Test
    @DisplayName("AlertEventsConsumer routes external utm.alert.events Kafka messages into in-process AlertCommandPort")
    void alertEventsConsumer_forwardsKafkaPayloadIntoAlertCommandPort() {
        AlertCommandPort alertCommandPort = mock(AlertCommandPort.class);
        AlertEventsConsumer consumer = new AlertEventsConsumer(alertCommandPort);

        consumer.onAlertEventReceived("flt-9", new AlertPostVm(
                "LATERAL_CORRIDOR_BREACH", "HIGH", "flt-9", "drn-9", "hub-1",
                "Corridor breach from flight-ops", Map.of("crossTrackErrorM", 22.5)));

        verify(alertCommandPort).triggerAlert(any(AlertTriggerCommand.class));
    }

    @Test
    @DisplayName("Spring @Transactional AOP proxy does not double-open REQUIRES_NEW transactions on port adapters and runs DecisionEngine outside DB transaction")
    void springTransactionalProxy_portAdaptersAvoidNestedRequiresNewDoublingAndRunDecisionEngineOutsideTx() {
        JpaTxTestHarness harness = new JpaTxTestHarness();
        AlertRepository alertRepository = mock(AlertRepository.class);
        EmergencyIncidentRepository incidentRepository = mock(EmergencyIncidentRepository.class);
        DecisionEngineService decisionEngine = mock(DecisionEngineService.class);
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);

        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("alert.save");
            return inv.getArgument(0);
        });
        when(incidentRepository.findFirstByDroneIdAndEmergencyTypeAndStatusInOrderByDetectedAtDesc(any(), any(), anyList()))
                .thenAnswer(inv -> {
                    harness.requireActiveTransaction("incident.findOpen");
                    return Optional.empty();
                });
        when(incidentRepository.existsByIncidentNumber(any())).thenReturn(false);
        when(incidentRepository.save(any(EmergencyIncident.class))).thenAnswer(inv -> {
            harness.requireActiveTransaction("incident.save");
            EmergencyIncident saved = inv.getArgument(0);
            if (saved.getId() == null) {
                saved.setId("inc-proxy-1");
            }
            return saved;
        });

        AtomicReference<Object> txResourceDuringDecisionEngine = new AtomicReference<>("UNSET");
        AtomicInteger openTxCountDuringDecisionEngine = new AtomicInteger(-1);
        doAnswer(inv -> {
            txResourceDuringDecisionEngine.set(TransactionSynchronizationManager.getResource(harness.emf));
            openTxCountDuringDecisionEngine.set(harness.activeTxCount.get());
            return null;
        }).when(decisionEngine).processEmergency(any(EmergencyIncident.class));

        AlertLifecycleUseCase alertLifecycle = new AlertLifecycleUseCase(
                alertRepository, Mappers.getMapper(AlertMapper.class), new AlertNotificationBroadcaster(messagingTemplate));
        AlertCommandPort proxiedAlertPort = wrapWithSpringTxProxy(
                AlertCommandPort.class,
                AlertCommandPortAdapter.createForTest(alertLifecycle, harness.transactionManager),
                harness.transactionManager);

        proxiedAlertPort.triggerAlert(new AlertTriggerCommand(
                "CONFLICT_PROXIMITY", "CRITICAL", "flt-1", "drn-1", "hub-1",
                "cnf-1", null, "Proximity alert", Map.of()));
        assertThat(harness.maxConcurrentActiveTx.get()).isEqualTo(1);

        harness.resetConcurrencyCounters();
        EmergencyTransactionSupport txSupport = new EmergencyTransactionSupport(
                EmergencyTestAssembler.providerOf(harness.txTemplate));
        EmergencyProtocolMatcher matcher = new EmergencyProtocolMatcher();
        EmergencyIncidentMapper incidentMapper = Mappers.getMapper(EmergencyIncidentMapper.class);
        EmergencyNotificationBroadcaster broadcaster = new EmergencyNotificationBroadcaster(
                incidentMapper, messagingTemplate, matcher, EmergencyTestAssembler.providerOf(null), txSupport);
        EmergencyIncidentLifecycleUseCase incidentLifecycle = new EmergencyIncidentLifecycleUseCase(
                incidentRepository, incidentMapper, decisionEngine, proxiedAlertPort, matcher, broadcaster, txSupport);
        EmergencyIncidentServiceImpl incidentService = new EmergencyIncidentServiceImpl(
                incidentLifecycle, new EmergencyIncidentAnalyticsUseCase(incidentRepository));
        EmergencyCommandPort proxiedEmergencyPort = wrapWithSpringTxProxy(
                EmergencyCommandPort.class,
                EmergencyCommandPortAdapter.createForTest(incidentService, harness.transactionManager),
                harness.transactionManager);

        harness.txTemplate.executeWithoutResult(status -> proxiedEmergencyPort.reportCollisionIncident(
                new CollisionIncidentCommand(
                        "drn-1", "flt-1", "cnf-1", "COLLISION_AIRCRAFT", "CRITICAL",
                        "NMAC collision risk", 10.77, 106.70, 95.0, Map.of("conflictId", "cnf-1"), "CLIMB")));

        verify(decisionEngine).processEmergency(any(EmergencyIncident.class));
        assertThat(txResourceDuringDecisionEngine.get()).isNull();
        assertThat(openTxCountDuringDecisionEngine.get()).isEqualTo(1);
        assertThat(harness.maxConcurrentActiveTx.get()).isEqualTo(2);
    }

    @SuppressWarnings("unchecked")
    private static <T> T wrapWithSpringTxProxy(Class<T> iface, T target, JpaTransactionManager txManager) {
        TransactionInterceptor interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(txManager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        interceptor.afterPropertiesSet();
        ProxyFactory factory = new ProxyFactory(target);
        factory.addInterface(iface);
        factory.addAdvice(interceptor);
        return (T) factory.getProxy();
    }

    private static final class JpaTxTestHarness {
        final EntityManagerFactory emf = mock(EntityManagerFactory.class);
        final JpaTransactionManager transactionManager;
        final TransactionTemplate txTemplate;
        final AtomicInteger commitCount = new AtomicInteger();
        final AtomicInteger activeTxCount = new AtomicInteger();
        final AtomicInteger maxConcurrentActiveTx = new AtomicInteger();

        void resetConcurrencyCounters() {
            maxConcurrentActiveTx.set(0);
        }

        JpaTxTestHarness() {
            when(emf.createEntityManager()).thenAnswer(inv -> createTrackingEntityManager());
            this.transactionManager = new JpaTransactionManager(emf);
            this.transactionManager.afterPropertiesSet();
            this.txTemplate = new TransactionTemplate(transactionManager);
        }

        void requireActiveTransaction(String operation) {
            Object resource = TransactionSynchronizationManager.getResource(emf);
            if (!(resource instanceof EntityManagerHolder holder)) {
                throw new TransactionRequiredException("No EntityManagerHolder bound for " + operation);
            }
            EntityManager em = holder.getEntityManager();
            if (em == null || !em.isOpen() || !em.getTransaction().isActive()) {
                throw new TransactionRequiredException("No active transaction is in progress for " + operation);
            }
        }

        private EntityManager createTrackingEntityManager() {
            EntityManager em = mock(EntityManager.class);
            EntityTransaction tx = mock(EntityTransaction.class);
            AtomicBoolean open = new AtomicBoolean(true);
            AtomicBoolean active = new AtomicBoolean(false);
            AtomicBoolean rollbackOnly = new AtomicBoolean(false);

            doAnswer(inv -> {
                active.set(true);
                int current = activeTxCount.incrementAndGet();
                maxConcurrentActiveTx.accumulateAndGet(current, Math::max);
                return null;
            }).when(tx).begin();
            doAnswer(inv -> {
                if (!active.get()) {
                    throw new IllegalStateException("Cannot commit inactive EntityTransaction");
                }
                active.set(false);
                activeTxCount.decrementAndGet();
                commitCount.incrementAndGet();
                return null;
            }).when(tx).commit();
            doAnswer(inv -> {
                if (active.getAndSet(false)) {
                    activeTxCount.decrementAndGet();
                }
                return null;
            }).when(tx).rollback();
            when(tx.isActive()).thenAnswer(inv -> active.get());
            when(tx.getRollbackOnly()).thenAnswer(inv -> rollbackOnly.get());
            doAnswer(inv -> {
                rollbackOnly.set(true);
                return null;
            }).when(tx).setRollbackOnly();

            when(em.getTransaction()).thenReturn(tx);
            when(em.isOpen()).thenAnswer(inv -> open.get());
            doAnswer(inv -> {
                open.set(false);
                return null;
            }).when(em).close();
            doAnswer(inv -> {
                if (!open.get() || !active.get()) {
                    throw new TransactionRequiredException("No transaction is in progress for flush");
                }
                return null;
            }).when(em).flush();
            return em;
        }
    }
}
