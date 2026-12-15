package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityEvaluationListVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityOverridePostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.StandaloneFeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FeasibilityServiceImpl implements FeasibilityService {

    private final FeasibilityEvaluationUseCase evaluationUseCase;
    private final FeasibilityOverrideUseCase overrideUseCase;

    @Override
    public FeasibilityResultVm checkFeasibility(String flightId, FeasibilityCheckPostVm request) {
        return evaluationUseCase.checkFeasibility(flightId, request, null, false);
    }

    @Override
    public FeasibilityResultVm checkFeasibility(
            String flightId,
            FeasibilityCheckPostVm request,
            DroneBriefVm preloadedDrone,
            boolean asyncLlmEnrichment) {
        return evaluationUseCase.checkFeasibility(flightId, request, preloadedDrone, asyncLlmEnrichment);
    }

    @Override
    public FeasibilityResultVm checkStandaloneFeasibility(StandaloneFeasibilityCheckPostVm request) {
        return evaluationUseCase.checkStandaloneFeasibility(request);
    }

    @Override
    public FlightVm overrideFeasibility(String flightId, FeasibilityOverridePostVm request) {
        return overrideUseCase.overrideFeasibility(flightId, request);
    }

    @Override
    public FeasibilityEvaluationListVm getHistory(String flightId, String droneId, int limit, int offset) {
        return evaluationUseCase.getHistory(flightId, droneId, limit, offset);
    }
}
