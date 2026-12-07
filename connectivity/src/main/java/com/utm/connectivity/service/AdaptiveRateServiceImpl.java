package com.utm.connectivity.service;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.model.enumeration.TelemetryMode;
import com.utm.connectivity.protocol.ProtocolGatewayService;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import com.utm.connectivity.viewmodel.telemetry.DeviceTelemetryModeVm;
import com.utm.connectivity.viewmodel.telemetry.TelemetryModeConfigVm;
import com.utm.connectivity.viewmodel.telemetry.TelemetryRateStatsVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class AdaptiveRateServiceImpl implements AdaptiveRateService {

    public static final long DEFAULT_DOWNGRADE_DWELL_MS = 10_000L;
    private static final long STALE_IDLE_LEASE_TTL_MS = TimeUnit.MINUTES.toMillis(60);
    private static final String FLIGHT_LEASE_PREFIX = "flight:";
    private static final String INCIDENT_LEASE_PREFIX = "incident:";
    private static final String DIRECT_EMERGENCY_LEASE = "direct:emergency";

    private static final EnumMap<TelemetryMode, TelemetryModeConfigVm> MODE_CONFIG_MAP = buildModeConfigMap();
    private static final List<TelemetryModeConfigVm> MODE_CONFIGS = List.copyOf(MODE_CONFIG_MAP.values());

    private final DeviceRegistrationService deviceRegistrationService;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final ProtocolGatewayService protocolGatewayService;
    private final long downgradeDwellMs;
    private final Clock clock;
    private final Map<String, DroneRateLease> leasesByDrone = new ConcurrentHashMap<>();

    public AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository) {
        this(deviceRegistrationService, deviceRegistrationRepository, null, DEFAULT_DOWNGRADE_DWELL_MS, Clock.systemUTC());
    }

    public AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository,
            ProtocolGatewayService protocolGatewayService) {
        this(deviceRegistrationService, deviceRegistrationRepository, protocolGatewayService,
                DEFAULT_DOWNGRADE_DWELL_MS, Clock.systemUTC());
    }

    @Autowired
    public AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository,
            @Autowired(required = false) ProtocolGatewayService protocolGatewayService,
            @Value("${utm.connectivity.telemetry.downgrade-dwell-ms:10000}") long downgradeDwellMs) {
        this(deviceRegistrationService, deviceRegistrationRepository, protocolGatewayService,
                downgradeDwellMs, Clock.systemUTC());
    }

    AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository,
            ProtocolGatewayService protocolGatewayService,
            long downgradeDwellMs,
            Clock clock) {
        this.deviceRegistrationService = deviceRegistrationService;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.protocolGatewayService = protocolGatewayService;
        this.downgradeDwellMs = Math.max(0L, downgradeDwellMs);
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    public List<TelemetryModeConfigVm> getSupportedModes() {
        return MODE_CONFIGS;
    }

    @Override
    @Transactional(readOnly = true)
    public DeviceTelemetryModeVm getDeviceTelemetryMode(String deviceIdOrKey) {
        DeviceRegistration device = deviceRegistrationService.requireEntityByKey(deviceIdOrKey);
        TelemetryMode mode = device.getTelemetryMode() != null ? device.getTelemetryMode() : TelemetryMode.NORMAL;
        TelemetryModeConfigVm cfg = configFor(mode);
        return new DeviceTelemetryModeVm(
                device.getId(),
                device.getDeviceIdentifier(),
                device.getDroneId(),
                mode,
                device.getTelemetryModeReason(),
                cfg.rateHz(),
                cfg.intervalMs(),
                device.getLastModifiedOn() != null ? device.getLastModifiedOn() : device.getCreatedOn()
        );
    }

    @Override
    @Transactional
    public DeviceTelemetryModeVm setDeviceTelemetryMode(String deviceIdOrKey, TelemetryMode mode, String reason) {
        DeviceRegistration device = deviceRegistrationService.requireEntityByKey(deviceIdOrKey);
        String cleanReason = reason != null ? reason.trim() : "Manual operator adjustment";
        TelemetryMode currentDbMode = device.getTelemetryMode();
        TelemetryMode effectiveMode = mode != null ? mode : TelemetryMode.NORMAL;
        String droneId = device.getDroneId();

        if (droneId != null && !droneId.isBlank()) {
            String normalizedDroneId = droneId.trim();
            DroneRateLease lease = leasesByDrone.computeIfAbsent(normalizedDroneId, k -> new DroneRateLease());
            synchronized (lease) {
                if (lease.appliedMode == null && currentDbMode != null) {
                    lease.appliedMode = currentDbMode;
                }
                lease.manualOverrideMode = effectiveMode;
                lease.lastUpdatedAt = clock.instant();
                lease.clearPendingDowngrade();
                // ASTM F3411-22a: Emergency status takes precedence; active airborne flights stay >= 1 Hz (NORMAL).
                effectiveMode = computeEffectiveMode(lease);
                if (currentDbMode == effectiveMode && lease.appliedMode == effectiveMode) {
                    TelemetryModeConfigVm cfg = configFor(effectiveMode);
                    return new DeviceTelemetryModeVm(
                            device.getId(),
                            device.getDeviceIdentifier(),
                            device.getDroneId(),
                            effectiveMode,
                            device.getTelemetryModeReason(),
                            cfg.rateHz(),
                            cfg.intervalMs(),
                            device.getLastModifiedOn() != null ? device.getLastModifiedOn() : device.getCreatedOn()
                    );
                }
                lease.appliedMode = effectiveMode;
            }
        } else if (currentDbMode == effectiveMode) {
            TelemetryModeConfigVm cfg = configFor(effectiveMode);
            return new DeviceTelemetryModeVm(
                    device.getId(),
                    device.getDeviceIdentifier(),
                    device.getDroneId(),
                    effectiveMode,
                    device.getTelemetryModeReason(),
                    cfg.rateHz(),
                    cfg.intervalMs(),
                    device.getLastModifiedOn() != null ? device.getLastModifiedOn() : device.getCreatedOn()
            );
        }

        device.setTelemetryMode(effectiveMode);
        device.setTelemetryModeReason(cleanReason);
        DeviceRegistration saved = deviceRegistrationRepository.save(device);
        TelemetryModeConfigVm cfg = configFor(effectiveMode);
        if (protocolGatewayService != null) {
            protocolGatewayService.pushTelemetryRate(saved.getId(), effectiveMode, cfg.rateHz(), cfg.intervalMs());
        }
        return new DeviceTelemetryModeVm(
                saved.getId(),
                saved.getDeviceIdentifier(),
                saved.getDroneId(),
                effectiveMode,
                saved.getTelemetryModeReason(),
                cfg.rateHz(),
                cfg.intervalMs(),
                ZonedDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
        );
    }

    @Override
    @Transactional
    public void onFlightStarted(String droneId, String flightId, String reason) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            lease.flightActive = true;
            reconcileLease(normalized, lease, reason);
        }
    }

    @Override
    @Transactional
    public void onFlightContingency(String droneId, String flightId, String eventType, String reason) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            if (FlightLifecycleEvent.FLIGHT_DIVERTED.equals(eventType)) {
                lease.flightActive = true;
            }
            String key = FLIGHT_LEASE_PREFIX + (flightId != null && !flightId.isBlank() ? flightId.trim() : "active");
            lease.activeEmergencyIds.add(key);
            reconcileLease(normalized, lease, reason);
        }
    }

    @Override
    @Transactional
    public void onFlightEnded(String droneId, String flightId, String eventType, String reason) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            lease.flightActive = false;
            lease.activeEmergencyIds.removeIf(id -> id.startsWith(FLIGHT_LEASE_PREFIX));
            lease.manualOverrideMode = null;
            reconcileLease(normalized, lease, reason);
        }
    }

    @Override
    @Transactional
    public void onEmergencyCreated(String droneId, String incidentId, String reason) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            String key = INCIDENT_LEASE_PREFIX + (incidentId != null && !incidentId.isBlank() ? incidentId.trim() : "default");
            lease.activeEmergencyIds.add(key);
            reconcileLease(normalized, lease, reason);
        }
    }

    @Override
    @Transactional
    public void onEmergencyResolved(String droneId, String incidentId, String reason) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            if (incidentId != null && !incidentId.isBlank()) {
                lease.activeEmergencyIds.remove(INCIDENT_LEASE_PREFIX + incidentId.trim());
            } else {
                lease.activeEmergencyIds.removeIf(id -> id.startsWith(INCIDENT_LEASE_PREFIX));
            }
            reconcileLease(normalized, lease, reason);
        }
    }

    @Override
    @Transactional
    public void onDroneModeTransition(String droneId, TelemetryMode targetMode, String reason) {
        if (droneId == null || droneId.isBlank() || targetMode == null) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            switch (targetMode) {
                case EMERGENCY -> lease.activeEmergencyIds.add(DIRECT_EMERGENCY_LEASE);
                case ENHANCED -> {
                    lease.activeEmergencyIds.remove(DIRECT_EMERGENCY_LEASE);
                    lease.manualOverrideMode = TelemetryMode.ENHANCED;
                }
                case NORMAL -> {
                    lease.activeEmergencyIds.remove(DIRECT_EMERGENCY_LEASE);
                    lease.flightActive = true;
                    if (lease.manualOverrideMode == TelemetryMode.ENHANCED) {
                        lease.manualOverrideMode = null;
                    }
                }
                case IDLE -> {
                    lease.activeEmergencyIds.remove(DIRECT_EMERGENCY_LEASE);
                    lease.flightActive = false;
                    lease.manualOverrideMode = null;
                }
            }
            reconcileLease(normalized, lease, reason);
        }
    }

    @Scheduled(fixedDelay = 1_000L)
    public void processPendingDowngrades() {
        Instant now = clock.instant();
        Instant idleEvictCutoff = now.minusMillis(STALE_IDLE_LEASE_TTL_MS);
        for (Map.Entry<String, DroneRateLease> entry : leasesByDrone.entrySet()) {
            String droneId = entry.getKey();
            DroneRateLease lease = entry.getValue();
            boolean evict = false;
            synchronized (lease) {
                if (lease.pendingDowngradeEligibleAt != null && !now.isBefore(lease.pendingDowngradeEligibleAt)) {
                    TelemetryMode effective = computeEffectiveMode(lease);
                    String reason = lease.pendingDowngradeReason;
                    lease.clearPendingDowngrade();
                    if (lease.appliedMode != effective) {
                        persistAndPushMode(droneId, lease, null, effective, reason);
                    }
                } else if (!lease.flightActive
                        && lease.activeEmergencyIds.isEmpty()
                        && lease.manualOverrideMode == null
                        && lease.pendingDowngradeEligibleAt == null
                        && lease.lastUpdatedAt != null
                        && lease.lastUpdatedAt.isBefore(idleEvictCutoff)) {
                    evict = true;
                }
            }
            if (evict) {
                leasesByDrone.remove(droneId, lease);
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public TelemetryRateStatsVm getTelemetryStats() {
        return getTelemetryStats(deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED));
    }

    @Override
    public TelemetryRateStatsVm getTelemetryStats(List<DeviceRegistration> activeDevices) {
        List<DeviceRegistration> active = activeDevices != null ? activeDevices : List.of();
        Map<String, Long> byMode = new LinkedHashMap<>();
        for (TelemetryMode mode : TelemetryMode.values()) {
            byMode.put(mode.getValue(), 0L);
        }
        for (DeviceRegistration d : active) {
            TelemetryMode m = d.getTelemetryMode() != null ? d.getTelemetryMode() : TelemetryMode.NORMAL;
            byMode.put(m.getValue(), byMode.getOrDefault(m.getValue(), 0L) + 1L);
        }
        return new TelemetryRateStatsVm(active.size(), byMode);
    }

    public static TelemetryModeConfigVm configFor(TelemetryMode mode) {
        return MODE_CONFIG_MAP.getOrDefault(mode != null ? mode : TelemetryMode.NORMAL,
                MODE_CONFIG_MAP.get(TelemetryMode.NORMAL));
    }

    private void reconcileLease(String droneId, DroneRateLease lease, String reason) {
        Instant now = clock.instant();
        lease.lastUpdatedAt = now;
        TelemetryMode effective = computeEffectiveMode(lease);
        DeviceRegistration resolvedDevice = null;

        if (lease.appliedMode == null) {
            Optional<DeviceRegistration> deviceOpt = deviceRegistrationRepository
                    .findByDroneIdAndRegistrationStatusNot(droneId, DeviceRegistrationStatus.REVOKED);
            if (deviceOpt.isEmpty()) {
                return;
            }
            resolvedDevice = deviceOpt.get();
            lease.appliedMode = resolvedDevice.getTelemetryMode() != null
                    ? resolvedDevice.getTelemetryMode()
                    : TelemetryMode.NORMAL;
        }

        if (effective == lease.appliedMode) {
            lease.clearPendingDowngrade();
            return;
        }

        if (effective.getPriority() > lease.appliedMode.getPriority() || downgradeDwellMs <= 0L) {
            lease.clearPendingDowngrade();
            persistAndPushMode(droneId, lease, resolvedDevice, effective, reason);
            return;
        }

        lease.pendingDowngradeReason = reason;
        lease.pendingDowngradeEligibleAt = now.plusMillis(downgradeDwellMs);
    }

    private void persistAndPushMode(
            String droneId,
            DroneRateLease lease,
            DeviceRegistration alreadyFetched,
            TelemetryMode targetMode,
            String reason) {
        DeviceRegistration device = alreadyFetched;
        if (device == null) {
            Optional<DeviceRegistration> deviceOpt = deviceRegistrationRepository
                    .findByDroneIdAndRegistrationStatusNot(droneId, DeviceRegistrationStatus.REVOKED);
            if (deviceOpt.isEmpty()) {
                return;
            }
            device = deviceOpt.get();
        }
        deviceRegistrationRepository.updateTelemetryMode(device.getId(), targetMode, reason);
        lease.appliedMode = targetMode;
        if (protocolGatewayService != null) {
            TelemetryModeConfigVm cfg = configFor(targetMode);
            protocolGatewayService.pushTelemetryRate(device.getId(), targetMode, cfg.rateHz(), cfg.intervalMs());
        }
        log.info("Transitioned device {} (drone={}) telemetry mode to {} ({})",
                device.getDeviceIdentifier(), droneId, targetMode, reason);
    }

    private static TelemetryMode computeEffectiveMode(DroneRateLease lease) {
        TelemetryMode effective = lease.flightActive ? TelemetryMode.NORMAL : TelemetryMode.IDLE;
        if (!lease.activeEmergencyIds.isEmpty()
                && TelemetryMode.EMERGENCY.getPriority() > effective.getPriority()) {
            effective = TelemetryMode.EMERGENCY;
        }
        if (lease.manualOverrideMode != null
                && lease.manualOverrideMode.getPriority() > effective.getPriority()) {
            effective = lease.manualOverrideMode;
        }
        return effective;
    }

    private static EnumMap<TelemetryMode, TelemetryModeConfigVm> buildModeConfigMap() {
        EnumMap<TelemetryMode, TelemetryModeConfigVm> map = new EnumMap<>(TelemetryMode.class);
        map.put(TelemetryMode.IDLE, new TelemetryModeConfigVm(
                TelemetryMode.IDLE, TelemetryMode.IDLE.getRateHz(),
                TelemetryMode.IDLE.getIntervalMs(), "Stationed / standby heartbeat rate (1 msg / 30s)"));
        map.put(TelemetryMode.NORMAL, new TelemetryModeConfigVm(
                TelemetryMode.NORMAL, TelemetryMode.NORMAL.getRateHz(),
                TelemetryMode.NORMAL.getIntervalMs(), "Nominal cruise flight telemetry rate (1 Hz, ASTM F3411-22a)"));
        map.put(TelemetryMode.ENHANCED, new TelemetryModeConfigVm(
                TelemetryMode.ENHANCED, TelemetryMode.ENHANCED.getRateHz(),
                TelemetryMode.ENHANCED.getIntervalMs(), "Proximity or terminal approach telemetry rate (2 Hz)"));
        map.put(TelemetryMode.EMERGENCY, new TelemetryModeConfigVm(
                TelemetryMode.EMERGENCY, TelemetryMode.EMERGENCY.getRateHz(),
                TelemetryMode.EMERGENCY.getIntervalMs(), "High-frequency incident & blackbox telemetry rate (10 Hz)"));
        return map;
    }

    private static final class DroneRateLease {
        final Set<String> activeEmergencyIds = ConcurrentHashMap.newKeySet();
        boolean flightActive;
        TelemetryMode manualOverrideMode;
        TelemetryMode appliedMode;
        String pendingDowngradeReason;
        Instant pendingDowngradeEligibleAt;
        Instant lastUpdatedAt;

        void clearPendingDowngrade() {
            this.pendingDowngradeReason = null;
            this.pendingDowngradeEligibleAt = null;
        }
    }
}
