package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.model.AirspaceReason;
import com.utm.registry.airspace.domain.model.AirspaceRestriction;
import com.utm.registry.airspace.domain.model.AirspaceZoneType;
import com.utm.registry.airspace.domain.model.EvaluatedViolation;
import com.utm.registry.airspace.domain.model.ParametricInterval;
import com.utm.registry.airspace.domain.model.ParsedSchedule;
import com.utm.registry.airspace.domain.model.VerticalReferenceType;
import com.utm.registry.airspace.domain.model.ZonePolicyProfile;

import java.time.ZonedDateTime;
import java.util.Map;
import java.util.Optional;

public final class Ed269RestrictionPolicy {

    public static final int MAX_CONDITION_EXPRESSION_LENGTH = 10_000;

    private final AirspaceScheduleEvaluator scheduleEvaluator;

    public Ed269RestrictionPolicy() {
        this(new AirspaceScheduleEvaluator());
    }

    public Ed269RestrictionPolicy(AirspaceScheduleEvaluator scheduleEvaluator) {
        this.scheduleEvaluator = scheduleEvaluator;
    }

    public AirspaceRestriction resolveEffectiveRestriction(
            AirspaceRestriction explicit, AirspaceZoneType zoneType, Map<String, Object> rules) {
        if (isRuleFlagTrue(rules, "prohibited") || isRuleFlagTrue(rules, "noFly")) {
            return AirspaceRestriction.PROHIBITED;
        }
        AirspaceRestriction resolved = explicit;
        if (resolved == null && zoneType != null) {
            resolved = zoneType.defaultRestriction();
        }
        if (resolved == null) {
            resolved = AirspaceRestriction.NO_RESTRICTION;
        }
        if ((isRuleFlagTrue(rules, "authorizationRequired") || isRuleFlagTrue(rules, "requiresAuthorization"))
                && resolved == AirspaceRestriction.NO_RESTRICTION) {
            return AirspaceRestriction.REQ_AUTHORISATION;
        }
        return resolved;
    }

    public AirspaceReason resolveEffectiveReason(AirspaceReason explicit, AirspaceZoneType zoneType) {
        if (explicit != null) {
            return explicit;
        }
        return zoneType != null ? zoneType.defaultReason() : AirspaceReason.OTHER;
    }

    public VerticalReferenceType resolveVerticalReference(VerticalReferenceType explicit) {
        return explicit != null ? explicit : VerticalReferenceType.AGL;
    }

    public AirspaceRestriction mapExternalRestriction(String severity) {
        return "critical".equalsIgnoreCase(severity)
                ? AirspaceRestriction.PROHIBITED
                : AirspaceRestriction.REQ_AUTHORISATION;
    }

    public Double resolveEffectiveCeiling(Double baseCeiling, Map<String, Object> rules) {
        Double ruleMax = extractNumericRule(rules, "maxAltitude", "maxAltitudeM");
        if (ruleMax == null) {
            return baseCeiling;
        }
        return baseCeiling == null ? ruleMax : Math.min(baseCeiling, ruleMax);
    }

    public Double resolveEffectiveFloor(Double baseFloor, Map<String, Object> rules) {
        Double ruleMin = extractNumericRule(rules, "minAltitude", "minAltitudeM");
        if (ruleMin == null) {
            return baseFloor;
        }
        return baseFloor == null ? ruleMin : Math.max(baseFloor, ruleMin);
    }

    public boolean areAltitudeBoundsValid(Double floor, Double ceiling) {
        double effectiveFloor = floor != null ? floor : 0.0;
        double effectiveCeiling = ceiling != null ? ceiling : 120.0;
        return effectiveFloor < effectiveCeiling;
    }

    public boolean isEffectiveWindowValid(ZonedDateTime start, ZonedDateTime end) {
        return start == null || end == null || start.isBefore(end);
    }

    public boolean isConditionExpressionValid(String conditionExpression) {
        return conditionExpression == null || conditionExpression.length() <= MAX_CONDITION_EXPRESSION_LENGTH;
    }

    public boolean canPointViolateByAltitude(ZonePolicyProfile profile, Double alt) {
        Double effectiveFloor = profile.effectiveFloor();
        Double effectiveCeiling = profile.effectiveCeiling();
        boolean belowFloor = effectiveFloor != null && effectiveFloor > 0.0 && alt != null && alt < effectiveFloor;
        boolean aboveCeiling = effectiveCeiling != null && effectiveCeiling > 0.0 && alt != null && alt > effectiveCeiling;
        if (profile.effectiveRestriction() != AirspaceRestriction.NO_RESTRICTION) {
            return !belowFloor && !aboveCeiling;
        }
        if (alt != null && effectiveCeiling != null && alt > effectiveCeiling) {
            return true;
        }
        return belowFloor && profile.zoneType() == AirspaceZoneType.HUB_CORRIDOR;
    }

    public boolean isHubCorridorFloorCandidate(ZonePolicyProfile profile, Double alt) {
        if (profile.effectiveRestriction() != AirspaceRestriction.NO_RESTRICTION
                || profile.zoneType() != AirspaceZoneType.HUB_CORRIDOR
                || alt == null) {
            return false;
        }
        if (profile.effectiveCeiling() != null && alt > profile.effectiveCeiling()) {
            return false;
        }
        Double floor = profile.effectiveFloor();
        return floor != null && floor > 0.0 && alt < floor;
    }

