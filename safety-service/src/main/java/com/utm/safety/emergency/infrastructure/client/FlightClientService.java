package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;

import java.util.Optional;

public interface FlightClientService {
    Optional<FlightSummaryVm> getFlightById(String flightId);

    default DegradedData<Optional<FlightSummaryVm>> fetchFlightById(String flightId) {
        return DegradedData.live(getFlightById(flightId));
    }
}