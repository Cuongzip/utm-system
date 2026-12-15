package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.FlightBriefVm;

import java.util.List;

public interface ConflictFlightClient {

    FlightBriefVm getFlightById(String flightId);

    List<FlightBriefVm> getActiveFlights();

    List<FlightBriefVm> getNonTerminalFlights();
}
