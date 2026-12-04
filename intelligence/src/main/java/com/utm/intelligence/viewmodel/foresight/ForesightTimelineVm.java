package com.utm.intelligence.viewmodel.foresight;

import java.util.List;

public record ForesightTimelineVm(
        String generatedAt,
        int horizonSec,
        int stepSec,
        List<ForesightObjectVm> objects,
        List<ForesightFrameVm> frames,
        List<PredictedConflictVm> predictedConflicts,
        boolean autoResolveEnabled,
        AutoResolutionEventVm lastAutoResolution
) {
    public ForesightTimelineVm(
            String generatedAt,
            int horizonSec,
            int stepSec,
            List<ForesightObjectVm> objects,
            List<ForesightFrameVm> frames,
            List<PredictedConflictVm> predictedConflicts
    ) {
        this(generatedAt, horizonSec, stepSec, objects, frames, predictedConflicts, true, null);
    }
}
