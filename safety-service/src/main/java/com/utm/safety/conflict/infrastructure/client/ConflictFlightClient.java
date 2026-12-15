package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.contracts.common.DegradedData;

import java.util.List;
import java.util.Optional;

public interface ConflictFlightClient {

    FlightBriefVm getFlightById(String flightId);

    List<FlightBriefVm> getActiveFlights();

    List<FlightBriefVm> getNonTerminalFlights();

    default DegradedData<Optional<FlightBriefVm>> fetchFlightById(String flightId) {
        return DegradedData.live(Optional.ofNullable(getFlightById(flightId)));
    }

    default DegradedData<List<FlightBriefVm>> fetchActiveFlights() {
        List<FlightBriefVm> items = getActiveFlights();
        return DegradedData.live(items != null ? items : List.of());
    }

    default DegradedData<List<FlightBriefVm>> fetchNonTerminalFlights() {
        List<FlightBriefVm> items = getNonTerminalFlights();
        return DegradedData.live(items != null ? items : List.of());
    }
}
