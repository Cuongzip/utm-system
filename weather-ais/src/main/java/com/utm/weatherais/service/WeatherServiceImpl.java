package com.utm.weatherais.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.weatherais.service.client.HubClientService;
import com.utm.weatherais.viewmodel.client.HubBriefVm;
import com.utm.weatherais.viewmodel.weather.CurrentWeatherVm;
import com.utm.weatherais.viewmodel.weather.MetarReportVm;
import com.utm.weatherais.viewmodel.weather.SigmetReportVm;
import com.utm.weatherais.viewmodel.weather.TafReportVm;
import com.utm.weatherais.viewmodel.weather.WeatherAlertVm;
import com.utm.weatherais.viewmodel.weather.WeatherForecastVm;
import com.utm.weatherais.viewmodel.weather.WeatherGoNoGoVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Iterator;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.stream.Collectors;

@Service
@Slf4j
public class WeatherServiceImpl implements WeatherService {

    private static final double KNOT_TO_MS = 0.514444;
    private static final double STATUTE_MILE_TO_M = 1609.34;
    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double INHG_TO_HPA = 33.8639;
    private static final Pattern METAR_CEILING_PATTERN = Pattern.compile("\\b(BKN|OVC|VV)(\\d{3})(?:CB|TCU)?\\b");
    private static final Pattern METAR_QNH_HPA_PATTERN = Pattern.compile("\\bQ(\\d{4})\\b");
    private static final Pattern METAR_ALT_INHG_PATTERN = Pattern.compile("\\bA(\\d{4})\\b");
    private static final Pattern METAR_CONVECTIVE_PATTERN = Pattern.compile(
            "(?:^|\\s|\\+|-|VC)TS[A-Z]*\\b|CB\\b|TCU\\b|\\b(?:SQ|FC)\\b");
    private static final Pattern METAR_WX_TOKEN_PATTERN = Pattern.compile(
            "(?:^|\\s)(?:\\+|-|VC)?(TSRA|SHRA|TSGR|TS|DZ|RA|SN|GR|PL|SG)\\b");

    public record AerodromeCoord(String icao, String name, double lat, double lon) {
    }

    public static final List<AerodromeCoord> DEFAULT_AERODROMES = List.of(
            new AerodromeCoord("VVTS", "Tan Son Nhat International Airport", 10.8188, 106.6519),
            new AerodromeCoord("VVNB", "Noi Bai International Airport", 21.2212, 105.8072),
            new AerodromeCoord("VVDN", "Da Nang International Airport", 16.0439, 108.1994),
            new AerodromeCoord("VVCR", "Cam Ranh International Airport", 11.9982, 109.2194),
            new AerodromeCoord("VVPQ", "Phu Quoc International Airport", 10.1698, 103.9931),
            new AerodromeCoord("VVCI", "Cat Bi International Airport", 20.8194, 106.7250),
            new AerodromeCoord("VVPB", "Phu Bai International Airport", 16.4015, 107.7026),
            new AerodromeCoord("VVCT", "Can Tho International Airport", 10.0851, 105.7119)
    );

    private final HubClientService hubClientService;
    private final UpstreamHttpExecutor httpExecutor;
    private static final long HUB_CACHE_TTL_MS = 300_000L;
    private static final int MAX_HUB_CACHE_ENTRIES = 512;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private record CachedHub(HubBriefVm hub, Instant expiresAt) {
        boolean isFresh() {
            return Instant.now().isBefore(expiresAt);
        }
    }

    private final String defaultIcaos;
    private final String normalizedDefaultIcaos;
    private final Set<String> defaultFirs;
    private final String awcBaseUrl;
    private final String openMeteoBaseUrl;

    private final SingleFlightTtlCache<List<MetarReportVm>> metarCache = new SingleFlightTtlCache<>(300_000L);
    private final SingleFlightTtlCache<List<TafReportVm>> tafCache = new SingleFlightTtlCache<>(900_000L);
    private final SingleFlightTtlCache<List<SigmetReportVm>> sigmetCache = new SingleFlightTtlCache<>(300_000L);
    private final SingleFlightTtlCache<CurrentWeatherVm> currentCache = new SingleFlightTtlCache<>(300_000L);
    private final SingleFlightTtlCache<WeatherForecastVm> forecastCache = new SingleFlightTtlCache<>(900_000L);
    private final Map<String, CachedHub> hubCache = new ConcurrentHashMap<>();

