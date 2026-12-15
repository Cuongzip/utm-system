package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.infrastructure.config.EmergencyServiceUrlConfig;
import com.utm.safety.emergency.api.viewmodel.client.HubListClientVm;
import com.utm.safety.emergency.api.viewmodel.client.HubLocationVm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class HubClientServiceImpl implements HubClientService {

    private final RestClient restClient;
    private final EmergencyServiceUrlConfig serviceUrlConfig;
    private final EmergencyUpstreamDegradationTracker degradationTracker;

    @Override
    public DegradedData<Optional<HubLocationVm>> fetchHubById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            var url = serviceUrlConfig.getHubUrl() + "/api/v1/hubs/" + hubId.trim();
            HubLocationVm vm = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(HubLocationVm.class);
            return DegradedData.live(Optional.ofNullable(vm));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception e) {
            if (EmergencyUpstreamDegradationTracker.isNotFound(e)) {
                return DegradedData.live(Optional.empty());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure("hub", "getHubById", e);
            }
            return DegradedData.unavailable("hub");
        }
    }

    @Override
    public Optional<HubLocationVm> getHubById(String hubId) {
        DegradedData<Optional<HubLocationVm>> res = fetchHubById(hubId);
        return res.isAvailable() ? res.data() : Optional.empty();
    }

    @Override
    public DegradedData<List<HubLocationVm>> fetchActiveHubs() {
        try {
            var url = serviceUrlConfig.getHubUrl() + "/api/v1/hubs?status=ACTIVE&limit=0";
            HubListClientVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(HubListClientVm.class);
            List<HubLocationVm> items = response != null && response.items() != null
                    ? response.items()
                    : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception e) {
            if (degradationTracker != null) {
                degradationTracker.recordFailure("hub", "getActiveHubs", e);
            }
            return DegradedData.unavailable("hub");
        }
    }

    @Override
    public List<HubLocationVm> getActiveHubs() {
        DegradedData<List<HubLocationVm>> res = fetchActiveHubs();
        return res.isAvailable() ? res.data() : Collections.emptyList();
    }
}
