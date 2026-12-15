package com.utm.safety.foresight.application;

import com.utm.safety.foresight.domain.LateralBypassPlanner.AirspacePathSafetyChecker;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.safety.foresight.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.safety.foresight.api.viewmodel.client.RoutePointVm;
import com.utm.safety.foresight.application.port.ForesightInteropPort;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
@Slf4j
public class ForesightAirspaceSafetyAdapter implements AirspacePathSafetyChecker {

    private final ForesightInteropPort interopClient;

    public ForesightAirspaceSafetyAdapter(ForesightInteropPort interopClient) {
        this.interopClient = interopClient;
    }

    @Override
    public boolean isPathSafe(
            double curLat,
            double curLon,
            double altitudeM,
            List<GeoPoint> bypassWaypoints,
            GeoPoint resumePoint) {
        if (bypassWaypoints == null || bypassWaypoints.isEmpty()) {
            return true;
        }
        try {
            List<RoutePointVm> checkPts = new ArrayList<>();
            checkPts.add(new RoutePointVm(curLat, curLon, altitudeM));
            for (GeoPoint wp : bypassWaypoints) {
                checkPts.add(new RoutePointVm(wp.lat(), wp.lon(), altitudeM));
            }
            if (resumePoint != null) {
                checkPts.add(new RoutePointVm(resumePoint.lat(), resumePoint.lon(), altitudeM));
            }
            Optional<AirspaceCheckPathClientVm> res = interopClient.checkAirspacePath(checkPts);
            return res.map(AirspaceCheckPathClientVm::safe).orElse(true);
        } catch (Exception ex) {
            log.warn("Airspace check failed for bypass path ({} waypoints): {}",
                    bypassWaypoints.size(), ex.getMessage());
            return true;
        }
    }
}
