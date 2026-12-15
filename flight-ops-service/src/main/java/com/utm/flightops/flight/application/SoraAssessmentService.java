package com.utm.flightops.flight.application;

import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;

public interface SoraAssessmentService {

    SoraAssessmentVm assess(Flight flight, DroneBriefVm drone);

    SoraAssessmentVm applyAssessment(Flight flight, DroneBriefVm drone);

    default SoraAssessmentVm applyAssessment(Flight flight, SoraAssessmentVm assessment) {
        return assessment;
    }

    SoraAssessmentVm assessAndPersistFlight(String flightId);
}
