package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

@Component
@Slf4j
public class TelemetryForwardingCoordinator {

    private static final long DB_TOUCH_INTERVAL_MS = 5_000L;
    private static final long FLIGHT_LOOKUP_NEGATIVE_TTL_MS = 10_000L;
    private static final int MAX_CONCURRENT_FORWARDS = 32;
    private static final long DROP_WARN_INTERVAL_MS = 10_000L;
    private static final long STALE_TRACKER_TTL_MS = TimeUnit.MINUTES.toMillis(15);
    private static final long ACTIVE_FLIGHT_CACHE_TTL_MS = TimeUnit.MINUTES.toMillis(60);

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final TelemetryIngestPort telemetryIngestPort;
    private final ConnectivityFlightProjectionHandler flightProjectionHandler;
    private final MessageNormalizerService normalizerService;
    private final MavlinkProperties mavlinkProperties;
    private final AdaptiveRatePolicy adaptiveRatePolicy;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;

    private final Map<String, String> activeFlightByDrone = new ConcurrentHashMap<>();
    private final Map<String, Instant> activeFlightCachedAt = new ConcurrentHashMap<>();
    private final Map<String, Instant> flightLookupEmptyAt = new ConcurrentHashMap<>();
    private final Map<String, TelemetryMode> cachedModesByDevice = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastForwardByDevice = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastDbTouchByDevice = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> telemetryCountByProtocol = new ConcurrentHashMap<>();
    private final Semaphore forwardPermits = new Semaphore(MAX_CONCURRENT_FORWARDS);
    private final ExecutorService telemetryForwardExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private final AtomicLong droppedTelemetryCount = new AtomicLong();
    private final AtomicLong lastDropWarnMs = new AtomicLong();

    public TelemetryForwardingCoordinator(
            DeviceRegistrationRepository deviceRegistrationRepository,
            TelemetryIngestPort telemetryIngestPort,
            ConnectivityFlightProjectionHandler flightProjectionHandler,
            MessageNormalizerService normalizerService,
            MavlinkProperties mavlinkProperties,
            AdaptiveRatePolicy adaptiveRatePolicy,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.telemetryIngestPort = telemetryIngestPort;
        this.flightProjectionHandler = flightProjectionHandler;
        this.normalizerService = normalizerService;
        this.mavlinkProperties = mavlinkProperties != null ? mavlinkProperties : new MavlinkProperties();
        this.adaptiveRatePolicy = adaptiveRatePolicy != null ? adaptiveRatePolicy : new AdaptiveRatePolicy();
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
    }

    public void initProtocolCounter(String protocolKey) {
        telemetryCountByProtocol.putIfAbsent(protocolKey, new AtomicLong());
    }

    public void shutdown() {
        telemetryForwardExecutor.shutdownNow();
    }

    public void handleTelemetry(NormalizedTelemetryMessage msg, Consumer<String> onRevokedDevice) {
        if (!normalizerService.isValidTelemetry(msg)) {
            return;
        }
        String deviceId = msg.deviceId();
        Instant now = Instant.now();

        boolean touchDue = claimIfDue(lastDbTouchByDevice, deviceId, now, DB_TOUCH_INTERVAL_MS);
        long minIntervalMs = resolveForwardIntervalMs(cachedModesByDevice.getOrDefault(deviceId, TelemetryMode.NORMAL));
        boolean forwardDue = claimIfDue(lastForwardByDevice, deviceId, now, minIntervalMs);
        if (!touchDue && !forwardDue) {
            return;
        }

        if (!forwardPermits.tryAcquire()) {
            long dropped = droppedTelemetryCount.incrementAndGet();
            long nowMs = now.toEpochMilli();
            long prevWarn = lastDropWarnMs.get();
            if (nowMs - prevWarn >= DROP_WARN_INTERVAL_MS && lastDropWarnMs.compareAndSet(prevWarn, nowMs)) {
                log.warn("Telemetry forwarding saturated (concurrency cap={}); dropped {} packet(s) so far (latest device={})",
                        MAX_CONCURRENT_FORWARDS, dropped, deviceId);
            }
            return;
        }
        try {
            telemetryForwardExecutor.execute(() -> {
                try {
                    processTelemetryAsync(msg, now, touchDue, forwardDue, onRevokedDevice);
                } finally {
                    forwardPermits.release();
                }
            });
        } catch (RejectedExecutionException ex) {
            forwardPermits.release();
        }
    }

