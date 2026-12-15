package com.utm.simulation.simulation.domain.engine;

import com.utm.simulation.simulation.domain.model.EmergencyScenarioType;
import com.utm.simulation.simulation.domain.model.PendingEvent;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.starter.math.GeoMath;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

public final class EmergencyScenarioInjector {

    private static final double GPS_OU_TAU_SECONDS = 15.0;
    private static final double RAD_TO_DEG = 180.0 / Math.PI;

    public void activateScenarioFlags(
            SimulationSessionRuntime runtime,
            String scenarioCode,
            Map<String, Object> configMap,
            Long durationSeconds) {
        runtime.pendingScenario = null;
        runtime.pendingScenarioConfig = null;
        runtime.pendingTrigger = null;
        runtime.activeScenario = scenarioCode;
        runtime.scenarioConfig = configMap;
        runtime.scenarioRemainingSimSeconds = (durationSeconds != null && durationSeconds > 0)
                ? durationSeconds.doubleValue()
                : -1.0;
        runtime.operatorOverride = false;
        runtime.ouDriftN = 0.0;
        runtime.ouDriftE = 0.0;
        if ("c2_lost".equalsIgnoreCase(scenarioCode)) {
            runtime.c2LostSeconds = 0.0;
            runtime.failsafeRerouteActive = false;
            runtime.rtlActive = false;
            runtime.divertLandingActive = false;
            runtime.takeoffClimbActive = false;
            runtime.forcedDescentActive = false;
            runtime.emergencyStopActive = false;
            runtime.holdingByCommand = false;
            runtime.speed = 0.0;
        } else if ("motor_failure".equalsIgnoreCase(scenarioCode)) {
            runtime.takeoffClimbActive = false;
            runtime.rtlActive = false;
            runtime.divertLandingActive = false;
            runtime.forcedDescentActive = false;
            runtime.holdingByCommand = false;
        }
    }

    public void clearScenarioFlags(SimulationSessionRuntime runtime) {
        runtime.activeScenario = null;
        runtime.scenarioConfig = null;
        runtime.scenarioRemainingSimSeconds = -1.0;
        runtime.pendingScenario = null;
        runtime.pendingScenarioConfig = null;
        runtime.pendingTrigger = null;
        runtime.operatorOverride = false;
        runtime.c2LostSeconds = 0.0;
        runtime.failsafeRerouteActive = false;
        runtime.ouDriftN = 0.0;
        runtime.ouDriftE = 0.0;
        if (runtime.currentBattery > 0.0) {
            runtime.speed = runtime.cruiseSpeed;
        }
    }

    public PendingEvent evaluatePendingTrigger(SimulationSessionRuntime runtime) {
        if (runtime.pendingScenario == null || runtime.pendingTrigger == null) {
            return null;
        }
        boolean fired = evaluateScenarioTrigger(
                runtime.pendingTrigger,
                runtime.elapsedSimSeconds,
                runtime.currentSegment,
                runtime.currentBattery,
                runtime.currentLat,
                runtime.currentLon);
        if (!fired) {
            return null;
        }
        String triggeredCode = runtime.pendingScenario;
        Map<String, Object> triggeredCfg = runtime.pendingScenarioConfig;
        Long durSec = extractDurationForScenario(triggeredCode, triggeredCfg);
        activateScenarioFlags(runtime, triggeredCode, triggeredCfg, durSec);
        return new PendingEvent(
                runtime.sessionId,
                "SCENARIO_TRIGGERED",
                triggeredCode,
                "Conditional emergency scenario '" + triggeredCode + "' triggered during flight",
                "HIGH",
                triggeredCfg);
    }

    public PendingEvent tickScenarioExpiration(SimulationSessionRuntime runtime, double timeStepSeconds) {
        if (runtime.activeScenario == null || runtime.scenarioRemainingSimSeconds <= 0.0) {
            return null;
        }
        runtime.scenarioRemainingSimSeconds -= timeStepSeconds;
        if (runtime.scenarioRemainingSimSeconds > 0.0) {
            return null;
        }
        String expiredScenario = runtime.activeScenario;
        runtime.activeScenario = null;
        runtime.scenarioConfig = null;
        runtime.scenarioRemainingSimSeconds = -1.0;
        runtime.c2LostSeconds = 0.0;
        runtime.failsafeRerouteActive = false;
        runtime.ouDriftN = 0.0;
        runtime.ouDriftE = 0.0;
        if (runtime.currentBattery > 0.0) {
            runtime.speed = runtime.cruiseSpeed;
        }
        return new PendingEvent(
                runtime.sessionId,
                "SCENARIO_CLEARED",
                expiredScenario,
                "Emergency scenario duration elapsed. Restored normal flight parameters.",
                "LOW",
                null);
    }

