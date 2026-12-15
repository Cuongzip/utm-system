package com.utm.externalais.weather.infrastructure.client;

import com.utm.externalais.weather.api.viewmodel.client.HubBriefVm;

import java.util.List;
import java.util.Optional;

public interface HubClientService {

    Optional<HubBriefVm> getHubById(String hubId);

    List<HubBriefVm> getAllActiveHubs();
}
