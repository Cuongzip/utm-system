package com.utm.emergency.infrastructure.client;

import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;

import java.util.Optional;

public interface AirspaceClientService {

    Optional<AirspaceCheckPathResponseVm> checkPath(AirspaceCheckPathRequestVm request);
}
