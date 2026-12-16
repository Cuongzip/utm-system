package com.utm.externalais.weather.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AdsbLiveSnapshot.AdsbAircraftSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.MetarFeedSnapshot;
import com.utm.contracts.ais.MetarFeedSnapshot.MetarStationSnapshot;
import com.utm.contracts.ais.OpenaipZonesSnapshot;
import com.utm.contracts.ais.OpenaipZonesSnapshot.OpenaipZoneSnapshot;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.externalais.weather.api.viewmodel.adsb.AdsbFeedVm;
import com.utm.externalais.weather.api.viewmodel.client.HubBriefVm;
import com.utm.externalais.weather.api.viewmodel.openaip.OpenaipFeedVm;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;
import com.utm.externalais.weather.application.AdsbService;
import com.utm.externalais.weather.application.OpenaipService;
import com.utm.externalais.weather.application.WeatherService;
import com.utm.externalais.weather.infrastructure.client.HubClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class RedisAisFeedPublisher {

    private static final String OPENAIP_SOURCE = "weather-ais-openaip";
    private static final String WEATHER_SOURCE = "weather-ais-redis";
    private static final String ADSB_SOURCE = "weather-ais-adsb-redis";

    private final OpenaipService openaipService;
    private final WeatherService weatherService;
    private final AdsbService adsbService;
    private final HubClientService hubClientService;
    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public RedisAisFeedPublisher(
            OpenaipService openaipService,
            WeatherService weatherService,
            AdsbService adsbService,
            HubClientService hubClientService,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock) {
        this.openaipService = openaipService;
        this.weatherService = weatherService;
        this.adsbService = adsbService;
        this.hubClientService = hubClientService;
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolvedMapper = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolvedMapper != null ? resolvedMapper : CommonJacksonConfig.SHARED_MAPPER;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Scheduled(
            fixedDelayString = "${utm.ais.redis.openaip-refresh-ms:900000}",
            initialDelayString = "${utm.ais.redis.initial-delay-ms:10000}"
    )
    public void publishOpenaipZones() {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null || openaipService == null) {
            return;
        }
        try {
            OpenaipFeedVm feed = openaipService.getAirspaces(null);
            if (feed == null) {
                return;
            }
            Instant now = clock.instant();
            List<OpenaipZoneSnapshot> zones = feed.airspaces() != null
                    ? feed.airspaces().stream()
                            .filter(Objects::nonNull)
                            .map(z -> new OpenaipZoneSnapshot(
                                    z.id(),
                                    z.name(),
                                    z.type(),
                                    z.severity(),
                                    z.lowerLimitM(),
                                    z.upperLimitM(),
                                    z.geometry()))
                            .toList()
                    : List.of();
            Instant updatedAt = feed.updatedAt() != null ? feed.updatedAt().toInstant() : now;
            OpenaipZonesSnapshot snapshot = new OpenaipZonesSnapshot(
                    zones.size(), feed.enabled(), feed.country(), updatedAt, zones);
            writeEnvelope(redisTemplate, AisRedisKeys.OPENAIP_ZONES, snapshot,
                    now, AisRedisKeys.OPENAIP_FRESHNESS, AisRedisKeys.OPENAIP_TTL, OPENAIP_SOURCE);
        } catch (Exception ex) {
            log.warn("Failed to publish OpenAIP zones to Redis: {}", ex.getMessage());
        }
    }

    @Scheduled(
            fixedDelayString = "${utm.ais.redis.weather-refresh-ms:120000}",
            initialDelayString = "${utm.ais.redis.initial-delay-ms:10000}"
    )
    public void publishAllHubWeather() {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null || weatherService == null || hubClientService == null) {
            return;
        }
        List<HubBriefVm> hubs = hubClientService.getAllActiveHubs();
        if (hubs == null || hubs.isEmpty()) {
            return;
        }
        List<PendingWeatherWrite> writes = new ArrayList<>(hubs.size());
        for (HubBriefVm hub : hubs) {
            if (hub != null && hub.id() != null && !hub.id().isBlank()) {
                PendingWeatherWrite write = prepareHubWeatherWrite(hub.id().trim());
                if (write != null) {
                    writes.add(write);
                }
            }
        }
        if (writes.isEmpty()) {
            return;
        }
        if (writes.size() == 1) {
            PendingWeatherWrite single = writes.getFirst();
            try {
                redisTemplate.opsForValue().set(single.key(), single.json(), AisRedisKeys.WEATHER_HUB_TTL);
            } catch (Exception ex) {
                log.warn("Failed to publish weather snapshot for key {} to Redis: {}", single.key(), ex.getMessage());
            }
            return;
        }
        long ttlSeconds = Math.max(1L, AisRedisKeys.WEATHER_HUB_TTL.toSeconds());
        try {
            redisTemplate.executePipelined((RedisCallback<Object>) connection -> {
                var stringCommands = connection.stringCommands();
                for (PendingWeatherWrite write : writes) {
                    stringCommands.setEx(
                            write.key().getBytes(StandardCharsets.UTF_8),
                            ttlSeconds,
                            write.json().getBytes(StandardCharsets.UTF_8));
                }
                return null;
            });
        } catch (Exception ex) {
            log.warn("Failed to pipeline {} hub weather snapshots to Redis: {}", writes.size(), ex.getMessage());
        }
    }

    public void publishHubWeather(String hubId) {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null || weatherService == null || hubId == null || hubId.isBlank()) {
            return;
        }
        publishHubWeather(hubId.trim(), redisTemplate);
    }

    private void publishHubWeather(String hubId, StringRedisTemplate redisTemplate) {
        PendingWeatherWrite write = prepareHubWeatherWrite(hubId);
        if (write == null) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(write.key(), write.json(), AisRedisKeys.WEATHER_HUB_TTL);
        } catch (Exception ex) {
            log.warn("Failed to publish weather snapshot for hub {} to Redis: {}", hubId, ex.getMessage());
        }
    }

    private PendingWeatherWrite prepareHubWeatherWrite(String hubId) {
        try {
            WeatherGoNoGoVm goNoGo = weatherService.getGoNoGo(hubId);
            if (goNoGo == null) {
                return null;
            }
            Instant now = clock.instant();
            Instant evaluatedAt = goNoGo.evaluatedAt() != null ? goNoGo.evaluatedAt().toInstant() : now;
            WeatherGoNoGoSnapshot snapshot = new WeatherGoNoGoSnapshot(
                    goNoGo.hubId() != null ? goNoGo.hubId() : hubId,
                    goNoGo.hubName(),
                    goNoGo.verdict(),
                    goNoGo.windSpeedMs(),
                    goNoGo.windGustMs(),
                    goNoGo.windDirectionDeg(),
                    goNoGo.visibilityM(),
                    goNoGo.flightCategory(),
                    goNoGo.nearestStation(),
                    goNoGo.windSource(),
                    goNoGo.reasons(),
                    goNoGo.qnhHpa(),
                    goNoGo.lowestCloudCeilingFtAgl(),
                    goNoGo.convectiveActivity(),
                    goNoGo.precipitationType(),
                    goNoGo.windVariable(),
                    evaluatedAt);
            AisSnapshotEnvelope<WeatherGoNoGoSnapshot> envelope = AisSnapshotEnvelope.fresh(
                    snapshot, now, AisRedisKeys.WEATHER_HUB_FRESHNESS, WEATHER_SOURCE);
            return new PendingWeatherWrite(AisRedisKeys.weatherHubKey(hubId), objectMapper.writeValueAsString(envelope));
        } catch (Exception ex) {
            log.warn("Failed to publish weather snapshot for hub {} to Redis: {}", hubId, ex.getMessage());
            return null;
        }
    }

    @Scheduled(
            fixedDelayString = "${utm.ais.redis.metar-refresh-ms:120000}",
            initialDelayString = "${utm.ais.redis.initial-delay-ms:10000}"
    )
    public void publishMetarFeed() {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null || weatherService == null) {
            return;
        }
        try {
            List<MetarReportVm> reports = weatherService.getMetar(null);
            if (reports == null) {
                return;
            }
            Instant now = clock.instant();
            List<MetarStationSnapshot> stations = reports.stream()
                    .filter(Objects::nonNull)
                    .map(m -> new MetarStationSnapshot(
                            m.icaoId(),
                            m.stationName(),
                            m.latitude(),
                            m.longitude(),
                            m.windSpeedMs(),
                            m.windGustMs(),
                            m.windDirectionDeg(),
                            m.flightCategory()))
                    .toList();
            MetarFeedSnapshot snapshot = new MetarFeedSnapshot(stations.size(), now, stations);
            writeEnvelope(redisTemplate, AisRedisKeys.WEATHER_METAR, snapshot,
                    now, AisRedisKeys.WEATHER_METAR_FRESHNESS, AisRedisKeys.WEATHER_METAR_TTL, WEATHER_SOURCE);
        } catch (Exception ex) {
            log.warn("Failed to publish METAR wind snapshot to Redis: {}", ex.getMessage());
        }
    }

    @Scheduled(
            fixedDelayString = "${utm.ais.redis.adsb-refresh-ms:15000}",
            initialDelayString = "${utm.ais.redis.initial-delay-ms:10000}"
    )
    public void publishAdsbLive() {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null || adsbService == null) {
            return;
        }
        try {
            AdsbFeedVm feed = adsbService.getAircraft();
            if (feed == null) {
                return;
            }
            Instant now = clock.instant();
            List<AdsbAircraftSnapshot> aircraft = feed.aircraft() != null
                    ? feed.aircraft().stream()
                            .filter(Objects::nonNull)
                            .map(ac -> new AdsbAircraftSnapshot(
                                    ac.hex(),
                                    ac.callsign(),
                                    ac.latitude(),
                                    ac.longitude(),
                                    ac.altitudeM(),
                                    ac.altitudeFt(),
                                    ac.onGround(),
                                    ac.headingDeg(),
                                    ac.groundSpeedKt(),
                                    ac.verticalRateFpm()))
                            .toList()
                    : List.of();
            Instant updatedAt = feed.updatedAt() != null ? feed.updatedAt().toInstant() : now;
            AdsbLiveSnapshot snapshot = new AdsbLiveSnapshot(aircraft.size(), updatedAt, aircraft);
            writeEnvelope(redisTemplate, AisRedisKeys.ADSB_LIVE, snapshot,
                    now, AisRedisKeys.ADSB_FRESHNESS, AisRedisKeys.ADSB_TTL, ADSB_SOURCE);
        } catch (Exception ex) {
            log.warn("Failed to publish live ADS-B snapshot to Redis: {}", ex.getMessage());
        }
    }

    private StringRedisTemplate resolveRedisTemplate() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private <T> void writeEnvelope(
            StringRedisTemplate redisTemplate,
            String key,
            T payload,
            Instant fetchedAt,
            Duration freshnessWindow,
            Duration ttl,
            String source) throws Exception {
        AisSnapshotEnvelope<T> envelope = AisSnapshotEnvelope.fresh(payload, fetchedAt, freshnessWindow, source);
        String json = objectMapper.writeValueAsString(envelope);
        redisTemplate.opsForValue().set(key, json, ttl);
    }

    private record PendingWeatherWrite(String key, String json) {
    }
}
