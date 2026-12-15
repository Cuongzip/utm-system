package com.utm.intelligence.foresight.domain;

import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.CachedAiIntent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ConflictSummary;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.DomainLocalizedText;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ForesightAgent;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ScheduledManeuverSummary;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.VerifiedCandidate;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ForesightRiskScorer {

    private final DynamicUncertaintyModel uncertaintyModel;
    private final MultiObjectiveCostEvaluator costEvaluator;

    public ForesightRiskScorer(
            DynamicUncertaintyModel uncertaintyModel,
            MultiObjectiveCostEvaluator costEvaluator) {
        this.uncertaintyModel = uncertaintyModel != null ? uncertaintyModel : DynamicUncertaintyModel.defaultModel();
        this.costEvaluator = costEvaluator != null ? costEvaluator : new MultiObjectiveCostEvaluator();
    }

    public record TargetSelection(
            SeraRightOfWayEvaluator.Decision sera,
            String chosenTargetId,
            String speedPartnerTargetId
    ) {
    }

    public TargetSelection selectTargetAndSera(
            String primaryId,
            String secondaryId,
            AgentState primaryState,
            AgentState secondaryState,
            Set<String> lockedObjectIds) {
        Set<String> locked = lockedObjectIds != null ? lockedObjectIds : Set.of();
        SeraRightOfWayEvaluator.Decision sera = SeraRightOfWayEvaluator.evaluate(
                toSeraParticipant(primaryId, primaryState),
                toSeraParticipant(secondaryId, secondaryState));

        boolean primaryFree = !ForesightGeoMath.isMannedObject(primaryId) && !locked.contains(primaryId);
        boolean secondaryFree = !ForesightGeoMath.isMannedObject(secondaryId) && !locked.contains(secondaryId);
        String chosenTargetId;
        if (primaryFree && !secondaryFree) {
            chosenTargetId = primaryId;
        } else if (secondaryFree && !primaryFree) {
            chosenTargetId = secondaryId;
        } else if (sera.giveWayObjectId() != null) {
            chosenTargetId = sera.giveWayObjectId();
        } else {
            chosenTargetId = !ForesightGeoMath.isMannedObject(primaryId) ? primaryId : secondaryId;
        }

        String speedPartnerTargetId = null;
        boolean strictRightOfWayRule = "SERA_3210_MANNED_PRIORITY".equals(sera.rightOfWayRule())
                || "SERA_3210_SPECIAL_OPS".equals(sera.rightOfWayRule())
                || "SERA_3210_PRIORITY".equals(sera.rightOfWayRule());
        if (chosenTargetId != null && !strictRightOfWayRule) {
            String otherPairId = chosenTargetId.equals(primaryId) ? secondaryId : primaryId;
            boolean otherFree = otherPairId != null
                    && !ForesightGeoMath.isMannedObject(otherPairId)
                    && !locked.contains(otherPairId);
            if (otherFree) {
                speedPartnerTargetId = otherPairId;
            }
        }
        return new TargetSelection(sera, chosenTargetId, speedPartnerTargetId);
    }

    public int selectLowestCostCandidateIndex(List<VerifiedCandidate> candidates) {
        int bestIdx = 1;
        VerifiedCandidate best = null;
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate cand = candidates.get(i);
            if (best == null) {
                best = cand;
                bestIdx = i;
                continue;
            }
            if (cand.clearedAll() != best.clearedAll()) {
                if (cand.clearedAll()) {
                    best = cand;
                    bestIdx = i;
                }
                continue;
            }
            double candTotal = cand.cost().totalCost();
            double bestTotal = best.cost().totalCost();
            if (candTotal < bestTotal - 1e-6) {
                best = cand;
                bestIdx = i;
            } else if (Math.abs(candTotal - bestTotal) <= 1e-6 && "altitude".equals(cand.option().kind())) {
                best = cand;
                bestIdx = i;
            }
        }
        return bestIdx;
    }

    public int resolveAutoRecommendedIndex(
            CachedAiIntent cached,
            String liveFingerprint,
            int tcpaSec,
            long nowMs,
            List<VerifiedCandidate> candidates,
            int fallbackRecIdx) {
        if (cached == null
                || nowMs - cached.cachedAtMs() > ForesightConstants.AI_INTENT_CACHE_TTL_MS
                || (cached.fingerprint() != null && !cached.fingerprint().equals(liveFingerprint))
                || ("speed".equalsIgnoreCase(cached.kind())
                        && tcpaSec <= ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC + 5)) {
            return -1;
        }
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate candidate = candidates.get(i);
            if (cached.kind().equalsIgnoreCase(candidate.option().kind())) {
                return (candidate.clearedAll() || !candidates.get(fallbackRecIdx).clearedAll()) ? i : -1;
            }
        }
        return fallbackRecIdx;
    }

    public static String computeConflictFingerprint(AgentState sPrimary, AgentState sSecondary, int tcpaSec) {
        boolean earlySpeedRegime = tcpaSec > ForesightConstants.AUTO_HARD_TCPA_FLOOR_SEC + 5;
        if (sPrimary == null || sSecondary == null
                || sPrimary.object() == null || sSecondary.object() == null) {
            return "R:" + (earlySpeedRegime ? "E" : "T");
        }
        ForesightAgent a = sPrimary.object();
        ForesightAgent b = sSecondary.object();
        if (a.id().compareTo(b.id()) > 0) {
            ForesightAgent tmp = a;
            a = b;
            b = tmp;
        }
        long altA = Math.round(a.altitudeM() / 15.0);
        long altB = Math.round(b.altitudeM() / 15.0);
        long hdgA = Math.floorMod(Math.round(a.headingDeg() / 20.0), 18);
        long hdgB = Math.floorMod(Math.round(b.headingDeg() / 20.0), 18);
        return altA + ":" + hdgA + "|" + altB + ":" + hdgB + "|" + (earlySpeedRegime ? "E" : "T");
    }

    public DomainLocalizedText buildDeterministicSummary(
            ConflictSummary conflict, double windMs, double horizThresholdM) {
        if (uncertaintyModel.isEnabled() && windMs >= 1.0) {
            String windMsStr = String.format(Locale.US, "%.0f", windMs);
            String threshStr = String.format(Locale.US, "%.0f", horizThresholdM);
            String text = String.format(Locale.US,
                    "Predicted separation loss (%dm) in %ds at %dm altitude (%sm/s wind uncertainty tube: %sm).",
                    conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM(), windMsStr, threshStr);
            return new DomainLocalizedText(
                    "FORESIGHT_ADVICE_SUMMARY_WIND",
                    Map.of("minSepM", conflict.minSeparationM(), "tcpaSec", conflict.timeToConflictSec(),
                            "altM", conflict.altitudeM(), "windMs", windMsStr, "thresholdM", threshStr),
                    text);
        }
        String text = String.format(Locale.US,
                "Predicted separation loss (%dm) in %ds at %dm altitude.",
                conflict.minSeparationM(), conflict.timeToConflictSec(), conflict.altitudeM());
        return new DomainLocalizedText(
                "FORESIGHT_ADVICE_SUMMARY",
                Map.of("minSepM", conflict.minSeparationM(), "tcpaSec", conflict.timeToConflictSec(),
                        "altM", conflict.altitudeM()),
                text);
    }

    public DomainLocalizedText describeConvergenceCause(AgentState a, AgentState b) {
        if (a != null && b != null) {
            double hdgDiff = Math.abs(a.object().headingDeg() - b.object().headingDeg());
            if (hdgDiff > 180.0) {
                hdgDiff = 360.0 - hdgDiff;
            }
            if (hdgDiff >= 140.0) {
                return new DomainLocalizedText(
                        "FORESIGHT_CAUSE_HEAD_ON", "Co-altitude head-on corridor convergence.");
            }
        }
        return new DomainLocalizedText(
                "FORESIGHT_CAUSE_INTERSECTION", "Co-altitude trajectory convergence at corridor intersection.");
    }

    public List<ScheduledManeuverSummary> buildScheduledManeuvers(
            List<AgentState> initialStates,
            Map<String, ActiveManeuverOverride> overridesByObjectId) {
        if (initialStates == null || initialStates.isEmpty()
                || overridesByObjectId == null || overridesByObjectId.isEmpty()) {
            return List.of();
        }
        List<ScheduledManeuverSummary> items = new ArrayList<>();
        for (AgentState state : initialStates) {
            if (state == null || state.object() == null || !state.object().id().startsWith("flight:")) {
                continue;
            }
            ActiveManeuverOverride ov = overridesByObjectId.get(state.object().id());
            if (ov == null) {
                continue;
            }
            if ("altitude".equals(ov.kind())) {
                String status = ov.armed() ? "ARMED" : "EXECUTING";
                int activatesInSec = ov.armed() ? Math.max(0, state.pendingAltitudeDelaySec()) : 0;
                items.add(new ScheduledManeuverSummary(
                        state.object().id(), state.object().label(), "altitude", status,
                        ov.targetAltitudeM(), ov.returnCruiseAltM(), null, null, activatesInSec));
            } else if ("speed".equals(ov.kind())) {
                items.add(new ScheduledManeuverSummary(
                        state.object().id(), state.object().label(), "speed", "EXECUTING",
                        null, null, ov.overrideSpeedMps(), ov.returnCruiseSpeedMps(), 0));
            }
        }
        return items.isEmpty() ? List.of() : List.copyOf(items);
    }

    public static String extractPartnerFlightId(String conflictId, String actingObjectId) {
        if (conflictId == null || conflictId.isBlank()) {
            return null;
        }
        String raw = conflictId.trim();
        if (raw.startsWith("pc-")) {
            raw = raw.substring("pc-".length());
        }
        String[] parts = raw.split("::", 2);
        if (parts.length < 2) {
            return null;
        }
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !trimmed.equals(actingObjectId) && trimmed.startsWith("flight:")) {
                String partnerId = trimmed.substring("flight:".length()).trim();
                if (!partnerId.isEmpty()) {
                    return partnerId;
                }
            }
        }
        return null;
    }

    public static ManeuverOption pickPreferredAutoOption(List<ManeuverOption> options, int recommendedIndex) {
        if (options == null || options.isEmpty()) {
            return null;
        }
        if (recommendedIndex >= 0 && recommendedIndex < options.size()) {
            return options.get(recommendedIndex);
        }
        return options.stream()
                .filter(o -> "altitude".equalsIgnoreCase(o.kind()))
                .findFirst()
                .orElse(options.getFirst());
    }

    private SeraRightOfWayEvaluator.Participant toSeraParticipant(String objectId, AgentState state) {
        boolean manned = ForesightGeoMath.isMannedObject(objectId);
        String flightType = state != null && state.flightType() != null ? state.flightType().trim() : "";
        String flightStatus = state != null && state.flightStatus() != null ? state.flightStatus().trim() : "";
        boolean inEmergency = "diverted".equalsIgnoreCase(flightStatus)
                || "emergency_landing".equalsIgnoreCase(flightStatus);
        boolean special = state != null && (Boolean.TRUE.equals(state.specialOperation())
                || "emergency".equalsIgnoreCase(flightType)
                || "medical".equalsIgnoreCase(flightType)
                || (!manned && inEmergency));
        int prio = state != null
                ? (state.priority() != null
                        ? state.priority()
                        : costEvaluator.priorityScore(state.flightType(), state.batteryPercentage()))
                : 0;
        if (special) {
            prio = Math.max(prio, 100);
        }
        ForesightAgent obj = state != null ? state.object() : null;
        return new SeraRightOfWayEvaluator.Participant(
                objectId, manned, special, prio,
                obj != null ? obj.lat() : null,
                obj != null ? obj.lon() : null,
                obj != null ? obj.headingDeg() : null,
                obj != null ? obj.speedMps() : null);
    }
}
