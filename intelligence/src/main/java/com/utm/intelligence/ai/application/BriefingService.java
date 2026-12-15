package com.utm.intelligence.ai.application;

import com.utm.intelligence.ai.api.viewmodel.briefing.FlightAssessmentVm;
import com.utm.intelligence.ai.api.viewmodel.briefing.FlightBriefingVm;
import org.springframework.stereotype.Service;

@Service
public class BriefingService {

    private final BriefingAssemblyUseCase briefingAssemblyUseCase;

    public BriefingService(BriefingAssemblyUseCase briefingAssemblyUseCase) {
        this.briefingAssemblyUseCase = briefingAssemblyUseCase;
    }

    public FlightBriefingVm getFlightBriefing(String flightId) {
        return briefingAssemblyUseCase.getFlightBriefing(flightId);
    }

    public FlightAssessmentVm assessFlight(String flightId) {
        return briefingAssemblyUseCase.assessFlight(flightId);
    }
}
