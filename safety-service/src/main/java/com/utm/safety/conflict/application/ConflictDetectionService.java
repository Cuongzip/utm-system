package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictScanResultVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckResultVm;

public interface ConflictDetectionService {

    ConflictScanResultVm runConflictScan();

    void evaluateLiveTelemetry(TelemetryBriefVm telemetry);

    default StrategicTrajectoryCheckResultVm checkTrajectory4D(StrategicTrajectoryCheckPostVm request) {
        throw new UnsupportedOperationException("checkTrajectory4D not implemented");
    }

    default void registerResolutionGraceWindow(String primaryFlightId, String secondaryFlightId, long durationSeconds) {
    }

    default void trackActiveConflict(String primaryFlightId, String secondaryFlightId, boolean airspaceBreach) {
    }
}
