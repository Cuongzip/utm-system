package com.utm.flight.service;

import com.utm.flight.model.Flight;
import com.utm.flight.viewmodel.client.DroneBriefVm;
import com.utm.flight.viewmodel.flight.SoraAssessmentVm;

public interface SoraAssessmentService {

    SoraAssessmentVm assess(Flight flight, DroneBriefVm drone);

    SoraAssessmentVm applyAssessment(Flight flight, DroneBriefVm drone);

    SoraAssessmentVm assessAndPersistFlight(String flightId);
}
