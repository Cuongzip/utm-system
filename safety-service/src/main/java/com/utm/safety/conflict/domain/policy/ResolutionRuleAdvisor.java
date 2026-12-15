package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.AdviceOptionPlan;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.EffectiveAirspaceBreach;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.GeoPoint;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.LateralBypassCandidates;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.LateralBypassPlan;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.LocalizedDescriptor;
import com.utm.safety.conflict.domain.model.ResolutionStrategy;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ResolutionRuleAdvisor {

    private final AirspaceBreachClassifier airspaceBreachClassifier;

    public ResolutionRuleAdvisor(LiveSeparationEvaluator separationEvaluator) {
        this.airspaceBreachClassifier = new AirspaceBreachClassifier(separationEvaluator);
    }

    public double chooseSafeVerticalTarget(double currentAlt, Double partnerAlt) {
        double upAlt = Math.min(140.0, Math.round(currentAlt + 45.0));
        double downAlt = Math.max(30.0, Math.round(currentAlt - 45.0));
        boolean preferUp = currentAlt <= 75.0;

        if (partnerAlt != null) {
            double upSep = Math.abs(upAlt - partnerAlt);
            double downSep = Math.abs(downAlt - partnerAlt);
            boolean upMovesEnough = (upAlt - currentAlt) >= 35.0;
            boolean downMovesEnough = (currentAlt - downAlt) >= 35.0;
            if (upMovesEnough && (!downMovesEnough || upSep > downSep)) {
                return upAlt;
            }
            if (downMovesEnough) {
                return downAlt;
            }
        }
        return preferUp ? upAlt : downAlt;
    }

    public LateralBypassCandidates computeLateralBypassCandidates(
            double baseLat, double baseLon, double headingDeg, double speedMps, boolean isAirspaceOrGeofence) {
        double forwardM = Math.max(250.0, Math.min(600.0, speedMps * 25.0));
        double offsetM = isAirspaceOrGeofence ? 350.0 : 300.0;
        double interceptTimeSec = Math.hypot(forwardM, offsetM) / Math.max(1.0, speedMps);
        GeoMath.GeoPoint ahead = GeoMath.destinationPoint(baseLat, baseLon, headingDeg, forwardM);
        GeoMath.GeoPoint right = GeoMath.destinationPoint(ahead.lat(), ahead.lon(), (headingDeg + 90.0) % 360.0, offsetM);
        GeoMath.GeoPoint left = GeoMath.destinationPoint(ahead.lat(), ahead.lon(), (headingDeg + 270.0) % 360.0, offsetM);
        return new LateralBypassCandidates(
                new GeoPoint(right.lat(), right.lon()),
                new GeoPoint(left.lat(), left.lon()),
                forwardM, offsetM, interceptTimeSec);
    }

    public LateralBypassPlan selectOptimalLateralBypass(
            LateralBypassCandidates candidates,
            Double conflictLat,
            Double conflictLon,
            double speedMps,
            TelemetrySample partnerTel,
            boolean isAirspaceOrGeofence,
            EncounterGeometry encounterGeometry,
            Boolean rightSafe,
            Boolean leftSafe) {
        double rightClearance = scoreCandidateClearance(
                candidates.rightPoint(), conflictLat, conflictLon, partnerTel, candidates.interceptTimeSec());
        double leftClearance = scoreCandidateClearance(
                candidates.leftPoint(), conflictLat, conflictLon, partnerTel, candidates.interceptTimeSec());

        double rightScore = rightClearance + (Boolean.TRUE.equals(rightSafe) ? 10_000.0 : (Boolean.FALSE.equals(rightSafe) ? -10_000.0 : 0.0));
        double leftScore = leftClearance + (Boolean.TRUE.equals(leftSafe) ? 10_000.0 : (Boolean.FALSE.equals(leftSafe) ? -10_000.0 : 0.0));

        boolean preferSeraRight = !isAirspaceOrGeofence
                && (encounterGeometry == EncounterGeometry.HEAD_ON || encounterGeometry == EncounterGeometry.OVERTAKING)
                && !Boolean.FALSE.equals(rightSafe)
                && rightClearance >= 150.0;
        boolean chooseRight = preferSeraRight || rightScore >= leftScore;
        GeoPoint chosen = chooseRight ? candidates.rightPoint() : candidates.leftPoint();
        boolean chosenAirspaceSafe = chooseRight ? !Boolean.FALSE.equals(rightSafe) : !Boolean.FALSE.equals(leftSafe);
        double chosenClearance = chooseRight ? rightClearance : leftClearance;

        double roundedLat = Math.round(chosen.lat() * 1e6) / 1e6;
        double roundedLon = Math.round(chosen.lon() * 1e6) / 1e6;
        double extraDistM = Math.hypot(candidates.forwardM(), candidates.offsetM()) - candidates.forwardM();
        int delaySec = Math.max(12, (int) Math.round(extraDistM / Math.max(5.0, speedMps)));
        double gainM = Math.round(Math.max(candidates.offsetM(), Math.min(900.0, chosenClearance)));

        return new LateralBypassPlan(roundedLat, roundedLon, candidates.offsetM(), gainM, delaySec, chooseRight, chosenAirspaceSafe);
    }

    public List<AdviceOptionPlan> buildDeterministicOptions(
            boolean isAirspaceOrGeofence,
            String actingFlightId,
            double currentAlt,
            double recommendedAlt,
            double headingDeg,
            double speedMps,
            int tcpa,
            LateralBypassPlan bypass,
            boolean bothMustAlterRight) {
        double altDelta = Math.round((recommendedAlt - currentAlt) * 10.0) / 10.0;
        int vertDelaySec = Math.max(8, (int) Math.round(Math.abs(altDelta) / 4.0));
        int holdDurationSec = Math.max(45, Math.min(120, tcpa + 35));
        double holdGainM = Math.round(Math.min(400.0, Math.max(160.0, speedMps * 12.0)));
        String dirKey = bypass.rightTurn() ? "right" : "left";
        String offsetStr = String.format(Locale.US, "%.0f", bypass.offsetMeters());
        String headingStr = String.format(Locale.US, "%.0f", headingDeg);

        List<AdviceOptionPlan> options = new ArrayList<>();
        if (isAirspaceOrGeofence) {
            String bypassText = String.format(Locale.US,
                    "Lateral bypass %.0fm %s perpendicular to track (%.0f°) to clear restricted boundary.",
                    bypass.offsetMeters(), dirKey, headingDeg);
            Map<String, Object> airBypassActions = new LinkedHashMap<>();
            airBypassActions.put("latitude", bypass.lat());
            airBypassActions.put("longitude", bypass.lon());
            airBypassActions.put("altitude", currentAlt);
            airBypassActions.put("offsetMeters", bypass.offsetMeters());
            airBypassActions.put("targetFlightId", actingFlightId);
            options.add(new AdviceOptionPlan(
                    "reroute", 1, "GOTO", airBypassActions, bypass.expectedGainM(), bypass.delaySeconds(), bypassText,
                    new LocalizedDescriptor("CONFLICT_OPT_AIRSPACE_BYPASS",
                            Map.of("offsetM", offsetStr, "direction", dirKey, "headingDeg", headingStr), bypassText)));

            String holdText = String.format(Locale.US,
                    "Hold position in hover for %ds while ATC issues updated corridor clearance.", holdDurationSec);
            options.add(new AdviceOptionPlan(
                    "hold", 2, "HOVER", Map.of("durationSeconds", holdDurationSec, "targetFlightId", actingFlightId),
                    holdGainM, holdDurationSec, holdText,
                    new LocalizedDescriptor("CONFLICT_OPT_AIRSPACE_HOLD", Map.of("durationSec", holdDurationSec), holdText)));

            String rtlText = "Abort active segment and return directly to departure hub (RTL).";
            options.add(new AdviceOptionPlan(
                    "return_to_base", 3, "RTL", Map.of("reason", "AIRSPACE_CONFLICT_RTL", "targetFlightId", actingFlightId),
                    500.0, Math.max(90, holdDurationSec + 30), rtlText,
                    new LocalizedDescriptor("CONFLICT_OPT_AIRSPACE_RTL", rtlText)));
            return options;
        }

        String altText = String.format(Locale.US,
                "Adjust cruise altitude from %.0fm to %.0fm for %.0fm vertical separation (>30m buffer) with zero route detour.",
                currentAlt, recommendedAlt, Math.abs(altDelta));
        Map<String, Object> altActions = new LinkedHashMap<>();
        altActions.put("targetAltitude", recommendedAlt);
        altActions.put("targetAltitudeM", recommendedAlt);
        altActions.put("deltaM", altDelta);
        altActions.put("targetFlightId", actingFlightId);
        options.add(new AdviceOptionPlan(
                "altitude_change", 1, "SET_ALTITUDE", altActions, Math.abs(altDelta), vertDelaySec, altText,
                new LocalizedDescriptor("CONFLICT_OPT_ALTITUDE_CHANGE",
                        Map.of("currentAltM", String.format(Locale.US, "%.0f", currentAlt),
                                "targetAltM", String.format(Locale.US, "%.0f", recommendedAlt),
                                "deltaM", String.format(Locale.US, "%.0f", Math.abs(altDelta))),
                        altText)));

        String holdText = String.format(Locale.US,
                "Hold give-way flight in hover for %ds until conflicting traffic clears CPA (~%.0fm separation).",
                holdDurationSec, holdGainM);
        options.add(new AdviceOptionPlan(
                "hold", 2, "HOVER", Map.of("durationSeconds", holdDurationSec, "targetFlightId", actingFlightId),
                holdGainM, holdDurationSec, holdText,
                new LocalizedDescriptor("CONFLICT_OPT_TRAFFIC_HOLD",
                        Map.of("durationSec", holdDurationSec, "gainM", String.format(Locale.US, "%.0f", holdGainM)), holdText)));

        String bypassText = String.format(Locale.US,
                "Apply %.0fm %s perpendicular offset along track %.0f° for ~%.0fm horizontal clearance%s.",
                bypass.offsetMeters(), dirKey, headingDeg, bypass.expectedGainM(),
                bypass.airspaceSafe() ? "" : " (verify airspace zone)");
        Map<String, Object> bypassActions = new LinkedHashMap<>();
        bypassActions.put("latitude", bypass.lat());
        bypassActions.put("longitude", bypass.lon());
        bypassActions.put("altitude", currentAlt);
        bypassActions.put("offsetMeters", bypass.offsetMeters());
        bypassActions.put("targetFlightId", actingFlightId);
        if (bothMustAlterRight && bypass.rightTurn()) {
            bypassActions.put("bothAlterRight", true);
        }
        options.add(new AdviceOptionPlan(
                "reroute", 3, "GOTO", bypassActions, bypass.expectedGainM(), bypass.delaySeconds(), bypassText,
                new LocalizedDescriptor(
                        bypass.airspaceSafe() ? "CONFLICT_OPT_TRAFFIC_BYPASS" : "CONFLICT_OPT_TRAFFIC_BYPASS_CAUTION",
                        Map.of("offsetM", offsetStr, "direction", dirKey, "headingDeg", headingStr,
                                "gainM", String.format(Locale.US, "%.0f", bypass.expectedGainM())),
                        bypassText)));
        return options;
    }

    public LocalizedDescriptor buildGeometrySummary(
            Double separationDistanceM, double currentAlt, double headingDeg, double speedMps, int tcpa) {
        double sepM = separationDistanceM != null ? separationDistanceM : 100.0;
        String text = String.format(Locale.US,
                "Separation %.0fm at %.0fm alt · Track %.0f° · Speed %.0fm/s · CPA ~%ds.",
                sepM, currentAlt, headingDeg, speedMps, tcpa);
        return new LocalizedDescriptor(
                "CONFLICT_GEOMETRY_SUMMARY",
                Map.of("sepM", String.format(Locale.US, "%.0f", sepM),
                        "currentAltM", String.format(Locale.US, "%.0f", currentAlt),
                        "headingDeg", String.format(Locale.US, "%.0f", headingDeg),
                        "speedMps", String.format(Locale.US, "%.0f", speedMps),
                        "tcpaSec", tcpa),
                text);
    }

    public EffectiveAirspaceBreach extractEffectiveAirspaceViolation(
            boolean safe, List<Object> violations, FlightCandidate flight, TelemetrySample telemetry, String fallbackLabel) {
        return airspaceBreachClassifier.extractEffectiveAirspaceViolation(
                safe, violations, flight, telemetry, fallbackLabel);
    }

    public double extractRouteHeadingDeg(FlightCandidate flight, double fallbackHeadingDeg) {
        if (flight == null || flight.plannedWaypoints().size() < 2) {
            return fallbackHeadingDeg;
        }
        Trajectory4DEngine.Waypoint3D first = flight.plannedWaypoints().getFirst();
        for (int i = 1; i < flight.plannedWaypoints().size(); i++) {
            Trajectory4DEngine.Waypoint3D next = flight.plannedWaypoints().get(i);
            if (GeoMath.haversineMeters(first.lat(), first.lon(), next.lat(), next.lon()) > 15.0) {
                return GeoMath.initialBearingDegrees(first.lat(), first.lon(), next.lat(), next.lon());
            }
        }
        return fallbackHeadingDeg;
    }

    public int computeClearanceDelaySeconds(ResolutionStrategy strategy, Map<String, Object> actions, int tcpaSec) {
        if (strategy == null) {
            return 45;
        }
        return switch (strategy) {
            case HOVER, HOLD -> extractPositiveInt(actions, "durationSeconds", Math.max(45, Math.min(120, tcpaSec + 35)));
            case REROUTE -> 45;
            case ALTITUDE_CHANGE, DIVERT_ALTITUDE -> Math.max(35, Math.min(90, tcpaSec + 25));
            default -> 45;
        };
    }

    public boolean shouldScheduleAutoResume(ResolutionStrategy strategy) {
        if (strategy == null) {
            return false;
        }
        return switch (strategy) {
            case HOVER, HOLD, REROUTE, ALTITUDE_CHANGE, DIVERT_ALTITUDE -> true;
            default -> false;
        };
    }

    public String mapStrategyToCommandType(ResolutionStrategy strategy) {
        if (strategy == null) {
            return null;
        }
        return switch (strategy) {
            case HOVER, HOLD -> "HOVER";
            case ALTITUDE_CHANGE, DIVERT_ALTITUDE -> "SET_ALTITUDE";
            case REROUTE -> "GOTO";
            case RETURN_TO_BASE -> "RTL";
            case SPEED_ADJUSTMENT, AUTO_CLEARED -> null;
        };
    }

    public String mapConflictToAlertType(ConflictType type, ConflictSeverity severity) {
        if (type == null) {
            return "CONFLICT";
        }
        return switch (type) {
            case EQUIPMENT_FAILURE -> (severity == ConflictSeverity.CRITICAL || severity == ConflictSeverity.EMERGENCY)
                    ? "C2_LINK_LOST_CONTINGENT" : "C2_LINK_LOST";
            case GEOFENCE_VIOLATION -> "GEOFENCE_VIOLATION";
            case AIRSPACE_BREACH, RESTRICTED_ZONE -> "AIRSPACE_BREACH";
            case WEATHER -> "WEATHER_HAZARD";
            case TERRAIN_PROXIMITY -> "VERTICAL_ALTITUDE_BREACH";
            default -> "CONFLICT_PROXIMITY";
        };
    }

    public String mapConflictToAlertSeverity(ConflictSeverity severity) {
        if (severity == null) {
            return "HIGH";
        }
        return switch (severity) {
            case EMERGENCY, CRITICAL -> "CRITICAL";
            case HIGH -> "HIGH";
            case WARNING, MEDIUM -> "MEDIUM";
            case LOW -> "LOW";
        };
    }

    private double scoreCandidateClearance(
            GeoPoint candidate, Double conflictLat, Double conflictLon, TelemetrySample partnerTel, double interceptTimeSec) {
        if (partnerTel != null && partnerTel.latitude() != null && partnerTel.longitude() != null) {
            double dNow = GeoMath.haversineMeters(candidate.lat(), candidate.lon(), partnerTel.latitude(), partnerTel.longitude());
            double secSpeed = partnerTel.speedMps() != null && partnerTel.speedMps() > 1.0 ? partnerTel.speedMps() : 15.0;
            double secHeading = partnerTel.headingDeg() != null ? partnerTel.headingDeg() : 0.0;
            GeoMath.GeoPoint secFuture = GeoMath.destinationPoint(
                    partnerTel.latitude(), partnerTel.longitude(), secHeading, secSpeed * Math.max(1.0, interceptTimeSec));
            double dFuture = GeoMath.haversineMeters(candidate.lat(), candidate.lon(), secFuture.lat(), secFuture.lon());
            return Math.min(dNow, dFuture);
        }
        if (conflictLat != null && conflictLon != null) {
            return GeoMath.haversineMeters(candidate.lat(), candidate.lon(), conflictLat, conflictLon);
        }
        return 300.0;
    }

    private static int extractPositiveInt(Map<String, Object> map, String key, int fallback) {
        if (map == null || map.isEmpty()) {
            return fallback;
        }
        Object raw = map.get(key);
        if (raw instanceof Number n && n.intValue() > 0) {
            return n.intValue();
        }
        if (raw instanceof String s) {
            try {
                int parsed = Integer.parseInt(s.trim());
                if (parsed > 0) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }
}
