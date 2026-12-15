package com.utm.externalais.weather.infrastructure.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.SigmetReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.TafReportVm;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.CloudLayer;
import com.utm.externalais.weather.domain.policy.MetarTafParser;
import com.utm.externalais.weather.infrastructure.cache.SingleFlightTtlCache;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public class AwcClient {

    private final UpstreamHttpExecutor httpExecutor;
    private final MetarTafParser parser;
    private final String defaultIcaos;
    private final String normalizedDefaultIcaos;
    private final Set<String> defaultFirs;
    private final String awcBaseUrl;

    private final SingleFlightTtlCache<List<MetarReportVm>> metarCache;
    private final SingleFlightTtlCache<List<TafReportVm>> tafCache;
    private final SingleFlightTtlCache<List<SigmetReportVm>> sigmetCache;

    public AwcClient(
            UpstreamHttpExecutor httpExecutor,
            MetarTafParser parser,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Value("${utm.weather.default-icaos:VVTS,VVNB,VVDN,VVCR,VVPQ,VVCI,VVPB,VVCT}") String defaultIcaos,
            @Value("${utm.weather.firs:VVHM,VVGL}") String defaultFirs,
            @Value("${utm.weather.awc-base-url:https://aviationweather.gov}") String awcBaseUrl) {
        this.httpExecutor = httpExecutor;
        this.parser = parser != null ? parser : new MetarTafParser();
        this.defaultIcaos = defaultIcaos;
        this.normalizedDefaultIcaos = this.parser.normalizeIcaoList(defaultIcaos, defaultIcaos);
        this.defaultFirs = Arrays.stream(defaultFirs.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.awcBaseUrl = awcBaseUrl.endsWith("/") ? awcBaseUrl.substring(0, awcBaseUrl.length() - 1) : awcBaseUrl;
        this.metarCache = new SingleFlightTtlCache<>(300_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
        this.tafCache = new SingleFlightTtlCache<>(900_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
        this.sigmetCache = new SingleFlightTtlCache<>(300_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
    }

    public List<MetarReportVm> getMetar(String ids) {
        String normalizedIds = parser.normalizeIcaoList(ids, defaultIcaos);
        if (!normalizedIds.contains(",") && !normalizedIds.equals(normalizedDefaultIcaos)) {
            Optional<List<MetarReportVm>> cachedDefault = metarCache.peekFresh("metar:" + normalizedDefaultIcaos);
            if (cachedDefault.isPresent()) {
                List<MetarReportVm> matched = cachedDefault.get().stream()
                        .filter(r -> r != null && r.icaoId() != null && r.icaoId().equalsIgnoreCase(normalizedIds))
                        .toList();
                if (!matched.isEmpty()) {
                    return matched;
                }
            }
        }
        return metarCache.getStaleWhileRevalidate("metar:" + normalizedIds, () -> fetchMetars(normalizedIds), List::of);
    }

    public List<TafReportVm> getTaf(String ids) {
        String normalizedIds = parser.normalizeIcaoList(ids, defaultIcaos);
        return tafCache.getStaleWhileRevalidate("taf:" + normalizedIds, () -> fetchTafs(normalizedIds), List::of);
    }

    public List<SigmetReportVm> getSigmet(String fir) {
        Set<String> targetFirs = (fir != null && !fir.isBlank())
                ? Arrays.stream(fir.split(",")).map(s -> s.trim().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toSet())
                : defaultFirs;
        String cacheKey = "sigmet:" + String.join(",", targetFirs.stream().sorted().toList());
        return sigmetCache.getStaleWhileRevalidate(cacheKey, () -> fetchSigmets(targetFirs), List::of);
    }

    private List<MetarReportVm> fetchMetars(String normalizedIds) {
        String encoded = URLEncoder.encode(normalizedIds, StandardCharsets.UTF_8);
        String url = awcBaseUrl + "/api/data/metar?ids=" + encoded + "&format=json";
        String body = httpExecutor.getString(url, Map.of(), 7000)
                .orElseThrow(() -> new IllegalStateException("NOAA METAR unavailable"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            if (!root.isArray()) {
                return List.of();
            }
            List<MetarReportVm> list = new ArrayList<>();
            for (JsonNode node : root) {
                list.add(parseMetarNode(node));
            }
            return list;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOAA METAR JSON", ex);
        }
    }

    private MetarReportVm parseMetarNode(JsonNode node) {
        Double wspdKt = numberOrNull(node, "wspd");
        Double wgstKt = numberOrNull(node, "wgst");
        JsonNode visNode = node.get("visib");
        Double visibM = (visNode != null && !visNode.isNull())
                ? (visNode.isNumber()
                        ? parser.parseVisibilityMeters(visNode.asDouble(), null)
                        : parser.parseVisibilityMeters(null, visNode.asText()))
                : null;

        List<String> clouds = new ArrayList<>();
        List<CloudLayer> cloudLayers = new ArrayList<>();
        JsonNode cloudArr = node.get("clouds");
        if (cloudArr != null && cloudArr.isArray()) {
            for (JsonNode c : cloudArr) {
                String cover = textOrNull(c, "cover");
                Integer base = intOrNull(c, "base");
                if (cover != null) {
                    clouds.add(base != null ? cover + " " + base + "ft" : cover);
                    cloudLayers.add(new CloudLayer(cover, base));
                }
            }
        }

        String icaoId = textOrNull(node, "icaoId");
        String rawOb = textOrNull(node, "rawOb");
        String wxStr = textOrNull(node, "wxString");
        Double altimHpa = parser.parseMetarQnhHpa(numberOrNull(node, "altim"), rawOb);
        Integer lowestCeilingFtAgl = parser.parseLowestCloudCeilingFt(cloudLayers, rawOb);
        String fltCat = textOrNull(node, "fltCat");
        if (fltCat == null) {
            String visCat = visibM != null ? parser.deriveFlightCategory(visibM) : null;
            String ceilCat = lowestCeilingFtAgl != null ? parser.deriveCeilingCategory(lowestCeilingFtAgl) : null;
            fltCat = parser.worstFlightCategory(visCat, ceilCat);
        }
        boolean convective = parser.hasConvectiveWeather(wxStr, rawOb);
        String precipType = parser.deriveMetarPrecipitation(wxStr, rawOb);
        JsonNode wdirNode = node.get("wdir");
        String wdirText = (wdirNode != null && wdirNode.isTextual()) ? wdirNode.asText() : null;
        boolean windVariable = parser.isMetarWindVariable(wdirText, rawOb);

        return new MetarReportVm(
                icaoId,
                textOrNull(node, "name"),
                numberOrNull(node, "lat"),
                numberOrNull(node, "lon"),
                rawOb,
                fltCat != null ? fltCat : "VFR",
                numberOrNull(node, "temp"),
                numberOrNull(node, "dewp"),
                intOrNull(node, "wdir"),
                wspdKt,
                parser.knotsToMs(wspdKt),
                wgstKt,
                parser.knotsToMs(wgstKt),
                visibM,
                altimHpa,
                clouds,
                parseEpochOrIso(node.get("obsTime"), node.get("reportTime")),
                altimHpa,
                icaoId != null ? icaoId + " TMA" : null,
                lowestCeilingFtAgl,
                convective,
                precipType,
                windVariable);
    }

    private List<TafReportVm> fetchTafs(String normalizedIds) {
        String encoded = URLEncoder.encode(normalizedIds, StandardCharsets.UTF_8);
        String url = awcBaseUrl + "/api/data/taf?ids=" + encoded + "&format=json";
        String body = httpExecutor.getString(url, Map.of(), 7000)
                .orElseThrow(() -> new IllegalStateException("NOAA TAF unavailable"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            if (!root.isArray()) {
                return List.of();
            }
            List<TafReportVm> list = new ArrayList<>();
            for (JsonNode node : root) {
                list.add(new TafReportVm(
                        textOrNull(node, "icaoId"),
                        textOrNull(node, "name"),
                        numberOrNull(node, "lat"),
                        numberOrNull(node, "lon"),
                        textOrNull(node, "rawTAF"),
                        parseEpochOrIso(node.get("issueTime"), null),
                        parseEpochOrIso(node.get("validTimeFrom"), null),
                        parseEpochOrIso(node.get("validTimeTo"), null)));
            }
            return list;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOAA TAF JSON", ex);
        }
    }

    private List<SigmetReportVm> fetchSigmets(Set<String> firIds) {
        String url = awcBaseUrl + "/api/data/isigmet?format=json";
        String body = httpExecutor.getString(url, Map.of(), 8000)
                .orElseThrow(() -> new IllegalStateException("NOAA SIGMET unavailable"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            if (!root.isArray()) {
                return List.of();
            }
            List<SigmetReportVm> list = new ArrayList<>();
            for (JsonNode node : root) {
                String firId = textOrNull(node, "firId");
                if (firId == null || (!firIds.isEmpty() && !firIds.contains(firId.toUpperCase(Locale.ROOT)))) {
                    continue;
                }
                List<Map<String, Double>> coords = new ArrayList<>();
                JsonNode coordsNode = node.get("coords");
                if (coordsNode != null && coordsNode.isArray()) {
                    for (JsonNode pt : coordsNode) {
                        Double lat = numberOrNull(pt, "lat");
                        Double lon = numberOrNull(pt, "lon");
                        if (lat != null && lon != null) {
                            Map<String, Double> map = new LinkedHashMap<>();
                            map.put("lat", lat);
                            map.put("lon", lon);
                            coords.add(map);
                        }
                    }
                }
                String hazard = textOrNull(node, "hazard");
                list.add(new SigmetReportVm(
                        textOrNull(node, "isigmetId"),
                        firId,
                        textOrNull(node, "firName"),
                        hazard,
                        textOrNull(node, "qualifier"),
                        parser.classifySigmetSeverity(hazard),
                        intOrNull(node, "base"),
                        intOrNull(node, "top"),
                        textOrNull(node, "rawSigmet"),
                        parseEpochOrIso(node.get("validTimeFrom"), null),
                        parseEpochOrIso(node.get("validTimeTo"), null),
                        coords));
            }
            return list;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOAA SIGMET JSON", ex);
        }
    }

    private static ZonedDateTime parseEpochOrIso(JsonNode primary, JsonNode secondary) {
        for (JsonNode n : new JsonNode[]{primary, secondary}) {
            if (n == null || n.isNull()) {
                continue;
            }
            if (n.isNumber()) {
                return Instant.ofEpochSecond(n.asLong()).atZone(ZoneOffset.UTC);
            }
            try {
                return ZonedDateTime.parse(n.asText());
            } catch (Exception ignored) {
            }
        }
        return ZonedDateTime.now(ZoneOffset.UTC);
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return (v != null && !v.isNull() && !v.asText().isBlank()) ? v.asText() : null;
    }

    private static Double numberOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return (v != null && v.isNumber()) ? v.asDouble() : null;
    }

    private static Integer intOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return (v != null && v.isNumber()) ? v.asInt() : null;
    }
}
