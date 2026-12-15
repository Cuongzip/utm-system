package com.utm.emergency.infrastructure.client;

import com.utm.emergency.api.viewmodel.client.FlightSummaryVm;

import java.util.Optional;

public interface FlightClientService {
    Optional<FlightSummaryVm> getFlightById(String flightId);
}