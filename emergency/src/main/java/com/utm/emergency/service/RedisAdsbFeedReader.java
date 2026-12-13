package com.utm.emergency.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.common.DegradedData;
import com.utm.emergency.viewmodel.client.AdsbAircraftBriefVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class RedisAdsbFeedReader implements AdsbFeedReader {

    private static final String SOURCE = "weather-ais-adsb-redis";
    private static final TypeReference<AisSnapshotEnvelope<AdsbLiveSnapshot>> ENVELOPE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public RedisAdsbFeedReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            @Autowired(required = false) ObjectMapper objectMapper) {
        this(redisTemplateProvider, objectMapper, Clock.systemUTC());
    }

    RedisAdsbFeedReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            Clock clock) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.objectMapper = objectMapper != null ? objectMapper : CommonJacksonConfig.SHARED_MAPPER;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    public DegradedData<List<AdsbAircraftBriefVm>> getLiveAircraft() {
        StringRedisTemplate redisTemplate = redisTemplateProvider != null
                ? redisTemplateProvider.getIfAvailable()
                : null;
        if (redisTemplate == null) {
            log.warn("Redis template unavailable while reading ADS-B snapshot from {}", AisRedisKeys.ADSB_LIVE);
            return DegradedData.unavailable(SOURCE);
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.ADSB_LIVE);
            if (raw == null || raw.isBlank()) {
                log.debug("Cold Redis cache for ADS-B key {}", AisRedisKeys.ADSB_LIVE);
                return DegradedData.unavailable(SOURCE);
            }
            AisSnapshotEnvelope<AdsbLiveSnapshot> envelope = objectMapper.readValue(raw, ENVELOPE_TYPE);
            if (envelope == null) {
                return DegradedData.unavailable(SOURCE);
            }
            DegradedData<AdsbLiveSnapshot> degradedSnapshot = envelope.toDegradedData(clock.instant(), SOURCE);
            if (!degradedSnapshot.isAvailable()) {
                return DegradedData.unavailable(degradedSnapshot.degradedSources(), degradedSnapshot.asOf());
            }
            List<AdsbAircraftBriefVm> aircraft = degradedSnapshot.data().aircraft().stream()
                    .filter(Objects::nonNull)
                    .map(ac -> new AdsbAircraftBriefVm(
                            ac.hex(),
                            ac.callsign(),
                            ac.latitude(),
                            ac.longitude(),
                            ac.altitudeM(),
                            ac.altitudeFt(),
                            ac.onGround()))
                    .toList();
            return new DegradedData<>(
                    degradedSnapshot.status(),
                    aircraft,
                    degradedSnapshot.degradedSources(),
                    degradedSnapshot.asOf());
        } catch (Exception ex) {
            log.warn("Failed to read ADS-B snapshot from Redis key {}: {}", AisRedisKeys.ADSB_LIVE, ex.getMessage());
            return DegradedData.unavailable(SOURCE);
        }
    }
}
