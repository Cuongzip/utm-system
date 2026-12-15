package com.utm.safety.conflict.infrastructure.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ResolutionAdviceOptionVm;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ConflictLlmAdviceClientImpl implements ConflictLlmAdviceClient {

    private final ObjectProvider<LlmReasoningClient> llmReasoningClientProvider;

    public ConflictLlmAdviceClientImpl(ObjectProvider<LlmReasoningClient> llmReasoningClientProvider) {
        this.llmReasoningClientProvider = llmReasoningClientProvider;
    }

    @Override
    public LlmAdviceEnrichment refineAdvice(
            String conflictType,
            String severity,
            List<ResolutionAdviceOptionVm> verifiedOptions,
            LocalizedMessageVm fallbackSummary,
            boolean vietnamese) {
        LlmReasoningClient client = llmReasoningClientProvider != null
                ? llmReasoningClientProvider.getIfAvailable()
                : null;
        if (client == null || !client.isEnabled()) {
            return null;
        }
        String system = "You are the ATC Conflict Advisor for DROPS-UTM Vietnam. "
                + "The candidate maneuvers have already been computed from live heading and airspace checks. "
                + "Return JSON with keys: summary and options (array of {rank, rationale}). "
                + "Do NOT invent new coordinates, altitudes, or delays."
                + (vietnamese ? " Write concise aviation Vietnamese (Tiếng Việt)." : " Write concise English.");

        StringBuilder prompt = new StringBuilder();
        prompt.append(String.format(Locale.US,
                "Conflict %s, severity=%s, summary=%s.%nVerified options:%n",
                conflictType != null ? conflictType : "conflict",
                severity != null ? severity : "high",
                fallbackSummary.defaultMessage()));
        for (ResolutionAdviceOptionVm opt : verifiedOptions) {
            prompt.append(String.format(Locale.US, "rank=%d strategy=%s gain=%.0fm delay=%ds rationale=%s%n",
                    opt.rank(), opt.strategy(), opt.expectedSeparationGainM(), opt.estimatedDelaySeconds(), opt.rationale()));
        }

        LlmConflictOverlay overlay = client.generateStructuredJson(
                system, prompt.toString(), LlmConflictOverlay.class, 700).orElse(null);
        if (overlay == null) {
            return null;
        }

        Map<Integer, String> rationaleByRank = new LinkedHashMap<>();
        if (overlay.options() != null) {
            for (LlmConflictOptionText item : overlay.options()) {
                if (item != null && item.rationale() != null && !item.rationale().isBlank()) {
                    rationaleByRank.put(item.rank(), item.rationale().trim());
                }
            }
        }
        List<ResolutionAdviceOptionVm> refined = verifiedOptions.stream()
                .map(opt -> {
                    String llmRationale = rationaleByRank.get(opt.rank());
                    if (llmRationale != null) {
                        return new ResolutionAdviceOptionVm(
                                opt.strategy(), opt.rank(), opt.commandType(), opt.recommendedActions(),
                                opt.expectedSeparationGainM(), opt.estimatedDelaySeconds(), llmRationale, null);
                    }
                    return opt;
                })
                .toList();
        boolean hasLlmSummary = overlay.summary() != null && !overlay.summary().isBlank();
        String summary = hasLlmSummary ? overlay.summary().trim() : fallbackSummary.defaultMessage();
        LocalizedMessageVm summaryMessage = hasLlmSummary ? null : fallbackSummary;
        return new LlmAdviceEnrichment(summary, summaryMessage, refined);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LlmConflictOptionText(int rank, String rationale) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LlmConflictOverlay(String summary, List<LlmConflictOptionText> options) {
    }
}