    public Optional<EvaluatedViolation> evaluateZonePoint(
            ZonePolicyProfile profile,
            Double alt,
            boolean insideActiveHubZone,
            boolean nearGroundTerminal,
            boolean pathMode) {
        AirspaceRestriction restriction = profile.effectiveRestriction();
        AirspaceReason zoneReason = profile.effectiveReason();
        VerticalReferenceType verticalRef = profile.verticalReference();
        Double effectiveFloor = profile.effectiveFloor();
        Double effectiveCeiling = profile.effectiveCeiling();

        boolean belowFloor = effectiveFloor != null && effectiveFloor > 0.0 && alt != null && alt < effectiveFloor;
        boolean aboveCeiling = effectiveCeiling != null && effectiveCeiling > 0.0 && alt != null && alt > effectiveCeiling;

        if (restriction == AirspaceRestriction.PROHIBITED) {
            if (!belowFloor && !aboveCeiling) {
                String msg = pathMode
                        ? String.format("Trajectory intersects strictly forbidden airspace '%s'", profile.name())
                        : "Point falls inside strictly forbidden airspace";
                return Optional.of(new EvaluatedViolation(
                        "critical", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
            }
            return Optional.empty();
        }
        if (restriction == AirspaceRestriction.REQ_AUTHORISATION) {
            if (!belowFloor && !aboveCeiling) {
                String msg = pathMode
                        ? String.format("Trajectory intersects restricted zone '%s'", profile.name())
                        : "Point falls inside restricted airspace requiring special ATC clearance";
                return Optional.of(new EvaluatedViolation(
                        "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
            }
            return Optional.empty();
        }
        if (restriction == AirspaceRestriction.CONDITIONAL) {
            if (!belowFloor && !aboveCeiling) {
                String msg = pathMode
                        ? String.format("Trajectory intersects conditional airspace '%s' requiring verified operational criteria",
                                profile.name())
                        : "Point falls inside conditional airspace requiring verified operational criteria";
                return Optional.of(new EvaluatedViolation(
                        "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
            }
            return Optional.empty();
        }
        if (alt != null && effectiveCeiling != null && alt > effectiveCeiling) {
            String msg = pathMode
                    ? String.format("Trajectory altitude (%.1fm) exceeds ceiling limit (%.1fm) in zone '%s'",
                            alt, effectiveCeiling, profile.name())
                    : String.format("Point altitude (%.1fm) exceeds ceiling limit (%.1fm) of zone '%s'",
                            alt, effectiveCeiling, profile.name());
            return Optional.of(new EvaluatedViolation(
                    "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
        }
        if (belowFloor && profile.zoneType() == AirspaceZoneType.HUB_CORRIDOR
                && !insideActiveHubZone && !nearGroundTerminal) {
            String msg = pathMode
                    ? String.format("Trajectory altitude (%.1fm) falls below floor limit (%.1fm) in zone '%s'",
                            alt, effectiveFloor, profile.name())
                    : String.format("Point altitude (%.1fm) falls below floor limit (%.1fm) of zone '%s'",
                            alt, effectiveFloor, profile.name());
            return Optional.of(new EvaluatedViolation(
                    "warning", msg, effectiveFloor, effectiveCeiling, restriction, zoneReason, verticalRef));
        }
        return Optional.empty();
    }

    public String severityForRestriction(AirspaceRestriction restriction) {
        return restriction == AirspaceRestriction.PROHIBITED ? "critical" : "warning";
    }

    public String messageForRestrictedIntersection(AirspaceRestriction restriction, String zoneName, boolean segmentMode) {
        String subject = segmentMode ? "Trajectory segment" : "Trajectory";
        return switch (restriction) {
            case PROHIBITED -> String.format("%s intersects strictly forbidden airspace '%s'", subject, zoneName);
            case REQ_AUTHORISATION -> String.format("%s intersects restricted zone '%s'", subject, zoneName);
            case CONDITIONAL -> String.format(
                    "%s intersects conditional airspace '%s' requiring verified operational criteria",
                    subject, zoneName);
            case NO_RESTRICTION -> "";
        };
    }

    public double pickStrictViolationT(
            ParametricInterval iv, double alt1, double alt2, double threshold, boolean greaterThan) {
        double startAlt = alt1 + iv.start() * (alt2 - alt1);
        if (greaterThan ? startAlt > threshold + 1e-6 : startAlt < threshold - 1e-6) {
            return iv.start();
        }
        double span = iv.end() - iv.start();
        return Math.min(iv.end(), iv.start() + Math.min(0.01, 0.5 * span));
    }

    public ParsedSchedule parseSchedule(Map<String, Object> schedule) {
        return scheduleEvaluator.parseSchedule(schedule);
    }

    public boolean isEffectiveAt(
            ZonedDateTime effectiveStart, ZonedDateTime effectiveEnd, ParsedSchedule parsedSchedule, ZonedDateTime now) {
        return scheduleEvaluator.isEffectiveAt(effectiveStart, effectiveEnd, parsedSchedule, now);
    }

    public boolean isEffectiveInWindow(
            ZonedDateTime effectiveStart,
            ZonedDateTime effectiveEnd,
            ParsedSchedule parsedSchedule,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            ZonedDateTime fallbackNow) {
        return scheduleEvaluator.isEffectiveInWindow(
                effectiveStart, effectiveEnd, parsedSchedule, windowStart, windowEnd, fallbackNow);
    }

    private Double extractNumericRule(Map<String, Object> rules, String... keys) {
        if (rules == null || rules.isEmpty()) {
            return null;
        }
        for (String key : keys) {
            Object val = rules.get(key);
            if (val instanceof Number n) {
                return n.doubleValue();
            }
            if (val instanceof String s && !s.isBlank()) {
                try {
                    return Double.parseDouble(s.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }

    private boolean isRuleFlagTrue(Map<String, Object> rules, String key) {
        if (rules == null || rules.isEmpty()) {
            return false;
        }
        Object val = rules.get(key);
        if (val instanceof Boolean b) {
            return b;
        }
        return val instanceof String s && "true".equalsIgnoreCase(s.trim());
    }
}
