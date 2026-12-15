package com.utm.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.emergency.infrastructure.config.ServiceUrlConfig;
import com.utm.emergency.api.viewmodel.client.FlightSummaryVm;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class FlightClientServiceImpl implements FlightClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;
    private final EmergencyUpstreamDegradationTracker degradationTracker;

    @Override
    public DegradedData<Optional<FlightSummaryVm>> fetchFlightById(String flightId) {
        if (flightId == null || flightId.isBlank()) return DegradedData.live(Optional.empty());
        try {
            var url = serviceUrlConfig.getFlightUrl() + "/api/v1/flights/" + flightId;
            FlightSummaryVm vm = restClient.get()
                    .uri(url)
                    .retrieve()
                    .body(FlightSummaryVm.class);
            return DegradedData.live(Optional.ofNullable(vm));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception e) {
            if (EmergencyUpstreamDegradationTracker.isNotFound(e)) {
                return DegradedData.live(Optional.empty());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure("flight", "getFlightById", e);
            }
            return DegradedData.unavailable("flight");
        }
    }

    @Override
    public Optional<FlightSummaryVm> getFlightById(String flightId) {
        DegradedData<Optional<FlightSummaryVm>> res = fetchFlightById(flightId);
        return res.isAvailable() ? res.data() : Optional.empty();
    }
}
