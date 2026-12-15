package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityEvaluationListVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityOverridePostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.StandaloneFeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;

public interface FeasibilityService {

    FeasibilityResultVm checkFeasibility(String flightId, FeasibilityCheckPostVm request);

    default FeasibilityResultVm checkFeasibility(
            String flightId,
            FeasibilityCheckPostVm request,
            DroneBriefVm preloadedDrone,
            boolean asyncLlmEnrichment) {
        return checkFeasibility(flightId, request);
    }

    FeasibilityResultVm checkStandaloneFeasibility(StandaloneFeasibilityCheckPostVm request);

    FlightVm overrideFeasibility(String flightId, FeasibilityOverridePostVm request);

    FeasibilityEvaluationListVm getHistory(String flightId, String droneId, int limit, int offset);
}

