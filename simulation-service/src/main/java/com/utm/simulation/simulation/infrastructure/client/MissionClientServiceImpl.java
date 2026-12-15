package com.utm.simulation.simulation.infrastructure.client;

import com.utm.simulation.simulation.api.viewmodel.client.MissionSimulationVm;
import com.utm.simulation.simulation.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Service
@Slf4j
public class MissionClientServiceImpl implements MissionClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public MissionClientServiceImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public Optional<MissionSimulationVm> getMissionById(String missionId) {
        if (missionId == null || missionId.isBlank()) {
            return Optional.empty();
        }
        try {
            MissionSimulationVm vm = restClient.get()
                    .uri(serviceUrlConfig.getMissionUrl() + "/api/v1/missions/{id}", missionId.trim())
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {})
                    .body(MissionSimulationVm.class);
            return vm != null && vm.id() != null ? Optional.of(vm) : Optional.empty();
        } catch (Exception ex) {
            log.warn("Failed to fetch mission {} in simulation service: {}", missionId, ex.getMessage());
            return Optional.empty();
        }
    }
}
