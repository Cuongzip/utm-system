package com.utm.weatherais.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.weatherais.viewmodel.notam.NotamFeedVm;
import com.utm.weatherais.viewmodel.notam.NotamFeedVm.NotamItemVm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class NotamServiceImpl implements NotamService {

    private static final double NM_TO_M = 1852.0;
    private static final double FL_TO_M = 30.48;
    private static final double FT_TO_M = 0.3048;
    private static final long PERM_EPOCH = 2147483647L;
    private static final Pattern FT_PATTERN = Pattern.compile("(\\d+)\\s*FT");
    private static final Pattern FL_PATTERN = Pattern.compile("FL\\s*(\\d+)");
    private static final Pattern UAS_WORD_PATTERN = Pattern.compile("\\bUAS\\b");
    private static final Pattern TFR_WORD_PATTERN = Pattern.compile("\\bTFR\\b");
    private static final Pattern FDC_WORD_PATTERN = Pattern.compile("\\bFDC\\b");

    private static final Map<String, String> Q_SUBJECTS = Map.ofEntries(
            Map.entry("RA", "Restricted area"),
            Map.entry("RD", "Danger area"),
            Map.entry("RP", "Prohibited area"),
            Map.entry("RR", "Reserved area"),
            Map.entry("RT", "Temporary restricted area"),
            Map.entry("RO", "Overflying restriction"),
            Map.entry("RM", "Military operating area"),
            Map.entry("WU", "Unmanned aircraft activity"),
            Map.entry("WP", "Parachuting / paragliding"),
            Map.entry("WE", "Aerial exercise"),
            Map.entry("WB", "Aerobatics"),
            Map.entry("WS", "Shooting / blasting"),
            Map.entry("WW", "Significant volcanic activity"),
            Map.entry("WV", "Formation flight"),
            Map.entry("WM", "Missile / gun / rocket firing"),
            Map.entry("WA", "Air display"),
            Map.entry("WT", "Mass movement of aircraft"),
            Map.entry("OB", "Obstacle"),
            Map.entry("OL", "Obstacle lights"),
            Map.entry("GG", "GNSS / GPS outage"),
            Map.entry("GA", "GNSS augmentation outage"),
            Map.entry("FA", "Aerodrome"),
            Map.entry("AF", "Flight information / advisory service"),
            Map.entry("AT", "Terminal control area"),
            Map.entry("AC", "Controlled airspace"),
            Map.entry("AD", "Air defence identification zone"),
            Map.entry("AN", "Area navigation route"),
            Map.entry("AE", "Control area")
    );

    private final UpstreamHttpExecutor httpExecutor;
    private final String baseUrl;
    private final String clientId;
    private final String clientSecret;
    private final List<String> defaultIcaos;
    private final SingleFlightTtlCache<List<NotamItemVm>> notamCache = new SingleFlightTtlCache<>(300_000L);
    private final ReentrantLock tokenLock = new ReentrantLock();

    private volatile String cachedAccessToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    public NotamServiceImpl(
            UpstreamHttpExecutor httpExecutor,
            @Value("${utm.notam.base-url:https://api.autorouter.aero}") String baseUrl,
            @Value("${utm.notam.client-id:}") String clientId,
            @Value("${utm.notam.client-secret:}") String clientSecret,
            @Value("${utm.notam.default-icaos:VVHM,VVGL,VVTS,VVNB,VVDN}") String defaultIcaosRaw) {
        this.httpExecutor = httpExecutor;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.clientId = clientId != null ? clientId.trim() : "";
        this.clientSecret = clientSecret != null ? clientSecret.trim() : "";
        this.defaultIcaos = parseIcaos(defaultIcaosRaw);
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
        List<String> codes = (icaosRaw != null && !icaosRaw.isBlank()) ? parseIcaos(icaosRaw) : defaultIcaos;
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
                filtered.size(),
                true,
                codes,
                ZonedDateTime.now(ZoneOffset.UTC),
                "autorouter.aero",
                filtered
        );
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
                if (row.path("suppressed").asBoolean(false)) {
                    continue;
                }
                long startEpoch = row.hasNonNull("startvalidity") && row.get("startvalidity").isNumber()
                        ? row.get("startvalidity").asLong() : 0L;
                long endEpoch = row.hasNonNull("endvalidity") && row.get("endvalidity").isNumber()
                        ? row.get("endvalidity").asLong() : PERM_EPOCH;
                if (endEpoch > 0 && endEpoch < nowEpoch) {
                    continue;
                }

                String code23 = row.path("code23").asText("");
                String code45 = row.path("code45").asText("");
                String qCode = (!code23.isEmpty() || !code45.isEmpty()) ? ("Q" + code23 + code45) : row.path("qcode").asText(null);
                String subjectKey = code23.length() >= 2 ? code23.substring(0, 2).toUpperCase(Locale.ROOT)
                        : (qCode != null && qCode.length() >= 3 ? qCode.substring(1, 3).toUpperCase(Locale.ROOT) : "");
                String subject = Q_SUBJECTS.getOrDefault(subjectKey, "Aeronautical notice");
                String severity = classifySeverity(subjectKey);

                Double rawLat = row.hasNonNull("lat") && row.get("lat").isNumber() ? row.get("lat").asDouble() : null;
                Double rawLon = row.hasNonNull("lon") && row.get("lon").isNumber() ? row.get("lon").asDouble() : null;
                Double lat = normalizeAutorouterCoord(rawLat, 90.0);
                Double lon = normalizeAutorouterCoord(rawLon, 180.0);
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
                double lowerLimitM = parseAltitudeLimitM(itemF, lowerFl, 0.0);
                double upperLimitM = parseAltitudeLimitM(itemG, upperFl, 999.0 * FL_TO_M);
                int lowerLimitFt = parseAltitudeLimitFt(itemF, lowerFl, 0);
                int upperLimitFt = parseAltitudeLimitFt(itemG, upperFl, 99900);

                String itemA = codes.getFirst();
                JsonNode itemANode = row.get("itema");
                if (itemANode != null && itemANode.isArray() && !itemANode.isEmpty()) {
                    itemA = itemANode.get(0).asText(itemA);
                } else if (itemANode != null && itemANode.isTextual() && !itemANode.asText().isBlank()) {
                    itemA = itemANode.asText();
                }

                String series = row.path("series").asText("");
                String itemText = row.path("iteme").asText(row.path("text").asText(""));
                String textUpper = itemText != null ? itemText.toUpperCase(Locale.ROOT) : "";
                boolean uasTfr = isUasTfr(subjectKey, textUpper);
                String classified = classifyNotam(uasTfr, subjectKey, series, itemA, qCode, textUpper);

                ZonedDateTime validFrom = startEpoch > 0 ? Instant.ofEpochSecond(startEpoch).atZone(ZoneOffset.UTC) : null;
                ZonedDateTime validTo = (endEpoch > 0 && endEpoch < PERM_EPOCH)
                        ? Instant.ofEpochSecond(endEpoch).atZone(ZoneOffset.UTC)
                        : null;

                result.add(new NotamItemVm(
                        row.path("id").asText(String.valueOf(result.size() + 1)),
                        series + row.path("number").asText("") + "/" + row.path("year").asText(""),
                        itemA,
                        qCode,
                        subject,
                        severity,
                        lat,
                        lon,
                        radiusNm,
                        radiusNm != null ? Math.round(radiusNm * NM_TO_M * 10.0) / 10.0 : null,
                        lowerLimitM,
                        upperLimitM,
                        validFrom,
                        validTo,
                        itemText,
                        classified,
                        uasTfr,
                        lowerLimitFt,
                        upperLimitFt
                ));
            }
            result.sort((a, b) -> Integer.compare(severityRank(b.severity()), severityRank(a.severity())));
            return result;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOTAM payload", ex);
        }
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

    public static String classifySeverity(String subjectKey) {
        if (subjectKey == null || subjectKey.isBlank()) {
            return "info";
        }
        String c = subjectKey.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case "RP", "RR", "RT", "RD", "RA", "WM", "WU" -> "critical";
            default -> (c.startsWith("W") || c.startsWith("O") || c.startsWith("G") || c.startsWith("R"))
                    ? "warning"
                    : "info";
        };
    }

    private static int severityRank(String severity) {
        if ("critical".equalsIgnoreCase(severity)) return 2;
        if ("warning".equalsIgnoreCase(severity)) return 1;
        return 0;
    }

    private static Double normalizeAutorouterCoord(Double raw, double maxAbsDeg) {
        if (raw == null || !Double.isFinite(raw)) {
            return null;
        }
        if (Math.abs(raw) > maxAbsDeg) {
            return Math.round((raw / 1e7) * 1e6) / 1e6;
        }
        return raw;
    }

    private static double parseAltitudeLimitM(String itemText, Double flFallback, double defaultM) {
        if (itemText != null && !itemText.isBlank()) {
            String upper = itemText.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("GND") || upper.contains("SFC")) {
                return 0.0;
            }
            if (upper.contains("UNL")) {
                return Math.round(999.0 * FL_TO_M * 10.0) / 10.0;
            }
            Matcher ftMatcher = FT_PATTERN.matcher(upper);
            if (ftMatcher.find()) {
                return Math.round(Double.parseDouble(ftMatcher.group(1)) * FT_TO_M * 10.0) / 10.0;
            }
            Matcher flMatcher = FL_PATTERN.matcher(upper);
            if (flMatcher.find()) {
                return Math.round(Double.parseDouble(flMatcher.group(1)) * FL_TO_M * 10.0) / 10.0;
            }
        }
        if (flFallback != null && Double.isFinite(flFallback)) {
            return Math.round(flFallback * FL_TO_M * 10.0) / 10.0;
        }
        return defaultM;
    }

    private static int parseAltitudeLimitFt(String itemText, Double flFallback, int defaultFt) {
        if (itemText != null && !itemText.isBlank()) {
            String upper = itemText.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("GND") || upper.contains("SFC")) {
                return 0;
            }
            if (upper.contains("UNL")) {
                return 99900;
            }
            Matcher ftMatcher = FT_PATTERN.matcher(upper);
            if (ftMatcher.find()) {
                return Integer.parseInt(ftMatcher.group(1));
            }
            Matcher flMatcher = FL_PATTERN.matcher(upper);
            if (flMatcher.find()) {
                return Integer.parseInt(flMatcher.group(1)) * 100;
            }
        }
        if (flFallback != null && Double.isFinite(flFallback)) {
            return (int) Math.round(flFallback * 100.0);
        }
        return defaultFt;
    }

    private static boolean isUasTfr(String subjectKey, String textUpper) {
        return textUpper.contains("44812")
                || textUpper.contains("UAS TFR")
                || textUpper.contains("UNMANNED AIRCRAFT")
                || (UAS_WORD_PATTERN.matcher(textUpper).find()
                        && (textUpper.contains("TEMPORARY FLIGHT RESTRICTION")
                                || TFR_WORD_PATTERN.matcher(textUpper).find()
                                || "RT".equals(subjectKey)));
    }

    private static String classifyNotam(
            boolean uasTfr,
            String subjectKey,
            String series,
            String itemA,
            String qCode,
            String textUpper) {
        if (uasTfr) {
            return "UAS_TFR";
        }
        if ("RT".equals(subjectKey)
                || textUpper.contains("TEMPORARY FLIGHT RESTRICTION")
                || TFR_WORD_PATTERN.matcher(textUpper).find()) {
            return "FDC_TFR";
        }
        if ("FDC".equalsIgnoreCase(series) || "F".equalsIgnoreCase(series)
                || FDC_WORD_PATTERN.matcher(textUpper).find()) {
            return "FDC";
        }
        if (qCode != null && !qCode.isBlank()
                && itemA != null && !itemA.isBlank()
                && !itemA.trim().toUpperCase(Locale.ROOT).startsWith("K")) {
            return "INTERNATIONAL";
        }
        return "NOTAM_D";
    }

    private static List<String> parseIcaos(String raw) {
        List<String> list = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        return list.isEmpty() ? List.of("VVHM") : list;
    }
}
