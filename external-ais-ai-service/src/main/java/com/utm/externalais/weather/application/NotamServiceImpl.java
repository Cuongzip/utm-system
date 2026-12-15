package com.utm.externalais.weather.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm;
import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm.NotamItemVm;
import com.utm.externalais.weather.domain.policy.NotamClassificationPolicy;
import com.utm.externalais.weather.infrastructure.cache.SingleFlightTtlCache;
import com.utm.externalais.weather.infrastructure.client.UpstreamHttpExecutor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class NotamServiceImpl implements NotamService {

    private final UpstreamHttpExecutor httpExecutor;
    private final NotamClassificationPolicy policy;
    private final String baseUrl;
    private final String clientId;
    private final String clientSecret;
    private final List<String> defaultIcaos;
    private final SingleFlightTtlCache<List<NotamItemVm>> notamCache;
    private final ReentrantLock tokenLock = new ReentrantLock();

    private volatile String cachedAccessToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    public NotamServiceImpl(
            UpstreamHttpExecutor httpExecutor,
            NotamClassificationPolicy policy,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Value("${utm.notam.base-url:https://api.autorouter.aero}") String baseUrl,
            @Value("${utm.notam.client-id:}") String clientId,
            @Value("${utm.notam.client-secret:}") String clientSecret,
            @Value("${utm.notam.default-icaos:VVHM,VVGL,VVTS,VVNB,VVDN}") String defaultIcaosRaw) {
        this.httpExecutor = httpExecutor;
        this.policy = policy != null ? policy : new NotamClassificationPolicy();
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.clientId = clientId != null ? clientId.trim() : "";
        this.clientSecret = clientSecret != null ? clientSecret.trim() : "";
        this.defaultIcaos = this.policy.parseIcaos(defaultIcaosRaw);
        this.notamCache = new SingleFlightTtlCache<>(300_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
    }

    public boolean hasCredentials() {
        return !clientId.isBlank() && !clientSecret.isBlank();
    }

    @Override
    public NotamFeedVm getNotams(String icaosRaw) {
        return getNotams(icaosRaw, null, null, null, null);
    }

    @Override
    public NotamFeedVm getNotams(
            String icaosRaw,
            Boolean uasTfrOnly,
            String notamClass,
            Integer minAltFt,
            Integer maxAltFt) {
        List<String> codes = (icaosRaw != null && !icaosRaw.isBlank()) ? policy.parseIcaos(icaosRaw) : defaultIcaos;
        if (!hasCredentials()) {
            return new NotamFeedVm(0, false, codes, ZonedDateTime.now(ZoneOffset.UTC), "autorouter.aero", List.of());
        }

        String key = "notam:" + String.join(",", codes);
        List<NotamItemVm> cached = notamCache.getOrLoad(key, () -> fetchNotams(codes), List::of);
        List<NotamItemVm> filtered = cached.stream()
                .filter(item -> !Boolean.TRUE.equals(uasTfrOnly) || item.uasTfr())
                .filter(item -> notamClass == null || notamClass.isBlank()
                        || notamClass.trim().equalsIgnoreCase(item.notamClass()))
                .filter(item -> minAltFt == null || item.upperLimitFt() == null || item.upperLimitFt() >= minAltFt)
                .filter(item -> maxAltFt == null || item.lowerLimitFt() == null || item.lowerLimitFt() <= maxAltFt)
                .toList();
        return new NotamFeedVm(
                filtered.size(), true, codes, ZonedDateTime.now(ZoneOffset.UTC), "autorouter.aero", filtered);
    }

    private List<NotamItemVm> fetchNotams(List<String> codes) {
        String token = obtainAccessToken();
        String itemAs = URLEncoder.encode("[\"" + String.join("\",\"", codes) + "\"]", StandardCharsets.UTF_8);
        String url = baseUrl + "/v1.0/notam?itemas=" + itemAs + "&offset=0&limit=100";
        String body = httpExecutor.getString(url, Map.of("Authorization", "Bearer " + token), 8000)
                .orElseThrow(() -> new IllegalStateException("Autorouter NOTAM fetch failed"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            JsonNode rows = root.has("rows") ? root.get("rows") : root;
            if (!rows.isArray()) {
                return List.of();
            }
            List<NotamItemVm> result = new ArrayList<>();
            long nowEpoch = Instant.now().getEpochSecond();
            for (JsonNode row : rows) {
                NotamItemVm item = parseNotamRow(row, codes.getFirst(), result.size() + 1, nowEpoch);
                if (item != null) {
                    result.add(item);
                }
            }
            result.sort((a, b) -> Integer.compare(policy.severityRank(b.severity()), policy.severityRank(a.severity())));
            return result;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOTAM payload", ex);
        }
    }

    private NotamItemVm parseNotamRow(JsonNode row, String fallbackIcao, int fallbackIdx, long nowEpoch) {
        if (row.path("suppressed").asBoolean(false)) {
            return null;
        }
        long startEpoch = row.hasNonNull("startvalidity") && row.get("startvalidity").isNumber()
                ? row.get("startvalidity").asLong() : 0L;
        long endEpoch = row.hasNonNull("endvalidity") && row.get("endvalidity").isNumber()
                ? row.get("endvalidity").asLong() : NotamClassificationPolicy.PERM_EPOCH;
        if (endEpoch > 0 && endEpoch < nowEpoch) {
            return null;
        }

        String code23 = row.path("code23").asText("");
        String code45 = row.path("code45").asText("");
        String qCode = (!code23.isEmpty() || !code45.isEmpty()) ? ("Q" + code23 + code45) : row.path("qcode").asText(null);
        String subjectKey = code23.length() >= 2 ? code23.substring(0, 2).toUpperCase(Locale.ROOT)
                : (qCode != null && qCode.length() >= 3 ? qCode.substring(1, 3).toUpperCase(Locale.ROOT) : "");
        String subject = policy.subjectFor(subjectKey);
        String severity = policy.classifySeverity(subjectKey);

        Double rawLat = row.hasNonNull("lat") && row.get("lat").isNumber() ? row.get("lat").asDouble() : null;
        Double rawLon = row.hasNonNull("lon") && row.get("lon").isNumber() ? row.get("lon").asDouble() : null;
        Double lat = policy.normalizeAutorouterCoord(rawLat, 90.0);
        Double lon = policy.normalizeAutorouterCoord(rawLon, 180.0);
        if (lat != null && lon != null && lat == 0.0 && lon == 0.0) {
            lat = null;
            lon = null;
        }

        Double radiusNm = row.hasNonNull("radius") && row.get("radius").isNumber() && row.get("radius").asDouble() > 0
                ? row.get("radius").asDouble() : null;
        Double lowerFl = row.hasNonNull("lower") && row.get("lower").isNumber() ? row.get("lower").asDouble() : 0.0;
        Double upperFl = row.hasNonNull("upper") && row.get("upper").isNumber() ? row.get("upper").asDouble() : 999.0;
        String itemF = row.path("itemf").asText(null);
        String itemG = row.path("itemg").asText(null);
        double lowerLimitM = policy.parseAltitudeLimitM(itemF, lowerFl, 0.0);
        double upperLimitM = policy.parseAltitudeLimitM(itemG, upperFl, 999.0 * NotamClassificationPolicy.FL_TO_M);
        int lowerLimitFt = policy.parseAltitudeLimitFt(itemF, lowerFl, 0);
        int upperLimitFt = policy.parseAltitudeLimitFt(itemG, upperFl, 99900);

        String itemA = fallbackIcao;
        JsonNode itemANode = row.get("itema");
        if (itemANode != null && itemANode.isArray() && !itemANode.isEmpty()) {
            itemA = itemANode.get(0).asText(itemA);
        } else if (itemANode != null && itemANode.isTextual() && !itemANode.asText().isBlank()) {
            itemA = itemANode.asText();
        }

        String series = row.path("series").asText("");
        String itemText = row.path("iteme").asText(row.path("text").asText(""));
        String textUpper = itemText != null ? itemText.toUpperCase(Locale.ROOT) : "";
        boolean uasTfr = policy.isUasTfr(subjectKey, textUpper);
        String classified = policy.classifyNotam(uasTfr, subjectKey, series, itemA, qCode, textUpper);

        ZonedDateTime validFrom = startEpoch > 0 ? Instant.ofEpochSecond(startEpoch).atZone(ZoneOffset.UTC) : null;
        ZonedDateTime validTo = (endEpoch > 0 && endEpoch < NotamClassificationPolicy.PERM_EPOCH)
                ? Instant.ofEpochSecond(endEpoch).atZone(ZoneOffset.UTC)
                : null;

        return new NotamItemVm(
                row.path("id").asText(String.valueOf(fallbackIdx)),
                series + row.path("number").asText("") + "/" + row.path("year").asText(""),
                itemA, qCode, subject, severity, lat, lon,
                radiusNm,
                radiusNm != null ? Math.round(radiusNm * NotamClassificationPolicy.NM_TO_M * 10.0) / 10.0 : null,
                lowerLimitM, upperLimitM, validFrom, validTo, itemText,
                classified, uasTfr, lowerLimitFt, upperLimitFt);
    }

    private String obtainAccessToken() {
        if (cachedAccessToken != null && Instant.now().isBefore(tokenExpiresAt)) {
            return cachedAccessToken;
        }
        tokenLock.lock();
        try {
            if (cachedAccessToken != null && Instant.now().isBefore(tokenExpiresAt)) {
                return cachedAccessToken;
            }
            String form = "grant_type=client_credentials"
                    + "&client_id=" + URLEncoder.encode(clientId, StandardCharsets.UTF_8)
                    + "&client_secret=" + URLEncoder.encode(clientSecret, StandardCharsets.UTF_8);
            String body = httpExecutor.postFormUrlEncoded(baseUrl + "/v1.0/oauth2/token", form, 6000)
                    .orElseThrow(() -> new IllegalStateException("Failed to obtain autorouter OAuth2 token"));
            try {
                JsonNode json = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
                String token = json.path("access_token").asText("").trim();
                if (token.isEmpty()) {
                    throw new IllegalStateException("Missing access_token in autorouter token payload");
                }
                cachedAccessToken = token;
                long expiresIn = json.path("expires_in").asLong(3600L);
                tokenExpiresAt = Instant.now().plusSeconds(Math.max(60L, expiresIn - 60L));
                return cachedAccessToken;
            } catch (Exception ex) {
                throw new IllegalStateException("Invalid autorouter token payload", ex);
            }
        } finally {
            tokenLock.unlock();
        }
    }
}
