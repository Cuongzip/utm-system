package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.api.viewmodel.client.ConnectivityDeviceBriefVm;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryLatestVm;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.client.ConnectivityClientService;
import com.utm.simulation.simulation.infrastructure.client.TelemetryClientService;
import com.utm.simulation.simulation.infrastructure.external.ExternalTakeoverDetector;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import com.utm.simulation.simulation.infrastructure.telemetry.TelemetryBatchFlusher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Batched Simulation Persistence & Coalesced Takeover Sweep")
class SimulationStatePersistenceBatchTest {

    @Mock
    private SimulationSessionRepository sessionRepository;
    @Mock
    private SimulationEventRepository eventRepository;
    @Mock
    private SimulationMapper simulationMapper;
    @Mock
    private ConnectivityClientService connectivityClient;
    @Mock
    private TelemetryClientService telemetryClient;
    @Mock
    private PlatformTransactionManager transactionManager;

    private final AtomicInteger txCount = new AtomicInteger();
    private SimulationRuntimeRegistry runtimeRegistry;
    private SimulationStatePersistenceService persistenceService;

    @BeforeEach
    void setUp() {
        txCount.set(0);
        lenient().when(transactionManager.getTransaction(any())).thenAnswer(inv -> {
            txCount.incrementAndGet();
            return new SimpleTransactionStatus();
        });
        runtimeRegistry = new SimulationRuntimeRegistry(new TelemetryBatchFlusher(telemetryClient));
        persistenceService = new SimulationStatePersistenceService(
                sessionRepository, eventRepository, simulationMapper,
                runtimeRegistry, null, new TransactionTemplate(transactionManager), 60_000L);
    }

    @AfterEach
    void tearDown() {
        persistenceService.stopAndFlush();
        runtimeRegistry.cleanup();
    }

    @Test
    @DisplayName("50 enqueued periodic snapshots (with duplicates) flush in 1 transaction with 1 findAllById and 1 saveAll")
    @SuppressWarnings("unchecked")
    void enqueueAndFlush_50SessionsWithDuplicates_executesSingleBatchedTransaction() {
        persistenceService.startBatchFlusher();
        List<SimulationSession> entities = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            String id = "s-" + i;
            entities.add(SimulationSession.builder().id(id).droneId("d-" + i).status(SimulationStatus.RUNNING).build());
            persistenceService.enqueueOrPersistRuntimeState(snapshot(id, SimulationStatus.RUNNING, 90.0));
            persistenceService.enqueueOrPersistRuntimeState(snapshot(id, SimulationStatus.RUNNING, 85.0 - i * 0.1));
        }

        verify(sessionRepository, never()).findById(any());
        verify(sessionRepository, never()).save(any());
        assertThat(txCount.get()).isZero();

        when(sessionRepository.findAllById(anyIterable())).thenReturn(entities);
        when(sessionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        int saved = persistenceService.flushPendingSnapshots();
        assertThat(saved).isEqualTo(50);
        assertThat(txCount.get()).isEqualTo(1);
        verify(sessionRepository, times(1)).findAllById(anyIterable());
        ArgumentCaptor<List<SimulationSession>> captor = ArgumentCaptor.forClass(List.class);
        verify(sessionRepository, times(1)).saveAll(captor.capture());
        assertThat(captor.getValue()).hasSize(50);
        assertThat(captor.getValue().getFirst().getCurrentBattery()).isEqualTo(85.0);
        assertThat(persistenceService.flushPendingSnapshots()).isZero();
    }

    @Test
    @DisplayName("Terminal snapshot persists synchronously, discards pending entry, and stale RUNNING never overwrites STOPPED or PAUSED")
    void terminalAndPausedGuards_preventStalePeriodicOverwrite() {
        persistenceService.startBatchFlusher();
        SimulationSession stopped = SimulationSession.builder().id("s-1").droneId("d-1").status(SimulationStatus.RUNNING).build();
        SimulationSession paused = SimulationSession.builder().id("s-2").droneId("d-2").status(SimulationStatus.PAUSED).build();

        persistenceService.enqueueOrPersistRuntimeState(snapshot("s-1", SimulationStatus.RUNNING, 80.0));
        persistenceService.enqueueOrPersistRuntimeState(snapshot("s-2", SimulationStatus.RUNNING, 75.0));

        when(sessionRepository.findById("s-1")).thenReturn(Optional.of(stopped));
        when(sessionRepository.save(stopped)).thenReturn(stopped);
        persistenceService.enqueueOrPersistRuntimeState(snapshot("s-1", SimulationStatus.STOPPED, 79.0));
        assertThat(stopped.getStatus()).isEqualTo(SimulationStatus.STOPPED);
        verify(sessionRepository, times(1)).save(stopped);

        persistenceService.enqueueOrPersistRuntimeState(snapshot("s-1", SimulationStatus.RUNNING, 70.0));
        when(sessionRepository.findAllById(anyIterable())).thenReturn(List.of(stopped, paused));
        int flushed = persistenceService.flushPendingSnapshots();
        assertThat(flushed).isZero();
        assertThat(stopped.getStatus()).isEqualTo(SimulationStatus.STOPPED);
        assertThat(stopped.getCurrentBattery()).isEqualTo(79.0);
        assertThat(paused.getStatus()).isEqualTo(SimulationStatus.PAUSED);
    }

