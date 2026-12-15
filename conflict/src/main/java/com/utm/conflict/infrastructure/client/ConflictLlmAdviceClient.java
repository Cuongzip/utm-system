package com.utm.conflict.infrastructure.client;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.conflict.api.viewmodel.conflict.ResolutionAdviceOptionVm;

import java.util.List;

public interface ConflictLlmAdviceClient {

    record LlmAdviceEnrichment(
            String summary,
            LocalizedMessageVm summaryMessage,
            List<ResolutionAdviceOptionVm> options
    ) {
    }

    LlmAdviceEnrichment refineAdvice(
            String conflictType,
            String severity,
            List<ResolutionAdviceOptionVm> verifiedOptions,
            LocalizedMessageVm fallbackSummary,
            boolean vietnamese);
}
