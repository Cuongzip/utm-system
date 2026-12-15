package com.utm.externalais.ai.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.externalais.ai.api.viewmodel.client.ConflictClientVm;
import com.utm.externalais.ai.api.viewmodel.client.EmergencyIncidentClientVm;
import com.utm.externalais.ai.api.viewmodel.client.EmergencyPageClientVm;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Component
public class AiSafetyReadHttpClient {

    private final RestClient restClient;
    private final AiServiceUrlConfig serviceUrlConfig;
    private final UpstreamDegradationTracker degradationTracker;

    public AiSafetyReadHttpClient(
            RestClient restClient,
            AiServiceUrlConfig serviceUrlConfig,
            UpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker;
    }

    public DegradedData<List<ConflictClientVm>> fetchActiveConflicts() {
        try {
            List<ConflictClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getConflictUrl() + "/api/v1/conflicts/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return DegradedData.live(res != null ? res : Collections.emptyList());
        } catch (Exception ex) {
            degradationTracker.recordFailure("conflict", "getActiveConflicts", ex);
            return DegradedData.unavailable("conflict");
        }
    }

    public DegradedData<List<EmergencyIncidentClientVm>> fetchEmergencyIncidents(boolean activeOnly) {
        try {
            if (activeOnly) {
                List<EmergencyIncidentClientVm> list = restClient.get()
                        .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents/active")
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {
                        });
                return DegradedData.live(list != null ? list : Collections.emptyList());
            }
            EmergencyPageClientVm page = restClient.get()
                    .uri(serviceUrlConfig.getEmergencyUrl() + "/api/v1/emergency/incidents?limit=25")
                    .retrieve()
                    .body(EmergencyPageClientVm.class);
            List<EmergencyIncidentClientVm> items = page != null && page.items() != null
                    ? page.items()
                    : new ArrayList<>();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("emergency", "getEmergencyIncidents", ex);
            return DegradedData.unavailable("emergency");
        }
    }
}
