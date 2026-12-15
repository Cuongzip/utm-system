package com.utm.telemetrygw.connectivity.infrastructure.client;

import com.utm.telemetrygw.connectivity.api.viewmodel.client.HubBriefVm;

import java.util.Optional;

public interface HubClientService {
    Optional<HubBriefVm> getHubById(String hubId);
}
