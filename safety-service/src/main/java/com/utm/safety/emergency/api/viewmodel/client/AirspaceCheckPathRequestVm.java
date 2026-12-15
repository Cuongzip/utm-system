package com.utm.safety.emergency.api.viewmodel.client;

import java.util.List;

public record AirspaceCheckPathRequestVm(
        List<AirspaceCheckPointClientVm> points,
        Double spacingM
) {
}