    public double[] computeScenarioPositionDriftDegrees(
            SimulationSessionRuntime runtime,
            double timeStepSeconds,
            double invCosLat,
            ThreadLocalRandom rng) {
        if (runtime.operatorOverride || runtime.activeScenario == null) {
            return new double[] {0.0, 0.0};
        }
        if ("gps_failure".equalsIgnoreCase(runtime.activeScenario)) {
            double driftMeters = Math.max(5.0, extractDoubleParam(runtime.scenarioConfig, 55.0, "driftDistanceMeters"));
            double alpha = Math.exp(-timeStepSeconds / GPS_OU_TAU_SECONDS);
            double sigma = driftMeters * 0.5;
            double ouScale = sigma * Math.sqrt(Math.max(0.0, 1.0 - alpha * alpha));
            runtime.ouDriftN = alpha * runtime.ouDriftN + ouScale * rng.nextGaussian();
            runtime.ouDriftE = alpha * runtime.ouDriftE + ouScale * rng.nextGaussian();
            double driftNorm = Math.hypot(runtime.ouDriftN, runtime.ouDriftE);
            if (driftNorm > driftMeters && driftNorm > 1e-6) {
                double clampRatio = driftMeters / driftNorm;
                runtime.ouDriftN *= clampRatio;
                runtime.ouDriftE *= clampRatio;
            }
            double dLat = (runtime.ouDriftN / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
            double dLon = (runtime.ouDriftE * invCosLat / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
            return new double[] {dLat, dLon};
        }
        if ("geofence_breach".equalsIgnoreCase(runtime.activeScenario)) {
            double perpHeading = Math.toRadians((runtime.currentHeading + 90.0) % 360.0);
            double driftDist = Math.max(10.0, extractDoubleParam(runtime.scenarioConfig, 75.0, "deviationMeters"));
            double dLat = (driftDist * Math.cos(perpHeading) / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
            double dLon = (driftDist * Math.sin(perpHeading) * invCosLat / GeoMath.EARTH_RADIUS_M) * RAD_TO_DEG;
            return new double[] {dLat, dLon};
        }
        return new double[] {0.0, 0.0};
    }

    public double applyBatteryDrainScenario(
            double currentBattery,
            Map<String, Object> scenarioConfig,
            double timeStepSeconds) {
        double drainRate = Math.max(0.5, extractDoubleParam(
                scenarioConfig, 5.0, "dischargeRatePerSecond", "dischargeRate"));
        double targetRemaining = Math.max(0.0, extractDoubleParam(
                scenarioConfig, 0.0, "targetRemainingPercent"));
        double floor = Math.min(targetRemaining, currentBattery);
        return Math.max(floor, currentBattery - (drainRate * timeStepSeconds));
    }

    public String resolveOnboardFailsafeAction(SimulationSessionRuntime runtime) {
        if (runtime.scenarioConfig != null
                && runtime.scenarioConfig.get("failsafeAction") instanceof String s
                && !s.isBlank()) {
            return s.trim().toUpperCase(Locale.ROOT);
        }
        String proc = runtime.lostC2LinkProcedure;
        if (proc == null || proc.isBlank()) {
            return "RTL";
        }
        return switch (proc.trim().toLowerCase(Locale.ROOT)) {
            case "land_immediately", "land" -> "LAND";
            case "hover_and_wait", "hover" -> "HOVER";
            case "continue_mission", "continue" -> "CONTINUE";
            case "divert_to_alternate", "divert" -> "DIVERT";
            default -> "RTL";
        };
    }

    public boolean hasAlternateCoordinates(Map<String, Object> config) {
        if (config == null) {
            return false;
        }
        return (config.get("alternateLat") instanceof Number || config.get("divertLat") instanceof Number)
                && (config.get("alternateLon") instanceof Number || config.get("divertLon") instanceof Number);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> extractTriggerMap(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return null;
        }
        Object raw = config.get("trigger");
        if (raw instanceof Map<?, ?> map && !map.isEmpty()) {
            return (Map<String, Object>) map;
        }
        return null;
    }

    public Long extractDurationForScenario(String scenarioCode, Map<String, Object> config) {
        if ("c2_lost".equalsIgnoreCase(scenarioCode)) {
            return extractScenarioAutoClearDurationSeconds(config);
        }
        return extractDurationSeconds(config);
    }

    public double extractDoubleParam(Map<String, Object> config, double defaultValue, String... keys) {
        if (config == null || config.isEmpty()) {
            return defaultValue;
        }
        for (String key : keys) {
            Object raw = config.get(key);
            if (raw instanceof Number num) {
                return num.doubleValue();
            }
            if (raw instanceof String str && !str.isBlank()) {
                try {
                    return Double.parseDouble(str.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return defaultValue;
    }

    public List<String> getScenarioParams(EmergencyScenarioType type) {
        return switch (type) {
            case GPS_FAILURE -> List.of("driftDistanceMeters", "lossDurationSeconds");
            case BATTERY_DRAIN -> List.of("dischargeRatePerSecond", "targetRemainingPercent");
            case C2_LOST -> List.of("reconnectionTimeoutSeconds", "failsafeAction");
            case MOTOR_FAILURE -> List.of("failedMotorIndex", "descentRateMps");
            case GEOFENCE_BREACH -> List.of("breachZoneId", "deviationMeters");
        };
    }

    public static boolean evaluateScenarioTrigger(
            Map<String, Object> trigger,
            double elapsedSeconds,
            int currentSegment,
            double batteryLevel,
            double currentLat,
            double currentLon) {
        if (trigger == null || trigger.isEmpty()) {
            return true;
        }
        Object typeObj = trigger.get("type");
        Object valObj = trigger.get("value");
        if (!(typeObj instanceof String typeStr) || valObj == null) {
            return false;
        }
        return switch (typeStr.trim().toLowerCase(Locale.ROOT)) {
            case "time" -> {
                Double target = toNumeric(valObj);
                yield target != null && elapsedSeconds >= target;
            }
            case "waypoint" -> {
                Double target = toNumeric(valObj);
                yield target != null && currentSegment >= target.intValue();
            }
            case "battery" -> {
                Double target = toNumeric(valObj);
                yield target != null && batteryLevel <= target;
            }
            case "position" -> {
                if (valObj instanceof Map<?, ?> posMap) {
                    Double lat = toNumeric(posMap.get("lat") != null ? posMap.get("lat") : posMap.get("latitude"));
                    Double lon = toNumeric(posMap.get("lon") != null ? posMap.get("lon")
                            : (posMap.get("lng") != null ? posMap.get("lng") : posMap.get("longitude")));
                    if (lat != null && lon != null) {
                        yield GeoMath.haversineMeters(currentLat, currentLon, lat, lon) < 50.0;
                    }
                }
                yield false;
            }
            default -> false;
        };
    }

    private Long extractScenarioAutoClearDurationSeconds(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return null;
        }
        Object raw = config.get("durationSeconds");
        if (raw == null) {
            raw = config.get("lossDurationSeconds");
        }
        return parsePositiveLong(raw);
    }

    private Long extractDurationSeconds(Map<String, Object> config) {
        if (config == null || config.isEmpty()) {
            return null;
        }
        Object raw = config.get("durationSeconds");
        if (raw == null) {
            raw = config.get("lossDurationSeconds");
        }
        if (raw == null) {
            raw = config.get("reconnectionTimeoutSeconds");
        }
        return parsePositiveLong(raw);
    }

    private Long parsePositiveLong(Object raw) {
        if (raw instanceof Number num) {
            long value = num.longValue();
            return value > 0 ? value : null;
        }
        if (raw instanceof String str && !str.isBlank()) {
            try {
                long value = Long.parseLong(str.trim());
                return value > 0 ? value : null;
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Double toNumeric(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return null;
    }
}
