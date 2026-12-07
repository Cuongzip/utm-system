package com.utm.emergency.service.client;

import com.utm.emergency.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.emergency.viewmodel.client.AirspaceCheckPathResponseVm;

import java.util.Optional;

public interface AirspaceClientService {

    Optional<AirspaceCheckPathResponseVm> checkPath(AirspaceCheckPathRequestVm request);
}
