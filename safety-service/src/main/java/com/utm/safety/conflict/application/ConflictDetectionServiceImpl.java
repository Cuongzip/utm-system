package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictScanResultVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckResultVm;
import org.springframework.stereotype.Service;

@Service
public class ConflictDetectionServiceImpl implements ConflictDetectionService {

    private final LiveConflictEvaluationUseCase liveEvaluationUseCase;
    private final ConflictScanUseCase scanUseCase;
    private final StrategicTrajectoryUseCase strategicTrajectoryUseCase;

    public ConflictDetectionServiceImpl(
            LiveConflictEvaluationUseCase liveEvaluationUseCase,
            ConflictScanUseCase scanUseCase,
            StrategicTrajectoryUseCase strategicTrajectoryUseCase) {
        this.liveEvaluationUseCase = liveEvaluationUseCase;
        this.scanUseCase = scanUseCase;
        this.strategicTrajectoryUseCase = strategicTrajectoryUseCase;
    }

    @Override
    public ConflictScanResultVm runConflictScan() {
        return scanUseCase.runConflictScan();
    }

    @Override
    public void evaluateLiveTelemetry(TelemetryBriefVm telemetry) {
        liveEvaluationUseCase.evaluateLiveTelemetry(telemetry);
    }

    @Override
    public StrategicTrajectoryCheckResultVm checkTrajectory4D(StrategicTrajectoryCheckPostVm request) {
        return strategicTrajectoryUseCase.checkTrajectory4D(request);
    }

    @Override
    public void registerResolutionGraceWindow(String primaryFlightId, String secondaryFlightId, long durationSeconds) {
        liveEvaluationUseCase.registerResolutionGraceWindow(primaryFlightId, secondaryFlightId, durationSeconds);
    }

    @Override
    public void trackActiveConflict(String primaryFlightId, String secondaryFlightId, boolean airspaceBreach) {
        liveEvaluationUseCase.trackActiveConflict(primaryFlightId, secondaryFlightId, airspaceBreach);
    }

    public void hydrateActiveConflictSets() {
        liveEvaluationUseCase.hydrateActiveConflictSets();
    }
}
