package com.utm.hub.service.client;

import com.utm.hub.config.ServiceUrlConfig;
import com.utm.hub.viewmodel.client.FlightListClientVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
@Slf4j
public class FlightClientServiceImpl implements FlightClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    private static final String ACTIVE_FLIGHT_STATUSES = "authorized,active,diverted,emergency_landing";

    @Override
    public boolean hasActiveFlightsAtHub(String hubId) {
        return countActiveFlightsAtHub(hubId) > 0;
    }

    @Override
    public int countActiveFlightsAtHub(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return 0;
        }

        String flightUrl = serviceUrlConfig.getFlightUrl();
        String trimmedHubId = hubId.trim();
        try {
            FlightListClientVm response = restClient.get()
                    .uri(flightUrl + "/api/v1/flights?status={status}&hubId={hubId}&limit=1",
                            ACTIVE_FLIGHT_STATUSES, trimmedHubId)
                    .retrieve()
                    .body(FlightListClientVm.class);
            return response != null && response.total() > 0
                    ? (int) Math.min(response.total(), Integer.MAX_VALUE)
                    : 0;
        } catch (Exception e) {
            log.warn("Failed to check active flights for hub {} at {}: {}", hubId, flightUrl, e.getMessage());
            return 0;
        }
    }
}