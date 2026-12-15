package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.application.port.ProtocolAdapter;
import com.utm.telemetrygw.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.MavlinkMissionGeometryPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkProperties;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ConnectivityActiveFlightProjection;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent.WaypointSummary;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class ProtocolGatewayService {

    private static final MavlinkMissionGeometryPolicy GEOMETRY_POLICY = new MavlinkMissionGeometryPolicy();

    private final List<ProtocolAdapter> adapters;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final ConnectivityFlightProjectionHandler flightProjectionHandler;
    private final MavlinkProperties mavlinkProperties;
    private final ObjectProvider<CommandRouterService> commandRouterServiceProvider;
    private final TelemetryForwardingCoordinator forwardingCoordinator;

    private final Map<String, ProtocolAdapter> adaptersByName = new ConcurrentHashMap<>();

    public ProtocolGatewayService(
            List<ProtocolAdapter> adapters,
            DeviceRegistrationRepository deviceRegistrationRepository,
            ConnectivityFlightProjectionHandler flightProjectionHandler,
            MavlinkProperties mavlinkProperties,
            ObjectProvider<CommandRouterService> commandRouterServiceProvider,
            TelemetryForwardingCoordinator forwardingCoordinator) {
        this.adapters = adapters != null ? adapters : List.of();
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.flightProjectionHandler = flightProjectionHandler;
        this.mavlinkProperties = mavlinkProperties != null ? mavlinkProperties : new MavlinkProperties();
        this.commandRouterServiceProvider = commandRouterServiceProvider;
        this.forwardingCoordinator = forwardingCoordinator;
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
            forwardingCoordinator.initProtocolCounter(key);
            log.info("Registered protocol adapter '{}' (enabled={})", key, adapter.isEnabled());
        }
    }

    @PreDestroy
    public void shutdown() {
        forwardingCoordinator.shutdown();
    }

    public void handleTelemetry(NormalizedTelemetryMessage msg) {
        forwardingCoordinator.handleTelemetry(msg, this::evictDeviceState);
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
        forwardingCoordinator.evictDevice(cleanId);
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
        forwardingCoordinator.cacheMode(deviceId, mode);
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
                forwardingCoordinator.markActiveFlight(droneId, flightId);
            }
            if (FlightLifecycleContractEvent.FLIGHT_STARTED.equals(eventType)
                    && mavlinkProperties.isAutoUploadMission()
                    && flightId != null && !flightId.isBlank()) {
                autoUploadMissionAsync(droneId, event);
            }
        } else if (FlightLifecycleContractEvent.FLIGHT_COMPLETED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_CANCELLED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING.equals(eventType)) {
            forwardingCoordinator.clearActiveFlight(droneId);
            clearFlightMissionForDrone(droneId);
        }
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
        return forwardingCoordinator.getTelemetryCountForProtocol(protocol);
    }

    @Scheduled(fixedDelay = 300_000)
    public void cleanupStaleTrackingState() {
        forwardingCoordinator.cleanupStaleTrackingState(this::isDeviceConnected);
    }

    public boolean touchDevicePresence(String deviceId) {
        return forwardingCoordinator.touchDevicePresence(deviceId, this::evictDeviceState);
    }

    public long resolveForwardIntervalMs(TelemetryMode mode) {
        return forwardingCoordinator.resolveForwardIntervalMs(mode);
    }

    public static List<double[]> extractWaypoints(FlightLifecycleContractEvent event) {
        if (event == null) {
            return List.of();
        }
        return extractWaypoints(event.cruisingAltitudeM(), event.plannedRouteCoordinates(), event.waypoints());
    }

    public static List<double[]> extractWaypoints(
            Double cruisingAltitudeM,
            List<List<Double>> plannedRouteCoordinates,
            List<WaypointSummary> waypoints) {
        double defaultAlt = cruisingAltitudeM != null && cruisingAltitudeM > 0.0 ? cruisingAltitudeM : 50.0;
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
                    && GEOMETRY_POLICY.horizontalDistanceMeters(
                            points.get(0)[0], points.get(0)[1], points.get(1)[0], points.get(1)[1]) <= 5.0) {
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

    private void clearFlightMissionForDrone(String droneId) {
        deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(droneId, DeviceRegistrationStatus.REVOKED)
                .ifPresent(reg -> findAdapterForDevice(reg.getId())
                        .ifPresent(adapter -> adapter.clearFlightMission(reg.getId())));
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
}
