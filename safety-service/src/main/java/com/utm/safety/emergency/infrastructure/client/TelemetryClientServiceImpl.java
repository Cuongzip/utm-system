package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.infrastructure.config.EmergencyServiceUrlConfig;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import lombok.RequiredArgsConstructor;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TelemetryClientServiceImpl implements TelemetryClientService {

    private static final ParameterizedTypeReference<List<TelemetryStreamVm>> TELEMETRY_LIST_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient restClient;
    private final EmergencyServiceUrlConfig serviceUrlConfig;
    private final EmergencyUpstreamDegradationTracker degradationTracker;

    @Override
    public DegradedData<Optional<TelemetryStreamVm>> fetchLatestByDroneId(String droneId) {
        if (droneId == null || droneId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            var url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/drone/" + droneId.trim() + "/latest";
            TelemetryStreamVm vm = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(TelemetryStreamVm.class);
            return DegradedData.live(Optional.ofNullable(vm));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception e) {
            if (EmergencyUpstreamDegradationTracker.isNotFound(e)) {
                return DegradedData.live(Optional.empty());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure("telemetry", "getLatestByDroneId", e);
            }
            return DegradedData.unavailable("telemetry");
        }
    }

    @Override
    public Optional<TelemetryStreamVm> getLatestByDroneId(String droneId) {
        DegradedData<Optional<TelemetryStreamVm>> res = fetchLatestByDroneId(droneId);
        return res.isAvailable() ? res.data() : Optional.empty();
    }

    @Override
    public DegradedData<List<TelemetryStreamVm>> fetchFlightHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        return fetchHistory(flightId, "/api/v1/telemetry/flight/{id}", "getFlightHistory", from, to);
    }

    @Override
    public List<TelemetryStreamVm> getFlightHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        DegradedData<List<TelemetryStreamVm>> res = fetchFlightHistory(flightId, from, to);
        return res.isAvailable() ? res.data() : List.of();
    }

    @Override
    public DegradedData<List<TelemetryStreamVm>> fetchDroneHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        return fetchHistory(droneId, "/api/v1/telemetry/drone/{id}", "getDroneHistory", from, to);
    }

    @Override
    public List<TelemetryStreamVm> getDroneHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        DegradedData<List<TelemetryStreamVm>> res = fetchDroneHistory(droneId, from, to);
        return res.isAvailable() ? res.data() : List.of();
    }

    private DegradedData<List<TelemetryStreamVm>> fetchHistory(
            String id, String pathTemplate, String operation, ZonedDateTime from, ZonedDateTime to) {
        if (id == null || id.isBlank()) {
            return DegradedData.live(List.of());
        }
        try {
            UriComponentsBuilder builder = UriComponentsBuilder
                    .fromUriString(serviceUrlConfig.getTelemetryUrl() + pathTemplate);
            if (from != null) {
                builder.queryParam("from", from.toInstant().toString());
            }
            if (to != null) {
                builder.queryParam("to", to.toInstant().toString());
            }
            URI uri = builder.buildAndExpand(id.trim()).encode().toUri();
            List<TelemetryStreamVm> history = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(TELEMETRY_LIST_TYPE);
            return DegradedData.live(history != null ? history : List.of());
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(List.of());
        } catch (Exception e) {
            if (EmergencyUpstreamDegradationTracker.isNotFound(e)) {
                return DegradedData.live(List.of());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure("telemetry", operation, e);
            }
            return DegradedData.unavailable("telemetry");
        }
    }
}
