package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import com.utm.contracts.common.DegradedData;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class ConflictTelemetryClientImpl implements ConflictTelemetryClient {

    private final RestClient restClient;
    private final ConflictServiceUrlConfig serviceUrlConfig;
    private final ConflictUpstreamDegradationTracker degradationTracker;

    public ConflictTelemetryClientImpl(
            RestClient restClient,
            ConflictServiceUrlConfig serviceUrlConfig,
            ConflictUpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker != null ? degradationTracker : ConflictUpstreamDegradationTracker.noop();
    }

    @Override
    public DegradedData<Map<String, TelemetryBriefVm>> fetchActiveTelemetryByFlight() {
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active";
            List<TelemetryBriefVm> activeList = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (activeList == null || activeList.isEmpty()) {
                return DegradedData.live(Collections.emptyMap());
            }
            Map<String, TelemetryBriefVm> byFlight = new LinkedHashMap<>();
            for (TelemetryBriefVm t : activeList) {
                if (t != null && t.flightId() != null && !t.flightId().isBlank()) {
                    byFlight.putIfAbsent(t.flightId().trim(), t);
                }
            }
            return DegradedData.live(byFlight);
        } catch (Exception ex) {
            degradationTracker.recordFailure("telemetry", "getActiveTelemetry", ex);
            return DegradedData.unavailable("telemetry");
        }
    }

    @Override
    public Map<String, TelemetryBriefVm> getActiveTelemetryByFlight() {
        DegradedData<Map<String, TelemetryBriefVm>> res = fetchActiveTelemetryByFlight();
        return res.isAvailable() ? res.data() : Collections.emptyMap();
    }

    @Override
    public DegradedData<Optional<TelemetryBriefVm>> fetchLatestTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            String url = serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/" + flightId + "/latest";
            TelemetryBriefVm body = restClient.get().uri(url).retrieve().body(TelemetryBriefVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (ConflictUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("telemetry", "getLatestTelemetry", ex);
            return DegradedData.unavailable("telemetry");
        }
    }

    @Override
    public TelemetryBriefVm getLatestTelemetry(String flightId) {
        DegradedData<Optional<TelemetryBriefVm>> res = fetchLatestTelemetry(flightId);
        return res.isAvailable() ? res.data().orElse(null) : null;
    }
}
