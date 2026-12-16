package com.utm.flightops.fleet.domain.engine;

import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.IneligibilityReason;
import com.utm.flightops.fleet.domain.model.ScoredDroneCandidate;
import com.utm.flightops.fleet.domain.model.ScoringWeights;

import java.time.ZonedDateTime;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ScoringSupport {

    static final String[] EMPTY_STRINGS = new String[0];
    static final IneligibilityReason REASON_REBALANCING =
            new IneligibilityReason("FLEET_INELIGIBLE_REBALANCING", "Drone is reserved for a rebalancing task");
    static final IneligibilityReason REASON_NO_HUB =
            new IneligibilityReason("FLEET_INELIGIBLE_NO_HUB", "Drone is not stationed at a hub");
    static final IneligibilityReason REASON_CAPABILITIES =
            new IneligibilityReason("FLEET_INELIGIBLE_CAPABILITIES", "Missing required drone capabilities");
    static final IneligibilityReason REASON_BATTERY =
            new IneligibilityReason("FLEET_INELIGIBLE_BATTERY", "Insufficient battery level for mission reserve");

    private static final int LINEAR_CAP_THRESHOLD = 16;
    private static final long SECONDS_PER_DAY = 86_400L;
    private static final Comparator<ScoredDroneCandidate> BY_FINAL_SCORE_DESC =
            (a, b) -> Double.compare(b.finalScore(), a.finalScore());
    private static final IneligibilityReason REASON_STATUS_EMPTY = buildStatusReason("");
    private static final IneligibilityReason REASON_STATUS_MAINTENANCE = buildStatusReason("maintenance");
    private static final IneligibilityReason REASON_STATUS_MAINTENANCE_UPPER = buildStatusReason("MAINTENANCE");
    private static final IneligibilityReason REASON_STATUS_IN_FLIGHT = buildStatusReason("in_flight");
    private static final IneligibilityReason REASON_STATUS_IN_FLIGHT_UPPER = buildStatusReason("IN_FLIGHT");
    private static final IneligibilityReason REASON_STATUS_CHARGING = buildStatusReason("charging");
    private static final IneligibilityReason REASON_STATUS_CHARGING_UPPER = buildStatusReason("CHARGING");
    private static final IneligibilityReason REASON_STATUS_OFFLINE = buildStatusReason("offline");
    private static final IneligibilityReason REASON_STATUS_OFFLINE_UPPER = buildStatusReason("OFFLINE");
    private static final IneligibilityReason REASON_STATUS_BUSY = buildStatusReason("busy");
    private static final IneligibilityReason REASON_STATUS_BUSY_UPPER = buildStatusReason("BUSY");

    private ScoringSupport() {
    }

    static boolean isAvailableOrStandby(String status) {
        if (status == null) {
            return false;
        }
        return "available".equals(status)
                || "standby".equals(status)
                || "AVAILABLE".equals(status)
                || "STANDBY".equals(status)
                || equalsAsciiLower(status, "available")
                || equalsAsciiLower(status, "standby");
    }

    static boolean equalsAsciiLower(String value, String lowerTarget) {
        int len = lowerTarget.length();
        if (value == null || value.length() != len) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char c = value.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                c = (char) (c + 32);
            } else if (c >= 128) {
                return false;
            }
            if (c != lowerTarget.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    static String[] normalizeCapabilitiesToArray(List<String> capabilities) {
        if (capabilities == null || capabilities.isEmpty()) {
            return EMPTY_STRINGS;
        }
        if (capabilities.size() == 1) {
            String single = capabilities.getFirst();
            if (single == null || single.isBlank()) {
                return EMPTY_STRINGS;
            }
            return new String[]{normalizeSingle(single)};
        }
        Set<String> normalized = HashSet.newHashSet(capabilities.size());
        for (int i = 0, n = capabilities.size(); i < n; i++) {
            String c = capabilities.get(i);
            if (c != null && !c.isBlank()) {
                normalized.add(normalizeSingle(c));
            }
        }
        return normalized.isEmpty() ? EMPTY_STRINGS : normalized.toArray(String[]::new);
    }

    static String normalizeSingle(String raw) {
        int len = raw.length();
        int start = 0;
        int end = len;
        while (start < end && raw.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && raw.charAt(end - 1) <= ' ') {
            end--;
        }
        boolean alreadyClean = (start == 0 && end == len);
        for (int i = start; i < end; i++) {
            char c = raw.charAt(i);
            if (c >= 128) {
                return raw.trim().toLowerCase(Locale.ROOT);
            }
            if (c >= 'A' && c <= 'Z') {
                alreadyClean = false;
            }
        }
        if (alreadyClean) {
            return raw;
        }
        return raw.substring(start, end).toLowerCase(Locale.ROOT);
    }

    static boolean hasAllRequiredCapabilities(List<String> droneCaps, String[] normalizedRequiredCaps) {
        int reqCount = normalizedRequiredCaps.length;
        if (reqCount == 0) {
            return true;
        }
        if (droneCaps == null || droneCaps.isEmpty()) {
            return false;
        }
        if (reqCount <= LINEAR_CAP_THRESHOLD) {
            for (int r = 0; r < reqCount; r++) {
                if (!hasCapability(droneCaps, normalizedRequiredCaps[r])) {
                    return false;
                }
            }
            return true;
        }
        Set<String> have = HashSet.newHashSet(droneCaps.size());
        for (int i = 0, n = droneCaps.size(); i < n; i++) {
            String c = droneCaps.get(i);
            if (c != null && !c.isBlank()) {
                have.add(normalizeSingle(c));
            }
        }
        for (String required : normalizedRequiredCaps) {
            if (!have.contains(required)) {
                return false;
            }
        }
        return true;
    }

    static boolean hasCapability(List<String> droneCaps, String lowerTrimmed) {
        if (droneCaps == null || droneCaps.isEmpty()) {
            return false;
        }
        for (int i = 0, n = droneCaps.size(); i < n; i++) {
            if (equalsTrimmedLowercase(droneCaps.get(i), lowerTrimmed)) {
                return true;
            }
        }
        return false;
    }

    static boolean equalsTrimmedLowercase(String raw, String lowerTrimmed) {
        if (raw == null || lowerTrimmed == null) {
            return false;
        }
        int targetLen = lowerTrimmed.length();
        if (targetLen == 0) {
            return !raw.isBlank() && raw.trim().toLowerCase(Locale.ROOT).isEmpty();
        }
        int len = raw.length();
        int start = 0;
        int end = len;
        while (start < end && raw.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && raw.charAt(end - 1) <= ' ') {
            end--;
        }
        if (start == end) {
            return false;
        }
        int trimmedLen = end - start;
        if (trimmedLen == targetLen) {
            for (int i = 0; i < targetLen; i++) {
                char c = raw.charAt(start + i);
                if (c >= 128) {
                    return !raw.isBlank() && raw.trim().toLowerCase(Locale.ROOT).equals(lowerTrimmed);
                }
                if (c >= 'A' && c <= 'Z') {
                    c = (char) (c + 32);
                }
                if (c != lowerTrimmed.charAt(i)) {
                    return false;
                }
            }
            return true;
        }
        for (int i = start; i < end; i++) {
            if (raw.charAt(i) >= 128) {
                return !raw.isBlank() && raw.trim().toLowerCase(Locale.ROOT).equals(lowerTrimmed);
            }
        }
        return false;
    }

    static String formatFixed0(double value) {
        if (Double.doubleToRawLongBits(value) == 0L) {
            return "0";
        }
        if (value > 0.0 && value < 1.0e11 && Math.abs((value - Math.floor(value)) - 0.5) > 1.0e-3) {
            return Long.toString(Math.round(value));
        }
        return String.format(Locale.US, "%.0f", value);
    }

    static String formatFixed2(double value) {
        if (Double.doubleToRawLongBits(value) == 0L) {
            return "0.00";
        }
        if (value > 0.0 && value < 1.0e9) {
            double scaled = value * 100.0;
            if (Math.abs((scaled - Math.floor(scaled)) - 0.5) > 1.0e-3) {
                long rounded = Math.round(scaled);
                long whole = rounded / 100L;
                int frac = (int) (rounded % 100L);
                StringBuilder sb = new StringBuilder(12);
                sb.append(whole).append('.');
                if (frac < 10) {
                    sb.append('0');
                }
                sb.append(frac);
                return sb.toString();
            }
        }
        return String.format(Locale.US, "%.2f", value);
    }

    static IneligibilityReason statusReason(String status) {
        if (status == null || status.isEmpty()) {
            return REASON_STATUS_EMPTY;
        }
        return switch (status) {
            case "maintenance" -> REASON_STATUS_MAINTENANCE;
            case "MAINTENANCE" -> REASON_STATUS_MAINTENANCE_UPPER;
            case "in_flight" -> REASON_STATUS_IN_FLIGHT;
            case "IN_FLIGHT" -> REASON_STATUS_IN_FLIGHT_UPPER;
            case "charging" -> REASON_STATUS_CHARGING;
            case "CHARGING" -> REASON_STATUS_CHARGING_UPPER;
            case "offline" -> REASON_STATUS_OFFLINE;
            case "OFFLINE" -> REASON_STATUS_OFFLINE_UPPER;
            case "busy" -> REASON_STATUS_BUSY;
            case "BUSY" -> REASON_STATUS_BUSY_UPPER;
            default -> buildStatusReason(status);
        };
    }

    static IneligibilityReason payloadReason(double maxPayload, double reqPayload, String[] formattedReqPayload) {
        String maxStr = formatFixed2(maxPayload);
        String reqStr;
        if (formattedReqPayload != null) {
            reqStr = formattedReqPayload[0];
            if (reqStr == null) {
                reqStr = formatFixed2(reqPayload);
                formattedReqPayload[0] = reqStr;
            }
        } else {
            reqStr = formatFixed2(reqPayload);
        }
        return new IneligibilityReason(
                "FLEET_INELIGIBLE_PAYLOAD",
                Map.of("maxPayloadKg", maxStr, "requiredPayloadKg", reqStr),
                "Insufficient payload capacity (" + maxStr + "kg < " + reqStr + "kg)");
    }

    static IneligibilityReason rangeReason(double maxRangeM, double totalDistM) {
        String maxStr = formatFixed0(maxRangeM);
        String reqStr = formatFixed0(totalDistM);
        return new IneligibilityReason(
                "FLEET_INELIGIBLE_RANGE",
                Map.of("maxRangeM", maxStr, "requiredRangeM", reqStr),
                "Insufficient range (" + maxStr + "m < " + reqStr + "m)");
    }

    static long daysUntil(ZonedDateTime target, long nowEpochSec, int nowNano) {
        long diffSec = target.toEpochSecond() - nowEpochSec;
        int diffNano = target.getNano() - nowNano;
        if (diffSec > 0 && diffNano < 0) {
            diffSec--;
        } else if (diffSec < 0 && diffNano > 0) {
            diffSec++;
        }
        return diffSec / SECONDS_PER_DAY;
    }

    static String validateWeights(ScoringWeights w) {
        double p = w.proximity();
        double b = w.battery();
        double c = w.capability();
        double u = w.utilization();
        double m = w.maintenance();
        if (!Double.isFinite(p) || p < 0.0 || !Double.isFinite(b) || b < 0.0
                || !Double.isFinite(c) || c < 0.0 || !Double.isFinite(u) || u < 0.0
                || !Double.isFinite(m) || m < 0.0) {
            return "Scoring weights must be finite and non-negative";
        }
        return Math.abs((p + b + c + u + m) - 1.0) > 0.01 ? "Scoring weights must sum to 1.0" : null;
    }

    static int[] countDroneStatuses(List<DroneCandidateProfile> drones) {
        int available = 0;
        int busy = 0;
        int charging = 0;
        int maintenance = 0;
        int offline = 0;
        for (int i = 0, n = drones.size(); i < n; i++) {
            String raw = drones.get(i).status();
            String s = raw != null ? raw.toLowerCase(Locale.ROOT) : "";
            switch (s) {
                case "available" -> available++;
                case "in_flight", "flying", "executing", "busy", "standby" -> busy++;
                case "charging" -> charging++;
                case "maintenance" -> maintenance++;
                default -> offline++;
            }
        }
        return new int[]{available, busy, charging, maintenance, offline};
    }

    static double maintenanceScoreFromDays(long daysUntil) {
        if (daysUntil < 0) return 0.0;
        if (daysUntil < 3) return 20.0;
        if (daysUntil < 7) return 50.0;
        if (daysUntil < 14) return 70.0;
        if (daysUntil < 30) return 90.0;
        return 100.0;
    }

    static ScoredDroneCandidate[] sortByScoreDesc(ScoredDroneCandidate[] results) {
        if (results.length > 1) {
            Arrays.sort(results, BY_FINAL_SCORE_DESC);
        }
        return results;
    }

    private static IneligibilityReason buildStatusReason(String rawStatus) {
        return new IneligibilityReason("FLEET_INELIGIBLE_STATUS", Map.of("status", rawStatus),
                "Drone status is " + rawStatus);
    }
}
