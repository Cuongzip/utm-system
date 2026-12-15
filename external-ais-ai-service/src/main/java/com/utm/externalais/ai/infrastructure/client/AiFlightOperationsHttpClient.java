package com.utm.externalais.ai.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.externalais.ai.api.viewmodel.client.DroneClientVm;
import com.utm.externalais.ai.api.viewmodel.client.DroneListClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightListClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubListClientVm;
import com.utm.externalais.ai.api.viewmodel.client.TelemetryClientVm;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class AiFlightOperationsHttpClient {

    private final RestClient restClient;
    private final AiServiceUrlConfig serviceUrlConfig;
    private final UpstreamDegradationTracker degradationTracker;

    public AiFlightOperationsHttpClient(
            RestClient restClient,
            AiServiceUrlConfig serviceUrlConfig,
            UpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker;
    }

    public DegradedData<Optional<FlightClientVm>> fetchFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            FlightClientVm body = restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights/{id}", flightId.trim())
                    .retrieve()
                    .body(FlightClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (UpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("flight", "getFlightById", ex);
            return DegradedData.unavailable("flight");
        }
    }

    public DegradedData<List<FlightClientVm>> fetchFlights(String status, String hubId) {
        try {
            StringBuilder uri = new StringBuilder(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=100");
            if (status != null && !status.isBlank()) {
                uri.append("&status=").append(status.trim());
            }
            if (hubId != null && !hubId.isBlank()) {
                uri.append("&hubId=").append(hubId.trim());
            }
            FlightListClientVm res = restClient.get().uri(uri.toString()).retrieve().body(FlightListClientVm.class);
            List<FlightClientVm> items = res != null && res.items() != null ? res.items() : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight", "getFlights", ex);
            return DegradedData.unavailable("flight");
        }
    }

    public DegradedData<Optional<HubClientVm>> fetchHubById(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            HubClientVm body = restClient.get()
                    .uri(serviceUrlConfig.getHubUrl() + "/api/v1/hubs/{id}", hubId.trim())
                    .retrieve()
                    .body(HubClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (UpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("hub", "getHubById", ex);
            return DegradedData.unavailable("hub");
        }
    }

    public DegradedData<List<HubClientVm>> fetchAllHubs() {
        try {
            HubListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getHubUrl() + "/api/v1/hubs?limit=0")
                    .retrieve()
                    .body(HubListClientVm.class);
            List<HubClientVm> items = res != null && res.items() != null ? res.items() : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("hub", "getAllHubs", ex);
            return DegradedData.unavailable("hub");
        }
    }

    public DegradedData<List<DroneClientVm>> fetchAllDrones() {
        try {
            DroneListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getDroneUrl() + "/api/v1/drones?limit=0")
                    .retrieve()
                    .body(DroneListClientVm.class);
            List<DroneClientVm> items = res != null && res.items() != null ? res.items() : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("drone", "getAllDrones", ex);
            return DegradedData.unavailable("drone");
        }
    }

    public DegradedData<Optional<TelemetryClientVm>> fetchLatestTelemetryByFlight(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            TelemetryClientVm body = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/flight/{id}/latest", flightId.trim())
                    .retrieve()
                    .body(TelemetryClientVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (UpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("telemetry", "getLatestTelemetryByFlight", ex);
            return DegradedData.unavailable("telemetry");
        }
    }

    public DegradedData<List<TelemetryClientVm>> fetchActiveTelemetry() {
        try {
            List<TelemetryClientVm> res = restClient.get()
                    .uri(serviceUrlConfig.getTelemetryUrl() + "/api/v1/telemetry/active")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return DegradedData.live(res != null ? res : Collections.emptyList());
        } catch (Exception ex) {
            degradationTracker.recordFailure("telemetry", "getActiveTelemetry", ex);
            return DegradedData.unavailable("telemetry");
        }
    }

    public DegradedData<Map<String, Object>> fetchFleetOverview() {
        try {
            Map<String, Object> map = restClient.get()
                    .uri(serviceUrlConfig.getFleetUrl() + "/api/v1/fleet/overview")
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            return map != null ? DegradedData.live(map) : DegradedData.unavailable("fleet");
        } catch (Exception ex) {
            degradationTracker.recordFailure("fleet", "getFleetOverview", ex);
            return DegradedData.unavailable("fleet");
        }
    }
}
