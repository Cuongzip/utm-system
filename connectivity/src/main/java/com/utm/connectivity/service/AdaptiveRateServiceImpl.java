package com.utm.connectivity.service;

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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class AdaptiveRateServiceImpl implements AdaptiveRateService {

    private static final List<TelemetryModeConfigVm> MODE_CONFIGS = List.of(
            new TelemetryModeConfigVm(TelemetryMode.IDLE, TelemetryMode.IDLE.getRateHz(),
                    TelemetryMode.IDLE.getIntervalMs(), "Stationed / standby heartbeat rate (1 msg / 30s)"),
            new TelemetryModeConfigVm(TelemetryMode.NORMAL, TelemetryMode.NORMAL.getRateHz(),
                    TelemetryMode.NORMAL.getIntervalMs(), "Nominal cruise flight telemetry rate (0.5 Hz)"),
            new TelemetryModeConfigVm(TelemetryMode.ENHANCED, TelemetryMode.ENHANCED.getRateHz(),
                    TelemetryMode.ENHANCED.getIntervalMs(), "Proximity or terminal approach telemetry rate (2 Hz)"),
            new TelemetryModeConfigVm(TelemetryMode.EMERGENCY, TelemetryMode.EMERGENCY.getRateHz(),
                    TelemetryMode.EMERGENCY.getIntervalMs(), "High-frequency incident & blackbox telemetry rate (10 Hz)")
    );

    private final DeviceRegistrationService deviceRegistrationService;
    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final ProtocolGatewayService protocolGatewayService;

    public AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository) {
        this(deviceRegistrationService, deviceRegistrationRepository, null);
    }

    @Autowired
    public AdaptiveRateServiceImpl(
            DeviceRegistrationService deviceRegistrationService,
            DeviceRegistrationRepository deviceRegistrationRepository,
            @Autowired(required = false) ProtocolGatewayService protocolGatewayService) {
        this.deviceRegistrationService = deviceRegistrationService;
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.protocolGatewayService = protocolGatewayService;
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
        device.setTelemetryMode(mode);
        device.setTelemetryModeReason(reason != null ? reason.trim() : "Manual operator adjustment");
        DeviceRegistration saved = deviceRegistrationRepository.save(device);
        TelemetryModeConfigVm cfg = configFor(mode);
        if (protocolGatewayService != null) {
            protocolGatewayService.pushTelemetryRate(saved.getId(), mode, cfg.rateHz(), cfg.intervalMs());
        }
        return new DeviceTelemetryModeVm(
                saved.getId(),
                saved.getDeviceIdentifier(),
                saved.getDroneId(),
                mode,
                saved.getTelemetryModeReason(),
                cfg.rateHz(),
                cfg.intervalMs(),
                ZonedDateTime.now(ZoneOffset.UTC)
        );
    }

    @Override
    @Transactional
    public void onDroneModeTransition(String droneId, TelemetryMode targetMode, String reason) {
        if (droneId == null || droneId.isBlank()) {
            return;
        }
        deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(droneId.trim(), DeviceRegistrationStatus.REVOKED)
                .ifPresent(device -> {
                    deviceRegistrationRepository.updateTelemetryMode(device.getId(), targetMode, reason);
                    if (protocolGatewayService != null) {
                        TelemetryModeConfigVm cfg = configFor(targetMode);
                        protocolGatewayService.pushTelemetryRate(device.getId(), targetMode, cfg.rateHz(), cfg.intervalMs());
                    }
                    log.info("Transitioned device {} (drone={}) telemetry mode to {} ({})",
                            device.getDeviceIdentifier(), droneId, targetMode, reason);
                });
    }

    @Override
    @Transactional(readOnly = true)
    public TelemetryRateStatsVm getTelemetryStats() {
        List<DeviceRegistration> active = deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED);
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

    private static TelemetryModeConfigVm configFor(TelemetryMode mode) {
        return MODE_CONFIGS.stream()
                .filter(c -> c.mode() == mode)
                .findFirst()
                .orElse(MODE_CONFIGS.get(1));
    }
}
