package com.utm.intelligence.foresight.api.viewmodel;

import java.util.List;

public record ForesightTimelineVm(
        String generatedAt,
        int horizonSec,
        int stepSec,
        List<ForesightObjectVm> objects,
        List<ForesightFrameVm> frames,
        List<PredictedConflictVm> predictedConflicts,
        boolean autoResolveEnabled,
        AutoResolutionEventVm lastAutoResolution,
        List<ScheduledManeuverVm> scheduledManeuvers
) {
    public ForesightTimelineVm(
            String generatedAt,
            int horizonSec,
            int stepSec,
            List<ForesightObjectVm> objects,
            List<ForesightFrameVm> frames,
            List<PredictedConflictVm> predictedConflicts
    ) {
        this(generatedAt, horizonSec, stepSec, objects, frames, predictedConflicts, true, null, List.of());
    }

    public ForesightTimelineVm(
            String generatedAt,
            int horizonSec,
            int stepSec,
            List<ForesightObjectVm> objects,
            List<ForesightFrameVm> frames,
            List<PredictedConflictVm> predictedConflicts,
            boolean autoResolveEnabled,
            AutoResolutionEventVm lastAutoResolution
    ) {
        this(generatedAt, horizonSec, stepSec, objects, frames, predictedConflicts,
                autoResolveEnabled, lastAutoResolution, List.of());
    }
}
