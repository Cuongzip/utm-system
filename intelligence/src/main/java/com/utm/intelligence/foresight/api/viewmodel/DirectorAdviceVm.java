package com.utm.intelligence.foresight.api.viewmodel;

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
        LocalizedMessageVm causeMessage,
        String encounterGeometry,
        String giveWayFlightId,
        String rightOfWayRule
) {
    public DirectorAdviceVm(
            String summary,
            String cause,
            List<DirectorOptionVm> options,
            int recommendedIndex,
            String source
    ) {
        this(summary, cause, options, recommendedIndex, source, null, null, null, null, null);
    }

    public DirectorAdviceVm(
            String summary,
            String cause,
            List<DirectorOptionVm> options,
            int recommendedIndex,
            String source,
            LocalizedMessageVm summaryMessage,
            LocalizedMessageVm causeMessage
    ) {
        this(summary, cause, options, recommendedIndex, source, summaryMessage, causeMessage, null, null, null);
    }
}
