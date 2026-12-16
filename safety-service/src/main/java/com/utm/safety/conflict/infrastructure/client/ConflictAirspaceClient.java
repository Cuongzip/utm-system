package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.contracts.common.DegradedData;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public interface ConflictAirspaceClient {

    AirspaceCheckResponseVm checkPoint(double lat, double lon, Double alt);

    default List<AirspaceCheckResponseVm> checkPointsBatch(List<AirspaceCheckPostVm> points) {
        if (points == null || points.isEmpty()) {
            return List.of();
        }
        List<AirspaceCheckResponseVm> results = new ArrayList<>(points.size());
        for (AirspaceCheckPostVm point : points) {
            results.add(point == null || point.lat() == null || point.lon() == null
                    ? null : checkPoint(point.lat(), point.lon(), point.alt()));
        }
        return results;
    }

    Boolean checkPointSafe(double lat, double lon, double alt);

    Boolean checkPathOrPointSafe(double startLat, double startLon, double endLat, double endLon, double alt);

    default DegradedData<Optional<AirspaceCheckResponseVm>> fetchCheckPoint(double lat, double lon, Double alt) {
        return DegradedData.live(Optional.ofNullable(checkPoint(lat, lon, alt)));
    }
}
