package com.utm.externalais.ai.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.externalais.ai.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.externalais.ai.api.viewmodel.client.MetarReportClientVm;
import com.utm.externalais.ai.api.viewmodel.client.NotamItemClientVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import com.utm.externalais.weather.api.WeatherAisFeedPort;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class InProcessWeatherAisAdapter {

    private static final long METAR_CACHE_TTL_MS = 60_000L;

    private final WeatherAisFeedPort weatherFeedPort;
    private final UpstreamDegradationTracker degradationTracker;
    private final Clock clock;

    private volatile CachedList<MetarReportClientVm> cachedMetarReports;

    public InProcessWeatherAisAdapter(
            WeatherAisFeedPort weatherFeedPort,
            UpstreamDegradationTracker degradationTracker,
            Clock clock) {
        this.weatherFeedPort = weatherFeedPort;
        this.degradationTracker = degradationTracker;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DegradedData<Optional<WeatherGoNoGoClientVm>> fetchWeatherGoNoGo(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return DegradedData.live(Optional.empty());
        }
        try {
            Optional<WeatherGoNoGoClientVm> result = weatherFeedPort.getWeatherGoNoGo(hubId.trim())
                    .map(w -> new WeatherGoNoGoClientVm(
                            w.hubId(),
                            w.hubName(),
                            w.verdict(),
                            w.windSpeedMs(),
                            w.windGustMs(),
                            w.windDirectionDeg(),
                            w.visibilityM(),
                            w.flightCategory(),
                            w.nearestStation(),
                            w.reasons()));
            return DegradedData.live(result);
        } catch (Exception ex) {
            degradationTracker.recordFailure("weather-ais", "getWeatherGoNoGo", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    public DegradedData<List<AdsbAircraftClientVm>> fetchAdsbAircraft() {
        try {
            List<AdsbAircraftClientVm> items = weatherFeedPort.getAdsbAircraft().stream()
                    .map(ac -> new AdsbAircraftClientVm(
                            ac.hex(),
                            ac.callsign(),
                            ac.lat(),
                            ac.lon(),
                            ac.altitudeFt(),
                            ac.groundSpeedKt(),
                            ac.trackDeg(),
                            ac.verticalRateFpm(),
                            ac.onGround()))
                    .toList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("weather-ais", "getAdsbAircraft", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    public DegradedData<List<NotamItemClientVm>> fetchNotams() {
        try {
            List<NotamItemClientVm> items = weatherFeedPort.getNotams().stream()
                    .map(n -> new NotamItemClientVm(
                            n.id(),
                            null,
                            n.icaoLocation(),
                            n.subject(),
                            n.significance(),
                            n.scope(),
                            n.text(),
                            n.latitude(),
                            n.longitude(),
                            n.radiusNm(),
                            n.lowerFt(),
                            n.upperFt(),
                            n.lowerLimitM(),
                            n.upperLimitM(),
                            n.effectiveStart(),
                            n.effectiveEnd(),
                            n.permanent()))
                    .toList();
            return DegradedData.live(items);
        } catch (Exception ex) {
            degradationTracker.recordFailure("weather-ais", "getNotams", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    public DegradedData<List<MetarReportClientVm>> fetchMetarReports() {
        long nowMs = clock.millis();
        CachedList<MetarReportClientVm> snapshot = cachedMetarReports;
        if (snapshot != null && nowMs - snapshot.fetchedAtMs() < METAR_CACHE_TTL_MS) {
            return DegradedData.live(snapshot.items(), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
        }
        try {
            List<MetarReportClientVm> items = weatherFeedPort.getMetarReports().stream()
                    .map(m -> new MetarReportClientVm(
                            m.icaoId(), m.latitude(), m.longitude(), m.windSpeedMs(), m.windGustMs()))
                    .toList();
            long fetchedAt = clock.millis();
            cachedMetarReports = new CachedList<>(items, fetchedAt);
            return DegradedData.live(items, Instant.ofEpochMilli(fetchedAt));
        } catch (Exception ex) {
            if (snapshot != null) {
                degradationTracker.recordStaleFallback("weather-ais", "getMetarReports", ex);
                return DegradedData.staleCache(
                        snapshot.items(), List.of("weather-ais"), Instant.ofEpochMilli(snapshot.fetchedAtMs()));
            }
            degradationTracker.recordFailure("weather-ais", "getMetarReports", ex);
            return DegradedData.unavailable("weather-ais");
        }
    }

    private record CachedList<T>(List<T> items, long fetchedAtMs) {
    }
}
