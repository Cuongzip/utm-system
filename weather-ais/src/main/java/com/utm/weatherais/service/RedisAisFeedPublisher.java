package com.utm.weatherais.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AdsbLiveSnapshot.AdsbAircraftSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.OpenaipZonesSnapshot;
import com.utm.contracts.ais.OpenaipZonesSnapshot.OpenaipZoneSnapshot;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.weatherais.service.client.HubClientService;
import com.utm.weatherais.viewmodel.adsb.AdsbFeedVm;
import com.utm.weatherais.viewmodel.client.HubBriefVm;
import com.utm.weatherais.viewmodel.openaip.OpenaipFeedVm;
import com.utm.weatherais.viewmodel.weather.WeatherGoNoGoVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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

    @Autowired
    public RedisAisFeedPublisher(
            OpenaipService openaipService,
            WeatherService weatherService,
            AdsbService adsbService,
            HubClientService hubClientService,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Autowired(required = false) ObjectMapper objectMapper) {
        this(openaipService, weatherService, adsbService, hubClientService,
                redisTemplateProvider, objectMapper, Clock.systemUTC());
    }

    RedisAisFeedPublisher(
            OpenaipService openaipService,
            WeatherService weatherService,
            AdsbService adsbService,
            HubClientService hubClientService,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            Clock clock) {
        this.openaipService = openaipService;
        this.weatherService = weatherService;
        this.adsbService = adsbService;
        this.hubClientService = hubClientService;
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper != null ? objectMapper : CommonJacksonConfig.SHARED_MAPPER;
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
        for (HubBriefVm hub : hubs) {
            if (hub != null && hub.id() != null && !hub.id().isBlank()) {
                publishHubWeather(hub.id().trim(), redisTemplate);
            }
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
        try {
            WeatherGoNoGoVm goNoGo = weatherService.getGoNoGo(hubId);
            if (goNoGo == null) {
                return;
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
                    evaluatedAt
            );
            writeEnvelope(redisTemplate, AisRedisKeys.weatherHubKey(hubId), snapshot,
                    now, AisRedisKeys.WEATHER_HUB_FRESHNESS, AisRedisKeys.WEATHER_HUB_TTL, WEATHER_SOURCE);
        } catch (Exception ex) {
            log.warn("Failed to publish weather snapshot for hub {} to Redis: {}", hubId, ex.getMessage());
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
                                    ac.onGround()))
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
}
