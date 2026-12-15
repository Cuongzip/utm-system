package com.utm.safety.foresight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.contracts.ais.AdsbLiveSnapshot;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.ais.MetarFeedSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.foresight.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.safety.foresight.api.viewmodel.client.MetarReportClientVm;
import com.utm.safety.foresight.infrastructure.client.ForesightUpstreamDegradationTracker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Component
@Slf4j
public class RedisForesightAisReader {

    private static final String ADSB_SOURCE = "weather-ais-adsb-redis";
    private static final String METAR_SOURCE = "weather-ais-metar-redis";
    private static final TypeReference<AisSnapshotEnvelope<AdsbLiveSnapshot>> ADSB_ENVELOPE_TYPE =
            new TypeReference<>() {
            };
    private static final TypeReference<AisSnapshotEnvelope<MetarFeedSnapshot>> METAR_ENVELOPE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;
    private final ForesightUpstreamDegradationTracker degradationTracker;
    private final Clock clock;

    private volatile CachedList<MetarReportClientVm> lastKnownMetar;

    public RedisForesightAisReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            ForesightUpstreamDegradationTracker degradationTracker,
            Clock clock) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
        this.degradationTracker = degradationTracker;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DegradedData<List<AdsbAircraftClientVm>> fetchAdsbAircraft() {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null) {
            return DegradedData.unavailable(ADSB_SOURCE);
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.ADSB_LIVE);
            if (raw == null || raw.isBlank()) {
                return DegradedData.unavailable(ADSB_SOURCE);
            }
            AisSnapshotEnvelope<AdsbLiveSnapshot> envelope = objectMapper.readValue(raw, ADSB_ENVELOPE_TYPE);
            if (envelope == null) {
                return DegradedData.unavailable(ADSB_SOURCE);
            }
            DegradedData<AdsbLiveSnapshot> degraded = envelope.toDegradedData(clock.instant(), ADSB_SOURCE);
            if (!degraded.isAvailable()) {
                return DegradedData.unavailable(degraded.degradedSources(), degraded.asOf());
            }
            List<AdsbAircraftClientVm> aircraft = degraded.data().aircraft().stream()
                    .filter(Objects::nonNull)
                    .map(ac -> new AdsbAircraftClientVm(
                            ac.hex(),
                            ac.callsign(),
                            ac.latitude(),
                            ac.longitude(),
                            ac.altitudeFt() != null
                                    ? ac.altitudeFt()
                                    : (ac.altitudeM() != null ? ac.altitudeM() / 0.3048 : null),
                            ac.groundSpeedKt(),
                            ac.trackDeg(),
                            ac.verticalRateFpm(),
                            ac.onGround()))
                    .toList();
            return new DegradedData<>(degraded.status(), aircraft, degraded.degradedSources(), degraded.asOf());
        } catch (Exception ex) {
            if (degradationTracker != null) {
                degradationTracker.recordFailure(ADSB_SOURCE, "getAdsbAircraft", ex);
            } else {
                log.warn("Failed to read ADS-B snapshot from Redis: {}", ex.getMessage());
            }
            return DegradedData.unavailable(ADSB_SOURCE);
        }
    }

    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        CachedList<MetarReportClientVm> snapshot = lastKnownMetar;
        if (redisTemplate == null) {
            return snapshot != null
                    ? DegradedData.staleCache(snapshot.items(), List.of(METAR_SOURCE), snapshot.asOf())
                    : DegradedData.unavailable(METAR_SOURCE);
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.WEATHER_METAR);
            if (raw == null || raw.isBlank()) {
                return snapshot != null
                        ? DegradedData.staleCache(snapshot.items(), List.of(METAR_SOURCE), snapshot.asOf())
                        : DegradedData.unavailable(METAR_SOURCE);
            }
            AisSnapshotEnvelope<MetarFeedSnapshot> envelope = objectMapper.readValue(raw, METAR_ENVELOPE_TYPE);
            if (envelope == null) {
                return DegradedData.unavailable(METAR_SOURCE);
            }
            DegradedData<MetarFeedSnapshot> degraded = envelope.toDegradedData(clock.instant(), METAR_SOURCE);
            if (!degraded.isAvailable()) {
                return DegradedData.unavailable(degraded.degradedSources(), degraded.asOf());
            }
            List<MetarReportClientVm> reports = degraded.data().reports().stream()
                    .filter(Objects::nonNull)
                    .map(r -> new MetarReportClientVm(
                            r.icaoId(),
                            r.latitude(),
                            r.longitude(),
                            r.windSpeedMs(),
                            r.windGustMs()))
                    .toList();
            lastKnownMetar = new CachedList<>(reports, degraded.asOf());
            return new DegradedData<>(degraded.status(), reports, degraded.degradedSources(), degraded.asOf());
        } catch (Exception ex) {
            if (snapshot != null) {
                if (degradationTracker != null) {
                    degradationTracker.recordStaleFallback(METAR_SOURCE, "getMetarReports", ex);
                }
                return DegradedData.staleCache(snapshot.items(), List.of(METAR_SOURCE), snapshot.asOf());
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure(METAR_SOURCE, "getMetarReports", ex);
            } else {
                log.warn("Failed to read METAR snapshot from Redis: {}", ex.getMessage());
            }
            return DegradedData.unavailable(METAR_SOURCE);
        }
    }

    private StringRedisTemplate resolveRedisTemplate() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private record CachedList<T>(List<T> items, Instant asOf) {
    }
}
