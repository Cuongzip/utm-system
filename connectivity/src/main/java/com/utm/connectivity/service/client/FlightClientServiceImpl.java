package com.utm.connectivity.service.client;

import com.utm.connectivity.config.ServiceUrlConfig;
import com.utm.connectivity.viewmodel.client.FlightBriefVm;
import com.utm.connectivity.viewmodel.client.FlightListClientVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class FlightClientServiceImpl implements FlightClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<FlightBriefVm> findActiveFlightByDroneId(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        String trimmedDroneId = droneId.trim();
        Optional<FlightBriefVm> active = queryFlightByDroneAndStatus(trimmedDroneId, "active");
        if (active.isPresent()) {
            return active;
        }
        return queryFlightByDroneAndStatus(trimmedDroneId, "diverted");
    }

    @Override
    public Optional<FlightBriefVm> getFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }
        String targetUrl = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}";
        try {
            ResponseEntity<FlightBriefVm> response = restClient.get()
                    .uri(targetUrl, flightId.trim())
                    .retrieve()
                    .toEntity(FlightBriefVm.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null
                    && response.getBody().id() != null) {
                return Optional.of(response.getBody());
            }
            return Optional.empty();
        } catch (Exception ex) {
            log.debug("Failed to retrieve flight {} from {}: {}", flightId, targetUrl, ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<FlightBriefVm> queryFlightByDroneAndStatus(String droneId, String status) {
        String targetUrl = serviceUrlConfig.getFlightUrl()
                + "/api/v1/flights?droneId={droneId}&status={status}&limit=1";
        try {
            FlightListClientVm response = restClient.get()
                    .uri(targetUrl, droneId, status)
                    .retrieve()
                    .body(FlightListClientVm.class);
            if (response != null && response.items() != null && !response.items().isEmpty()) {
                return Optional.ofNullable(response.items().getFirst());
            }
            return Optional.empty();
        } catch (Exception ex) {
            log.debug("Failed to query {} flight for drone {}: {}", status, droneId, ex.getMessage());
            return Optional.empty();
        }
    }
}
