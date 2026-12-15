package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator.CostBreakdown;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.DomainLocalizedText;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ManeuverOption;

import java.util.Locale;
import java.util.Map;

public final class ManeuverOptionFormatter {

    private ManeuverOptionFormatter() {
    }

    public static ManeuverOption formatHold(
            String targetId, int delaySec, int sepDisplayM, double horizThresholdM,
            int secConflicts, CostBreakdown cost) {
        String label = "Hold position for " + delaySec + "s";
        DomainLocalizedText labelMsg = new DomainLocalizedText(
                "FORESIGHT_OPT_HOLD_LABEL", Map.of("delaySec", delaySec), label);

        String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale = String.format(Locale.US,
                "4D-verified: %ds hold increases crossing clearance to ~%dm (threshold %sm).%s",
                delaySec, sepDisplayM, threshStr, dominoSuffix);
        DomainLocalizedText rationaleMsg = secConflicts > 0
                ? new DomainLocalizedText("FORESIGHT_OPT_HOLD_RATIONALE_DOMINO",
                        Map.of("delaySec", delaySec, "sepM", sepDisplayM,
                                "thresholdM", threshStr, "dominoCount", secConflicts), rationale)
                : new DomainLocalizedText("FORESIGHT_OPT_HOLD_RATIONALE",
                        Map.of("delaySec", delaySec, "sepM", sepDisplayM, "thresholdM", threshStr), rationale);

        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Delay +%ds · ΔE +%sWh · J=%s (%s)%s",
                delaySec, deltaWhStr, costStr, cost.profile().name(),
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        DomainLocalizedText sideEffectsMsg = secConflicts > 0
                ? new DomainLocalizedText("FORESIGHT_OPT_HOLD_SIDE_EFFECTS_DOMINO",
                        Map.of("delaySec", delaySec, "deltaWh", deltaWhStr, "cost", costStr,
                                "profile", cost.profile().name(), "dominoCount", secConflicts), sideEffects)
                : new DomainLocalizedText("FORESIGHT_OPT_HOLD_SIDE_EFFECTS",
                        Map.of("delaySec", delaySec, "deltaWh", deltaWhStr, "cost", costStr,
                                "profile", cost.profile().name()), sideEffects);

        return new ManeuverOption("hold", label, delaySec, null, null, targetId, rationale, sideEffects, null,
                labelMsg, rationaleMsg, sideEffectsMsg);
    }

