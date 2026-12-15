package com.utm.flightops.mission.infrastructure.client;

import com.utm.flightops.mission.infrastructure.config.MissionServiceUrlConfig;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubListClientVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service("missionHubClientService")
@RequiredArgsConstructor
@Slf4j
public class HubClientServiceImpl implements HubClientService {

    private final RestClient restClient;
    private final MissionServiceUrlConfig serviceUrlConfig;

    @Override
    public boolean checkHubExists(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return false;
        }

        String hubUrl = serviceUrlConfig.getHubUrl();
        try {
            return Boolean.TRUE.equals(restClient.get()
                    .uri(hubUrl + "/api/v1/hubs/{id}", hubId.trim())
                    .retrieve()
                    .toBodilessEntity()
                    .getStatusCode()
                    .is2xxSuccessful());
        } catch (RestClientResponseException e) {
            log.warn("Hub {} verification returned status {}", hubId, e.getStatusCode());
            return false;
        } catch (Exception e) {
            log.error("Failed to verify hub ID {} at {}: {}", hubId, hubUrl, e.getMessage());
            return false;
        }
    }

    @Override
    public Optional<HubBriefVm> getHubById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }

        String hubUrl = serviceUrlConfig.getHubUrl();
        try {
            HubBriefVm hub = restClient.get()
                    .uri(hubUrl + "/api/v1/hubs/{id}", hubId.trim())
                    .retrieve()
                    .body(HubBriefVm.class);
            return Optional.ofNullable(hub);
        } catch (Exception e) {
            log.error("Failed to fetch hub ID {} at {}: {}", hubId, hubUrl, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Map<String, HubBriefVm> getHubsByIds(Collection<String> hubIds) {
        if (hubIds == null || hubIds.isEmpty()) {
            return Collections.emptyMap();
        }

        Set<String> requestedIds = new HashSet<>();
        for (String id : hubIds) {
            if (id != null && !id.isBlank()) {
                requestedIds.add(id.trim());
            }
        }
        if (requestedIds.isEmpty()) {
            return Collections.emptyMap();
        }

        if (requestedIds.size() == 1) {
            String singleId = requestedIds.iterator().next();
            return getHubById(singleId)
                    .map(hub -> Map.of(singleId, hub))
                    .orElseGet(Collections::emptyMap);
        }

        String hubUrl = serviceUrlConfig.getHubUrl();
        try {
            HubListClientVm list = restClient.get()
                    .uri(hubUrl + "/api/v1/hubs?limit=0")
                    .retrieve()
                    .body(HubListClientVm.class);
            if (list != null && list.items() != null) {
                Map<String, HubBriefVm> result = new HashMap<>();
                for (HubBriefVm hub : list.items()) {
                    if (hub != null && hub.id() != null && requestedIds.contains(hub.id())) {
                        result.put(hub.id(), hub);
                    }
                }
                return result;
            }
        } catch (Exception e) {
            log.warn("Bulk hub fetch failed at {}, falling back to individual lookups: {}", hubUrl, e.getMessage());
        }

        Map<String, HubBriefVm> fallback = new HashMap<>();
        for (String id : requestedIds) {
            getHubById(id).ifPresent(hub -> fallback.put(id, hub));
        }
        return fallback;
    }

    @Override
    public List<HubBriefVm> getAllHubs() {
        String hubUrl = serviceUrlConfig.getHubUrl();
        try {
            HubListClientVm list = restClient.get()
                    .uri(hubUrl + "/api/v1/hubs?limit=0")
                    .retrieve()
                    .body(HubListClientVm.class);
            return list != null && list.items() != null ? list.items() : Collections.emptyList();
        } catch (Exception e) {
            log.warn("Failed to list all hubs from {}: {}", hubUrl, e.getMessage());
            return Collections.emptyList();
        }
    }

    @Override
    public List<HubBriefVm> getActiveHubs() {
        String hubUrl = serviceUrlConfig.getHubUrl();
        try {
            HubListClientVm list = restClient.get()
                    .uri(hubUrl + "/api/v1/hubs?status=ACTIVE&limit=0")
                    .retrieve()
                    .body(HubListClientVm.class);
            return list != null && list.items() != null ? list.items() : Collections.emptyList();
        } catch (Exception e) {
            log.warn("Failed to list active hubs from {}: {}", hubUrl, e.getMessage());
            return Collections.emptyList();
        }
    }
}
