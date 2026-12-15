package com.utm.flightops.mission.infrastructure.client;

import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface HubClientService {

    boolean checkHubExists(String hubId);

    Optional<HubBriefVm> getHubById(String hubId);

    Map<String, HubBriefVm> getHubsByIds(Collection<String> hubIds);

    default List<HubBriefVm> getActiveHubs() {
        return List.of();
    }

    default List<HubBriefVm> getAllHubs() {
        return List.of();
    }
}
