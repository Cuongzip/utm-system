package com.utm.flight.infrastructure.client;

import com.utm.flight.infrastructure.config.ServiceUrlConfig;
import com.utm.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flight.api.viewmodel.client.HubListClientVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class HubClientServiceImpl implements HubClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    @Override
    public boolean checkHubExists(String hubId) {
        return getHubById(hubId).isPresent();
    }

    @Override
    public Optional<HubBriefVm> getHubById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }

        String endpoint = serviceUrlConfig.getHubUrl() + "/api/v1/hubs/{id}";
        try {
            HubBriefVm hub = restClient.get()
                    .uri(endpoint, hubId.trim())
                    .retrieve()
                    .body(HubBriefVm.class);
            return Optional.ofNullable(hub);
        } catch (Exception e) {
            log.error("Failed to fetch hub ID {} at url {}: {}", hubId, endpoint, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<HubBriefVm> getActiveHubs() {
        String endpoint = serviceUrlConfig.getHubUrl() + "/api/v1/hubs?status=ACTIVE&limit=0";
        try {
            HubListClientVm response = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(HubListClientVm.class);
            return response != null && response.items() != null ? response.items() : List.of();
        } catch (Exception e) {
            log.warn("Failed to fetch active hubs from url {}: {}", endpoint, e.getMessage());
            return List.of();
        }
    }
}


