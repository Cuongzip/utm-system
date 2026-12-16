package com.utm.safety.conflict.infrastructure.client;

import com.utm.contracts.client.RegistryClient.AirspaceCheckBatchRequest;
import com.utm.contracts.client.RegistryClient.AirspaceCheckBatchResponse;
import com.utm.contracts.client.RegistryClient.AirspaceCheckPointRequest;
import com.utm.contracts.client.RegistryClient.AirspaceCheckPointResponse;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import com.utm.contracts.common.DegradedData;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
public class ConflictAirspaceClientImpl implements ConflictAirspaceClient {

    private static final int MAX_BATCH_SIZE = 500;

    private final RestClient restClient;
    private final ConflictServiceUrlConfig serviceUrlConfig;
    private final ConflictUpstreamDegradationTracker degradationTracker;

    public ConflictAirspaceClientImpl(
            RestClient restClient,
            ConflictServiceUrlConfig serviceUrlConfig,
            ConflictUpstreamDegradationTracker degradationTracker) {
        this.restClient = restClient;
        this.serviceUrlConfig = serviceUrlConfig;
        this.degradationTracker = degradationTracker != null ? degradationTracker : ConflictUpstreamDegradationTracker.noop();
    }

    @Override
    public DegradedData<Optional<AirspaceCheckResponseVm>> fetchCheckPoint(double lat, double lon, Double alt) {
        try {
            String url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check";
            AirspaceCheckResponseVm body = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AirspaceCheckPostVm(lat, lon, alt))
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
            return DegradedData.live(Optional.ofNullable(body));
        } catch (HttpClientErrorException.NotFound ex) {
            return DegradedData.live(Optional.empty());
        } catch (Exception ex) {
            if (ConflictUpstreamDegradationTracker.isNotFound(ex)) {
                return DegradedData.live(Optional.empty());
            }
            degradationTracker.recordFailure("airspace", "checkPoint", ex);
            return DegradedData.unavailable("airspace");
        }
    }

    @Override
    public AirspaceCheckResponseVm checkPoint(double lat, double lon, Double alt) {
        DegradedData<Optional<AirspaceCheckResponseVm>> res = fetchCheckPoint(lat, lon, alt);
        return res.isAvailable() ? res.data().orElse(null) : null;
    }

    @Override
    public List<AirspaceCheckResponseVm> checkPointsBatch(List<AirspaceCheckPostVm> points) {
        if (points == null || points.isEmpty()) {
            return List.of();
        }
        List<AirspaceCheckResponseVm> results = new ArrayList<>(points.size());
        String url = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-batch";
        for (int start = 0; start < points.size(); start += MAX_BATCH_SIZE) {
            List<AirspaceCheckPostVm> chunk = points.subList(start, Math.min(points.size(), start + MAX_BATCH_SIZE));
            results.addAll(postBatchChunk(url, chunk));
        }
        return results;
    }

    private List<AirspaceCheckResponseVm> postBatchChunk(String url, List<AirspaceCheckPostVm> chunk) {
        List<AirspaceCheckPointRequest> payload = new ArrayList<>(chunk.size());
        for (AirspaceCheckPostVm point : chunk) {
            payload.add(new AirspaceCheckPointRequest(point.lat(), point.lon(), point.alt()));
        }
        try {
            AirspaceCheckBatchResponse body = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AirspaceCheckBatchRequest(payload))
                    .retrieve()
                    .body(AirspaceCheckBatchResponse.class);
            if (body == null || body.results() == null || body.results().size() != chunk.size()) {
                return Collections.nCopies(chunk.size(), null);
            }
            List<AirspaceCheckResponseVm> mapped = new ArrayList<>(chunk.size());
            for (AirspaceCheckPointResponse item : body.results()) {
                mapped.add(item != null ? new AirspaceCheckResponseVm(item.safe(), item.violations()) : null);
            }
            return mapped;
        } catch (HttpClientErrorException.NotFound ex) {
            return fallbackCheckPoints(chunk);
        } catch (Exception ex) {
            if (ConflictUpstreamDegradationTracker.isNotFound(ex)) {
                return fallbackCheckPoints(chunk);
            }
            degradationTracker.recordFailure("airspace", "checkPointsBatch", ex);
            return Collections.nCopies(chunk.size(), null);
        }
    }

    private List<AirspaceCheckResponseVm> fallbackCheckPoints(List<AirspaceCheckPostVm> chunk) {
        List<AirspaceCheckResponseVm> fallback = new ArrayList<>(chunk.size());
        for (AirspaceCheckPostVm point : chunk) {
            fallback.add(checkPoint(point.lat(), point.lon(), point.alt()));
        }
        return fallback;
    }

    @Override
    public Boolean checkPointSafe(double lat, double lon, double alt) {
        AirspaceCheckResponseVm res = checkPoint(lat, lon, alt);
        return res != null ? res.safe() : null;
    }

    @Override
    public Boolean checkPathOrPointSafe(double startLat, double startLon, double endLat, double endLon, double alt) {
        try {
            String pathUrl = serviceUrlConfig.getAirspaceUrl() + "/api/v1/airspace/check-path";
            Map<String, Object> pathPayload = Map.of(
                    "points", List.of(
                            new AirspaceCheckPostVm(startLat, startLon, alt),
                            new AirspaceCheckPostVm(endLat, endLon, alt)),
                    "spacingM", 100.0);
            AirspaceCheckResponseVm pathRes = restClient.post()
                    .uri(pathUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(pathPayload)
                    .retrieve()
                    .body(AirspaceCheckResponseVm.class);
            if (pathRes != null) {
                return pathRes.safe();
            }
        } catch (HttpClientErrorException.NotFound ignored) {
            // Fall back to endpoint check when check-path endpoint is absent.
        } catch (Exception ex) {
            if (!ConflictUpstreamDegradationTracker.isNotFound(ex)) {
                degradationTracker.recordFailure("airspace", "checkPath", ex);
            }
        }
        return checkPointSafe(endLat, endLon, alt);
    }
}
