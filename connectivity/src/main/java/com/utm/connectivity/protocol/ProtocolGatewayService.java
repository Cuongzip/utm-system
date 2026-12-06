package com.utm.connectivity.protocol;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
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
import com.utm.connectivity.service.client.FlightClientService;
import com.utm.connectivity.service.client.TelemetryClientService;
import com.utm.connectivity.viewmodel.client.FlightBriefVm;
import com.utm.connectivity.viewmodel.client.FlightWaypointBriefVm;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Service
@Slf4j
public class ProtocolGatewayService {

    private static final long DB_TOUCH_INTERVAL_MS = 5_000L;
    private static final long FLIGHT_LOOKUP_NEGATIVE_TTL_MS = 10_000L;

    private final List<ProtocolAdapter> adapters;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final TelemetryClientService telemetryClientService;
    private final FlightClientService flightClientService;
    private final MessageNormalizerService normalizerService;
    private final MavlinkProperties mavlinkProperties;
    private final ObjectProvider<CommandRouterService> commandRouterServiceProvider;

    private final Map<String, ProtocolAdapter> adaptersByName = new ConcurrentHashMap<>();
    private final Map<String, String> activeFlightByDrone = new ConcurrentHashMap<>();
    private final Map<String, Instant> flightLookupEmptyAt = new ConcurrentHashMap<>();
    private final Map<String, TelemetryMode> cachedModesByDevice = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastForwardByDevice = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastDbTouchByDevice = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> telemetryCountByProtocol = new ConcurrentHashMap<>();
    private final ExecutorService telemetryForwardExecutor = new ThreadPoolExecutor(
            4,
            8,
            60L,
            TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256),
            Thread.ofVirtual().name("protocol-telemetry-fwd-", 0).factory(),
            new ThreadPoolExecutor.DiscardOldestPolicy());

    public ProtocolGatewayService(
            List<ProtocolAdapter> adapters,
            DeviceRegistrationRepository deviceRegistrationRepository,
            TelemetryClientService telemetryClientService,
            FlightClientService flightClientService,
            MessageNormalizerService normalizerService,
            MavlinkProperties mavlinkProperties,
            ObjectProvider<CommandRouterService> commandRouterServiceProvider) {
        this.adapters = adapters != null ? adapters : List.of();
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.telemetryClientService = telemetryClientService;
        this.flightClientService = flightClientService;
        this.normalizerService = normalizerService;
        this.mavlinkProperties = mavlinkProperties != null ? mavlinkProperties : new MavlinkProperties();
        this.commandRouterServiceProvider = commandRouterServiceProvider;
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

        telemetryForwardExecutor.execute(() -> processTelemetryAsync(msg, now, touchDue, forwardDue));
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

    public void onFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event == null || event.droneId() == null || event.droneId().isBlank()) {
            return;
        }
        String droneId = event.droneId().trim();
        String flightId = event.flightId() != null ? event.flightId().trim() : null;
        String eventType = event.eventType();
        if (eventType == null) {
            return;
        }

        if (FlightLifecycleEvent.FLIGHT_STARTED.equals(eventType)
                || FlightLifecycleEvent.FLIGHT_DIVERTED.equals(eventType)) {
            if (flightId != null && !flightId.isBlank()) {
                activeFlightByDrone.put(droneId, flightId);
                flightLookupEmptyAt.remove(droneId);
            }
            if (FlightLifecycleEvent.FLIGHT_STARTED.equals(eventType)
                    && mavlinkProperties.isAutoUploadMission()
                    && flightId != null && !flightId.isBlank()) {
                autoUploadMissionAsync(droneId, flightId);
            }
        } else if (FlightLifecycleEvent.FLIGHT_COMPLETED.equals(eventType)
                || FlightLifecycleEvent.FLIGHT_CANCELLED.equals(eventType)
                || FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING.equals(eventType)) {
            activeFlightByDrone.remove(droneId);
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

    private void autoUploadMissionAsync(String droneId, String flightId) {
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
        Thread.startVirtualThread(() -> {
            try {
                Optional<FlightBriefVm> flightOpt = flightClientService.getFlightById(flightId);
                if (flightOpt.isEmpty()) {
                    return;
                }
                List<double[]> waypoints = extractWaypoints(flightOpt.get());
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

    static List<double[]> extractWaypoints(FlightBriefVm flight) {
        if (flight == null) {
            return List.of();
        }
        double defaultAlt = flight.cruisingAltitudeM() != null && flight.cruisingAltitudeM() > 0.0
                ? flight.cruisingAltitudeM()
                : 50.0;
        List<double[]> points = new ArrayList<>();
        if (flight.plannedRoute() != null && flight.plannedRoute().coordinates() != null) {
            for (List<Double> coord : flight.plannedRoute().coordinates()) {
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
        if (flight.waypoints() != null && !flight.waypoints().isEmpty()) {
            for (FlightWaypointBriefVm wp : flight.waypoints()) {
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

    private boolean touchDevicePresence(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        try {
            if (!cachedModesByDevice.containsKey(deviceId)) {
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
                }
            }
            deviceRegistrationRepository.touchPresence(
                    deviceId, DeviceConnectionStatus.ONLINE, ZonedDateTime.now(ZoneOffset.UTC));
            return true;
        } catch (Exception ex) {
            log.debug("Failed periodic presence update for device {}: {}", deviceId, ex.getMessage());
            return true;
        }
    }

    private String resolveActiveFlightId(String droneId, Instant now) {
        String cached = activeFlightByDrone.get(droneId);
        if (cached != null) {
            return cached;
        }
        Instant emptyAt = flightLookupEmptyAt.get(droneId);
        if (emptyAt != null && (now.toEpochMilli() - emptyAt.toEpochMilli()) < FLIGHT_LOOKUP_NEGATIVE_TTL_MS) {
            return null;
        }
        Optional<FlightBriefVm> flightOpt = flightClientService.findActiveFlightByDroneId(droneId);
        if (flightOpt.isPresent() && flightOpt.get().id() != null) {
            String flightId = flightOpt.get().id();
            activeFlightByDrone.put(droneId, flightId);
            flightLookupEmptyAt.remove(droneId);
            return flightId;
        }
        flightLookupEmptyAt.put(droneId, now);
        return null;
    }

    private long resolveForwardIntervalMs(TelemetryMode mode) {
        long floor = Math.max(0L, mavlinkProperties.getTelemetryMinIntervalMs());
        return switch (mode) {
            case IDLE -> Math.max(floor, 5000L);
            case NORMAL, ENHANCED -> Math.max(floor, 500L);
            case EMERGENCY -> 100L;
        };
    }
}
