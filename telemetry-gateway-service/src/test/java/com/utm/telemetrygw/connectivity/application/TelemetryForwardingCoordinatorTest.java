package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: TelemetryForwardingCoordinator Micro-Batching & Presence Coalescing")
class TelemetryForwardingCoordinatorTest {

    @Test
    @DisplayName("Micro-batches 500 concurrent device frames into ingestBatchFromGateway with zero drops")
    void handleTelemetry_burstOf500ConcurrentFrames_batchesWithZeroDrops() throws Exception {
        DeviceRegistrationRepository deviceRepo = mock(DeviceRegistrationRepository.class);
        TelemetryIngestPort ingestPort = mock(TelemetryIngestPort.class);
        ConnectivityFlightProjectionHandler flightProjection = mock(ConnectivityFlightProjectionHandler.class);

        when(deviceRepo.findAllById(any())).thenReturn(List.of());
        when(flightProjection.findActiveFlightIdByDroneId(any())).thenReturn(Optional.empty());

        int totalFrames = 500;
        AtomicInteger forwardedCount = new AtomicInteger();
        AtomicInteger batchCalls = new AtomicInteger();
        Set<String> seenDrones = ConcurrentHashMap.newKeySet();
        CountDownLatch allForwarded = new CountDownLatch(1);

        when(ingestPort.ingestFromGateway(any(TelemetryIngestCommand.class))).thenAnswer(inv -> {
            TelemetryIngestCommand cmd = inv.getArgument(0);
            seenDrones.add(cmd.droneId());
            if (forwardedCount.incrementAndGet() == totalFrames) {
                allForwarded.countDown();
            }
            return true;
        });
        when(ingestPort.ingestBatchFromGateway(anyList())).thenAnswer(inv -> {
            List<TelemetryIngestCommand> cmds = inv.getArgument(0);
            batchCalls.incrementAndGet();
            for (TelemetryIngestCommand cmd : cmds) {
                seenDrones.add(cmd.droneId());
            }
            if (forwardedCount.addAndGet(cmds.size()) == totalFrames) {
                allForwarded.countDown();
            }
            return cmds.size();
        });

        TelemetryForwardingCoordinator coordinator = newCoordinator(deviceRepo, ingestPort, flightProjection, null);
        try {
            for (int i = 0; i < totalFrames; i++) {
                coordinator.handleTelemetry(sampleMessage("dev-" + i, "drone-" + i), id -> {
                });
            }
            assertThat(allForwarded.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(coordinator.getDroppedTelemetryCount()).isZero();
            assertThat(seenDrones).hasSize(totalFrames);
            assertThat(batchCalls.get()).isGreaterThanOrEqualTo(1).isLessThan(totalFrames);
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    @DisplayName("Coalesces presence touches for known-online devices into one batch UPDATE and reconciles on mismatch")
    @SuppressWarnings("unchecked")
    void presenceBatcher_knownOnlineAndMismatch_usesSingleBatchUpdateThenReconciles() {
        DeviceRegistrationRepository deviceRepo = mock(DeviceRegistrationRepository.class);
        ConnectivityDeviceEventPublisher eventPublisher = mock(ConnectivityDeviceEventPublisher.class);
        TelemetryIngestPort ingestPort = mock(TelemetryIngestPort.class);

        DeviceRegistration online1 = device("dev-1", "drn-1", DeviceRegistrationStatus.ACTIVE, DeviceConnectionStatus.ONLINE);
        DeviceRegistration online2 = device("dev-2", "drn-2", DeviceRegistrationStatus.ACTIVE, DeviceConnectionStatus.ONLINE);
        when(deviceRepo.findById("dev-1")).thenReturn(Optional.of(online1));
        when(deviceRepo.findById("dev-2")).thenReturn(Optional.of(online2));

        TelemetryForwardingCoordinator coordinator = newCoordinator(deviceRepo, ingestPort, null, eventPublisher);
        try {
            assertThat(coordinator.touchDevicePresence("dev-1", null)).isTrue();
            assertThat(coordinator.touchDevicePresence("dev-2", null)).isTrue();

            when(deviceRepo.touchPresenceBatch(anyCollection(), eq(DeviceConnectionStatus.ONLINE), any()))
                    .thenAnswer(inv -> ((Collection<String>) inv.getArgument(0)).size());

            coordinator.handleTelemetry(sampleMessage("dev-1", "drn-1"), id -> {
            });
            coordinator.handleTelemetry(sampleMessage("dev-2", "drn-2"), id -> {
            });
            coordinator.flushPendingPresenceTouches();

            verify(deviceRepo, atLeastOnce()).touchPresenceBatch(anyCollection(), eq(DeviceConnectionStatus.ONLINE), any());
            verify(deviceRepo, never()).findAllById(any());
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    @DisplayName("Reconciles via single findAllById when batch presence UPDATE returns fewer rows than expected")
    @SuppressWarnings("unchecked")
    void presenceBatcher_partialUpdateCount_reconcilesRevokedAndOfflineDevices() {
        DeviceRegistrationRepository deviceRepo = mock(DeviceRegistrationRepository.class);
        ConnectivityDeviceEventPublisher eventPublisher = mock(ConnectivityDeviceEventPublisher.class);
        TelemetryIngestPort ingestPort = mock(TelemetryIngestPort.class);

        DeviceRegistration online1 = device("dev-1", "drn-1", DeviceRegistrationStatus.ACTIVE, DeviceConnectionStatus.ONLINE);
        DeviceRegistration online2 = device("dev-2", "drn-2", DeviceRegistrationStatus.ACTIVE, DeviceConnectionStatus.ONLINE);
        DeviceRegistration revoked2 = device("dev-2", "drn-2", DeviceRegistrationStatus.REVOKED, DeviceConnectionStatus.OFFLINE);
        when(deviceRepo.findById("dev-1")).thenReturn(Optional.of(online1));
        when(deviceRepo.findById("dev-2")).thenReturn(Optional.of(online2));

        TelemetryForwardingCoordinator coordinator = newCoordinator(deviceRepo, ingestPort, null, eventPublisher);
        Set<String> evicted = ConcurrentHashMap.newKeySet();
        try {
            assertThat(coordinator.touchDevicePresence("dev-1", evicted::add)).isTrue();
            assertThat(coordinator.touchDevicePresence("dev-2", evicted::add)).isTrue();

            AtomicInteger batchCall = new AtomicInteger();
            when(deviceRepo.touchPresenceBatch(anyCollection(), eq(DeviceConnectionStatus.ONLINE), any()))
                    .thenAnswer(inv -> {
                        int size = ((Collection<String>) inv.getArgument(0)).size();
                        return batchCall.incrementAndGet() == 1 ? size - 1 : size;
                    });
            when(deviceRepo.findAllById(any())).thenReturn(List.of(online1, revoked2));

            coordinator.handleTelemetry(sampleMessage("dev-1", "drn-1"), evicted::add);
            coordinator.handleTelemetry(sampleMessage("dev-2", "drn-2"), evicted::add);
            coordinator.flushPendingPresenceTouches();

            verify(deviceRepo, atLeastOnce()).findAllById(any());
            assertThat(evicted).contains("dev-2");
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    @DisplayName("Evicts revoked device during unverified batch presence flush and skips forwarding its telemetry")
    void handleTelemetry_revokedUnverifiedDevice_evictsAndDropsFrame() throws Exception {
        DeviceRegistrationRepository deviceRepo = mock(DeviceRegistrationRepository.class);
        TelemetryIngestPort ingestPort = mock(TelemetryIngestPort.class);
        ConnectivityDeviceEventPublisher eventPublisher = mock(ConnectivityDeviceEventPublisher.class);

        DeviceRegistration revoked = device("dev-rev", "drn-rev", DeviceRegistrationStatus.REVOKED, DeviceConnectionStatus.OFFLINE);
        DeviceRegistration offline = device("dev-off", "drn-off", DeviceRegistrationStatus.ACTIVE, DeviceConnectionStatus.OFFLINE);
        when(deviceRepo.findAllById(any())).thenAnswer(inv -> {
            Iterable<String> ids = inv.getArgument(0);
            List<DeviceRegistration> found = new ArrayList<>();
            for (String id : ids) {
                if ("dev-rev".equals(id)) found.add(revoked);
                if ("dev-off".equals(id)) found.add(offline);
            }
            return found;
        });
        when(deviceRepo.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(ingestPort.ingestFromGateway(any())).thenReturn(true);
        when(ingestPort.ingestBatchFromGateway(anyList())).thenAnswer(inv -> ((List<?>) inv.getArgument(0)).size());

        Set<String> evicted = ConcurrentHashMap.newKeySet();
        CountDownLatch evictedLatch = new CountDownLatch(1);
        TelemetryForwardingCoordinator coordinator = newCoordinator(deviceRepo, ingestPort, null, eventPublisher);
        try {
            coordinator.handleTelemetry(sampleMessage("dev-rev", "drn-rev"), id -> {
                evicted.add(id);
                evictedLatch.countDown();
            });
            coordinator.handleTelemetry(sampleMessage("dev-off", "drn-off"), evicted::add);
            assertThat(evictedLatch.await(2, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(50);
            assertThat(evicted).containsExactly("dev-rev");
            verify(eventPublisher, times(1)).publishDeviceConnected(offline);
            verify(ingestPort, never()).ingestFromGateway(
                    org.mockito.ArgumentMatchers.argThat(cmd -> cmd != null && "drn-rev".equals(cmd.droneId())));
        } finally {
            coordinator.shutdown();
        }
    }

    private static TelemetryForwardingCoordinator newCoordinator(
            DeviceRegistrationRepository deviceRepo,
            TelemetryIngestPort ingestPort,
            ConnectivityFlightProjectionHandler flightProjection,
            ConnectivityDeviceEventPublisher eventPublisher) {
        MavlinkProperties props = new MavlinkProperties();
        props.setTelemetryMinIntervalMs(10L);
        return new TelemetryForwardingCoordinator(
                deviceRepo,
                ingestPort,
                flightProjection,
                new MessageNormalizerService(new TelemetryProtocolNormalizer()),
                props,
                new AdaptiveRatePolicy(),
                eventPublisher,
                null);
    }

    private static DeviceRegistration device(
            String id, String droneId, DeviceRegistrationStatus regStatus, DeviceConnectionStatus connStatus) {
        return DeviceRegistration.builder()
                .id(id)
                .droneId(droneId)
                .deviceIdentifier("ID-" + id)
                .registrationStatus(regStatus)
                .connectionStatus(connStatus)
                .telemetryMode(TelemetryMode.NORMAL)
                .build();
    }

    private static NormalizedTelemetryMessage sampleMessage(String deviceId, String droneId) {
        return new NormalizedTelemetryMessage(
                deviceId, "ID-" + deviceId, droneId, "websocket",
                10.7769, 106.7009, 60.0, 50.0, 10.0, 0.2, 90.0,
                0.0, 0.0, 90.0, 82.0, 48.0, 32.0, 150.0, 90.0, 1.0, 12,
                "AUTO", "ACTIVE", true, List.of(), List.of(), ZonedDateTime.now(ZoneOffset.UTC));
    }
}
