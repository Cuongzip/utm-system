package com.utm.connectivity.infrastructure.client;

import com.utm.connectivity.api.viewmodel.client.HubBriefVm;

import java.util.Optional;

public interface HubClientService {
    Optional<HubBriefVm> getHubById(String hubId);
}
