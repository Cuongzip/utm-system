package com.utm.intelligence.viewmodel.foresight;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record DirectorAdviceVm(
        String summary,
        String cause,
        List<DirectorOptionVm> options,
        int recommendedIndex,
        String source,
        LocalizedMessageVm summaryMessage,
        LocalizedMessageVm causeMessage
) {
    public DirectorAdviceVm(
            String summary,
            String cause,
            List<DirectorOptionVm> options,
            int recommendedIndex,
            String source
    ) {
        this(summary, cause, options, recommendedIndex, source, null, null);
    }
}
