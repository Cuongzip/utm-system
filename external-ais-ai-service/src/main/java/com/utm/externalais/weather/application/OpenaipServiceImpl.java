package com.utm.externalais.weather.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.externalais.weather.api.viewmodel.openaip.OpenaipFeedVm;
import com.utm.externalais.weather.api.viewmodel.openaip.OpenaipFeedVm.OpenaipAirspaceVm;
import com.utm.externalais.weather.domain.policy.AeronauticalGeoPolicy;
import com.utm.externalais.weather.infrastructure.cache.SingleFlightTtlCache;
import com.utm.externalais.weather.infrastructure.client.UpstreamHttpExecutor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
public class OpenaipServiceImpl implements OpenaipService {

    private final UpstreamHttpExecutor httpExecutor;
    private final AeronauticalGeoPolicy geoPolicy;
    private final String apiBaseUrl;
    private final String tileBaseUrl;
    private final String apiKey;
    private final String defaultCountry;

    private final SingleFlightTtlCache<List<OpenaipAirspaceVm>> airspaceCache;
    private final SingleFlightTtlCache<Optional<byte[]>> tileCache = new SingleFlightTtlCache<>(86_400_000L, 15_000L, 128);

    public OpenaipServiceImpl(
            UpstreamHttpExecutor httpExecutor,
            AeronauticalGeoPolicy geoPolicy,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Value("${utm.openaip.api-base-url:https://api.core.openaip.net}") String apiBaseUrl,
            @Value("${utm.openaip.tile-base-url:https://api.tiles.openaip.net}") String tileBaseUrl,
            @Value("${utm.openaip.api-key:}") String apiKey,
            @Value("${utm.openaip.country:VN}") String defaultCountry) {
        this.httpExecutor = httpExecutor;
        this.geoPolicy = geoPolicy != null ? geoPolicy : new AeronauticalGeoPolicy();
        this.apiBaseUrl = apiBaseUrl.endsWith("/") ? apiBaseUrl.substring(0, apiBaseUrl.length() - 1) : apiBaseUrl;
        this.tileBaseUrl = tileBaseUrl.endsWith("/") ? tileBaseUrl.substring(0, tileBaseUrl.length() - 1) : tileBaseUrl;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.defaultCountry = (defaultCountry != null && !defaultCountry.isBlank())
                ? defaultCountry.trim().toUpperCase(Locale.ROOT)
                : "VN";
        this.airspaceCache = new SingleFlightTtlCache<>(
                3_600_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
    }

    public boolean hasKey() {
        return !apiKey.isBlank();
    }

    @Override
    public OpenaipFeedVm getAirspaces(String country) {
        String targetCountry = (country != null && !country.isBlank())
                ? country.trim().toUpperCase(Locale.ROOT)
                : defaultCountry;

        if (!hasKey()) {
            return new OpenaipFeedVm(
                    0, false, targetCountry, ZonedDateTime.now(ZoneOffset.UTC),
                    "openAIP (CC BY-NC-SA)",
                    "Airspace data (c) openAIP contributors (CC BY-NC-SA)",
                    List.of());
        }

        List<OpenaipAirspaceVm> items = airspaceCache.getOrLoad(
                "openaip:" + targetCountry,
                () -> fetchAirspaces(targetCountry),
                List::of);

        return new OpenaipFeedVm(
                items.size(), true, targetCountry, ZonedDateTime.now(ZoneOffset.UTC),
                "openAIP (CC BY-NC-SA)",
                "Airspace data (c) openAIP contributors (CC BY-NC-SA)",
                items);
    }

    @Override
    public Optional<byte[]> getTile(int z, int x, int y) {
        if (!hasKey() || z < 0 || z > 20) {
            return Optional.empty();
        }
        int maxCoord = 1 << z;
        if (x < 0 || y < 0 || x >= maxCoord || y >= maxCoord) {
            return Optional.empty();
        }
        String key = z + "/" + x + "/" + y;
        return tileCache.getOrLoad(key, () -> {
            String url = String.format("%s/api/data/openaip/%d/%d/%d.png?apiKey=%s",
                    tileBaseUrl, z, x, y, URLEncoder.encode(apiKey, StandardCharsets.UTF_8));
            return httpExecutor.getBytes(url, Map.of(), 7000)
                    .filter(bytes -> bytes.length > 0)
                    .map(Optional::of)
                    .orElseThrow(() -> new IllegalStateException("openAIP tile unavailable"));
        }, Optional::empty);
    }

    private List<OpenaipAirspaceVm> fetchAirspaces(String country) {
        String url = apiBaseUrl + "/api/airspaces?country=" + URLEncoder.encode(country, StandardCharsets.UTF_8) + "&limit=500";
        String body = httpExecutor.getString(url, Map.of("x-openaip-api-key", apiKey), 10000)
                .orElseThrow(() -> new IllegalStateException("openAIP airspaces unavailable"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            JsonNode itemsNode = root.has("items") ? root.get("items") : root;
            if (!itemsNode.isArray()) {
                return List.of();
            }
            List<OpenaipAirspaceVm> list = new ArrayList<>();
            for (JsonNode item : itemsNode) {
                int typeCode = item.path("type").asInt(-1);
                String mappedType = geoPolicy.mapOpenaipType(typeCode);
                String severity = geoPolicy.mapOpenaipSeverity(mappedType);
                Double lowerM = parseLimitMeters(item.get("lowerLimit"), 0.0);
                Double upperM = parseLimitMeters(item.get("upperLimit"), 9999.0);
                Map<String, Object> geometry = item.hasNonNull("geometry")
                        ? CommonJacksonConfig.SHARED_MAPPER.convertValue(item.get("geometry"), new TypeReference<>() {})
                        : null;

                list.add(new OpenaipAirspaceVm(
                        item.path("_id").asText(item.path("id").asText("")),
                        item.path("name").asText("Unnamed Airspace"),
                        item.path("country").asText(country),
                        mappedType,
                        item.path("icaoClass").asText(null),
                        severity,
                        lowerM,
                        upperM,
                        geometry));
            }
            return list;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse openAIP airspaces JSON", ex);
        }
    }

    private Double parseLimitMeters(JsonNode limitNode, double defaultVal) {
        if (limitNode == null || limitNode.isNull()) {
            return defaultVal;
        }
        return geoPolicy.convertOpenaipLimitMeters(limitNode.path("value").asDouble(defaultVal), limitNode.path("unit").asInt(0));
    }
}
