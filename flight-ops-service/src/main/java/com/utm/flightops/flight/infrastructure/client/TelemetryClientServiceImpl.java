package com.utm.flightops.flight.infrastructure.client;

import com.utm.flightops.flight.infrastructure.config.FlightServiceUrlConfig;
import com.utm.flightops.flight.api.viewmodel.client.ActiveTelemetryClientVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service("flightTelemetryClientService")
@RequiredArgsConstructor
@Slf4j
public class TelemetryClientServiceImpl implements TelemetryClientService {

    private final RestClient restClient;
    private final FlightServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<TelemetryBriefVm> getLatestFlightTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Optional.empty();
        }

        try {
            TelemetryBriefVm record = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/{flightId}/latest",
                            flightId.trim())
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                    })
                    .body(TelemetryBriefVm.class);
            return (record != null && record.latitude() != null) ? Optional.of(record) : Optional.empty();
        } catch (Exception ex) {
            log.debug("Telemetry not found or unavailable for flight '{}': {}", flightId, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<TelemetryBriefVm> getLatestDroneTelemetry(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }

        try {
            TelemetryBriefVm record = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/drone/{droneId}/latest",
                            droneId.trim())
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                    })
                    .body(TelemetryBriefVm.class);
            return (record != null && record.latitude() != null && record.longitude() != null)
                    ? Optional.of(record)
                    : Optional.empty();
        } catch (Exception ex) {
            log.debug("Drone telemetry not found or unavailable for drone '{}': {}", droneId, ex.getMessage());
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
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                    })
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
                            item.verticalSpeed(),
                            item.altitudeAgl(),
                            item.source(),
                            item.operationalStatus(),
                            item.horizontalAccuracy(),
                            item.verticalAccuracy(),
                            item.speedAccuracy(),
                            item.heightReference(),
                            item.timestampAccuracyS()));
                }
            }
            return byFlight;
        } catch (Exception ex) {
            log.debug("Failed to batch-fetch active telemetry at '{}': {}", endpoint, ex.getMessage());
            return Collections.emptyMap();
        }
    }

    @Override
    public List<TelemetryBriefVm> getFlightTrack(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return Collections.emptyList();
        }

        try {
            List<TelemetryBriefVm> track = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/{flightId}",
                            flightId.trim())
                    .retrieve()
                    .onStatus(HttpStatusCode::is4xxClientError, (req, res) -> {
                    })
                    .body(new ParameterizedTypeReference<>() {
                    });
            return track != null ? track : Collections.emptyList();
        } catch (Exception ex) {
            log.debug("Telemetry track unavailable for flight '{}': {}", flightId, ex.getMessage());
            return Collections.emptyList();
        }
    }
}


