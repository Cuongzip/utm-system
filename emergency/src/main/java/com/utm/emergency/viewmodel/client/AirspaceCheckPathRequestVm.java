package com.utm.emergency.viewmodel.client;

import java.util.List;

public record AirspaceCheckPathRequestVm(
        List<AirspaceCheckPointClientVm> points,
        Double spacingM
) {
}
