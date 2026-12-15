package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.EffectiveAirspaceBreach;
import com.utm.safety.conflict.domain.model.TelemetrySample;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public class AirspaceBreachClassifier {

    private final LiveSeparationEvaluator separationEvaluator;

    public AirspaceBreachClassifier(LiveSeparationEvaluator separationEvaluator) {
        this.separationEvaluator = separationEvaluator;
    }

    public EffectiveAirspaceBreach extractEffectiveAirspaceViolation(
            boolean safe,
            List<Object> violations,
            FlightCandidate flight,
            TelemetrySample telemetry,
            String fallbackLabel) {
        if (safe || violations == null || violations.isEmpty()) {
            return null;
        }
        String flightLabel = (flight != null && flight.flightNumber() != null && !flight.flightNumber().isBlank())
                ? flight.flightNumber() : fallbackLabel;
        String safeFlightLabel = flightLabel != null && !flightLabel.isBlank() ? flightLabel : "unknown";

        EffectiveAirspaceBreach selected = null;
        for (Object raw : violations) {
            if (raw instanceof Map<?, ?> map) {
                String zoneId = map.get("zoneId") != null ? map.get("zoneId").toString().trim() : null;
                String zoneType = map.get("zoneType") != null ? map.get("zoneType").toString().trim() : "";
                String sevRaw = map.get("severity") != null ? map.get("severity").toString().trim() : "";
                String reason = map.get("reason") != null ? map.get("reason").toString().trim() : "";
                Double ceiling = map.get("altitudeCeiling") instanceof Number n ? n.doubleValue() : null;
                Double floor = map.get("altitudeFloor") instanceof Number n ? n.doubleValue() : null;

                boolean isCorridorFloorWarning = "hub_corridor".equalsIgnoreCase(zoneType)
                        && reason.toLowerCase(Locale.ROOT).contains("below floor limit");
                if (isCorridorFloorWarning && separationEvaluator.isAuthorizedTerminalVerticalPhase(flight, telemetry)) {
                    continue;
                }
                boolean isCriticalZone = "critical".equalsIgnoreCase(sevRaw)
                        || "no_fly_zone".equalsIgnoreCase(zoneType)
                        || "prohibited".equalsIgnoreCase(zoneType)
                        || "emergency_exclusion".equalsIgnoreCase(zoneType);
                ConflictSeverity mappedSeverity = isCriticalZone ? ConflictSeverity.CRITICAL : ConflictSeverity.HIGH;
                String description = !reason.isBlank()
                        ? String.format("Flight %s: %s", flightLabel, reason)
                        : String.format("Airspace breach detected for flight %s into restricted zone", flightLabel);
                String alertMessage = isCriticalZone
                        ? "Flight breached restricted airspace zone"
                        : (!reason.isBlank() ? reason : "Flight violated airspace altitude or boundary rule");
                Double threshold = reason.toLowerCase(Locale.ROOT).contains("below floor") ? floor : ceiling;
                String dbZoneUuid = (zoneId != null && zoneId.length() <= 36) ? zoneId : null;
                String msgKey = !reason.isBlank() ? "CONFLICT_AIRSPACE_BREACH_REASON" : "CONFLICT_AIRSPACE_BREACH";
                Map<String, Object> msgParams = !reason.isBlank()
                        ? Map.of("flight", safeFlightLabel, "reason", reason)
                        : Map.of("flight", safeFlightLabel);
                String alertMsgKey = isCriticalZone
                        ? "ALERT_AIRSPACE_BREACH_CRITICAL"
                        : (reason.isBlank() ? "ALERT_AIRSPACE_VIOLATION_DEFAULT" : null);

                EffectiveAirspaceBreach candidate = new EffectiveAirspaceBreach(
                        zoneId, dbZoneUuid, mappedSeverity, description, alertMessage, threshold,
                        msgKey, msgParams, alertMsgKey, Map.of());
                if (selected == null || (mappedSeverity == ConflictSeverity.CRITICAL
                        && selected.severity() != ConflictSeverity.CRITICAL)) {
                    selected = candidate;
                }
            } else if (raw instanceof String str && !str.isBlank()) {
                String trimmed = str.trim();
                return new EffectiveAirspaceBreach(
                        trimmed, trimmed.length() <= 36 ? trimmed : null, ConflictSeverity.CRITICAL,
                        String.format("Airspace breach detected for flight %s into restricted zone", flightLabel),
                        "Flight breached restricted airspace zone", 120.0,
                        "CONFLICT_AIRSPACE_BREACH", Map.of("flight", safeFlightLabel),
                        "ALERT_AIRSPACE_BREACH_CRITICAL", Map.of());
            }
        }
        return selected;
    }
}
