package com.utm.flightops.flight.api.viewmodel.feasibility;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.flight.domain.model.SolutionKind;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Mitigation solution or recommendation for marginal/no-go feasibility")
public record FeasibilitySolutionVm(
        @Schema(description = "Solution classification kind", example = "reduce_payload")
        String kind,

        @Schema(description = "Short human-readable title", example = "Reduce Payload")
        String label,

        @Schema(description = "Detailed actionable recommendation", example = "Reduce payload from 3.5 kg to 2.5 kg to meet the 15% energy margin requirement")
        String detail,

        @Schema(description = "Structured localization descriptor for solution title")
        LocalizedMessageVm labelMessage,

        @Schema(description = "Structured localization descriptor for solution detail")
        LocalizedMessageVm detailMessage
) {
    public FeasibilitySolutionVm(String kind, String label, String detail) {
        this(kind, label, detail, null, null);
    }

    public FeasibilitySolutionVm(SolutionKind kind, String label, String detail) {
        this(kind != null ? kind.getValue() : null, label, detail, null, null);
    }

    public FeasibilitySolutionVm(
            SolutionKind kind,
            String label,
            String detail,
            LocalizedMessageVm labelMessage,
            LocalizedMessageVm detailMessage
    ) {
        this(kind != null ? kind.getValue() : null, label, detail, labelMessage, detailMessage);
    }
}
