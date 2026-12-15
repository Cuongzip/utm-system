package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.DeviceTelemetryModeVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.TelemetryModeConfigVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.telemetry.TelemetryRateStatsVm;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy.DroneRateLease;
import com.utm.telemetrygw.connectivity.domain.policy.AdaptiveRatePolicy.ModeSpec;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class AdaptiveRateServiceImpl implements AdaptiveRateService {

    public static final long DEFAULT_DOWNGRADE_DWELL_MS = 10_000L;
    private static final long STALE_IDLE_LEASE_TTL_MS = TimeUnit.MINUTES.toMillis(60);
    private static final String FLIGHT_LEASE_PREFIX = "flight:";
    private static final String INCIDENT_LEASE_PREFIX = "incident:";
    private static final AdaptiveRatePolicy DEFAULT_POLICY = new AdaptiveRatePolicy();

    private final DeviceRegistrationService deviceRegistrationService;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final ProtocolGatewayService protocolGatewayService;
    private final AdaptiveRatePolicy ratePolicy;
    private final long downgradeDwellMs;
    private final Clock clock;
    private final Map<String, DroneRateLease> leasesByDrone = new ConcurrentHashMap<>();

    public AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository,
            ProtocolGatewayService protocolGatewayService,
            AdaptiveRatePolicy ratePolicy,
            @Value("${utm.connectivity.telemetry.downgrade-dwell-ms:10000}") long downgradeDwellMs,
            Clock clock) {
        this.deviceRegistrationService = deviceRegistrationService;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.protocolGatewayService = protocolGatewayService;
        this.ratePolicy = ratePolicy != null ? ratePolicy : DEFAULT_POLICY;
        this.downgradeDwellMs = Math.max(0L, downgradeDwellMs);
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    public List<TelemetryModeConfigVm> getSupportedModes() {
        return ratePolicy.getSupportedModeSpecs().stream().map(AdaptiveRateServiceImpl::toConfigVm).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public DeviceTelemetryModeVm getDeviceTelemetryMode(String deviceIdOrKey) {
        DeviceRegistration device = deviceRegistrationService.requireEntityByKey(deviceIdOrKey);
        TelemetryMode mode = device.getTelemetryMode() != null ? device.getTelemetryMode() : TelemetryMode.NORMAL;
        return toModeVm(device, mode, device.getLastModifiedOn() != null ? device.getLastModifiedOn() : device.getCreatedOn());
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
            DroneRateLease lease = leasesByDrone.computeIfAbsent(droneId.trim(), k -> new DroneRateLease());
            synchronized (lease) {
                if (lease.appliedMode == null && currentDbMode != null) {
                    lease.appliedMode = currentDbMode;
                }
                lease.manualOverrideMode = effectiveMode;
                lease.lastUpdatedAt = clock.instant();
                lease.clearPendingDowngrade();
                effectiveMode = ratePolicy.computeEffectiveMode(lease);
                if (currentDbMode == effectiveMode && lease.appliedMode == effectiveMode) {
                    return toModeVm(device, effectiveMode,
                            device.getLastModifiedOn() != null ? device.getLastModifiedOn() : device.getCreatedOn());
                }
                lease.appliedMode = effectiveMode;
            }
        } else if (currentDbMode == effectiveMode) {
            return toModeVm(device, effectiveMode,
                    device.getLastModifiedOn() != null ? device.getLastModifiedOn() : device.getCreatedOn());
        }

        device.setTelemetryMode(effectiveMode);
        device.setTelemetryModeReason(cleanReason);
        DeviceRegistration saved = deviceRegistrationRepository.save(device);
        TelemetryModeConfigVm cfg = configFor(effectiveMode);
        if (protocolGatewayService != null) {
            protocolGatewayService.pushTelemetryRate(saved.getId(), effectiveMode, cfg.rateHz(), cfg.intervalMs());
        }
        return toModeVm(saved, effectiveMode, ZonedDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
    }

    @Override
    @Transactional
    public void onFlightStarted(String droneId, String flightId, String reason) {
        updateLease(droneId, reason, lease -> lease.flightActive = true);
    }

    @Override
    @Transactional
    public void onFlightContingency(String droneId, String flightId, String eventType, String reason) {
        updateLease(droneId, reason, lease -> {
            if (FlightLifecycleEvent.FLIGHT_DIVERTED.equals(eventType)) {
                lease.flightActive = true;
            }
            String key = FLIGHT_LEASE_PREFIX + (flightId != null && !flightId.isBlank() ? flightId.trim() : "active");
            lease.activeEmergencyIds.add(key);
        });
    }

    @Override
    @Transactional
    public void onFlightEnded(String droneId, String flightId, String eventType, String reason) {
        updateLease(droneId, reason, lease -> {
            lease.flightActive = false;
            lease.activeEmergencyIds.removeIf(id -> id.startsWith(FLIGHT_LEASE_PREFIX));
            lease.manualOverrideMode = null;
        });
    }

    @Override
    @Transactional
    public void onEmergencyCreated(String droneId, String incidentId, String reason) {
        updateLease(droneId, reason, lease -> {
            String key = INCIDENT_LEASE_PREFIX + (incidentId != null && !incidentId.isBlank() ? incidentId.trim() : "default");
            lease.activeEmergencyIds.add(key);
        });
    }

    @Override
    @Transactional
    public void onEmergencyResolved(String droneId, String incidentId, String reason) {
        updateLease(droneId, reason, lease -> {
            if (incidentId != null && !incidentId.isBlank()) {
                lease.activeEmergencyIds.remove(INCIDENT_LEASE_PREFIX + incidentId.trim());
            } else {
                lease.activeEmergencyIds.removeIf(id -> id.startsWith(INCIDENT_LEASE_PREFIX));
            }
        });
    }

    @Override
    @Transactional
    public void onDroneModeTransition(String droneId, TelemetryMode targetMode, String reason) {
        if (targetMode != null) {
            updateLease(droneId, reason, lease -> ratePolicy.applyModeTransition(lease, targetMode));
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
                    TelemetryMode effective = ratePolicy.computeEffectiveMode(lease);
                    String reason = lease.pendingDowngradeReason;
                    lease.clearPendingDowngrade();
                    if (lease.appliedMode != effective) {
                        persistAndPushMode(droneId, lease, null, effective, reason);
                    }
                } else if (ratePolicy.isIdleLeaseExpired(lease, idleEvictCutoff)) {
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
        return getTelemetryStats(deviceRegistrationRepository.findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED));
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
        return toConfigVm(DEFAULT_POLICY.specFor(mode));
    }

    private void updateLease(String droneId, String reason, java.util.function.Consumer<DroneRateLease> mutator) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        String normalized = droneId.trim();
        DroneRateLease lease = leasesByDrone.computeIfAbsent(normalized, k -> new DroneRateLease());
        synchronized (lease) {
            mutator.accept(lease);
            reconcileLease(normalized, lease, reason);
        }
    }

    private void reconcileLease(String droneId, DroneRateLease lease, String reason) {
        Instant now = clock.instant();
        lease.lastUpdatedAt = now;
        TelemetryMode effective = ratePolicy.computeEffectiveMode(lease);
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
            String droneId, DroneRateLease lease, DeviceRegistration alreadyFetched, TelemetryMode targetMode, String reason) {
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

    private DeviceTelemetryModeVm toModeVm(DeviceRegistration device, TelemetryMode mode, ZonedDateTime updatedAt) {
        TelemetryModeConfigVm cfg = configFor(mode);
        return new DeviceTelemetryModeVm(
                device.getId(), device.getDeviceIdentifier(), device.getDroneId(),
                mode, device.getTelemetryModeReason(), cfg.rateHz(), cfg.intervalMs(), updatedAt);
    }

    private static TelemetryModeConfigVm toConfigVm(ModeSpec spec) {
        return new TelemetryModeConfigVm(spec.mode(), spec.rateHz(), spec.intervalMs(), spec.description());
    }
}
