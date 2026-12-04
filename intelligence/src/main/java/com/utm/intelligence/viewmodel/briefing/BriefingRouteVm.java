package com.utm.intelligence.viewmodel.briefing;

import com.utm.intelligence.viewmodel.client.RoutePointVm;

import java.util.List;

public record BriefingRouteVm(
        String departureHub,
        String arrivalHub,
        List<RoutePointVm> points,
        double altitudeM
) {
}
