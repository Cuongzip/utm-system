package com.utm.externalais.weather.infrastructure.client;

import com.utm.externalais.weather.api.viewmodel.client.HubBriefVm;
import com.utm.externalais.weather.api.viewmodel.client.HubListClientVm;
import com.utm.externalais.weather.infrastructure.config.WeatherServiceUrlConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class HubClientServiceImpl implements HubClientService {

    private final RestClient restClient;
    private final WeatherServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<HubBriefVm> getHubById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        try {
            HubBriefVm hub = restClient.get()
                    .uri(serviceUrlConfig.getHubUrl() + "/api/v1/hubs/{id}", hubId)
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                    })
                    .body(HubBriefVm.class);
            if (hub == null || hub.id() == null) {
                return Optional.empty();
            }
            return Optional.of(hub);
        } catch (Exception ex) {
            log.warn("Failed to fetch hub {} from hub service: {}", hubId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<HubBriefVm> getAllActiveHubs() {
        try {
            HubListClientVm response = restClient.get()
                    .uri(serviceUrlConfig.getHubUrl() + "/api/v1/hubs?status=active&limit=0")
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                    })
                    .body(HubListClientVm.class);
            if (response == null || response.items() == null) {
                return List.of();
            }
            return response.items();
        } catch (Exception ex) {
            log.warn("Failed to list active hubs from hub service: {}", ex.getMessage());
            return List.of();
        }
    }
}
