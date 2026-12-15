package com.utm.safety.emergency.domain.policy;

import com.utm.safety.emergency.domain.model.EmergencyDomainModels.ComplianceContext;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.ProtocolRule;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.InterdictionOrderLevel;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.model.VnAuthorityTier;

import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class EmergencyProtocolMatcher {

    private static final Map<EmergencyType, Integer> EMERGENCY_PRIORITY = Map.ofEntries(
            Map.entry(EmergencyType.COLLISION_AIRCRAFT, 1),
            Map.entry(EmergencyType.COLLISION_OBSTACLE, 2),
            Map.entry(EmergencyType.RID_EMERGENCY, 5),
            Map.entry(EmergencyType.MOTOR_FAILURE, 10),
            Map.entry(EmergencyType.MOTOR_ANOMALY, 15),
            Map.entry(EmergencyType.GPS_LOST, 20),
            Map.entry(EmergencyType.GPS_DEGRADED, 25),
            Map.entry(EmergencyType.CONFORMANCE_TIMEOUT, 28),
            Map.entry(EmergencyType.GEOFENCE_BREACH, 30),
            Map.entry(EmergencyType.GEOFENCE_WARNING, 35),
            Map.entry(EmergencyType.BATTERY_CRITICAL, 40),
            Map.entry(EmergencyType.BATTERY_LOW, 45),
            Map.entry(EmergencyType.BATTERY_RAPID_DISCHARGE, 50),
            Map.entry(EmergencyType.SIGNAL_LOST, 55),
            Map.entry(EmergencyType.SIGNAL_WEAK, 60),
            Map.entry(EmergencyType.WEATHER_WIND, 70),
            Map.entry(EmergencyType.WEATHER_VISIBILITY, 75));

    public <T> T findMatching(
            Map<EmergencyType, EnumMap<EmergencySeverity, T>> index,
            EmergencyType type,
            EmergencySeverity severity) {
        if (index == null || type == null) {
            return null;
        }
        EnumMap<EmergencySeverity, T> bySeverity = index.get(type);
        if (bySeverity == null || bySeverity.isEmpty()) {
            return null;
        }
        if (severity != null) {
            T exact = bySeverity.get(severity);
            if (exact != null) {
                return exact;
            }
            int targetOrd = severity.ordinal();
            T best = null;
            EmergencySeverity bestSev = null;
            int bestDist = Integer.MAX_VALUE;
            for (Map.Entry<EmergencySeverity, T> entry : bySeverity.entrySet()) {
                int dist = Math.abs(entry.getKey().ordinal() - targetOrd);
                if (best == null || dist < bestDist
                        || (dist == bestDist && entry.getKey().ordinal() > bestSev.ordinal())) {
                    best = entry.getValue();
                    bestSev = entry.getKey();
                    bestDist = dist;
                }
            }
            return best;
        }
        return bySeverity.values().iterator().next();
    }

    public ProtocolRule findMatchingRule(List<ProtocolRule> activeRules, EmergencyType type, EmergencySeverity severity) {
        if (activeRules == null || activeRules.isEmpty() || type == null) {
            return null;
        }
        EnumMap<EmergencyType, EnumMap<EmergencySeverity, ProtocolRule>> index = new EnumMap<>(EmergencyType.class);
        for (ProtocolRule rule : activeRules) {
            if (rule == null || rule.emergencyType() == null || rule.severity() == null) {
                continue;
            }
            index.computeIfAbsent(rule.emergencyType(), k -> new EnumMap<>(EmergencySeverity.class))
                    .putIfAbsent(rule.severity(), rule);
        }
        return findMatching(index, type, severity);
    }

    public int priorityFor(EmergencyType type) {
        return type != null ? EMERGENCY_PRIORITY.getOrDefault(type, 100) : 100;
    }

    public int notificationPriorityFor(EmergencyType type) {
        return type != null ? EMERGENCY_PRIORITY.getOrDefault(type, 50) : 50;
    }

    public int actionSafetyRank(ResponseAction action) {
        if (action == null) {
            return 0;
        }
        return switch (action) {
            case NONE -> 0;
            case HOVER -> 1;
            case CLIMB, DESCEND -> 2;
            case RTH, DIVERT -> 3;
            case LAND -> 4;
            case ESTOP -> 5;
        };
    }

    public boolean shouldSuppressForActiveManeuver(
            EmergencyType incomingType,
            EmergencySeverity incomingSeverity,
            ResponseAction incomingAction,
            EmergencyType activeType,
            ResponseAction activeAction) {
        if (incomingAction == null || incomingAction == ResponseAction.NONE
                || activeAction == null || activeAction == ResponseAction.NONE) {
            return false;
        }
        if (incomingType == EmergencyType.COLLISION_AIRCRAFT || incomingType == EmergencyType.COLLISION_OBSTACLE) {
            return false;
        }
        if (incomingType == EmergencyType.GEOFENCE_BREACH
                && incomingAction == ResponseAction.DIVERT
                && activeAction == ResponseAction.RTH) {
            return false;
        }
        int existingRank = actionSafetyRank(activeAction);
        int incomingRank = actionSafetyRank(incomingAction);
        boolean existingCollision = activeType == EmergencyType.COLLISION_AIRCRAFT
                || activeType == EmergencyType.COLLISION_OBSTACLE;
        return existingRank >= incomingRank
                || (existingCollision && incomingSeverity == EmergencySeverity.WARNING);
    }

    public boolean isRedundantRthForDivertedFlight(
            EmergencyType type,
            ResponseAction primaryAction,
            ComplianceContext context) {
        if (primaryAction != ResponseAction.RTH || context == null
                || context.flightStatus() == null || !"diverted".equalsIgnoreCase(context.flightStatus().trim())) {
            return false;
        }
        return type != EmergencyType.COLLISION_AIRCRAFT
                && type != EmergencyType.COLLISION_OBSTACLE
                && type != EmergencyType.MOTOR_FAILURE
                && type != EmergencyType.BATTERY_CRITICAL
                && type != EmergencyType.RID_EMERGENCY;
    }

    public ResponseAction mapLostC2Procedure(String rawProcedure) {
        if (rawProcedure == null || rawProcedure.isBlank()) {
            return null;
        }
        return switch (rawProcedure.trim().toUpperCase(Locale.ROOT)) {
            case "RETURN_TO_HOME", "RTH", "RTL" -> ResponseAction.RTH;
            case "LAND_IMMEDIATELY", "LAND_NOW", "DESCEND_AND_LAND", "LAND" -> ResponseAction.LAND;
            case "HOVER_AND_WAIT", "HOVER" -> ResponseAction.HOVER;
            case "DIVERT_TO_ALTERNATE", "DIVERT" -> ResponseAction.DIVERT;
            case "CONTINUE_MISSION" -> ResponseAction.NONE;
            default -> null;
        };
    }

    public boolean shouldTriggerEstopSafetyGate(
            ResponseAction primary,
            ResponseAction fallback,
            ComplianceContext context,
            Double incidentAltitudeM) {
        boolean estopReachable = primary == ResponseAction.ESTOP
                || (fallback == ResponseAction.ESTOP
                        && (primary == ResponseAction.RTH || primary == ResponseAction.DIVERT));
        if (!estopReachable) {
            return false;
        }
        if (context != null && context.populationDensityClass() != null
                && "CONTROLLED_GROUND".equalsIgnoreCase(context.populationDensityClass().trim())) {
            return false;
        }
        if (context != null && context.populationDensityClass() != null) {
            String pop = context.populationDensityClass().trim().toUpperCase(Locale.ROOT);
            if (!"SPARSELY_POPULATED".equals(pop)) {
                return true;
            }
        }
        double grb = resolveGroundRiskBuffer(context, incidentAltitudeM);
        if (grb > 0.0) {
            return true;
        }
        return incidentAltitudeM != null && incidentAltitudeM > 15.0;
    }

    public double resolveGroundRiskBuffer(ComplianceContext context, Double incidentAltitudeM) {
        if (context != null && context.groundRiskBufferM() != null && context.groundRiskBufferM() > 0.0) {
            return context.groundRiskBufferM();
        }
        return incidentAltitudeM != null && incidentAltitudeM > 0.0
                ? Math.max(15.0, incidentAltitudeM)
                : 0.0;
    }

    public VnAuthorityTier resolveVnAuthorityTier(ComplianceContext context, Double incidentAltitudeM) {
        if (context != null && context.flightType() != null
                && ("EMERGENCY".equalsIgnoreCase(context.flightType())
                        || "RESCUE".equalsIgnoreCase(context.flightType()))) {
            return VnAuthorityTier.URGENT_RESCUE_EXEMPT;
        }
        double alt = context != null && context.cruisingAltitudeM() != null
                ? context.cruisingAltitudeM()
                : (incidentAltitudeM != null ? incidentAltitudeM : 0.0);
        if (alt >= 120.0) {
            return VnAuthorityTier.CUC_TAC_CHIEN;
        }
        if (alt >= 50.0) {
            return VnAuthorityTier.BO_TU_LENH_QUAN_KHU;
        }
        return VnAuthorityTier.BO_CHQS_TINH;
    }

    public InterdictionOrderLevel resolveInterdictionOrderLevel(EmergencyType type, EmergencySeverity severity) {
        if (type == null) {
            return InterdictionOrderLevel.NONE;
        }
        boolean airspaceViolation = type == EmergencyType.GEOFENCE_BREACH
                || type == EmergencyType.GEOFENCE_WARNING
                || type == EmergencyType.COLLISION_AIRCRAFT;
        if (!airspaceViolation && severity != EmergencySeverity.EMERGENCY) {
            return InterdictionOrderLevel.NONE;
        }
        if (severity == EmergencySeverity.EMERGENCY) {
            return InterdictionOrderLevel.FORCED_LANDING;
        }
        if (severity == EmergencySeverity.CRITICAL) {
            return InterdictionOrderLevel.FLIGHT_SUSPENSION;
        }
        return InterdictionOrderLevel.PERMIT_CANCELLATION;
    }

    public boolean isDelegatedFromConflict(Map<String, Object> detectionData) {
        if (detectionData == null || detectionData.isEmpty()) {
            return false;
        }
        Object val = detectionData.get("delegatedFromConflict");
        if (val instanceof Boolean b) {
            return b;
        }
        return val instanceof String s && "true".equalsIgnoreCase(s.trim());
    }

    public ResponseAction extractDelegatedConflictAction(Map<String, Object> detectionData) {
        if (detectionData != null && detectionData.get("executedAction") instanceof String raw && !raw.isBlank()) {
            ResponseAction parsed = ResponseAction.fromValue(raw.trim());
            if (parsed != null) {
                return parsed;
            }
        }
        return ResponseAction.CLIMB;
    }

    public boolean isBatteryBelowCriticalFloor(Map<String, Object> detectionData) {
        if (detectionData == null || detectionData.isEmpty()) {
            return false;
        }
        for (String key : List.of("batteryPercentage", "batteryPercent", "batteryLevel", "batteryPct")) {
            Object value = detectionData.get(key);
            if (value instanceof Number num) {
                return num.doubleValue() <= 5.0;
            }
            if (value instanceof String str) {
                try {
                    return Double.parseDouble(str.trim()) <= 5.0;
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return false;
    }

    public String mapEmergencyTypeToAlertType(EmergencyType type) {
        if (type == null) {
            return "EMERGENCY_INCIDENT";
        }
        return switch (type) {
            case BATTERY_CRITICAL -> "BATTERY_CRITICAL";
            case BATTERY_LOW, BATTERY_RAPID_DISCHARGE -> "BATTERY_LOW";
            case SIGNAL_LOST -> "C2_LINK_LOST_CONTINGENT";
            case SIGNAL_WEAK -> "SIGNAL_LOSS";
            case GEOFENCE_BREACH -> "GEOFENCE_BREACH";
            case GEOFENCE_WARNING -> "GEOFENCE_VIOLATION";
            case COLLISION_AIRCRAFT, COLLISION_OBSTACLE -> "COLLISION_WARNING";
            case MOTOR_FAILURE, MOTOR_ANOMALY -> "MOTOR_FAILURE";
            case GPS_LOST, GPS_DEGRADED -> "GPS_FAILURE";
            case WEATHER_WIND, WEATHER_VISIBILITY -> "WEATHER_HAZARD";
            case RID_EMERGENCY -> "RID_EMERGENCY";
            case CONFORMANCE_TIMEOUT -> "CONFORMANCE_TIMEOUT";
        };
    }

    public String mapToAlertSeverity(EmergencySeverity severity) {
        if (severity == null) {
            return "HIGH";
        }
        return switch (severity) {
            case EMERGENCY, CRITICAL -> "CRITICAL";
            case WARNING -> "MEDIUM";
        };
    }
}
