package com.utm.emergency.infrastructure.client;

import com.utm.emergency.api.viewmodel.client.HubLocationVm;

import java.util.List;
import java.util.Optional;

public interface HubClientService {
    Optional<HubLocationVm> getHubById(String hubId);
    List<HubLocationVm> getActiveHubs();
}