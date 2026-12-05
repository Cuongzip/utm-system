package com.utm.connectivity.protocol;

import com.utm.connectivity.protocol.model.NormalizedTelemetryMessage;
import com.utm.connectivity.viewmodel.client.TelemetryIngestClientVm;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;

@Service
public class MessageNormalizerService {

    public static final int MAV_AUTOPILOT_ARDUPILOTMEGA = 3;
    public static final int MAV_AUTOPILOT_PX4 = 12;

    public String decodeFlightMode(int autopilotType, long customMode, int baseMode) {
        if (autopilotType == MAV_AUTOPILOT_PX4) {
            int mainMode = (int) ((customMode >> 16) & 0xFFL);
            int subMode = (int) ((customMode >> 24) & 0xFFL);
            return switch (mainMode) {
                case 1 -> "MANUAL";
                case 2 -> "ALTCTL";
                case 3 -> "POSCTL";
                case 4 -> switch (subMode) {
                    case 1 -> "AUTO_READY";
                    case 2 -> "AUTO_TAKEOFF";
                    case 3 -> "AUTO_LOITER";
                    case 4 -> "AUTO_MISSION";
                    case 5 -> "AUTO_RTL";
                    case 6 -> "AUTO_LAND";
                    case 8 -> "AUTO_FOLLOW_TARGET";
                    case 9 -> "AUTO_PRECLAND";
                    default -> "AUTO";
                };
                case 5 -> "ACRO";
                case 6 -> "OFFBOARD";
                case 7 -> "STABILIZED";
                case 8 -> "RATTITUDE";
                default -> (baseMode & 128) != 0 ? "ARMED_MODE_" + mainMode : "MODE_" + mainMode;
            };
        }

        if (autopilotType == MAV_AUTOPILOT_ARDUPILOTMEGA) {
            int modeInt = (int) customMode;
            return switch (modeInt) {
                case 0 -> "STABILIZE";
                case 2 -> "ALT_HOLD";
                case 3 -> "AUTO";
                case 4 -> "GUIDED";
                case 5 -> "LOITER";
                case 6 -> "RTL";
                case 9 -> "LAND";
                case 16 -> "POSHOLD";
                default -> "MODE_" + modeInt;
            };
        }

        return (baseMode & 128) != 0 ? "ARMED" : "STANDBY";
    }

    public String decodeSystemStatus(int mavState) {
        return switch (mavState) {
            case 0 -> "UNINIT";
            case 1 -> "BOOT";
            case 2 -> "CALIBRATING";
            case 3 -> "STANDBY";
            case 4 -> "ACTIVE";
            case 5 -> "CRITICAL";
            case 6 -> "EMERGENCY";
            case 7 -> "POWEROFF";
            case 8 -> "FLIGHT_TERMINATION";
            default -> "UNKNOWN";
        };
    }

    public String normalizeMavResult(int mavResult) {
        return switch (mavResult) {
            case 0 -> "COMPLETED";
            case 5 -> "EXECUTING";
            default -> "FAILED";
        };
    }

    public String normalizeWsAckStatus(String status) {
        if (status == null || status.isBlank()) {
            return "ACKNOWLEDGED";
        }
        String normalized = status.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "received", "acknowledged" -> "ACKNOWLEDGED";
            case "executing", "in_progress" -> "EXECUTING";
            case "completed", "done", "succeeded" -> "COMPLETED";
            case "failed", "error", "rejected", "cancelled" -> "FAILED";
            default -> normalized.toUpperCase(Locale.ROOT);
        };
    }

    public boolean isValidTelemetry(NormalizedTelemetryMessage msg) {
        if (msg == null || msg.droneId() == null || msg.droneId().isBlank()) {
            return false;
        }
        Double lat = msg.latitude();
        Double lon = msg.longitude();
        Double alt = msg.altitude();
        if (lat == null || lon == null || alt == null) {
            return false;
        }
        if (Double.isNaN(lat) || Double.isNaN(lon) || Double.isNaN(alt)) {
            return false;
        }
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return false;
        }
        if (Math.abs(lat) < 1e-6 && Math.abs(lon) < 1e-6) {
            return false;
        }
        return true;
    }

    public TelemetryIngestClientVm toTelemetryIngestVm(NormalizedTelemetryMessage msg, String flightId) {
        Double clampedBattery = msg.batteryPercentage();
        if (clampedBattery != null) {
            clampedBattery = Math.max(0.0, Math.min(100.0, clampedBattery));
        }
        ZonedDateTime recordedAt = msg.recordedAt() != null
                ? msg.recordedAt()
                : ZonedDateTime.now(ZoneOffset.UTC);

        return new TelemetryIngestClientVm(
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
                msg.errors()
        );
    }
}