    @Test
    @DisplayName("Optimistic locking conflict in batch falls back to individual persistence without dropping other sessions")
    void batchOptimisticLock_fallsBackToIndividualSaves() {
        SimulationSession s1 = SimulationSession.builder().id("s-1").droneId("d-1").status(SimulationStatus.RUNNING).build();
        SimulationSession s2 = SimulationSession.builder().id("s-2").droneId("d-2").status(SimulationStatus.RUNNING).build();
        when(sessionRepository.findAllById(anyIterable())).thenReturn(List.of(s1, s2));
        when(sessionRepository.saveAll(anyList())).thenThrow(new OptimisticLockingFailureException("stale version"));
        when(sessionRepository.findById("s-1")).thenReturn(Optional.of(s1));
        when(sessionRepository.findById("s-2")).thenReturn(Optional.of(s2));

        persistenceService.persistRuntimeStatesBatch(List.of(
                snapshot("s-1", SimulationStatus.RUNNING, 60.0),
                snapshot("s-2", SimulationStatus.RUNNING, 55.0)));

        verify(sessionRepository, times(1)).save(s1);
        verify(sessionRepository, times(1)).save(s2);
    }

    @Test
    @DisplayName("ExternalTakeoverDetector coalesces 500 UAV sweep checks into 2 bulk calls per window and avoids fallback storm on 5xx")
    void takeoverSweep_500Uavs_coalescesToTwoBulkCallsPerWindow() {
        AtomicLong millis = new AtomicLong(1_700_000_000_000L);
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(millis.get()); }
        };
        ZonedDateTime now = ZonedDateTime.now(clock);
        when(connectivityClient.supportsBulkOnlineDevices()).thenReturn(true);
        when(telemetryClient.supportsBulkActiveTelemetry()).thenReturn(true);
        when(connectivityClient.getOnlineDevices()).thenReturn(Optional.of(List.of(
                new ConnectivityDeviceBriefVm("dev-1", "drone-7", "PX4-7", "ACTIVE", "ONLINE", "ws-1", now.minusSeconds(2)),
                new ConnectivityDeviceBriefVm("dev-2", "drone-8", "PX4-8", "REVOKED", "ONLINE", "ws-2", now.minusSeconds(2)),
                new ConnectivityDeviceBriefVm("dev-3", "drone-9", "PX4-9", "ACTIVE", "ONLINE", "ws-3", now.minusSeconds(45)))));
        when(telemetryClient.getActiveTelemetry()).thenReturn(Optional.of(List.of(
                new TelemetryLatestVm("drone-42", "flight-42", 10.7, 106.7, 50.0, 10.0, 90.0, 88.0, now.minusSeconds(1), "mavlink"),
                new TelemetryLatestVm("drone-43", "flight-43", 10.7, 106.7, 50.0, 10.0, 90.0, 88.0, now.minusSeconds(1), "simulation"))));

        ExternalTakeoverDetector detector = new ExternalTakeoverDetector(connectivityClient, telemetryClient, clock);
        int activeCount = 0;
        for (int i = 0; i < 500; i++) {
            boolean active = detector.isExternalHardwareActiveForSweep("drone-" + i, "flight-" + i, 10_000L, null);
            if (active) activeCount++;
            if (i == 7 || i == 42) {
                assertThat(active).as("drone-%d should be detected", i).isTrue();
            } else {
                assertThat(active).as("drone-%d should stay simulated", i).isFalse();
            }
        }
        assertThat(activeCount).isEqualTo(2);
        verify(connectivityClient, times(1)).getOnlineDevices();
        verify(telemetryClient, times(1)).getActiveTelemetry();
        verify(connectivityClient, never()).hasActiveExternalConnection(any());
        verify(telemetryClient, never()).getLatestFlightTelemetry(any());
        verify(telemetryClient, never()).getLatestDroneTelemetry(any());

        millis.addAndGet(11_000L);
        when(connectivityClient.getOnlineDevices()).thenReturn(Optional.empty());
        when(telemetryClient.getActiveTelemetry()).thenReturn(Optional.empty());
        for (int i = 0; i < 50; i++) {
            assertThat(detector.isExternalHardwareActiveForSweep("drone-" + i, "flight-" + i, 10_000L, null)).isFalse();
        }
        verify(connectivityClient, times(2)).getOnlineDevices();
        verify(connectivityClient, never()).hasActiveExternalConnection(any());
    }

    private static RuntimeSnapshot snapshot(String sessionId, SimulationStatus status, double battery) {
        return new RuntimeSnapshot(
                sessionId, "d-" + sessionId, status, 12.0, 1.0,
                10.77, 106.70, 50.0, 90.0, battery, battery,
                25.0, 500.0, 1, null, false, false, false, false, false, 0.0);
    }
}
