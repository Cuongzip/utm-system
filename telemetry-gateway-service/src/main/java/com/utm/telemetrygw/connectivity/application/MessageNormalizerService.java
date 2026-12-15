package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;

@Service
public class MessageNormalizerService {

    public static final int MAV_AUTOPILOT_ARDUPILOTMEGA = TelemetryProtocolNormalizer.MAV_AUTOPILOT_ARDUPILOTMEGA;
    public static final int MAV_AUTOPILOT_PX4 = TelemetryProtocolNormalizer.MAV_AUTOPILOT_PX4;

    private final TelemetryProtocolNormalizer normalizer;

    public MessageNormalizerService(TelemetryProtocolNormalizer normalizer) {
        this.normalizer = normalizer != null ? normalizer : new TelemetryProtocolNormalizer();
    }

    public String decodeFlightMode(int autopilotType, long customMode, int baseMode) {
        return normalizer.decodeFlightMode(autopilotType, customMode, baseMode);
    }

    public String decodeSystemStatus(int mavState) {
        return normalizer.decodeSystemStatus(mavState);
    }

    public String normalizeMavResult(int mavResult) {
        return normalizer.normalizeMavResult(mavResult);
    }

    public String normalizeWsAckStatus(String status) {
        return normalizer.normalizeWsAckStatus(status);
    }

    public boolean isValidTelemetry(NormalizedTelemetryMessage msg) {
        return normalizer.isValidTelemetry(msg);
    }

    public TelemetryIngestCommand toTelemetryIngestCommand(NormalizedTelemetryMessage msg, String flightId) {
        Double clampedBattery = normalizer.clampBatteryPercentage(msg.batteryPercentage());
        ZonedDateTime recordedAt = msg.recordedAt() != null
                ? msg.recordedAt()
                : ZonedDateTime.now(ZoneOffset.UTC);

        return new TelemetryIngestCommand(
                msg.droneId(),
                flightId,
                msg.latitude(),
                msg.longitude(),
                msg.altitude(),
                msg.speed(),
                msg.heading(),
                msg.pitch(),
                msg.roll(),
                msg.yaw(),
                clampedBattery,
                recordedAt,
                msg.altitudeAgl(),
                msg.verticalSpeed(),
                msg.batteryVoltage(),
                msg.batteryTemperature(),
                msg.batteryDischargeRate(),
                msg.signalStrength(),
                msg.gpsHdop(),
                msg.gpsSatellites(),
                msg.flightMode(),
                msg.systemStatus(),
                msg.protocol(),
                msg.warnings(),
                msg.errors());
    }
}
