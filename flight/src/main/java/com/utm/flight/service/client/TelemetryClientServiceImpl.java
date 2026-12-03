package com.utm.flight.service.client;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.flight.config.ServiceUrlConfig;
import com.utm.flight.viewmodel.client.TelemetryBriefVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class TelemetryClientServiceImpl implements TelemetryClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<TelemetryBriefVm> getLatestFlightTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }

        String endpoint = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/" + flightId.trim() + "/latest";

        try {
            TelemetryBriefVm record = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(TelemetryBriefVm.class);
            return Optional.ofNullable(record);
        } catch (Exception ex) {
            log.debug("Telemetry not found or unavailable for flight '{}': {}", flightId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Map<String, TelemetryBriefVm> getActiveTelemetryByFlight() {
        String endpoint = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active";
        try {
            List<ActiveTelemetryClientVm> snapshots = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (snapshots == null || snapshots.isEmpty()) {
                return Collections.emptyMap();
            }
            Map<String, TelemetryBriefVm> byFlight = new LinkedHashMap<>();
            for (ActiveTelemetryClientVm item : snapshots) {
                if (item != null && item.flightId() != null && !item.flightId().isBlank()) {
                    byFlight.putIfAbsent(item.flightId().trim(), new TelemetryBriefVm(
                            item.latitude(),
                            item.longitude(),
                            item.altitude(),
                            item.speed(),
                            item.heading(),
                            item.batteryPercentage(),
                            item.timestamp(),
                            item.flightMode(),
                            item.verticalSpeed()));
                }
            }
            return byFlight;
        } catch (Exception ex) {
            log.debug("Failed to batch-fetch active telemetry at '{}': {}", endpoint, ex.getMessage());
            return Collections.emptyMap();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ActiveTelemetryClientVm(
            String flightId,
            Double latitude,
            Double longitude,
            Double altitude,
            Double speed,
            Double heading,
            @JsonAlias({"batteryPercentage", "batteryLevel", "battery"})
            Double batteryPercentage,
            @JsonAlias({"timestamp", "createdOn"})
            ZonedDateTime timestamp,
            String flightMode,
            Double verticalSpeed
    ) {
    }

    @Override
    public List<TelemetryBriefVm> getFlightTrack(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Collections.emptyList();
        }

        String endpoint = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/" + flightId.trim();
        try {
            List<TelemetryBriefVm> track = restClient.get()
                    .uri(endpoint)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return track != null ? track : Collections.emptyList();
        } catch (Exception ex) {
            log.debug("Telemetry track unavailable for flight '{}': {}", flightId, ex.getMessage());
            return Collections.emptyList();
        }
    }
}


