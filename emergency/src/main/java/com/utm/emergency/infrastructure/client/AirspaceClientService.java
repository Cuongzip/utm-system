package com.utm.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;

import java.util.Optional;

public interface AirspaceClientService {

    Optional<AirspaceCheckPathResponseVm> checkPath(AirspaceCheckPathRequestVm request);

    default DegradedData<Optional<AirspaceCheckPathResponseVm>> checkPathWithStatus(AirspaceCheckPathRequestVm request) {
        return DegradedData.live(checkPath(request));
    }
}