    public static ManeuverOption formatAltitude(
            String targetId, int targetAltM, double altDelta, int absDeltaM, int transitionSec,
            double vertThresholdM, int secConflicts, CostBreakdown cost) {
        boolean climbing = altDelta > 0.0;
        String label = climbing
                ? "Climb to " + targetAltM + "m (+" + absDeltaM + "m)"
                : "Descend to " + targetAltM + "m (-" + absDeltaM + "m)";
        DomainLocalizedText labelMsg = new DomainLocalizedText(
                climbing ? "FORESIGHT_OPT_CLIMB_LABEL" : "FORESIGHT_OPT_DESCEND_LABEL",
                Map.of("targetAltM", targetAltM, "absDeltaM", absDeltaM), label);

        String threshStr = String.format(Locale.US, "%.0f", vertThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale = String.format(Locale.US,
                "4D-verified: establishes %dm vertical separation (>%sm threshold) within ~%ds level change, zero delay.%s",
                absDeltaM, threshStr, transitionSec, dominoSuffix);
        DomainLocalizedText rationaleMsg = secConflicts > 0
                ? new DomainLocalizedText("FORESIGHT_OPT_ALT_RATIONALE_DOMINO",
                        Map.of("absDeltaM", absDeltaM, "thresholdM", threshStr,
                                "transitionSec", transitionSec, "dominoCount", secConflicts), rationale)
                : new DomainLocalizedText("FORESIGHT_OPT_ALT_RATIONALE",
                        Map.of("absDeltaM", absDeltaM, "thresholdM", threshStr,
                                "transitionSec", transitionSec), rationale);

        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Zero delay · ~%ds · ΔE +%sWh · J=%s (%s)%s",
                transitionSec, deltaWhStr, costStr, cost.profile().name(),
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        DomainLocalizedText sideEffectsMsg = secConflicts > 0
                ? new DomainLocalizedText("FORESIGHT_OPT_ALT_SIDE_EFFECTS_DOMINO",
                        Map.of("transitionSec", transitionSec, "deltaWh", deltaWhStr, "cost", costStr,
                                "profile", cost.profile().name(), "dominoCount", secConflicts), sideEffects)
                : new DomainLocalizedText("FORESIGHT_OPT_ALT_SIDE_EFFECTS",
                        Map.of("transitionSec", transitionSec, "deltaWh", deltaWhStr, "cost", costStr,
                                "profile", cost.profile().name()), sideEffects);

        return new ManeuverOption("altitude", label, null, altDelta, null, targetId, rationale, sideEffects, null,
                labelMsg, rationaleMsg, sideEffectsMsg);
    }

    public static ManeuverOption formatLateral(
            String targetId, double chosenOffsetM, int sepDisplayM, double horizThresholdM,
            double formattedKm, boolean airspaceSafe, boolean usedAStar, int secConflicts, CostBreakdown cost) {
        int offsetInt = (int) Math.round(chosenOffsetM);
        String label = usedAStar
                ? "A* NFZ-safe lateral bypass (" + offsetInt + "m)"
                : "Lateral path offset " + offsetInt + "m";
        DomainLocalizedText labelMsg = new DomainLocalizedText(
                usedAStar ? "FORESIGHT_OPT_LATERAL_ASTAR_LABEL" : "FORESIGHT_OPT_LATERAL_LABEL",
                Map.of("offsetM", offsetInt), label);

        String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String aStarNote = usedAStar ? " (local A* NFZ avoidance)" : "";
        String rationale = String.format(Locale.US,
                "4D-verified: flies %dm bypass%s, opening horizontal clearance to ~%dm (threshold %sm)%s.%s",
                offsetInt, aStarNote, sepDisplayM, threshStr,
                airspaceSafe ? "" : " (check airspace boundary)", dominoSuffix);
        DomainLocalizedText rationaleMsg;
        if (secConflicts > 0) {
            rationaleMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_RATIONALE_DOMINO",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM,
                            "thresholdM", threshStr, "dominoCount", secConflicts), rationale);
        } else if (!airspaceSafe) {
            rationaleMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_RATIONALE_CAUTION",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM, "thresholdM", threshStr), rationale);
        } else if (usedAStar) {
            rationaleMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_RATIONALE_ASTAR",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM, "thresholdM", threshStr), rationale);
        } else {
            rationaleMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_RATIONALE",
                    Map.of("offsetM", offsetInt, "sepM", sepDisplayM, "thresholdM", threshStr), rationale);
        }

        String pathKmStr = String.format(Locale.US, "%.1f", formattedKm);
        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Path +%s km · Delay +%ds · ΔE +%sWh · J=%s (%s)%s%s",
                pathKmStr, cost.estimatedDelaySec(), deltaWhStr, costStr, cost.profile().name(),
                usedAStar ? " · A* NFZ bypass" : "",
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        DomainLocalizedText sideEffectsMsg;
        if (secConflicts > 0) {
            sideEffectsMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_DOMINO",
                    Map.of("pathKm", pathKmStr, "delaySec", cost.estimatedDelaySec(), "deltaWh", deltaWhStr,
                            "cost", costStr, "profile", cost.profile().name(), "dominoCount", secConflicts),
                    sideEffects);
        } else if (usedAStar) {
            sideEffectsMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_SIDE_EFFECTS_ASTAR",
                    Map.of("pathKm", pathKmStr, "delaySec", cost.estimatedDelaySec(), "deltaWh", deltaWhStr,
                            "cost", costStr, "profile", cost.profile().name()), sideEffects);
        } else {
            sideEffectsMsg = new DomainLocalizedText("FORESIGHT_OPT_LATERAL_SIDE_EFFECTS",
                    Map.of("pathKm", pathKmStr, "delaySec", cost.estimatedDelaySec(), "deltaWh", deltaWhStr,
                            "cost", costStr, "profile", cost.profile().name()), sideEffects);
        }

        return new ManeuverOption("lateral", label, null, null, chosenOffsetM, targetId, rationale, sideEffects, null,
                labelMsg, rationaleMsg, sideEffectsMsg);
    }

    public static ManeuverOption formatSpeed(
            String chosenTargetId, double chosenSpeed, int speedDeltaAbs, int estDelaySec, int sepDisplayM,
            int tcpaSec, double horizThresholdM, boolean earlyEnoughForSpeed, int secConflicts, CostBreakdown cost) {
        int chosenSpeedInt = (int) Math.round(chosenSpeed);
        String label = "Reduce speed to " + chosenSpeedInt + " m/s (-" + speedDeltaAbs + " m/s)";
        DomainLocalizedText labelMsg = new DomainLocalizedText(
                "FORESIGHT_OPT_SPEED_LABEL",
                Map.of("speedMps", chosenSpeedInt, "deltaMps", speedDeltaAbs), label);

        String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
        String dominoSuffix = secConflicts > 0
                ? String.format(Locale.US, " Warning: triggers %d domino conflict(s).", secConflicts)
                : "";
        String rationale;
        DomainLocalizedText rationaleMsg;
        if (!earlyEnoughForSpeed) {
            rationale = String.format(Locale.US,
                    "%ds to CPA is too close for speed-only spacing; prefer vertical/lateral separation.", tcpaSec);
            rationaleMsg = new DomainLocalizedText(
                    "FORESIGHT_OPT_SPEED_TOO_CLOSE_RATIONALE", Map.of("tcpaSec", tcpaSec), rationale);
        } else {
            rationale = String.format(Locale.US,
                    "4D-verified: reducing speed to %d m/s keeps altitude and corridor unchanged with ~%dm separation (>%sm).%s",
                    chosenSpeedInt, sepDisplayM, threshStr, dominoSuffix);
            rationaleMsg = secConflicts > 0
                    ? new DomainLocalizedText("FORESIGHT_OPT_SPEED_RATIONALE_DOMINO",
                            Map.of("speedMps", chosenSpeedInt, "sepM", sepDisplayM,
                                    "thresholdM", threshStr, "dominoCount", secConflicts), rationale)
                    : new DomainLocalizedText("FORESIGHT_OPT_SPEED_RATIONALE",
                            Map.of("speedMps", chosenSpeedInt, "sepM", sepDisplayM,
                                    "thresholdM", threshStr), rationale);
        }

        String deltaWhStr = String.format(Locale.US, "%.1f", cost.estimatedDeltaWh());
        String costStr = String.format(Locale.US, "%.2f", cost.totalCost());
        String sideEffects = String.format(Locale.US, "Delay +%ds · Keeps altitude · ΔE +%sWh · J=%s (%s)%s",
                estDelaySec, deltaWhStr, costStr, cost.profile().name(),
                secConflicts > 0 ? " · +" + secConflicts + " Domino" : "");
        DomainLocalizedText sideEffectsMsg = secConflicts > 0
                ? new DomainLocalizedText("FORESIGHT_OPT_SPEED_SIDE_EFFECTS_DOMINO",
                        Map.of("delaySec", estDelaySec, "deltaWh", deltaWhStr, "cost", costStr,
                                "profile", cost.profile().name(), "dominoCount", secConflicts), sideEffects)
                : new DomainLocalizedText("FORESIGHT_OPT_SPEED_SIDE_EFFECTS",
                        Map.of("delaySec", estDelaySec, "deltaWh", deltaWhStr, "cost", costStr,
                                "profile", cost.profile().name()), sideEffects);

        return new ManeuverOption("speed", label, estDelaySec, null, null, chosenTargetId, rationale, sideEffects,
                chosenSpeed, labelMsg, rationaleMsg, sideEffectsMsg);
    }
}
