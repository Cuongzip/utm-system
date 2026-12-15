package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.conflict.api.viewmodel.client.FlightListBriefVm;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.List;

@Component
@Slf4j
public class ConflictFlightClientImpl implements ConflictFlightClient {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    public ConflictFlightClientImpl(RestClient restClient, ServiceUrlConfig serviceUrlConfig) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
    }

    @Override
    public FlightBriefVm getFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return null;
        }
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/" + flightId;
            return restClient.get().uri(url).retrieve().body(FlightBriefVm.class);
        } catch (Exception ex) {
            log.warn("Could not fetch flight {} from flight service: {}", flightId, ex.getMessage());
            return null;
        }
    }

    @Override
    public List<FlightBriefVm> getActiveFlights() {
        String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=active,diverted&limit=0";
        FlightListBriefVm response = restClient.get()
                .uri(url)
                .retrieve()
                .body(FlightListBriefVm.class);
        return response != null && response.items() != null ? response.items() : Collections.emptyList();
    }

    @Override
    public List<FlightBriefVm> getNonTerminalFlights() {
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=planned,scheduled,authorized,active,diverted&limit=0";
            FlightListBriefVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightListBriefVm.class);
            return response != null && response.items() != null ? response.items() : Collections.emptyList();
        } catch (Exception ex) {
            log.warn("Failed to query scheduled/active flights for 4D deconfliction: {}", ex.getMessage());
            return Collections.emptyList();
        }
    }
}
