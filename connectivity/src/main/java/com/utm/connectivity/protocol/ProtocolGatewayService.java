package com.utm.connectivity.protocol;

import com.utm.connectivity.kafka.ConnectivityDeviceEventPublisher;
import com.utm.connectivity.kafka.ConnectivityFlightProjectionHandler;
import com.utm.connectivity.model.ConnectivityActiveFlightProjection;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.model.enumeration.TelemetryMode;
import com.utm.connectivity.protocol.mavlink.MavlinkProperties;
import com.utm.connectivity.protocol.model.ConnectedAdapterSession;
import com.utm.connectivity.protocol.model.NormalizedCommandAck;
import com.utm.connectivity.protocol.model.NormalizedTelemetryMessage;
import com.utm.connectivity.protocol.model.OutboundDroneCommand;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import com.utm.connectivity.service.CommandRouterService;
import com.utm.connectivity.service.client.TelemetryClientService;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent.WaypointSummary;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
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

@Service
@Slf4j
public class ProtocolGatewayService {

    private static final long DB_TOUCH_INTERVAL_MS = 5_000L;
    private static final long FLIGHT_LOOKUP_NEGATIVE_TTL_MS = 10_000L;
    private static final int MAX_CONCURRENT_FORWARDS = 32;
    private static final long DROP_WARN_INTERVAL_MS = 10_000L;
    private static final long STALE_TRACKER_TTL_MS = TimeUnit.MINUTES.toMillis(15);
    private static final long ACTIVE_FLIGHT_CACHE_TTL_MS = TimeUnit.MINUTES.toMillis(60);
    // ASTM F3411-22a NetMinUasLocRefreshFrequencyHz = 1 Hz for active airborne UAS.
    private static final long ASTM_AIRBORNE_MAX_INTERVAL_MS = 1_000L;
    private static final EnumMap<TelemetryMode, Long> UNIFIED_MODE_INTERVAL_MS = buildUnifiedModeIntervals();

    private final List<ProtocolAdapter> adapters;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final TelemetryClientService telemetryClientService;
    private final ConnectivityFlightProjectionHandler flightProjectionHandler;
    private final MessageNormalizerService normalizerService;
    private final MavlinkProperties mavlinkProperties;
    private final ObjectProvider<CommandRouterService> commandRouterServiceProvider;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;

    private final Map<String, ProtocolAdapter> adaptersByName = new ConcurrentHashMap<>();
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

    public ProtocolGatewayService(
            List<ProtocolAdapter> adapters,
            DeviceRegistrationRepository deviceRegistrationRepository,
            TelemetryClientService telemetryClientService,
            ConnectivityFlightProjectionHandler flightProjectionHandler,
            MessageNormalizerService normalizerService,
            MavlinkProperties mavlinkProperties,
            ObjectProvider<CommandRouterService> commandRouterServiceProvider) {
        this(adapters, deviceRegistrationRepository, telemetryClientService, flightProjectionHandler,
                normalizerService, mavlinkProperties, commandRouterServiceProvider, null, null);
    }

    @Autowired
    public ProtocolGatewayService(
            List<ProtocolAdapter> adapters,
            DeviceRegistrationRepository deviceRegistrationRepository,
            TelemetryClientService telemetryClientService,
            ConnectivityFlightProjectionHandler flightProjectionHandler,
            MessageNormalizerService normalizerService,
            MavlinkProperties mavlinkProperties,
            ObjectProvider<CommandRouterService> commandRouterServiceProvider,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate) {
        this.adapters = adapters != null ? adapters : List.of();
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.telemetryClientService = telemetryClientService;
        this.flightProjectionHandler = flightProjectionHandler;
        this.normalizerService = normalizerService;
        this.mavlinkProperties = mavlinkProperties != null ? mavlinkProperties : new MavlinkProperties();
        this.commandRouterServiceProvider = commandRouterServiceProvider;
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
    }

    @PostConstruct
    public void registerAdapters() {
        for (ProtocolAdapter adapter : adapters) {
            if (adapter == null) {
                continue;
            }
            adapter.setTelemetryHandler(this::handleTelemetry);
            adapter.setAckHandler(this::handleCommandAck);
            String key = adapter.getProtocolName().toLowerCase(Locale.ROOT);
            adaptersByName.put(key, adapter);
            telemetryCountByProtocol.putIfAbsent(key, new AtomicLong());
            log.info("Registered protocol adapter '{}' (enabled={})", key, adapter.isEnabled());
        }
    }

