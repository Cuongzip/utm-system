package com.utm.intelligence.foresight.application;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.intelligence.foresight.api.viewmodel.DirectorAdviceVm;
import com.utm.intelligence.foresight.api.viewmodel.DirectorOptionVm;
import com.utm.intelligence.foresight.api.viewmodel.LlmAdviceOverlay;
import com.utm.intelligence.foresight.api.viewmodel.LlmOptionText;
import com.utm.intelligence.foresight.api.viewmodel.PredictedConflictVm;
import com.utm.intelligence.foresight.domain.MultiObjectiveCostEvaluator.CostBreakdown;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ManeuverOption;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.VerifiedCandidate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ForesightLlmAdvisor {

    private final LlmReasoningClient llmReasoningClient;

    public ForesightLlmAdvisor(LlmReasoningClient llmReasoningClient) {
        this.llmReasoningClient = llmReasoningClient;
    }

    public boolean isEnabled() {
        return llmReasoningClient != null && llmReasoningClient.isEnabled();
    }

    public DirectorAdviceVm refineAdviceWithLlm(
            PredictedConflictVm conflict,
            List<VerifiedCandidate> candidates,
            List<DirectorOptionVm> verifiedOptions,
            int fallbackRecIdx,
            double windMs,
            double horizThresholdM,
            LocalizedMessageVm defaultSummaryMsg,
            LocalizedMessageVm defaultCauseMsg,
            boolean vi,
            String seraGeometryName,
            String giveWayObjectId,
            String rightOfWayRule) {
        if (!isEnabled()) {
            return null;
        }
        int optionCount = candidates.size();
        String system = "You are the Air Traffic Director for DROPS-UTM Vietnam. "
                + "All maneuver geometry, METAR wind uncertainty tubes, multi-objective cost J, and global Domino checks have already been physically verified. "
                + "Rank the " + optionCount + " verified options below and return JSON with keys: "
                + "summary, cause, recommendedIndex (0.." + (optionCount - 1)
                + "), and options (array of {index, label, rationale, sideEffects}). "
                + "Do NOT alter numbers such as delay, altitude, speed, distance, ΔE Wh, or cost J."
                + (vi
                        ? " Write summary, cause, label, rationale, and sideEffects in concise civil-aviation Vietnamese (Tiếng Việt) without repeating flight callsigns inside options."
                        : " Keep text concise without repeating flight callsigns inside options.");

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append(String.format(Locale.US,
                "Conflict %s (%s) x %s (%s), TCPA=%ds, minSep=%dm, alt=%dm, wind=%.1fm/s, dynamicHorizThreshold=%.0fm.%nVerified candidates:%n",
                conflict.primary().label(), conflict.primary().id(),
                conflict.secondary().label(), conflict.secondary().id(),
                conflict.timeToConflictSec(), conflict.minSeparationM(), conflict.altitudeM(),
                windMs, horizThresholdM));
        for (int i = 0; i < candidates.size(); i++) {
            VerifiedCandidate c = candidates.get(i);
            ManeuverOption o = c.option();
            CostBreakdown cb = c.cost();
            userPrompt.append(String.format(Locale.US,
                    "[%d] kind=%s target=%s clearsAll=%s domino=%d J=%.3f profile=%s deltaWh=%.2f estSepM=%.0f label=\"%s\" sideEffects=\"%s\"%n",
                    i, o.kind(), o.objectId(), c.clearedAll(), cb.secondaryConflictCount(),
                    cb.totalCost(), cb.profile().name(), cb.estimatedDeltaWh(),
                    c.resultingMinSepM(), o.label(), o.sideEffects()));
        }

        LlmAdviceOverlay overlay = llmReasoningClient.generateStructuredJson(
                system, userPrompt.toString(), LlmAdviceOverlay.class, 900).orElse(null);
        if (overlay == null) {
            return null;
        }

        Map<Integer, LlmOptionText> byIndex = new LinkedHashMap<>();
        if (overlay.options() != null) {
            for (LlmOptionText txt : overlay.options()) {
                if (txt != null && txt.index() >= 0 && txt.index() < verifiedOptions.size()) {
                    byIndex.put(txt.index(), txt);
                }
            }
        }

        List<DirectorOptionVm> mergedOptions = new ArrayList<>(verifiedOptions.size());
        for (int i = 0; i < verifiedOptions.size(); i++) {
            DirectorOptionVm base = verifiedOptions.get(i);
            LlmOptionText txt = byIndex.get(i);
            if (txt == null) {
                mergedOptions.add(base);
                continue;
            }
            boolean hasLabel = txt.label() != null && !txt.label().isBlank();
            boolean hasRationale = txt.rationale() != null && !txt.rationale().isBlank();
            boolean hasSideEffects = txt.sideEffects() != null && !txt.sideEffects().isBlank();
            mergedOptions.add(new DirectorOptionVm(
                    base.kind(),
                    hasLabel ? txt.label().trim() : base.label(),
                    base.delaySec(), base.altitudeDeltaM(), base.lateralOffsetM(), base.objectId(),
                    hasRationale ? txt.rationale().trim() : base.rationale(),
                    hasSideEffects ? txt.sideEffects().trim() : base.sideEffects(),
                    base.targetSpeedMps(),
                    hasLabel ? null : base.labelMessage(),
                    hasRationale ? null : base.rationaleMessage(),
                    hasSideEffects ? null : base.sideEffectsMessage()));
        }

        int llmRecIdx = overlay.recommendedIndex();
        int finalRecIdx = (llmRecIdx >= 0 && llmRecIdx < candidates.size()
                && (candidates.get(llmRecIdx).clearedAll() || !candidates.get(fallbackRecIdx).clearedAll()))
                        ? llmRecIdx
                        : fallbackRecIdx;

        boolean hasSummary = overlay.summary() != null && !overlay.summary().isBlank();
        boolean hasCause = overlay.cause() != null && !overlay.cause().isBlank();

        return new DirectorAdviceVm(
                hasSummary ? overlay.summary().trim() : defaultSummaryMsg.defaultMessage(),
                hasCause ? overlay.cause().trim() : defaultCauseMsg.defaultMessage(),
                List.copyOf(mergedOptions),
                finalRecIdx,
                "ai",
                hasSummary ? null : defaultSummaryMsg,
                hasCause ? null : defaultCauseMsg,
                seraGeometryName,
                giveWayObjectId,
                rightOfWayRule);
    }
}
