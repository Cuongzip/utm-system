package com.utm.emergency.infrastructure.client;

import com.utm.emergency.infrastructure.config.ServiceUrlConfig;
import com.utm.emergency.api.viewmodel.client.TelemetryStreamVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class TelemetryClientServiceImpl implements TelemetryClientService {

    private static final ParameterizedTypeReference<List<TelemetryStreamVm>> TELEMETRY_LIST_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<TelemetryStreamVm> getLatestByDroneId(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        try {
            var url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/drone/" + droneId.trim() + "/latest";
            TelemetryStreamVm vm = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(TelemetryStreamVm.class);
            return Optional.ofNullable(vm);
        } catch (Exception e) {
            log.debug("Unable to fetch latest telemetry for drone {}: {}", droneId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public List<TelemetryStreamVm> getFlightHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        if (flightId == null || flightId.isBlank()) {
            return List.of();
        }
        try {
            UriComponentsBuilder builder = UriComponentsBuilder
                    .fromUriString(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/{flightId}");
            if (from != null) {
                builder.queryParam("from", from.toInstant().toString());
            }
            if (to != null) {
                builder.queryParam("to", to.toInstant().toString());
            }
            URI uri = builder.buildAndExpand(flightId.trim()).encode().toUri();
            List<TelemetryStreamVm> history = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(TELEMETRY_LIST_TYPE);
            return history != null ? history : List.of();
        } catch (Exception e) {
            log.debug("Unable to fetch flight telemetry history for flight {}: {}", flightId, e.getMessage());
            return List.of();
        }
    }

    @Override
    public List<TelemetryStreamVm> getDroneHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        if (droneId == null || droneId.isBlank()) {
            return List.of();
        }
        try {
            UriComponentsBuilder builder = UriComponentsBuilder
                    .fromUriString(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/drone/{droneId}");
            if (from != null) {
                builder.queryParam("from", from.toInstant().toString());
            }
            if (to != null) {
                builder.queryParam("to", to.toInstant().toString());
            }
            URI uri = builder.buildAndExpand(droneId.trim()).encode().toUri();
            List<TelemetryStreamVm> history = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(TELEMETRY_LIST_TYPE);
            return history != null ? history : List.of();
        } catch (Exception e) {
            log.debug("Unable to fetch drone telemetry history for drone {}: {}", droneId, e.getMessage());
            return List.of();
        }
    }
}