    @PreDestroy
    public void shutdown() {
        telemetryForwardExecutor.shutdownNow();
    }

    public void handleTelemetry(NormalizedTelemetryMessage msg) {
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
            if (nowMs - prevWarn >= DROP_WARN_INTERVAL_MS
                    && lastDropWarnMs.compareAndSet(prevWarn, nowMs)) {
                log.warn("Telemetry forwarding saturated (concurrency cap={}); dropped {} packet(s) so far (latest device={})",
                        MAX_CONCURRENT_FORWARDS, dropped, deviceId);
            }
            return;
        }
        try {
            telemetryForwardExecutor.execute(() -> {
                try {
                    processTelemetryAsync(msg, now, touchDue, forwardDue);
                } finally {
                    forwardPermits.release();
                }
            });
        } catch (RejectedExecutionException ex) {
            forwardPermits.release();
        }
    }

    private void processTelemetryAsync(
            NormalizedTelemetryMessage msg,
            Instant now,
            boolean touchDue,
            boolean forwardDue) {
        try {
            if (touchDue) {
                if (!touchDevicePresence(msg.deviceId())) {
                    return;
                }
            }
            if (!forwardDue) {
                return;
            }
            String flightId = resolveActiveFlightId(msg.droneId(), now);
            boolean forwarded = telemetryClientService.forwardTelemetry(
                    normalizerService.toTelemetryIngestVm(msg, flightId));
            if (forwarded && msg.protocol() != null) {
                telemetryCountByProtocol
                        .computeIfAbsent(msg.protocol().toLowerCase(Locale.ROOT), k -> new AtomicLong())
                        .incrementAndGet();
            }
        } catch (Exception ex) {
            log.debug("Async telemetry forwarding failed for device {}: {}", msg.deviceId(), ex.getMessage());
        }
    }

    public void handleCommandAck(NormalizedCommandAck ack) {
        if (ack == null || ack.commandId() == null || ack.commandId().isBlank()) {
            return;
        }
        commandRouterServiceProvider.ifAvailable(router -> router.handleAdapterAck(ack));
    }

    public void evictDeviceState(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        String cleanId = deviceId.trim();
        cachedModesByDevice.remove(cleanId);
        lastForwardByDevice.remove(cleanId);
        lastDbTouchByDevice.remove(cleanId);
        for (ProtocolAdapter adapter : adapters) {
            if (adapter != null) {
                adapter.disconnectDevice(cleanId);
            }
        }
    }

    public boolean isDeviceConnected(String deviceId) {
        return findAdapterForDevice(deviceId).isPresent();
    }

    public Optional<ProtocolAdapter> findAdapterForDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return Optional.empty();
        }
        for (ProtocolAdapter adapter : adapters) {
            if (adapter != null && adapter.isEnabled() && adapter.isDeviceConnected(deviceId)) {
                return Optional.of(adapter);
            }
        }
        return Optional.empty();
    }

    public Optional<String> sendCommand(String deviceId, OutboundDroneCommand command) {
        Optional<ProtocolAdapter> adapterOpt = findAdapterForDevice(deviceId);
        if (adapterOpt.isEmpty()) {
            return Optional.empty();
        }
        ProtocolAdapter adapter = adapterOpt.get();
        boolean sent = adapter.sendCommand(deviceId, command);
        return sent ? Optional.of(adapter.getProtocolName()) : Optional.empty();
    }

    public void pushTelemetryRate(String deviceId, TelemetryMode mode, double rateHz, long intervalMs) {
        if (deviceId == null || deviceId.isBlank()) {
            return;
        }
        if (mode != null) {
            cachedModesByDevice.put(deviceId, mode);
        }
        findAdapterForDevice(deviceId).ifPresent(adapter -> adapter.pushTelemetryRate(deviceId, rateHz, intervalMs));
    }

    public void onFlightLifecycleEvent(FlightLifecycleContractEvent event) {
        if (event == null || event.droneId() == null || event.droneId().isBlank()) {
            return;
        }
        String droneId = event.droneId().trim();
        String flightId = event.flightId() != null ? event.flightId().trim() : null;
        String eventType = event.eventType();
        if (eventType == null) {
            return;
        }

        if (FlightLifecycleContractEvent.FLIGHT_STARTED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_DIVERTED.equals(eventType)) {
            if (flightId != null && !flightId.isBlank()) {
                activeFlightByDrone.put(droneId, flightId);
                activeFlightCachedAt.put(droneId, Instant.now());
                flightLookupEmptyAt.remove(droneId);
            }
            if (FlightLifecycleContractEvent.FLIGHT_STARTED.equals(eventType)
                    && mavlinkProperties.isAutoUploadMission()
                    && flightId != null && !flightId.isBlank()) {
                autoUploadMissionAsync(droneId, event);
            }
        } else if (FlightLifecycleContractEvent.FLIGHT_COMPLETED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_CANCELLED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING.equals(eventType)) {
            activeFlightByDrone.remove(droneId);
            activeFlightCachedAt.remove(droneId);
            flightLookupEmptyAt.remove(droneId);
            clearFlightMissionForDrone(droneId);
        }
    }

    private void clearFlightMissionForDrone(String droneId) {
        deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(droneId, DeviceRegistrationStatus.REVOKED)
                .ifPresent(reg -> findAdapterForDevice(reg.getId())
                        .ifPresent(adapter -> adapter.clearFlightMission(reg.getId())));
    }

    public List<ConnectedAdapterSession> getAllConnectedSessions() {
        List<ConnectedAdapterSession> result = new ArrayList<>();
        for (ProtocolAdapter adapter : adapters) {
            if (adapter == null) {
                continue;
            }
            Collection<ConnectedAdapterSession> sessions = adapter.getConnectedSessions();
            if (sessions != null) {
                result.addAll(sessions);
            }
        }
        return result;
    }

    public Map<String, ProtocolAdapter> getAdaptersByName() {
        return new LinkedHashMap<>(adaptersByName);
    }

    public long getTelemetryCountForProtocol(String protocol) {
        if (protocol == null) {
            return 0L;
        }
        AtomicLong counter = telemetryCountByProtocol.get(protocol.toLowerCase(Locale.ROOT));
        return counter != null ? counter.get() : 0L;
    }

    private void autoUploadMissionAsync(String droneId, FlightLifecycleContractEvent event) {
        Optional<DeviceRegistration> regOpt = deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(droneId, DeviceRegistrationStatus.REVOKED);
        if (regOpt.isEmpty()) {
            return;
        }
        String deviceId = regOpt.get().getId();
        Optional<ProtocolAdapter> adapterOpt = findAdapterForDevice(deviceId);
        if (adapterOpt.isEmpty()) {
            return;
        }
        ProtocolAdapter adapter = adapterOpt.get();
        String flightId = event.flightId();
        Thread.startVirtualThread(() -> {
            try {
                List<double[]> waypoints = extractWaypoints(event);
                if (waypoints.size() < 2 && flightProjectionHandler != null) {
                    Optional<ConnectivityActiveFlightProjection> projOpt =
                            flightProjectionHandler.findProjectionByFlightId(flightId);
                    if (projOpt.isPresent()) {
                        ConnectivityActiveFlightProjection proj = projOpt.get();
                        waypoints = extractWaypoints(
                                proj.getCruisingAltitudeM(),
                                flightProjectionHandler.parsePlannedRoute(proj),
                                flightProjectionHandler.parseWaypoints(proj));
                    }
                }
                if (waypoints.size() >= 2) {
                    boolean uploaded = adapter.uploadFlightMission(deviceId, waypoints);
                    log.info("Auto-upload mission for flight {} (drone={}, {} waypoints) -> {}",
                            flightId, droneId, waypoints.size(), uploaded ? "STARTED" : "SKIPPED");
                }
            } catch (Exception ex) {
                log.warn("Failed auto-upload mission for flight {} on drone {}: {}",
                        flightId, droneId, ex.getMessage());
            }
        });
    }

    static List<double[]> extractWaypoints(FlightLifecycleContractEvent event) {
        if (event == null) {
            return List.of();
        }
        return extractWaypoints(event.cruisingAltitudeM(), event.plannedRouteCoordinates(), event.waypoints());
    }

    static List<double[]> extractWaypoints(
            Double cruisingAltitudeM,
            List<List<Double>> plannedRouteCoordinates,
            List<WaypointSummary> waypoints) {
        double defaultAlt = cruisingAltitudeM != null && cruisingAltitudeM > 0.0
                ? cruisingAltitudeM
                : 50.0;
        List<double[]> points = new ArrayList<>();
        if (plannedRouteCoordinates != null) {
            for (List<Double> coord : plannedRouteCoordinates) {
                if (coord != null && coord.size() >= 2 && coord.get(0) != null && coord.get(1) != null) {
                    double lon = coord.get(0);
                    double lat = coord.get(1);
                    double alt = coord.size() >= 3 && coord.get(2) != null ? coord.get(2) : defaultAlt;
                    points.add(new double[]{lat, lon, alt});
                }
            }
            if (points.size() >= 2
                    && points.get(0)[2] <= 1.0
                    && points.get(1)[2] > 2.0
                    && horizontalDistanceMeters(points.get(0)[0], points.get(0)[1], points.get(1)[0], points.get(1)[1]) <= 5.0) {
                points.removeFirst();
            }
            if (points.size() >= 2) {
                return points;
            }
            points.clear();
        }
        if (waypoints != null && !waypoints.isEmpty()) {
            for (WaypointSummary wp : waypoints) {
                if (wp != null && wp.latitude() != null && wp.longitude() != null) {
                    double alt = wp.altitude() != null && wp.altitude() > 0.0 ? wp.altitude() : defaultAlt;
                    points.add(new double[]{wp.latitude(), wp.longitude(), alt});
                }
            }
        }
        return points;
    }

    private static double horizontalDistanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double earthRadiusM = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return earthRadiusM * c;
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

    boolean touchDevicePresence(String deviceId) {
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
                        evictDeviceState(deviceId);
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

    private <T> T runInTransactionResult(java.util.function.Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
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

    @Scheduled(fixedDelay = 300_000)
    public void cleanupStaleTrackingState() {
        Instant now = Instant.now();
        Instant emptyCutoff = now.minusMillis(FLIGHT_LOOKUP_NEGATIVE_TTL_MS * 2);
        Instant trackerCutoff = now.minusMillis(STALE_TRACKER_TTL_MS);
        Instant flightCutoff = now.minusMillis(ACTIVE_FLIGHT_CACHE_TTL_MS);

        flightLookupEmptyAt.entrySet().removeIf(e -> e.getValue().isBefore(emptyCutoff));
        lastForwardByDevice.entrySet().removeIf(e -> e.getValue().isBefore(trackerCutoff));
        lastDbTouchByDevice.entrySet().removeIf(e -> e.getValue().isBefore(trackerCutoff));
        cachedModesByDevice.keySet().removeIf(devId -> !isDeviceConnected(devId)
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

    long resolveForwardIntervalMs(TelemetryMode mode) {
        TelemetryMode effective = mode != null ? mode : TelemetryMode.NORMAL;
        long baseIntervalMs = UNIFIED_MODE_INTERVAL_MS.getOrDefault(effective, (long) TelemetryMode.NORMAL.getIntervalMs());
        if (effective == TelemetryMode.EMERGENCY) {
            return baseIntervalMs;
        }
        long floor = Math.max(0L, mavlinkProperties.getTelemetryMinIntervalMs());
        long intervalMs = Math.max(floor, baseIntervalMs);
        if (effective == TelemetryMode.NORMAL || effective == TelemetryMode.ENHANCED) {
            return Math.min(ASTM_AIRBORNE_MAX_INTERVAL_MS, intervalMs);
        }
        return intervalMs;
    }

    private static EnumMap<TelemetryMode, Long> buildUnifiedModeIntervals() {
        EnumMap<TelemetryMode, Long> map = new EnumMap<>(TelemetryMode.class);
        for (TelemetryMode m : TelemetryMode.values()) {
            map.put(m, (long) m.getIntervalMs());
        }
        return map;
    }
}
