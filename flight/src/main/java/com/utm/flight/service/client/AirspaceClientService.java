package com.utm.flight.service.client;

import com.utm.flight.viewmodel.client.AirspacePathCheckResultVm;

import java.time.ZonedDateTime;
import java.util.List;

public interface AirspaceClientService {

    AirspacePathCheckResultVm checkPath(List<List<Double>> routeCoordinates, Double defaultAltitude);

    default AirspacePathCheckResultVm checkPath(
            List<List<Double>> routeCoordinates,
            Double defaultAltitude,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd
    ) {
        return checkPath(routeCoordinates, defaultAltitude);
    }
}
