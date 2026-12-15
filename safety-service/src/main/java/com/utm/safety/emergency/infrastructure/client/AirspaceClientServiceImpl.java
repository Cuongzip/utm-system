package com.utm.safety.emergency.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.infrastructure.config.EmergencyServiceUrlConfig;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AirspaceClientServiceImpl implements AirspaceClientService {

    private final RestClient restClient;
    private final EmergencyServiceUrlConfig serviceUrlConfig;
    private final EmergencyUpstreamDegradationTracker degradationTracker;

    @Override
    public DegradedData<Optional<AirspaceCheckPathResponseVm>> checkPathWithStatus(AirspaceCheckPathRequestVm request) {
        if (request == null || request.points() == null || request.points().size() < 2) {
            return DegradedData.live(Optional.empty());
        }
        try {
            var url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path";
            AirspaceCheckPathResponseVm response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AirspaceCheckPathResponseVm.class);
            return DegradedData.live(Optional.ofNullable(response));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (EmergencyUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure("airspace", "checkPath", ex);
            }
            return DegradedData.unavailable("airspace");
        }
    }

    @Override
    public Optional<AirspaceCheckPathResponseVm> checkPath(AirspaceCheckPathRequestVm request) {
        DegradedData<Optional<AirspaceCheckPathResponseVm>> res = checkPathWithStatus(request);
        return res.isAvailable() ? res.data() : Optional.empty();
    }
}
