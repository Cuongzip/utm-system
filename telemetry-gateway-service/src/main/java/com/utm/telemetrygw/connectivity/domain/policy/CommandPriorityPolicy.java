package com.utm.telemetrygw.connectivity.domain.policy;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class CommandPriorityPolicy {

    public static final long MAVLINK_MISSION_MIN_TIMEOUT_MS = 5000L;

    public record PriorityTierSpec(int priority, int timeoutMs, int maxRetries, List<String> commands) {
    }

    private static final Map<Integer, PriorityTierSpec> PRIORITY_SPECS = Map.of(
            0, new PriorityTierSpec(0, 500, 3, List.of("emergency_stop", "land_now")),
            1, new PriorityTierSpec(1, 1000, 2, List.of("rtl", "hover", "pause")),
            2, new PriorityTierSpec(2, 2000, 2, List.of("takeoff", "land", "goto", "set_altitude", "resume")),
            3, new PriorityTierSpec(3, 5000, 1, List.of("update_mission", "set_home", "configure"))
    );

    private static final Set<String> MAVLINK_MISSION_COMMANDS = Set.of(
            "rtl", "rth", "goto", "set_altitude", "climb", "descend", "resume", "update_mission");

    public Map<Integer, PriorityTierSpec> getPrioritySpecs() {
        return PRIORITY_SPECS;
    }

    public PriorityTierSpec specFor(int priority) {
        return PRIORITY_SPECS.getOrDefault(priority, PRIORITY_SPECS.get(2));
    }

    public int resolvePriority(Integer explicitPriority, String commandType) {
        if (explicitPriority != null && explicitPriority >= 0 && explicitPriority <= 3) {
            return explicitPriority;
        }
        if (commandType == null) {
            return 2;
        }
        String normalized = commandType.trim().toLowerCase(Locale.ROOT);
        for (var entry : PRIORITY_SPECS.entrySet()) {
            if (entry.getValue().commands().contains(normalized)) {
                return entry.getKey();
            }
        }
        return 2;
    }

    public long effectiveTimeoutMs(int configuredTimeoutMs, String protocol, String commandType, Long overrideMs) {
        if (overrideMs != null && overrideMs > 0) {
            return overrideMs;
        }
        if ("mavlink".equalsIgnoreCase(protocol)
                && commandType != null
                && MAVLINK_MISSION_COMMANDS.contains(commandType.trim().toLowerCase(Locale.ROOT))) {
            return Math.max(configuredTimeoutMs, MAVLINK_MISSION_MIN_TIMEOUT_MS);
        }
        return configuredTimeoutMs;
    }

    public String normalizeAckStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ACKNOWLEDGED";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "RECEIVED", "ACKNOWLEDGED" -> "ACKNOWLEDGED";
            case "EXECUTING", "IN_PROGRESS" -> "EXECUTING";
            case "COMPLETED" -> "COMPLETED";
            case "FAILED" -> "FAILED";
            default -> raw.trim().toUpperCase(Locale.ROOT);
        };
    }
}
