package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Predicate;

@Component
@Slf4j
public class TelemetryForwardingCoordinator {

    private static final long DB_TOUCH_INTERVAL_MS = 5_000L;
    private static final long FLIGHT_LOOKUP_NEGATIVE_TTL_MS = 10_000L;
    private static final long STALE_TRACKER_TTL_MS = TimeUnit.MINUTES.toMillis(15);
    private static final long ACTIVE_FLIGHT_CACHE_TTL_MS = TimeUnit.MINUTES.toMillis(60);

    private final TelemetryIngestPort telemetryIngestPort;
    private final ConnectivityFlightProjectionHandler flightProjectionHandler;
    private final MessageNormalizerService normalizerService;
    private final MavlinkProperties mavlinkProperties;
    private final AdaptiveRatePolicy adaptiveRatePolicy;
    private final DevicePresenceBatcher presenceBatcher;
    private final TelemetryForwardQueue forwardQueue;

    private final Map<String, String> activeFlightByDrone = new ConcurrentHashMap<>();
    private final Map<String, Instant> activeFlightCachedAt = new ConcurrentHashMap<>();
    private final Map<String, Instant> flightLookupEmptyAt = new ConcurrentHashMap<>();
    private final Map<String, TelemetryMode> cachedModesByDevice = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastForwardByDevice = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastDbTouchByDevice = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> telemetryCountByProtocol = new ConcurrentHashMap<>();

    public TelemetryForwardingCoordinator(
            DeviceRegistrationRepository deviceRegistrationRepository,
            TelemetryIngestPort telemetryIngestPort,
            ConnectivityFlightProjectionHandler flightProjectionHandler,
            MessageNormalizerService normalizerService,
            MavlinkProperties mavlinkProperties,
            AdaptiveRatePolicy adaptiveRatePolicy,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.telemetryIngestPort = telemetryIngestPort;
        this.flightProjectionHandler = flightProjectionHandler;
        this.normalizerService = normalizerService;
        this.mavlinkProperties = mavlinkProperties != null ? mavlinkProperties : new MavlinkProperties();
        this.adaptiveRatePolicy = adaptiveRatePolicy != null ? adaptiveRatePolicy : new AdaptiveRatePolicy();
        this.presenceBatcher = new DevicePresenceBatcher(
                deviceRegistrationRepository,
                deviceEventPublisher,
                transactionTemplate,
                this::cacheMode);
        this.forwardQueue = new TelemetryForwardQueue(
                this::processBatch,
                presenceBatcher::hasPendingFlushDue,
                () -> presenceBatcher.flushIfDue(false));
    }

    public void initProtocolCounter(String protocolKey) {
        telemetryCountByProtocol.putIfAbsent(protocolKey, new AtomicLong());
    }

    public void shutdown() {
        forwardQueue.shutdown();
    }

    public long getDroppedTelemetryCount() {
        return forwardQueue.getDroppedCount();
    }

    @Scheduled(fixedDelay = 1_000L)
    public void flushPendingPresenceTouches() {
        if (!forwardQueue.isStopped()) {
            presenceBatcher.flushIfDue(true);
        }
    }

    public void handleTelemetry(NormalizedTelemetryMessage msg, Consumer<String> onRevokedDevice) {
        if (forwardQueue.isStopped() || !normalizerService.isValidTelemetry(msg)) {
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

        boolean flushPresenceNow = touchDue && presenceBatcher.recordTouch(deviceId, now, onRevokedDevice);
        if (forwardDue) {
            forwardQueue.enqueue(msg, now);
        } else if (flushPresenceNow) {
            forwardQueue.triggerAuxiliaryFlush();
        }
    }

    public boolean touchDevicePresence(String deviceId, Consumer<String> onRevokedDevice) {
        return presenceBatcher.touchDevicePresenceNow(deviceId, onRevokedDevice);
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
        presenceBatcher.evict(cleanId);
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
        presenceBatcher.cleanupStale(trackerCutoff);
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

    private void processBatch(List<NormalizedTelemetryMessage> batch) {
        try {
            Set<String> revokedIds = presenceBatcher.flushIfDue(false);
            if (!revokedIds.isEmpty()) {
                batch.removeIf(msg -> revokedIds.contains(msg.deviceId()));
                if (batch.isEmpty()) {
                    return;
                }
            }
            Instant now = Instant.now();
            if (batch.size() == 1) {
                NormalizedTelemetryMessage msg = batch.getFirst();
                String flightId = resolveActiveFlightId(msg.droneId(), now);
                if (telemetryIngestPort.ingestFromGateway(normalizerService.toTelemetryIngestCommand(msg, flightId))) {
                    incrementProtocolCounter(msg.protocol());
                }
                return;
            }
            List<TelemetryIngestCommand> commands = new ArrayList<>(batch.size());
            List<NormalizedTelemetryMessage> dispatched = new ArrayList<>(batch.size());
            for (NormalizedTelemetryMessage msg : batch) {
                String flightId = resolveActiveFlightId(msg.droneId(), now);
                TelemetryIngestCommand command = normalizerService.toTelemetryIngestCommand(msg, flightId);
                if (command != null && command.droneId() != null && !command.droneId().isBlank()) {
                    commands.add(command);
                    dispatched.add(msg);
                }
            }
            if (commands.isEmpty()) {
                return;
            }
            int forwarded = telemetryIngestPort.ingestBatchFromGateway(commands);
            if (forwarded >= dispatched.size()) {
                for (NormalizedTelemetryMessage msg : dispatched) {
                    incrementProtocolCounter(msg.protocol());
                }
            } else if (forwarded > 0) {
                for (int i = 0; i < forwarded; i++) {
                    incrementProtocolCounter(dispatched.get(i).protocol());
                }
            }
        } catch (Exception ex) {
            log.debug("Async telemetry batch forwarding failed ({} packet(s)): {}", batch.size(), ex.getMessage());
        }
    }

    private void incrementProtocolCounter(String protocol) {
        if (protocol != null) {
            telemetryCountByProtocol
                    .computeIfAbsent(protocol.toLowerCase(Locale.ROOT), k -> new AtomicLong())
                    .incrementAndGet();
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
        boolean[] claimed = new boolean[1];
        tracker.compute(deviceId, (key, last) -> {
            if (last != null && (now.toEpochMilli() - last.toEpochMilli()) < intervalMs) {
                return last;
            }
            claimed[0] = true;
            return now;
        });
        return claimed[0];
    }
}
