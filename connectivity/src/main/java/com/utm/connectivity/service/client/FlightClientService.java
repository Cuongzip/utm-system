package com.utm.connectivity.service.client;

import com.utm.connectivity.viewmodel.client.FlightBriefVm;

import java.util.Optional;

public interface FlightClientService {

    Optional<FlightBriefVm> findActiveFlightByDroneId(String droneId);

    Optional<FlightBriefVm> getFlightById(String flightId);
}