    public boolean touchDevicePresence(String deviceId, Consumer<String> onRevokedDevice) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(runInTransactionResult(() -> {
                ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
                Optional<DeviceRegistration> regOpt = deviceRegistrationRepository.findById(deviceId);
                if (regOpt.isPresent()) {
                    DeviceRegistration reg = regOpt.get();
                    if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                        if (onRevokedDevice != null) {
                            onRevokedDevice.accept(deviceId);
                        }
                        return false;
                    }
                    if (reg.getTelemetryMode() != null) {
                        cachedModesByDevice.put(deviceId, reg.getTelemetryMode());
                    }
                    if (reg.getConnectionStatus() != DeviceConnectionStatus.ONLINE) {
                        reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                        reg.setLastSeenAt(now);
                        DeviceRegistration saved = deviceRegistrationRepository.save(reg);
                        if (deviceEventPublisher != null) {
                            deviceEventPublisher.publishDeviceConnected(saved != null ? saved : reg);
                        }
                        return true;
                    }
                }
                deviceRegistrationRepository.touchPresence(deviceId, DeviceConnectionStatus.ONLINE, now);
                return true;
            }));
        } catch (Exception ex) {
            log.debug("Failed periodic presence update for device {}: {}", deviceId, ex.getMessage());
            return true;
        }
    }

    public void cacheMode(String deviceId, TelemetryMode mode) {
        if (deviceId != null && !deviceId.isBlank() && mode != null) {
            cachedModesByDevice.put(deviceId, mode);
        }
    }

    public void evictDevice(String cleanId) {
        cachedModesByDevice.remove(cleanId);
        lastForwardByDevice.remove(cleanId);
        lastDbTouchByDevice.remove(cleanId);
    }

    public void markActiveFlight(String droneId, String flightId) {
        activeFlightByDrone.put(droneId, flightId);
        activeFlightCachedAt.put(droneId, Instant.now());
        flightLookupEmptyAt.remove(droneId);
    }

    public void clearActiveFlight(String droneId) {
        activeFlightByDrone.remove(droneId);
        activeFlightCachedAt.remove(droneId);
        flightLookupEmptyAt.remove(droneId);
    }

    public long getTelemetryCountForProtocol(String protocol) {
        if (protocol == null) {
            return 0L;
        }
        AtomicLong counter = telemetryCountByProtocol.get(protocol.toLowerCase(Locale.ROOT));
        return counter != null ? counter.get() : 0L;
    }

    public long resolveForwardIntervalMs(TelemetryMode mode) {
        return adaptiveRatePolicy.resolveForwardIntervalMs(mode, mavlinkProperties.getTelemetryMinIntervalMs());
    }

    public void cleanupStaleTrackingState(Predicate<String> isConnected) {
        Instant now = Instant.now();
        Instant emptyCutoff = now.minusMillis(FLIGHT_LOOKUP_NEGATIVE_TTL_MS * 2);
        Instant trackerCutoff = now.minusMillis(STALE_TRACKER_TTL_MS);
        Instant flightCutoff = now.minusMillis(ACTIVE_FLIGHT_CACHE_TTL_MS);

        flightLookupEmptyAt.entrySet().removeIf(e -> e.getValue().isBefore(emptyCutoff));
        lastForwardByDevice.entrySet().removeIf(e -> e.getValue().isBefore(trackerCutoff));
        lastDbTouchByDevice.entrySet().removeIf(e -> e.getValue().isBefore(trackerCutoff));
        cachedModesByDevice.keySet().removeIf(devId -> !isConnected.test(devId)
                && !lastForwardByDevice.containsKey(devId)
                && !lastDbTouchByDevice.containsKey(devId));
        activeFlightCachedAt.entrySet().removeIf(e -> {
            if (e.getValue().isBefore(flightCutoff)) {
                activeFlightByDrone.remove(e.getKey());
                return true;
            }
            return false;
        });
    }

    private void processTelemetryAsync(
            NormalizedTelemetryMessage msg, Instant now,
            boolean touchDue, boolean forwardDue, Consumer<String> onRevokedDevice) {
        try {
            if (touchDue && !touchDevicePresence(msg.deviceId(), onRevokedDevice)) {
                return;
            }
            if (!forwardDue) {
                return;
            }
            String flightId = resolveActiveFlightId(msg.droneId(), now);
            boolean forwarded = telemetryIngestPort.ingestFromGateway(
                    normalizerService.toTelemetryIngestCommand(msg, flightId));
            if (forwarded && msg.protocol() != null) {
                telemetryCountByProtocol
                        .computeIfAbsent(msg.protocol().toLowerCase(Locale.ROOT), k -> new AtomicLong())
                        .incrementAndGet();
            }
        } catch (Exception ex) {
            log.debug("Async telemetry forwarding failed for device {}: {}", msg.deviceId(), ex.getMessage());
        }
    }

    private String resolveActiveFlightId(String droneId, Instant now) {
        String cached = activeFlightByDrone.get(droneId);
        if (cached != null) {
            activeFlightCachedAt.put(droneId, now);
            return cached;
        }
        Instant emptyAt = flightLookupEmptyAt.get(droneId);
        if (emptyAt != null && (now.toEpochMilli() - emptyAt.toEpochMilli()) < FLIGHT_LOOKUP_NEGATIVE_TTL_MS) {
            return null;
        }
        Optional<String> flightOpt = flightProjectionHandler != null
                ? flightProjectionHandler.findActiveFlightIdByDroneId(droneId)
                : Optional.empty();
        if (flightOpt.isPresent()) {
            String flightId = flightOpt.get();
            activeFlightByDrone.put(droneId, flightId);
            activeFlightCachedAt.put(droneId, now);
            flightLookupEmptyAt.remove(droneId);
            return flightId;
        }
        flightLookupEmptyAt.put(droneId, now);
        return null;
    }

    private boolean claimIfDue(Map<String, Instant> tracker, String deviceId, Instant now, long intervalMs) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        Instant last = tracker.get(deviceId);
        if (last != null && (now.toEpochMilli() - last.toEpochMilli()) < intervalMs) {
            return false;
        }
        tracker.put(deviceId, now);
        return true;
    }

    private <T> T runInTransactionResult(Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }
}
