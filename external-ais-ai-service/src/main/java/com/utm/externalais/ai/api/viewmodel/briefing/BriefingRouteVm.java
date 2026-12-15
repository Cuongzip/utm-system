package com.utm.externalais.ai.api.viewmodel.briefing;

import com.utm.externalais.ai.api.viewmodel.client.RoutePointVm;

import java.util.List;

public record BriefingRouteVm(
        String departureHub,
        String arrivalHub,
        List<RoutePointVm> points,
        double altitudeM
) {
}
