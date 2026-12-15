package com.utm.externalais.weather.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm.DagrAdvisoryVm;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm.DagrCheckPointsResponseVm;
import com.utm.externalais.weather.api.viewmodel.dagr.DagrConfigVm.DagrPointVm;
import com.utm.externalais.weather.domain.policy.AeronauticalGeoPolicy;
import com.utm.externalais.weather.infrastructure.client.UpstreamHttpExecutor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;

@Service
public class DagrServiceImpl implements DagrService {

    private static final int MAX_CONCURRENT_WMS_CALLS = 6;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final UpstreamHttpExecutor httpExecutor;
    private final AeronauticalGeoPolicy geoPolicy;
    private final String wmsUrl;
    private final String layer;

    public DagrServiceImpl(
            UpstreamHttpExecutor httpExecutor,
            AeronauticalGeoPolicy geoPolicy,
            @Value("${utm.dagr.wms-url:}") String wmsUrl,
            @Value("${utm.dagr.layer:utm:drone_zones}") String layer) {
        this.httpExecutor = httpExecutor;
        this.geoPolicy = geoPolicy != null ? geoPolicy : new AeronauticalGeoPolicy();
        this.wmsUrl = wmsUrl != null ? wmsUrl.trim() : "";
        this.layer = layer != null && !layer.isBlank() ? layer.trim() : "utm:drone_zones";
    }

    public boolean isEnabled() {
        return !wmsUrl.isBlank();
    }

    @Override
    public DagrConfigVm getConfig() {
        return new DagrConfigVm(
                isEnabled(), wmsUrl, layer, "1.3.0", "Civil Aviation Authority / OGC WMS Drone Zones");
    }

    @Override
    public Map<String, Object> getFeatureInfo(Map<String, String> queryParams) {
        if (!isEnabled()) {
            return Map.of("enabled", false, "features", List.of());
        }
        Map<String, String> merged = new LinkedHashMap<>();
        if (queryParams != null) {
            queryParams.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null) {
                    merged.put(k.trim(), v);
                }
            });
        }
        merged.put("SERVICE", "WMS");
        merged.put("VERSION", "1.3.0");
        merged.put("REQUEST", "GetFeatureInfo");
        merged.put("LAYERS", layer);
        merged.put("QUERY_LAYERS", layer);
        merged.put("INFO_FORMAT", "application/json");

        String qs = merged.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue() != null ? e.getValue() : "", StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        String separator = wmsUrl.contains("?") ? "&" : "?";
        return httpExecutor.getString(wmsUrl + separator + qs, Map.of(), 6000)
                .map(body -> {
                    try {
                        return CommonJacksonConfig.SHARED_MAPPER.readValue(body, new TypeReference<Map<String, Object>>() {});
                    } catch (Exception ex) {
                        return Map.<String, Object>of("enabled", true, "raw", body);
                    }
                })
                .orElseGet(() -> Map.of("enabled", true, "features", List.of()));
    }

    @Override
    public DagrCheckPointsResponseVm checkPoints(List<DagrPointVm> points) {
        List<DagrPointVm> capped = points == null ? List.of() : points.stream().limit(12).toList();
        if (!isEnabled() || capped.isEmpty()) {
            return new DagrCheckPointsResponseVm(isEnabled(), capped.size(), 0, List.of(), ZonedDateTime.now(ZoneOffset.UTC));
        }

        List<DagrAdvisoryVm> advisories = new ArrayList<>();
        if (capped.size() == 1) {
            advisories.addAll(checkSinglePoint(0, capped.getFirst()));
        } else {
            Semaphore limiter = new Semaphore(MAX_CONCURRENT_WMS_CALLS);
            SecurityContext ctx = SecurityContextHolder.getContext();
            List<CompletableFuture<List<DagrAdvisoryVm>>> futures = new ArrayList<>(capped.size());
            for (int i = 0; i < capped.size(); i++) {
                final int idx = i;
                final DagrPointVm pt = capped.get(i);
                futures.add(CompletableFuture.supplyAsync(() -> {
                    limiter.acquireUninterruptibly();
                    try {
                        SecurityContextHolder.setContext(ctx);
                        return checkSinglePoint(idx, pt);
                    } finally {
                        SecurityContextHolder.clearContext();
                        limiter.release();
                    }
                }, VIRTUAL_EXECUTOR));
            }
            for (CompletableFuture<List<DagrAdvisoryVm>> future : futures) {
                advisories.addAll(future.join());
            }
        }

        return new DagrCheckPointsResponseVm(
                true, capped.size(), advisories.size(), advisories, ZonedDateTime.now(ZoneOffset.UTC));
    }

    private List<DagrAdvisoryVm> checkSinglePoint(int index, DagrPointVm pt) {
        List<DagrAdvisoryVm> result = new ArrayList<>();
        double[] xy = geoPolicy.lonLatToWebMercator(pt.lon(), pt.lat());
        double delta = 50.0;
        String bbox = String.format(Locale.US, "%.2f,%.2f,%.2f,%.2f",
                xy[0] - delta, xy[1] - delta, xy[0] + delta, xy[1] + delta);
        Map<String, Object> resp = getFeatureInfo(Map.of(
                "CRS", "EPSG:3857",
                "BBOX", bbox,
                "WIDTH", "101",
                "HEIGHT", "101",
                "I", "50",
                "J", "50"));
        JsonNode root = CommonJacksonConfig.SHARED_MAPPER.valueToTree(resp);
        JsonNode features = root.get("features");
        if (features != null && features.isArray()) {
            for (JsonNode f : features) {
                JsonNode propsNode = f.path("properties");
                Map<String, Object> props = propsNode.isObject()
                        ? CommonJacksonConfig.SHARED_MAPPER.convertValue(propsNode, new TypeReference<>() {})
                        : Map.of();
                String name = propsNode.path("name").asText(propsNode.path("NAME").asText("WMS Drone Zone"));
                String restriction = propsNode.path("restriction").asText(propsNode.path("TYPE").asText("ADVISORY"));
                result.add(new DagrAdvisoryVm(index, pt.lat(), pt.lon(), name, restriction, props));
            }
        }
        return result;
    }
}
