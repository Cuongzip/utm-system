package com.utm.safety.foresight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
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
import java.util.concurrent.locks.ReentrantLock;

@Component
@Slf4j
public class RedisForesightAisReader {

    static final long SWR_TTL_MS = 2_000L;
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
    private final ReentrantLock adsbLock = new ReentrantLock();
    private final ReentrantLock metarLock = new ReentrantLock();

    private volatile CachedFeed<AdsbAircraftClientVm> cachedAdsb;
    private volatile CachedFeed<MetarReportClientVm> cachedMetar;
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
        Instant now = clock.instant();
        CachedFeed<AdsbAircraftClientVm> existing = cachedAdsb;
        if (isFresh(existing, now)) {
            return existing.response();
        }
        adsbLock.lock();
        try {
            now = clock.instant();
            existing = cachedAdsb;
            if (isFresh(existing, now)) {
                return existing.response();
            }
            CachedFeed<AdsbAircraftClientVm> refreshed = loadAdsbAircraft(now);
            cachedAdsb = refreshed;
            return refreshed.response();
        } finally {
            adsbLock.unlock();
        }
    }

    private CachedFeed<AdsbAircraftClientVm> loadAdsbAircraft(Instant now) {
        long nowMs = now.toEpochMilli();
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        if (redisTemplate == null) {
            return new CachedFeed<>(DegradedData.unavailable(ADSB_SOURCE), null, nowMs);
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.ADSB_LIVE);
            if (raw == null || raw.isBlank()) {
                return new CachedFeed<>(DegradedData.unavailable(ADSB_SOURCE), null, nowMs);
            }
            AisSnapshotEnvelope<AdsbLiveSnapshot> envelope = objectMapper.readValue(raw, ADSB_ENVELOPE_TYPE);
            if (envelope == null) {
                return new CachedFeed<>(DegradedData.unavailable(ADSB_SOURCE), null, nowMs);
            }
            DegradedData<AdsbLiveSnapshot> degraded = envelope.toDegradedData(now, ADSB_SOURCE);
            if (!degraded.isAvailable()) {
                return new CachedFeed<>(
                        DegradedData.unavailable(degraded.degradedSources(), degraded.asOf()),
                        envelope.staleAfter(), nowMs);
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
            return new CachedFeed<>(
                    new DegradedData<>(degraded.status(), aircraft, degraded.degradedSources(), degraded.asOf()),
                    envelope.staleAfter(), nowMs);
        } catch (Exception ex) {
            if (degradationTracker != null) {
                degradationTracker.recordFailure(ADSB_SOURCE, "getAdsbAircraft", ex);
            } else {
                log.warn("Failed to read ADS-B snapshot from Redis: {}", ex.getMessage());
            }
            return new CachedFeed<>(DegradedData.unavailable(ADSB_SOURCE), null, nowMs);
        }
    }

    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        Instant now = clock.instant();
        CachedFeed<MetarReportClientVm> existing = cachedMetar;
        if (isFresh(existing, now)) {
            return existing.response();
        }
        metarLock.lock();
        try {
            now = clock.instant();
            existing = cachedMetar;
            if (isFresh(existing, now)) {
                return existing.response();
            }
            CachedFeed<MetarReportClientVm> refreshed = loadMetarReports(now);
            cachedMetar = refreshed;
            return refreshed.response();
        } finally {
            metarLock.unlock();
        }
    }

    private CachedFeed<MetarReportClientVm> loadMetarReports(Instant now) {
        long nowMs = now.toEpochMilli();
        StringRedisTemplate redisTemplate = resolveRedisTemplate();
        CachedList<MetarReportClientVm> snapshot = lastKnownMetar;
        if (redisTemplate == null) {
            DegradedData<List<MetarReportClientVm>> res = snapshot != null
                    ? DegradedData.staleCache(snapshot.items(), List.of(METAR_SOURCE), snapshot.asOf())
                    : DegradedData.unavailable(METAR_SOURCE);
            return new CachedFeed<>(res, null, nowMs);
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.WEATHER_METAR);
            if (raw == null || raw.isBlank()) {
                DegradedData<List<MetarReportClientVm>> res = snapshot != null
                        ? DegradedData.staleCache(snapshot.items(), List.of(METAR_SOURCE), snapshot.asOf())
                        : DegradedData.unavailable(METAR_SOURCE);
                return new CachedFeed<>(res, null, nowMs);
            }
            AisSnapshotEnvelope<MetarFeedSnapshot> envelope = objectMapper.readValue(raw, METAR_ENVELOPE_TYPE);
            if (envelope == null) {
                return new CachedFeed<>(DegradedData.unavailable(METAR_SOURCE), null, nowMs);
            }
            DegradedData<MetarFeedSnapshot> degraded = envelope.toDegradedData(now, METAR_SOURCE);
            if (!degraded.isAvailable()) {
                return new CachedFeed<>(
                        DegradedData.unavailable(degraded.degradedSources(), degraded.asOf()),
                        envelope.staleAfter(), nowMs);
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
            return new CachedFeed<>(
                    new DegradedData<>(degraded.status(), reports, degraded.degradedSources(), degraded.asOf()),
                    envelope.staleAfter(), nowMs);
        } catch (Exception ex) {
            if (snapshot != null) {
                if (degradationTracker != null) {
                    degradationTracker.recordStaleFallback(METAR_SOURCE, "getMetarReports", ex);
                }
                return new CachedFeed<>(
                        DegradedData.staleCache(snapshot.items(), List.of(METAR_SOURCE), snapshot.asOf()),
                        null, nowMs);
            }
            if (degradationTracker != null) {
                degradationTracker.recordFailure(METAR_SOURCE, "getMetarReports", ex);
            } else {
                log.warn("Failed to read METAR snapshot from Redis: {}", ex.getMessage());
            }
            return new CachedFeed<>(DegradedData.unavailable(METAR_SOURCE), null, nowMs);
        }
    }

    private static <T> boolean isFresh(CachedFeed<T> cached, Instant now) {
        if (cached == null) return false;
        long nowMs = now.toEpochMilli();
        if (nowMs < cached.fetchedAtMs() || (nowMs - cached.fetchedAtMs()) >= SWR_TTL_MS) return false;
        return !cached.response().isLive() || cached.staleAfter() == null || !now.isAfter(cached.staleAfter());
    }

    private StringRedisTemplate resolveRedisTemplate() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private record CachedFeed<T>(DegradedData<List<T>> response, Instant staleAfter, long fetchedAtMs) {
    }

    private record CachedList<T>(List<T> items, Instant asOf) {
    }
}
