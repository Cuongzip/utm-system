package com.utm.safety.conflict.infrastructure.client;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightListBriefVm;
import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import com.utm.contracts.common.DegradedData;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Component
public class ConflictFlightClientImpl implements ConflictFlightClient {

    private final RestClient restClient;
    private final ConflictServiceUrlConfig serviceUrlConfig;
    private final ConflictUpstreamDegradationTracker degradationTracker;

    public ConflictFlightClientImpl(
            RestClient restClient,
            ConflictServiceUrlConfig serviceUrlConfig,
            ConflictUpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker != null ? degradationTracker : ConflictUpstreamDegradationTracker.noop();
    }

    @Override
    public DegradedData<Optional<FlightBriefVm>> fetchFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/" + flightId;
            FlightBriefVm body = restClient.get().uri(url).retrieve().body(FlightBriefVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (ConflictUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("flight", "getFlightById", ex);
            return DegradedData.unavailable("flight");
        }
    }

    @Override
    public FlightBriefVm getFlightById(String flightId) {
        DegradedData<Optional<FlightBriefVm>> res = fetchFlightById(flightId);
        return res.isAvailable() ? res.data().orElse(null) : null;
    }

    @Override
    public DegradedData<List<FlightBriefVm>> fetchActiveFlights() {
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=active,diverted&limit=0";
            FlightListBriefVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightListBriefVm.class);
            List<FlightBriefVm> items = response != null && response.items() != null
                    ? response.items()
                    : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight", "getActiveFlights", ex);
            return DegradedData.unavailable("flight");
        }
    }

    @Override
    public List<FlightBriefVm> getActiveFlights() {
        DegradedData<List<FlightBriefVm>> res = fetchActiveFlights();
        return res.isAvailable() ? res.data() : Collections.emptyList();
    }

    @Override
    public DegradedData<List<FlightBriefVm>> fetchNonTerminalFlights() {
        try {
            String url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights?status=planned,scheduled,authorized,active,diverted&limit=0";
            FlightListBriefVm response = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightListBriefVm.class);
            List<FlightBriefVm> items = response != null && response.items() != null
                    ? response.items()
                    : Collections.emptyList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("flight", "getNonTerminalFlights", ex);
            return DegradedData.unavailable("flight");
        }
    }

    @Override
    public List<FlightBriefVm> getNonTerminalFlights() {
        DegradedData<List<FlightBriefVm>> res = fetchNonTerminalFlights();
        return res.isAvailable() ? res.data() : Collections.emptyList();
    }
}
