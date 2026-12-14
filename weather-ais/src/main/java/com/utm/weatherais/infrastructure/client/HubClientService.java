package com.utm.weatherais.infrastructure.client;

import com.utm.weatherais.api.viewmodel.client.HubBriefVm;

import java.util.List;
import java.util.Optional;

public interface HubClientService {

    Optional<HubBriefVm> getHubById(String hubId);

    List<HubBriefVm> getAllActiveHubs();
}
