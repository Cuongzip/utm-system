package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.contracts.common.DegradedData;

import java.util.Optional;

public interface ConflictAirspaceClient {

    AirspaceCheckResponseVm checkPoint(double lat, double lon, Double alt);

    Boolean checkPointSafe(double lat, double lon, double alt);

    Boolean checkPathOrPointSafe(double startLat, double startLon, double endLat, double endLon, double alt);

    default DegradedData<Optional<AirspaceCheckResponseVm>> fetchCheckPoint(double lat, double lon, Double alt) {
        return DegradedData.live(Optional.ofNullable(checkPoint(lat, lon, alt)));
    }
}
