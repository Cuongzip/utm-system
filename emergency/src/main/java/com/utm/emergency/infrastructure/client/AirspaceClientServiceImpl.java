package com.utm.emergency.infrastructure.client;

import com.utm.emergency.infrastructure.config.ServiceUrlConfig;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class AirspaceClientServiceImpl implements AirspaceClientService {

    private final RestClient restClient;
    private final ServiceUrlConfig serviceUrlConfig;

    @Override
    public Optional<AirspaceCheckPathResponseVm> checkPath(AirspaceCheckPathRequestVm request) {
        if (request == null || request.points() == null || request.points().size() < 2) {
            return Optional.empty();
        }
        try {
            var url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path";
            AirspaceCheckPathResponseVm response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AirspaceCheckPathResponseVm.class);
            return Optional.ofNullable(response);
        } catch (Exception ex) {
            log.warn("Failed to verify diversion path with Airspace Service: {}", ex.getMessage());
            return Optional.empty();
        }
    }
}
