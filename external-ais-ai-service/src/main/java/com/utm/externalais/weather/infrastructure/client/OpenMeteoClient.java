package com.utm.externalais.weather.infrastructure.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.externalais.weather.api.viewmodel.client.HubBriefVm;
import com.utm.externalais.weather.api.viewmodel.weather.CurrentWeatherVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherForecastVm;
import com.utm.externalais.weather.domain.policy.MetarTafParser;
import com.utm.externalais.weather.infrastructure.cache.SingleFlightTtlCache;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class OpenMeteoClient {

    private final UpstreamHttpExecutor httpExecutor;
    private final MetarTafParser parser;
    private final String openMeteoBaseUrl;
    private final SingleFlightTtlCache<CurrentWeatherVm> currentCache;
    private final SingleFlightTtlCache<WeatherForecastVm> forecastCache;

    public OpenMeteoClient(
            UpstreamHttpExecutor httpExecutor,
            MetarTafParser parser,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Value("${utm.weather.open-meteo-base-url:https://api.open-meteo.com}") String openMeteoBaseUrl) {
        this.httpExecutor = httpExecutor;
        this.parser = parser != null ? parser : new MetarTafParser();
        this.openMeteoBaseUrl = openMeteoBaseUrl.endsWith("/")
                ? openMeteoBaseUrl.substring(0, openMeteoBaseUrl.length() - 1)
                : openMeteoBaseUrl;
        this.currentCache = new SingleFlightTtlCache<>(300_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
        this.forecastCache = new SingleFlightTtlCache<>(900_000L, 15_000L, 512, redisTemplateProvider, new TypeReference<>() {});
    }

    public CurrentWeatherVm getCurrentWeather(HubBriefVm hub) {
        return currentCache.getStaleWhileRevalidate(
                "current:" + hub.id(),
                () -> fetchCurrent(hub),
                () -> buildFallbackCurrentWeather(hub));
    }

    public WeatherForecastVm getForecast(HubBriefVm hub) {
        return forecastCache.getStaleWhileRevalidate(
                "forecast:" + hub.id(),
                () -> fetchForecast(hub),
                () -> new WeatherForecastVm(
                        hub.id(), hub.name(), hub.location().lat(), hub.location().lng(),
                        ZonedDateTime.now(ZoneOffset.UTC), List.of()));
    }

    private CurrentWeatherVm fetchCurrent(HubBriefVm hub) {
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

            String flightCat = parser.deriveFlightCategory(visM != null ? visM : 10000.0);
            String flightCond = parser.deriveFlightConditions(windMs, gustMs, visM, code);
            Double pressureMsl = numberOrNull(cur, "pressure_msl");
            Double qnhHpa = pressureMsl != null ? pressureMsl : pressure;
            String qnhArea = hub.code() != null && !hub.code().isBlank() ? hub.code() + " TMA" : hub.name();
            boolean convective = code != null && code >= 95;
            String precipType = parser.deriveWmoPrecipitation(code, precip);
            boolean windVariable = windMs != null && windMs <= 3.1 && windDir == null;

            return new CurrentWeatherVm(
                    hub.id(), hub.name(), lat, lon, tempC, appTempC, humidity,
                    windMs, gustMs, windDir, visM != null ? visM : 10000.0,
                    clouds, pressure, precip, code, parser.describeWmoCode(code),
                    flightCat, flightCond, ZonedDateTime.now(ZoneOffset.UTC),
                    qnhHpa, qnhArea, null, convective, precipType, windVariable);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Open-Meteo current JSON", ex);
        }
    }

    private WeatherForecastVm fetchForecast(HubBriefVm hub) {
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
                            windMs, gustMs,
                            arrayInt(hourly.get("wind_direction_10m"), i),
                            arrayDouble(hourly.get("precipitation_probability"), i),
                            arrayDouble(hourly.get("precipitation"), i),
                            visM,
                            arrayInt(hourly.get("cloud_cover"), i),
                            code,
                            parser.describeWmoCode(code),
                            parser.deriveFlightConditions(windMs, gustMs, visM, code)));
                }
            }
            return new WeatherForecastVm(hub.id(), hub.name(), lat, lon, ZonedDateTime.now(ZoneOffset.UTC), items);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to parse Open-Meteo forecast JSON", ex);
        }
    }

    private static CurrentWeatherVm buildFallbackCurrentWeather(HubBriefVm hub) {
        return new CurrentWeatherVm(
                hub.id(), hub.name(), hub.location().lat(), hub.location().lng(),
                28.0, 30.0, 70, 3.0, 4.5, 180, 10000.0, 25, 1012.0, 0.0, 1,
                "Mainly clear (fallback)", "VFR", "OPTIMAL", ZonedDateTime.now(ZoneOffset.UTC));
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
}
