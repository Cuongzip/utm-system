package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.CompiledZone;
import com.utm.safety.foresight.domain.LocalEd269AirspaceEvaluator.Restriction;
import com.utm.safety.foresight.domain.Wgs84PolygonGeometry.ParametricInterval;

import java.util.Locale;
import java.util.Map;

final class Ed269ZonePolicy {

    private Ed269ZonePolicy() {
    }

    static String normalizeZoneType(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        return "corridor".equals(norm) ? "hub_corridor" : norm;
    }

    static Restriction resolveEffectiveRestriction(String explicit, String normType, Map<String, Object> rules) {
        if (isRuleFlagTrue(rules, "prohibited") || isRuleFlagTrue(rules, "noFly")) return Restriction.PROHIBITED;
        Restriction resolved = parseRestriction(explicit);
        if (resolved == null) resolved = defaultRestrictionForType(normType);
        if ((isRuleFlagTrue(rules, "authorizationRequired") || isRuleFlagTrue(rules, "requiresAuthorization"))
                && resolved == Restriction.NO_RESTRICTION) {
            return Restriction.REQ_AUTHORISATION;
        }
        return resolved;
    }

    static String resolveVerticalReference(String explicit) {
        if (explicit == null || explicit.isBlank()) return "AGL";
        String norm = explicit.trim().toUpperCase(Locale.ROOT);
        return ("MSL".equals(norm) || "AMSL".equals(norm)) ? "AMSL" : "AGL";
    }

    static Double resolveEffectiveFloor(Double baseFloor, Map<String, Object> rules) {
        Double ruleMin = extractNumericRule(rules, "minAltitude", "minAltitudeM");
        if (ruleMin == null) return baseFloor;
        return baseFloor == null ? ruleMin : Math.max(baseFloor, ruleMin);
    }

    static Double resolveEffectiveCeiling(Double baseCeiling, Map<String, Object> rules) {
        Double ruleMax = extractNumericRule(rules, "maxAltitude", "maxAltitudeM");
        if (ruleMax == null) return baseCeiling;
        return baseCeiling == null ? ruleMax : Math.min(baseCeiling, ruleMax);
    }

    static boolean canPointViolateByAltitude(CompiledZone cz, double alt) {
        Double floor = cz.effectiveFloor();
        Double ceiling = cz.effectiveCeiling();
        boolean belowFloor = floor != null && floor > 0.0 && alt < floor;
        boolean aboveCeiling = ceiling != null && ceiling > 0.0 && alt > ceiling;
        if (cz.restriction() != Restriction.NO_RESTRICTION) return !belowFloor && !aboveCeiling;
        if (ceiling != null && alt > ceiling) return true;
        return belowFloor && cz.hubCorridor();
    }

    static boolean isHubCorridorFloorCandidate(CompiledZone cz, double alt) {
        if (cz.restriction() != Restriction.NO_RESTRICTION || !cz.hubCorridor()) return false;
        if (cz.effectiveCeiling() != null && alt > cz.effectiveCeiling()) return false;
        Double floor = cz.effectiveFloor();
        return floor != null && floor > 0.0 && alt < floor;
    }

    static String evaluatePointSeverity(CompiledZone cz, double alt, boolean insideHub) {
        Double floor = cz.effectiveFloor();
        Double ceiling = cz.effectiveCeiling();
        boolean belowFloor = floor != null && floor > 0.0 && alt < floor;
        boolean aboveCeiling = ceiling != null && ceiling > 0.0 && alt > ceiling;
        if (cz.restriction() == Restriction.PROHIBITED) return (!belowFloor && !aboveCeiling) ? "critical" : null;
        if (cz.restriction() != Restriction.NO_RESTRICTION) return (!belowFloor && !aboveCeiling) ? "warning" : null;
        if (ceiling != null && alt > ceiling) return "warning";
        return (belowFloor && cz.hubCorridor() && !insideHub) ? "warning" : null;
    }

    static double pickStrictViolationT(
            ParametricInterval iv, double alt1, double alt2, double threshold, boolean greaterThan) {
        double startAlt = alt1 + iv.start() * (alt2 - alt1);
        if (greaterThan ? startAlt > threshold + 1e-6 : startAlt < threshold - 1e-6) return iv.start();
        double span = iv.end() - iv.start();
        return Math.min(iv.end(), iv.start() + Math.min(0.01, 0.5 * span));
    }

    static boolean isBlockingSeverity(String severity) {
        return "critical".equalsIgnoreCase(severity) || "warning".equalsIgnoreCase(severity);
    }

    private static Restriction parseRestriction(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "prohibited" -> Restriction.PROHIBITED;
            case "req_authorisation", "req_authorization" -> Restriction.REQ_AUTHORISATION;
            case "conditional" -> Restriction.CONDITIONAL;
            case "no_restriction" -> Restriction.NO_RESTRICTION;
            default -> null;
        };
    }

    private static Restriction defaultRestrictionForType(String normType) {
        return switch (normType) {
            case "no_fly_zone", "prohibited", "emergency_exclusion" -> Restriction.PROHIBITED;
            case "restricted", "temporary_restriction" -> Restriction.REQ_AUTHORISATION;
            default -> Restriction.NO_RESTRICTION;
        };
    }

    private static Double extractNumericRule(Map<String, Object> rules, String... keys) {
        if (rules == null || rules.isEmpty()) return null;
        for (String key : keys) {
            Object val = rules.get(key);
            if (val instanceof Number n) return n.doubleValue();
            if (val instanceof String s && !s.isBlank()) {
                try {
                    return Double.parseDouble(s.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private static boolean isRuleFlagTrue(Map<String, Object> rules, String key) {
        if (rules == null || rules.isEmpty()) return false;
        Object val = rules.get(key);
        if (val instanceof Boolean b) return b;
        return val instanceof String s && "true".equalsIgnoreCase(s.trim());
    }
}
