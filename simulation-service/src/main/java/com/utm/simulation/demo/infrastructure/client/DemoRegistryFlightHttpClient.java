package com.utm.simulation.demo.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.simulation.demo.api.viewmodel.client.DroneClientVm;
import com.utm.simulation.demo.api.viewmodel.client.DroneListClientVm;
import com.utm.simulation.demo.api.viewmodel.client.FlightClientVm;
import com.utm.simulation.demo.api.viewmodel.client.FlightListClientVm;
import com.utm.simulation.demo.api.viewmodel.client.HubClientVm;
import com.utm.simulation.demo.api.viewmodel.client.HubListClientVm;
import com.utm.simulation.demo.infrastructure.config.DemoServiceUrlConfig;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Component
public class DemoRegistryFlightHttpClient {

    private final RestClient restClient;
    private final DemoServiceUrlConfig serviceUrlConfig;
    private final DemoDegradationTracker degradationTracker;

    public DemoRegistryFlightHttpClient(
            RestClient restClient,
            DemoServiceUrlConfig serviceUrlConfig,
            DemoDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker;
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
            if (DemoDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("flight", "getFlightById", ex);
            return DegradedData.unavailable("flight");
        }
    }

    public DegradedData<List<FlightClientVm>> fetchAllFlights() {
        try {
            FlightListClientVm res = restClient.get()
                    .uri(serviceUrlConfig.getFlightUrl() + "/api/v1/flights?limit=100")
                    .retrieve()
                    .body(FlightListClientVm.class);
            List<FlightClientVm> items = res != null && res.items() != null ? res.items() : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight", "getFlights", ex);
            return DegradedData.unavailable("flight");
        }
    }
}
