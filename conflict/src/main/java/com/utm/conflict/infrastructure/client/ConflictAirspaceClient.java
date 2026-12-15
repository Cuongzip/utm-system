package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.AirspaceCheckResponseVm;

public interface ConflictAirspaceClient {

    AirspaceCheckResponseVm checkPoint(double lat, double lon, Double alt);

    Boolean checkPointSafe(double lat, double lon, double alt);

    Boolean checkPathOrPointSafe(double startLat, double startLon, double endLat, double endLon, double alt);
}