    public WeatherServiceImpl(
            HubClientService hubClientService,
            UpstreamHttpExecutor httpExecutor,
            @Value("${utm.weather.default-icaos:VVTS,VVNB,VVDN,VVCR,VVPQ,VVCI,VVPB,VVCT}") String defaultIcaos,
            @Value("${utm.weather.firs:VVHM,VVGL}") String defaultFirs,
            @Value("${utm.weather.awc-base-url:https://aviationweather.gov}") String awcBaseUrl,
            @Value("${utm.weather.open-meteo-base-url:https://api.open-meteo.com}") String openMeteoBaseUrl) {
        this.hubClientService = hubClientService;
        this.httpExecutor = httpExecutor;
        this.defaultIcaos = defaultIcaos;
        this.normalizedDefaultIcaos = normalizeIcaoList(defaultIcaos, defaultIcaos);
        this.defaultFirs = Arrays.stream(defaultFirs.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .collect(Collectors.toSet());
        this.awcBaseUrl = awcBaseUrl.endsWith("/") ? awcBaseUrl.substring(0, awcBaseUrl.length() - 1) : awcBaseUrl;
        this.openMeteoBaseUrl = openMeteoBaseUrl.endsWith("/") ? openMeteoBaseUrl.substring(0, openMeteoBaseUrl.length() - 1) : openMeteoBaseUrl;
    }

    @Override
    public List<MetarReportVm> getMetar(String ids) {
        String normalizedIds = normalizeIcaoList(ids, defaultIcaos);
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

    @Override
    public List<TafReportVm> getTaf(String ids) {
        String normalizedIds = normalizeIcaoList(ids, defaultIcaos);
        return tafCache.getStaleWhileRevalidate("taf:" + normalizedIds, () -> fetchTafs(normalizedIds), List::of);
    }

    @Override
    public List<SigmetReportVm> getSigmet(String fir) {
        Set<String> targetFirs = (fir != null && !fir.isBlank())
                ? Arrays.stream(fir.split(",")).map(s -> s.trim().toUpperCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toSet())
                : defaultFirs;
        String cacheKey = "sigmet:" + String.join(",", targetFirs.stream().sorted().toList());
        return sigmetCache.getStaleWhileRevalidate(cacheKey, () -> fetchSigmets(targetFirs), List::of);
    }

    @Override
    public CurrentWeatherVm getCurrentWeather(String hubId) {
        return getCurrentWeather(requireHubWithCoordinates(hubId));
    }

    private CurrentWeatherVm getCurrentWeather(HubBriefVm hub) {
        return currentCache.getStaleWhileRevalidate(
                "current:" + hub.id(),
                () -> fetchOpenMeteoCurrent(hub),
                () -> buildFallbackCurrentWeather(hub));
    }

    @Override
    public WeatherForecastVm getForecast(String hubId) {
        HubBriefVm hub = requireHubWithCoordinates(hubId);
        return forecastCache.getStaleWhileRevalidate(
                "forecast:" + hub.id(),
                () -> fetchOpenMeteoForecast(hub),
                () -> new WeatherForecastVm(hub.id(), hub.name(), hub.location().lat(), hub.location().lng(), ZonedDateTime.now(ZoneOffset.UTC), List.of()));
    }

    @Override
    public List<WeatherAlertVm> getAlerts(String hubId) {
        CurrentWeatherVm current = getCurrentWeather(hubId);
        List<WeatherAlertVm> alerts = new ArrayList<>();
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);

        if (current.windSpeedMs() != null) {
            if (current.windSpeedMs() > 12.0) {
                String title = "Excessive Wind Speed";
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 12.0 m/s drone limit", current.windSpeedMs());
                alerts.add(new WeatherAlertVm(
                        "HIGH_WIND",
                        "critical",
                        title,
                        msg,
                        current.windSpeedMs(), 12.0, "m/s", now,
                        new LocalizedMessageVm("WEATHER_ALERT_WIND_CRITICAL_TITLE", title),
                        new LocalizedMessageVm("WEATHER_ALERT_WIND_CRITICAL_MSG",
                                Map.of("windMs", fmt1(current.windSpeedMs()), "limitMs", "12.0"), msg)));
            } else if (current.windSpeedMs() > 9.0) {
                String title = "Elevated Wind Speed";
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 9.0 m/s caution threshold", current.windSpeedMs());
                alerts.add(new WeatherAlertVm(
                        "HIGH_WIND",
                        "warning",
                        title,
                        msg,
                        current.windSpeedMs(), 9.0, "m/s", now,
                        new LocalizedMessageVm("WEATHER_ALERT_WIND_WARNING_TITLE", title),
                        new LocalizedMessageVm("WEATHER_ALERT_WIND_WARNING_MSG",
                                Map.of("windMs", fmt1(current.windSpeedMs()), "limitMs", "9.0"), msg)));
            }
        }

        if (current.windGustMs() != null) {
            if (current.windGustMs() > 15.0) {
                String title = "Severe Wind Gusts";
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 15.0 m/s safety ceiling", current.windGustMs());
                alerts.add(new WeatherAlertVm(
                        "WIND_GUST",
                        "critical",
                        title,
                        msg,
                        current.windGustMs(), 15.0, "m/s", now,
                        new LocalizedMessageVm("WEATHER_ALERT_GUST_CRITICAL_TITLE", title),
                        new LocalizedMessageVm("WEATHER_ALERT_GUST_CRITICAL_MSG",
                                Map.of("gustMs", fmt1(current.windGustMs()), "limitMs", "15.0"), msg)));
            } else if (current.windGustMs() > 12.0) {
                String title = "Moderate Wind Gusts";
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 12.0 m/s caution threshold", current.windGustMs());
                alerts.add(new WeatherAlertVm(
                        "WIND_GUST",
                        "warning",
                        title,
                        msg,
                        current.windGustMs(), 12.0, "m/s", now,
                        new LocalizedMessageVm("WEATHER_ALERT_GUST_WARNING_TITLE", title),
                        new LocalizedMessageVm("WEATHER_ALERT_GUST_WARNING_MSG",
                                Map.of("gustMs", fmt1(current.windGustMs()), "limitMs", "12.0"), msg)));
            }
        }

        if (current.visibilityM() != null) {
            if (current.visibilityM() < 1500.0) {
                String title = "Poor Visibility";
                String msg = String.format(Locale.US, "Visibility %.0f m is below 1500 m VLOS minimum", current.visibilityM());
                alerts.add(new WeatherAlertVm(
                        "LOW_VISIBILITY",
                        "critical",
                        title,
                        msg,
                        current.visibilityM(), 1500.0, "m", now,
                        new LocalizedMessageVm("WEATHER_ALERT_VISIBILITY_CRITICAL_TITLE", title),
                        new LocalizedMessageVm("WEATHER_ALERT_VISIBILITY_CRITICAL_MSG",
                                Map.of("visibilityM", fmt0(current.visibilityM()), "limitM", "1500"), msg)));
            } else if (current.visibilityM() < 5000.0) {
                String title = "Reduced Visibility";
                String msg = String.format(Locale.US, "Visibility %.0f m is below 5000 m VFR standard", current.visibilityM());
                alerts.add(new WeatherAlertVm(
                        "LOW_VISIBILITY",
                        "warning",
                        title,
                        msg,
                        current.visibilityM(), 5000.0, "m", now,
                        new LocalizedMessageVm("WEATHER_ALERT_VISIBILITY_WARNING_TITLE", title),
                        new LocalizedMessageVm("WEATHER_ALERT_VISIBILITY_WARNING_MSG",
                                Map.of("visibilityM", fmt0(current.visibilityM()), "limitM", "5000"), msg)));
            }
        }

        int code = current.weatherCode() != null ? current.weatherCode() : 0;
        if (code >= 95) {
            String title = "Thunderstorm Activity";
            String msg = "Active thunderstorm reported at hub coordinates";
            alerts.add(new WeatherAlertVm(
                    "THUNDERSTORM",
                    "critical",
                    title,
                    msg,
                    (double) code, 95.0, "WMO", now,
                    new LocalizedMessageVm("WEATHER_ALERT_THUNDERSTORM_TITLE", title),
                    new LocalizedMessageVm("WEATHER_ALERT_THUNDERSTORM_MSG", msg)));
        } else if (code >= 63 && code <= 67) {
            String title = "Moderate to Heavy Rain";
            String msg = "Precipitation may degrade optical sensors and propulsion efficiency";
            alerts.add(new WeatherAlertVm(
                    "RAIN",
                    "warning",
                    title,
                    msg,
                    current.precipitationMm(), 2.5, "mm", now,
                    new LocalizedMessageVm("WEATHER_ALERT_RAIN_TITLE", title),
                    new LocalizedMessageVm("WEATHER_ALERT_RAIN_MSG", msg)));
        }

        return alerts;
    }

    @Override
    public WeatherGoNoGoVm getGoNoGo(String hubId) {
        HubBriefVm hub = requireHubWithCoordinates(hubId);
        double lat = hub.location().lat();
        double lon = hub.location().lng();

        AerodromeCoord nearest = findNearestAerodrome(lat, lon);
        double distanceKm = round1(haversineKm(lat, lon, nearest.lat(), nearest.lon()));

        CompletableFuture<List<MetarReportVm>> metarsFuture = supplyAsyncWithSecurityContext(() -> getMetar(nearest.icao()));
        CompletableFuture<CurrentWeatherVm> currentFuture = supplyAsyncWithSecurityContext(() -> getCurrentWeather(hub));
        CompletableFuture<List<SigmetReportVm>> sigmetsFuture = supplyAsyncWithSecurityContext(() -> getSigmet(null));
        List<MetarReportVm> metars = joinUnchecked(metarsFuture);
        MetarReportVm metar = metars.isEmpty() ? null : metars.getFirst();
        CurrentWeatherVm current = joinUnchecked(currentFuture);
        List<SigmetReportVm> sigmets = joinUnchecked(sigmetsFuture);

        Double metarWind = metar != null ? metar.windSpeedMs() : null;
        Double curWind = current.windSpeedMs();
        final Double windMs;
        final String windSource;
        if (metarWind != null && curWind != null) {
            if (metarWind >= curWind) {
                windMs = metarWind;
                windSource = "METAR";
            } else {
                windMs = curWind;
                windSource = "Open-Meteo";
            }
        } else if (metarWind != null) {
            windMs = metarWind;
            windSource = "METAR";
        } else {
            windMs = curWind;
            windSource = "Open-Meteo";
        }

        Double metarGust = metar != null ? metar.windGustMs() : null;
        Double curGust = current.windGustMs();
        Double gustMs = (metarGust != null && curGust != null)
                ? Double.valueOf(Math.max(metarGust, curGust))
                : (metarGust != null ? metarGust : curGust);

        Integer windDir = "METAR".equals(windSource) && metar != null && metar.windDirectionDeg() != null
                ? metar.windDirectionDeg()
                : (current.windDirectionDeg() != null
                        ? current.windDirectionDeg()
                        : (metar != null ? metar.windDirectionDeg() : null));

        Double metarVis = metar != null ? metar.visibilityM() : null;
        Double curVis = current.visibilityM();
        Double visibilityM = (metarVis != null && curVis != null)
                ? Math.min(metarVis, curVis)
                : (metarVis != null ? metarVis : curVis);

        String flightCategory = worstFlightCategory(
                metar != null ? metar.flightCategory() : null,
                current.flightCategory());

        List<String> noGoReasons = new ArrayList<>();
        List<LocalizedMessageVm> noGoMessages = new ArrayList<>();
        List<String> cautionReasons = new ArrayList<>();
        List<LocalizedMessageVm> cautionMessages = new ArrayList<>();

        if (windMs != null) {
            if (windMs > 12.0) {
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 12.0 m/s limit (%s)", windMs, windSource);
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_WIND",
                        Map.of("windMs", fmt1(windMs), "limitMs", "12.0", "source", windSource), msg));
            } else if (windMs > 9.0) {
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 9.0 m/s caution threshold (%s)", windMs, windSource);
                cautionReasons.add(msg);
                cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_WIND",
                        Map.of("windMs", fmt1(windMs), "limitMs", "9.0", "source", windSource), msg));
            }
        }

        if (gustMs != null) {
            if (gustMs > 15.0) {
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 15.0 m/s limit", gustMs);
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_GUST",
                        Map.of("gustMs", fmt1(gustMs), "limitMs", "15.0"), msg));
            } else if (gustMs > 12.0) {
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 12.0 m/s caution threshold", gustMs);
                cautionReasons.add(msg);
                cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_GUST",
                        Map.of("gustMs", fmt1(gustMs), "limitMs", "12.0"), msg));
            }
        }

        if (visibilityM != null) {
            if (visibilityM < 1500.0) {
                String msg = String.format(Locale.US, "Visibility %.0f m is below 1500 m minimum", visibilityM);
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_VISIBILITY",
                        Map.of("visibilityM", fmt0(visibilityM), "limitM", "1500"), msg));
            } else if (visibilityM < 5000.0) {
                String msg = String.format(Locale.US, "Visibility %.0f m is below 5000 m VFR standard", visibilityM);
                cautionReasons.add(msg);
                cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_VISIBILITY",
                        Map.of("visibilityM", fmt0(visibilityM), "limitM", "5000"), msg));
            }
        }

        if ("IFR".equalsIgnoreCase(flightCategory) || "LIFR".equalsIgnoreCase(flightCategory)) {
            String msg = "Aerodrome flight category is " + flightCategory;
            noGoReasons.add(msg);
            noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_FLIGHT_CATEGORY",
                    Map.of("category", flightCategory), msg));
        } else if ("MVFR".equalsIgnoreCase(flightCategory)) {
            String msg = "Aerodrome flight category is MVFR";
            cautionReasons.add(msg);
            cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_MVFR", msg));
        }

        if (current.weatherCode() != null && current.weatherCode() >= 95) {
            String msg = "Thunderstorm activity detected (WMO code " + current.weatherCode() + ")";
            noGoReasons.add(msg);
            noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_THUNDERSTORM",
                    Map.of("wmoCode", current.weatherCode()), msg));
        } else {
            if (current.weatherCode() != null && current.weatherCode() >= 61) {
                String condition = describeWmoCode(current.weatherCode());
                String msg = "Active precipitation at hub (" + condition + ")";
                cautionReasons.add(msg);
                cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_PRECIPITATION",
                        Map.of("wmoCode", current.weatherCode(), "condition", condition), msg));
            }
            if (metar != null && Boolean.TRUE.equals(metar.convectiveActivity())) {
                String msg = "Convective activity reported in METAR (" + nearest.icao() + ")";
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_THUNDERSTORM",
                        Map.of("wmoCode", 95), msg));
            }
        }

        Integer ceilingFtAgl = metar != null ? metar.lowestCloudCeilingFtAgl() : current.lowestCloudCeilingFtAgl();
        if (ceilingFtAgl != null) {
            if (ceilingFtAgl < 500) {
                String msg = "Lowest cloud ceiling " + ceilingFtAgl + " ft AGL is below 500 ft LIFR minimum";
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_CEILING",
                        Map.of("ceilingFt", ceilingFtAgl, "limitFt", 500), msg));
            } else if (ceilingFtAgl < 1000) {
                String msg = "Lowest cloud ceiling " + ceilingFtAgl + " ft AGL is below 1000 ft IFR minimum";
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_CEILING",
                        Map.of("ceilingFt", ceilingFtAgl, "limitFt", 1000), msg));
            } else if (ceilingFtAgl <= 3000) {
                String msg = "Low broken/overcast cloud ceiling " + ceilingFtAgl + " ft AGL";
                cautionReasons.add(msg);
                cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_CEILING",
                        Map.of("ceilingFt", ceilingFtAgl, "limitFt", 3000), msg));
            }
        }

        for (SigmetReportVm sigmet : sigmets) {
            String hazard = sigmet.hazard() != null ? sigmet.hazard().toUpperCase(Locale.ROOT) : "SIGMET";
            String firId = sigmet.firId() != null ? sigmet.firId() : "";
            if (hazard.contains("TS") || hazard.contains("SEV") || hazard.contains("TC") || hazard.contains("VA")) {
                String msg = "Active severe SIGMET in FIR " + firId + " (" + hazard + ")";
                noGoReasons.add(msg);
                noGoMessages.add(new LocalizedMessageVm("WEATHER_NOGO_SIGMET",
                        Map.of("firId", firId, "hazard", hazard), msg));
            } else {
                String msg = "Active SIGMET advisory in FIR " + firId + " (" + hazard + ")";
                cautionReasons.add(msg);
                cautionMessages.add(new LocalizedMessageVm("WEATHER_CAUTION_SIGMET",
                        Map.of("firId", firId, "hazard", hazard), msg));
            }
        }

        String verdict;
        List<String> reasons = new ArrayList<>();
        List<LocalizedMessageVm> reasonMessages = new ArrayList<>();
        if (!noGoReasons.isEmpty()) {
            verdict = "NO_GO";
            reasons.addAll(noGoReasons);
            reasons.addAll(cautionReasons);
            reasonMessages.addAll(noGoMessages);
            reasonMessages.addAll(cautionMessages);
        } else if (!cautionReasons.isEmpty()) {
            verdict = "CAUTION";
            reasons.addAll(cautionReasons);
            reasonMessages.addAll(cautionMessages);
        } else {
            verdict = "GO";
        }

        Double qnhHpa = (metar != null && metar.qnhHpa() != null) ? metar.qnhHpa() : current.qnhHpa();
        Boolean convectiveActivity = Boolean.TRUE.equals(current.convectiveActivity())
                || (metar != null && Boolean.TRUE.equals(metar.convectiveActivity()));
        String precipitationType = (metar != null && metar.precipitationType() != null && !"NONE".equals(metar.precipitationType()))
                ? metar.precipitationType()
                : current.precipitationType();
        Boolean windVariable = (metar != null && Boolean.TRUE.equals(metar.windVariable()))
                || Boolean.TRUE.equals(current.windVariable());

        return new WeatherGoNoGoVm(
                hub.id(),
                hub.name(),
                verdict,
                windMs != null ? round1(windMs) : 0.0,
                gustMs != null ? round1(gustMs) : null,
                windDir,
                visibilityM,
                flightCategory != null ? flightCategory : "VFR",
                nearest.icao(),
                distanceKm,
                windSource,
                sigmets.size(),
                reasons,
                metar,
                current,
                ZonedDateTime.now(ZoneOffset.UTC),
                reasonMessages,
                qnhHpa,
                ceilingFtAgl,
                convectiveActivity,
                precipitationType,
                windVariable
        );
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
                Double wspdKt = numberOrNull(node, "wspd");
                Double wgstKt = numberOrNull(node, "wgst");
                Double visibM = parseVisibilityMeters(node.get("visib"));

                List<String> clouds = new ArrayList<>();
                JsonNode cloudArr = node.get("clouds");
                if (cloudArr != null && cloudArr.isArray()) {
                    for (JsonNode c : cloudArr) {
                        String cover = textOrNull(c, "cover");
                        Integer base = intOrNull(c, "base");
                        if (cover != null) {
                            clouds.add(base != null ? cover + " " + base + "ft" : cover);
                        }
                    }
                }

                String icaoId = textOrNull(node, "icaoId");
                String rawOb = textOrNull(node, "rawOb");
                String wxStr = textOrNull(node, "wxString");
                Double altimHpa = parseMetarQnhHpa(node, rawOb);
                Integer lowestCeilingFtAgl = parseLowestCloudCeilingFt(cloudArr, rawOb);
                String fltCat = textOrNull(node, "fltCat");
                if (fltCat == null) {
                    String visCat = visibM != null ? deriveFlightCategory(visibM) : null;
                    String ceilCat = lowestCeilingFtAgl != null ? deriveCeilingCategory(lowestCeilingFtAgl) : null;
                    fltCat = worstFlightCategory(visCat, ceilCat);
                }
                boolean convective = hasConvectiveWeather(wxStr, rawOb);
                String precipType = deriveMetarPrecipitation(wxStr, rawOb);
                boolean windVariable = isMetarWindVariable(node, rawOb);

                list.add(new MetarReportVm(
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
                        wspdKt != null ? round1(wspdKt * KNOT_TO_MS) : null,
                        wgstKt,
                        wgstKt != null ? round1(wgstKt * KNOT_TO_MS) : null,
                        visibM,
                        altimHpa,
                        clouds,
                        parseEpochOrIso(node.get("obsTime"), node.get("reportTime")),
                        altimHpa,
                        icaoId != null ? icaoId + " TMA" : null,
                        lowestCeilingFtAgl,
                        convective,
                        precipType,
                        windVariable
                ));
            }
            return list;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOAA METAR JSON", ex);
        }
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
                        parseEpochOrIso(node.get("validTimeTo"), null)
                ));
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
                if (firId == null) {
                    continue;
                }
                if (!firIds.isEmpty() && !firIds.contains(firId.toUpperCase(Locale.ROOT))) {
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
                String severity = (hazard != null && (hazard.contains("TS") || hazard.contains("TC") || hazard.contains("VA")))
                        ? "critical"
                        : "warning";
                list.add(new SigmetReportVm(
                        textOrNull(node, "isigmetId"),
                        firId,
                        textOrNull(node, "firName"),
                        hazard,
                        textOrNull(node, "qualifier"),
                        severity,
                        intOrNull(node, "base"),
                        intOrNull(node, "top"),
                        textOrNull(node, "rawSigmet"),
                        parseEpochOrIso(node.get("validTimeFrom"), null),
                        parseEpochOrIso(node.get("validTimeTo"), null),
                        coords
                ));
            }
            return list;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse NOAA SIGMET JSON", ex);
        }
    }

    private CurrentWeatherVm fetchOpenMeteoCurrent(HubBriefVm hub) {
        double lat = hub.location().lat();
        double lon = hub.location().lng();
        String url = String.format(Locale.US,
                "%s/v1/forecast?latitude=%.5f&longitude=%.5f&current=temperature_2m,relative_humidity_2m,apparent_temperature,precipitation,rain,weather_code,cloud_cover,surface_pressure,pressure_msl,wind_speed_10m,wind_direction_10m,wind_gusts_10m,visibility&wind_speed_unit=ms",
                openMeteoBaseUrl, lat, lon);
        String body = httpExecutor.getString(url, Map.of(), 7000)
                .orElseThrow(() -> new IllegalStateException("Open-Meteo current weather unavailable"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            JsonNode cur = root.path("current");
            Double tempC = numberOrNull(cur, "temperature_2m");
            Double appTempC = numberOrNull(cur, "apparent_temperature");
            Integer humidity = intOrNull(cur, "relative_humidity_2m");
            Double windMs = numberOrNull(cur, "wind_speed_10m");
            Double gustMs = numberOrNull(cur, "wind_gusts_10m");
            Integer windDir = intOrNull(cur, "wind_direction_10m");
            Double visM = numberOrNull(cur, "visibility");
            Integer clouds = intOrNull(cur, "cloud_cover");
            Double pressure = numberOrNull(cur, "surface_pressure");
            Double precip = numberOrNull(cur, "precipitation");
            Integer code = intOrNull(cur, "weather_code");

            String flightCat = deriveFlightCategory(visM != null ? visM : 10000.0);
            String flightCond = deriveFlightConditions(windMs, gustMs, visM, code);

            Double qnhHpa = numberOrNull(cur, "pressure_msl") != null
                    ? numberOrNull(cur, "pressure_msl")
                    : pressure;
            String qnhArea = hub.code() != null && !hub.code().isBlank() ? hub.code() + " TMA" : hub.name();
            boolean convective = code != null && code >= 95;
            String precipType = deriveWmoPrecipitation(code, precip);
            boolean windVariable = windMs != null && windMs <= 3.1 && windDir == null;

            return new CurrentWeatherVm(
                    hub.id(),
                    hub.name(),
                    lat,
                    lon,
                    tempC,
                    appTempC,
                    humidity,
                    windMs,
                    gustMs,
                    windDir,
                    visM != null ? visM : 10000.0,
                    clouds,
                    pressure,
                    precip,
                    code,
                    describeWmoCode(code),
                    flightCat,
                    flightCond,
                    ZonedDateTime.now(ZoneOffset.UTC),
                    qnhHpa,
                    qnhArea,
                    null,
                    convective,
                    precipType,
                    windVariable
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Open-Meteo current JSON", ex);
        }
    }

    private WeatherForecastVm fetchOpenMeteoForecast(HubBriefVm hub) {
        double lat = hub.location().lat();
        double lon = hub.location().lng();
        String url = String.format(Locale.US,
                "%s/v1/forecast?latitude=%.5f&longitude=%.5f&hourly=temperature_2m,relative_humidity_2m,precipitation_probability,precipitation,weather_code,cloud_cover,visibility,wind_speed_10m,wind_direction_10m,wind_gusts_10m&wind_speed_unit=ms&forecast_hours=48",
                openMeteoBaseUrl, lat, lon);
        String body = httpExecutor.getString(url, Map.of(), 7000)
                .orElseThrow(() -> new IllegalStateException("Open-Meteo forecast unavailable"));
        try {
            JsonNode root = CommonJacksonConfig.SHARED_MAPPER.readTree(body);
            JsonNode hourly = root.path("hourly");
            JsonNode times = hourly.path("time");
            List<WeatherForecastVm.ForecastHourVm> items = new ArrayList<>();
            if (times.isArray()) {
                int len = Math.min(48, times.size());
                for (int i = 0; i < len; i++) {
                    Double windMs = arrayDouble(hourly.get("wind_speed_10m"), i);
                    Double gustMs = arrayDouble(hourly.get("wind_gusts_10m"), i);
                    Double visM = arrayDouble(hourly.get("visibility"), i);
                    Integer code = arrayInt(hourly.get("weather_code"), i);
                    items.add(new WeatherForecastVm.ForecastHourVm(
                            times.get(i).asText(),
                            arrayDouble(hourly.get("temperature_2m"), i),
                            arrayInt(hourly.get("relative_humidity_2m"), i),
                            windMs,
                            gustMs,
                            arrayInt(hourly.get("wind_direction_10m"), i),
                            arrayDouble(hourly.get("precipitation_probability"), i),
                            arrayDouble(hourly.get("precipitation"), i),
                            visM,
                            arrayInt(hourly.get("cloud_cover"), i),
                            code,
                            describeWmoCode(code),
                            deriveFlightConditions(windMs, gustMs, visM, code)
                    ));
                }
            }
            return new WeatherForecastVm(hub.id(), hub.name(), lat, lon, ZonedDateTime.now(ZoneOffset.UTC), items);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Open-Meteo forecast JSON", ex);
        }
    }

    private HubBriefVm requireHubWithCoordinates(String hubId) {
        String cacheKey = hubId != null ? hubId.trim() : "";
        CachedHub cached = hubCache.get(cacheKey);
        if (cached != null && cached.isFresh()) {
            return cached.hub();
        }
        HubBriefVm hub = hubClientService.getHubById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        if (hub.location() == null || hub.location().lat() == null || hub.location().lng() == null) {
            throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId);
        }
        if (hubCache.size() >= MAX_HUB_CACHE_ENTRIES) {
            hubCache.entrySet().removeIf(entry -> !entry.getValue().isFresh());
            if (hubCache.size() >= MAX_HUB_CACHE_ENTRIES) {
                Iterator<String> it = hubCache.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
        }
        hubCache.put(cacheKey, new CachedHub(hub, Instant.now().plusMillis(HUB_CACHE_TTL_MS)));
        return hub;
    }

    private static <T> CompletableFuture<T> supplyAsyncWithSecurityContext(Supplier<T> supplier) {
        SecurityContext ctx = SecurityContextHolder.getContext();
        return CompletableFuture.supplyAsync(() -> {
            try {
                SecurityContextHolder.setContext(ctx);
                return supplier.get();
            } finally {
                SecurityContextHolder.clearContext();
            }
        }, VIRTUAL_EXECUTOR);
    }

    private static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) {
                throw re;
            }
            if (ex.getCause() instanceof Error err) {
                throw err;
            }
            throw ex;
        }
    }

    private CurrentWeatherVm buildFallbackCurrentWeather(HubBriefVm hub) {
        return new CurrentWeatherVm(
                hub.id(),
                hub.name(),
                hub.location().lat(),
                hub.location().lng(),
                28.0,
                30.0,
                70,
                3.0,
                4.5,
                180,
                10000.0,
                25,
                1012.0,
                0.0,
                1,
                "Mainly clear (fallback)",
                "VFR",
                "OPTIMAL",
                ZonedDateTime.now(ZoneOffset.UTC)
        );
    }

    public static AerodromeCoord findNearestAerodrome(double lat, double lon) {
        return DEFAULT_AERODROMES.stream()
                .min(Comparator.comparingDouble(a -> haversineKm(lat, lon, a.lat(), a.lon())))
                .orElse(DEFAULT_AERODROMES.getFirst());
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return EARTH_RADIUS_KM * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    private static String normalizeIcaoList(String ids, String fallback) {
        String source = (ids != null && !ids.isBlank()) ? ids : fallback;
        return Arrays.stream(source.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .distinct()
                .collect(Collectors.joining(","));
    }

    private static String deriveFlightCategory(double visibilityM) {
        if (visibilityM < 1600.0) {
            return "LIFR";
        }
        if (visibilityM < 4800.0) {
            return "IFR";
        }
        if (visibilityM <= 8000.0) {
            return "MVFR";
        }
        return "VFR";
    }

    private static String deriveCeilingCategory(int ceilingFtAgl) {
        if (ceilingFtAgl < 500) {
            return "LIFR";
        }
        if (ceilingFtAgl < 1000) {
            return "IFR";
        }
        if (ceilingFtAgl <= 3000) {
            return "MVFR";
        }
        return "VFR";
    }

    private static String worstFlightCategory(String first, String second) {
        if (first == null || first.isBlank()) {
            return second != null && !second.isBlank() ? second : "VFR";
        }
        if (second == null || second.isBlank()) {
            return first;
        }
        return flightCategorySeverityRank(first) >= flightCategorySeverityRank(second) ? first : second;
    }

    private static int flightCategorySeverityRank(String cat) {
        if (cat == null) return 0;
        return switch (cat.trim().toUpperCase(Locale.ROOT)) {
            case "LIFR" -> 3;
            case "IFR" -> 2;
            case "MVFR" -> 1;
            default -> 0;
        };
    }

    private static String deriveFlightConditions(Double windMs, Double gustMs, Double visM, Integer code) {
        double w = windMs != null ? windMs : 0.0;
        double g = gustMs != null ? gustMs : 0.0;
        double v = visM != null ? visM : 10000.0;
        int c = code != null ? code : 0;
        if (w > 12.0 || g > 15.0 || v < 1500.0 || c >= 95) {
            return "UNSAFE";
        }
        if (w > 9.0 || g > 12.0 || v < 5000.0 || c >= 61) {
            return "MARGINAL";
        }
        if (w > 5.0 || g > 8.0 || c >= 3) {
            return "ACCEPTABLE";
        }
        return "OPTIMAL";
    }

    private static String describeWmoCode(Integer code) {
        if (code == null) {
            return "Unknown";
        }
        return switch (code) {
            case 0 -> "Clear sky";
            case 1, 2, 3 -> "Partly cloudy";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 61, 63, 65 -> "Rain";
            case 71, 73, 75 -> "Snowfall";
            case 80, 81, 82 -> "Rain showers";
            case 95, 96, 99 -> "Thunderstorm";
            default -> "Weather code " + code;
        };
    }

    private static String fmt1(double val) {
        return String.format(Locale.US, "%.1f", val);
    }

    private static String fmt0(double val) {
        return String.format(Locale.US, "%.0f", val);
    }

    private static Double parseVisibilityMeters(JsonNode node) {
        if (node == null || node.isNull()) return null;
        if (node.isNumber()) return round1(node.asDouble() * STATUTE_MILE_TO_M);
        String raw = node.asText().trim();
        if (raw.isEmpty()) return null;
        boolean unlimitedPlus = raw.endsWith("+");
        String numeric = unlimitedPlus ? raw.substring(0, raw.length() - 1).trim() : raw;
        try {
            double sm = Double.parseDouble(numeric);
            if (unlimitedPlus && sm >= 6.0) {
                return 10000.0;
            }
            return round1(sm * STATUTE_MILE_TO_M);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static ZonedDateTime parseEpochOrIso(JsonNode primary, JsonNode secondary) {
        for (JsonNode n : new JsonNode[]{primary, secondary}) {
            if (n == null || n.isNull()) continue;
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

    private static Double arrayDouble(JsonNode arr, int idx) {
        return (arr != null && arr.isArray() && idx < arr.size() && arr.get(idx).isNumber()) ? arr.get(idx).asDouble() : null;
    }

    private static Integer arrayInt(JsonNode arr, int idx) {
        return (arr != null && arr.isArray() && idx < arr.size() && arr.get(idx).isNumber()) ? arr.get(idx).asInt() : null;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private static Double parseMetarQnhHpa(JsonNode node, String rawOb) {
        Double altim = numberOrNull(node, "altim");
        if (altim != null) {
            return altim <= 40.0 ? round1(altim * INHG_TO_HPA) : round1(altim);
        }
        if (rawOb != null) {
            String upper = rawOb.toUpperCase(Locale.ROOT);
            Matcher qMatcher = METAR_QNH_HPA_PATTERN.matcher(upper);
            if (qMatcher.find()) {
                return Double.parseDouble(qMatcher.group(1));
            }
            Matcher aMatcher = METAR_ALT_INHG_PATTERN.matcher(upper);
            if (aMatcher.find()) {
                return round1((Double.parseDouble(aMatcher.group(1)) / 100.0) * INHG_TO_HPA);
            }
        }
        return null;
    }

    private static Integer parseLowestCloudCeilingFt(JsonNode cloudArr, String rawOb) {
        Integer lowest = null;
        if (cloudArr != null && cloudArr.isArray()) {
            for (JsonNode c : cloudArr) {
                String cover = textOrNull(c, "cover");
                Integer base = intOrNull(c, "base");
                if (cover != null && base != null) {
                    String upper = cover.trim().toUpperCase(Locale.ROOT);
                    if ("BKN".equals(upper) || "OVC".equals(upper) || "VV".equals(upper)) {
                        lowest = lowest == null ? base : Math.min(lowest, base);
                    }
                }
            }
        }
        if (lowest == null && rawOb != null) {
            Matcher matcher = METAR_CEILING_PATTERN.matcher(rawOb.toUpperCase(Locale.ROOT));
            while (matcher.find()) {
                int ft = Integer.parseInt(matcher.group(2)) * 100;
                lowest = lowest == null ? ft : Math.min(lowest, ft);
            }
        }
        return lowest;
    }

    private static boolean hasConvectiveWeather(String wxStr, String rawOb) {
        for (String candidate : new String[]{wxStr, rawOb}) {
            if (candidate != null && METAR_CONVECTIVE_PATTERN.matcher(candidate.toUpperCase(Locale.ROOT)).find()) {
                return true;
            }
        }
        return false;
    }

    private static String deriveMetarPrecipitation(String wxStr, String rawOb) {
        String rawBody = rawOb != null ? rawOb.toUpperCase(Locale.ROOT).replaceFirst("\\bRMK\\b.*", "") : "";
        String combined = ((wxStr != null ? wxStr.toUpperCase(Locale.ROOT) + " " : "") + rawBody).trim();
        Matcher matcher = METAR_WX_TOKEN_PATTERN.matcher(combined);
        String best = "NONE";
        while (matcher.find()) {
            String token = matcher.group(1);
            if ("TSRA".equals(token)) return "TSRA";
            if ("SHRA".equals(token)) best = "SHRA";
            else if ("TSGR".equals(token) && !"SHRA".equals(best)) best = "TSGR";
            else if ("DZ".equals(token) && "NONE".equals(best)) best = "DZ";
            else if ("RA".equals(token) && ("NONE".equals(best) || "DZ".equals(best))) best = "RA";
            else if ("SN".equals(token) && "NONE".equals(best)) best = "SN";
            else if ("GR".equals(token) && "NONE".equals(best)) best = "GR";
        }
        return best;
    }

    private static boolean isMetarWindVariable(JsonNode node, String rawOb) {
        JsonNode wdir = node.get("wdir");
        if (wdir != null && wdir.isTextual() && "VRB".equalsIgnoreCase(wdir.asText().trim())) {
            return true;
        }
        return rawOb != null && rawOb.toUpperCase(Locale.ROOT).contains(" VRB");
    }

    private static String deriveWmoPrecipitation(Integer code, Double precipMm) {
        if (code == null) {
            return (precipMm != null && precipMm > 0.1) ? "RAIN" : "NONE";
        }
        if (code >= 95) return "THUNDERSTORM";
        if (code >= 80 && code <= 82) return "SHOWERS";
        if (code >= 61 && code <= 67) return "RAIN";
        if (code >= 51 && code <= 57) return "DRIZZLE";
        if ((code >= 71 && code <= 77) || (code >= 85 && code <= 86)) return "SNOW";
        return (precipMm != null && precipMm > 0.1) ? "RAIN" : "NONE";
    }
}
