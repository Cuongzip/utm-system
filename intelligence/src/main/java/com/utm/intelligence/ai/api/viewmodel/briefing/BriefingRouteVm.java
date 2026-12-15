package com.utm.intelligence.ai.api.viewmodel.briefing;

import com.utm.intelligence.shared.model.RoutePointVm;

import java.util.List;

public record BriefingRouteVm(
        String departureHub,
        String arrivalHub,
        List<RoutePointVm> points,
        double altitudeM
) {
}
