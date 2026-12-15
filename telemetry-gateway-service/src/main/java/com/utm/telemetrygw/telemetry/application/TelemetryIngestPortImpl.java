package com.utm.telemetrygw.telemetry.application;

import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestPort;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryIngestVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@Slf4j
public class TelemetryIngestPortImpl implements TelemetryIngestPort {

    private final TelemetryService telemetryService;

    public TelemetryIngestPortImpl(TelemetryService telemetryService) {
        this.telemetryService = telemetryService;
    }

    @Override
    public boolean ingestFromGateway(TelemetryIngestCommand command) {
        if (command == null || command.droneId() == null || command.droneId().isBlank()) {
            return false;
        }
        try {
            return telemetryService.ingestTelemetry(toIngestVm(command)) != null;
        } catch (Exception ex) {
            log.warn("In-process telemetry ingest failed for drone {}: {}", command.droneId(), ex.getMessage());
            return false;
        }
    }

    @Override
    public int ingestBatchFromGateway(List<TelemetryIngestCommand> commands) {
        if (commands == null || commands.isEmpty()) {
            return 0;
        }
        List<TelemetryIngestVm> batch = new ArrayList<>(commands.size());
        for (TelemetryIngestCommand command : commands) {
            if (command != null && command.droneId() != null && !command.droneId().isBlank()) {
                batch.add(toIngestVm(command));
            }
        }
        if (batch.isEmpty()) {
            return 0;
        }
        try {
            return telemetryService.ingestTelemetryBatch(batch).size();
        } catch (Exception ex) {
            log.warn("In-process batch telemetry ingest failed ({} packet(s)): {}", batch.size(), ex.getMessage());
            return 0;
        }
    }

    private static TelemetryIngestVm toIngestVm(TelemetryIngestCommand command) {
        return new TelemetryIngestVm(
                command.droneId(),
                command.flightId(),
                command.latitude(),
                command.longitude(),
                command.altitude(),
                command.speed(),
                command.heading(),
                command.pitch(),
                command.roll(),
                command.yaw(),
                command.batteryPercentage(),
                command.recordedAt(),
                command.altitudeAgl(),
                command.verticalSpeed(),
                command.batteryVoltage(),
                command.batteryTemperature(),
                command.batteryDischargeRate(),
                command.signalStrength(),
                command.gpsHdop(),
                command.gpsSatellites(),
                command.flightMode(),
                command.systemStatus(),
                command.source(),
                null,
                command.warnings(),
                command.errors());
    }
}
