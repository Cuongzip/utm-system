package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.api.viewmodel.client.HubLocationVm;

import java.util.List;
import java.util.Optional;

public interface HubClientService {
    Optional<HubLocationVm> getHubById(String hubId);
    List<HubLocationVm> getActiveHubs();

    default DegradedData<Optional<HubLocationVm>> fetchHubById(String hubId) {
        return DegradedData.live(getHubById(hubId));
    }

    default DegradedData<List<HubLocationVm>> fetchActiveHubs() {
        List<HubLocationVm> hubs = getActiveHubs();
        return DegradedData.live(hubs != null ? hubs : List.of());
    }
}