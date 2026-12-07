package com.utm.conflict.viewmodel.conflict;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;
import java.util.List;

@Schema(description = "Tactical conflict resolution advisory with ranked deconfliction maneuvers")
public record ConflictResolutionAdviceVm(
        @Schema(description = "Conflict UUID")
        String conflictId,

        @Schema(description = "Primary flight ID")
        String primaryFlightId,

        @Schema(description = "Secondary flight ID (null for single-flight airspace conflict)")
        String secondaryFlightId,

        @Schema(description = "Conflict classification type")
        String conflictType,

        @Schema(description = "Current conflict severity")
        String severity,

        @Schema(description = "Ranked list of recommended resolution options")
        List<ResolutionAdviceOptionVm> options,

        @Schema(description = "Timestamp when this advisory was generated")
        ZonedDateTime generatedAt,

        @Schema(description = "Advisory engine source (ai or deterministic)", example = "deterministic")
        String source,

        @Schema(description = "Concise tactical summary of the conflict geometry")
        String summary,

        @Schema(description = "Structured localization descriptor for deterministic tactical summary")
        LocalizedMessageVm summaryMessage,

        @Schema(description = "SERA.3210 encounter geometry (head_on, converging, overtaking, airspace_or_single)")
        String encounterGeometry,

        @Schema(description = "Flight ID obliged to give way under SERA.3210 / priority hierarchy")
        String giveWayFlightId,

        @Schema(description = "Applied SERA.3210 / priority right-of-way rule identifier")
        String rightOfWayRule
) {
    public ConflictResolutionAdviceVm(
            String conflictId,
            String primaryFlightId,
            String secondaryFlightId,
            String conflictType,
            String severity,
            List<ResolutionAdviceOptionVm> options,
            ZonedDateTime generatedAt) {
        this(conflictId, primaryFlightId, secondaryFlightId, conflictType, severity, options,
                generatedAt, "deterministic", null, null, null, null, null);
    }

    public ConflictResolutionAdviceVm(
            String conflictId,
            String primaryFlightId,
            String secondaryFlightId,
            String conflictType,
            String severity,
            List<ResolutionAdviceOptionVm> options,
            ZonedDateTime generatedAt,
            String source,
            String summary) {
        this(conflictId, primaryFlightId, secondaryFlightId, conflictType, severity, options,
                generatedAt, source, summary, null, null, null, null);
    }

    public ConflictResolutionAdviceVm(
            String conflictId,
            String primaryFlightId,
            String secondaryFlightId,
            String conflictType,
            String severity,
            List<ResolutionAdviceOptionVm> options,
            ZonedDateTime generatedAt,
            String source,
            String summary,
            LocalizedMessageVm summaryMessage) {
        this(conflictId, primaryFlightId, secondaryFlightId, conflictType, severity, options,
                generatedAt, source, summary, summaryMessage, null, null, null);
    }
}
