package com.utm.backofficebff;

import com.utm.backofficebff.infrastructure.BffReactiveCache;
import com.utm.backofficebff.infrastructure.BffUpstreamDegradationTracker;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.service.DashboardSnapshotService;
import com.utm.backofficebff.service.FlightReplayDossierService;
import com.utm.backofficebff.service.LiveAlertsFeedService;
import com.utm.backofficebff.viewmodel.DashboardSnapshotVm;
import com.utm.backofficebff.viewmodel.FlightReplayDossierVm;
import com.utm.backofficebff.viewmodel.LiveAlertsFeedVm;
import com.utm.contracts.config.UtmServiceUrlsProperties;
import com.utm.starter.benchmark.HttpCallCounter;
import com.utm.starter.benchmark.HttpCallCounter.Snapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Clock;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("I/O Benchmark: backoffice-bff Upstream HTTP Fan-Out")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class BffFanOutIoBenchmarkTest {

    @Test
    void measureLiveAlertsFeedAndDashboardSnapshotFanOut() {
        HttpCallCounter counter = new HttpCallCounter();
        String alertsJson = buildAlertsJson(50);
        String flightsBatchJson = buildBatchItemsJson("f-", "flightNumber", "FL-", 50);
        String dronesBatchJson = buildBatchItemsJson("d-", "registrationNumber", "VN-", 50);
        String hubsBatchJson = buildBatchItemsJson("h-", "code", "HUB-", 50);
        String flightsJson = "[{\"id\":\"f-1\",\"status\":\"active\"},{\"id\":\"f-2\",\"status\":\"completed\"}]";
        String hubsJson = "[{\"id\":\"h-1\",\"status\":\"active\"}]";
        String dronesJson = "[{\"id\":\"d-1\",\"status\":\"available\"}]";
        String flightDetailJson = "{\"id\":\"f-1\",\"flightNumber\":\"FL-1\",\"status\":\"completed\","
                + "\"droneId\":\"d-1\",\"departureHubId\":\"h-0\",\"arrivalHubId\":\"h-1\",\"actualLandingHubId\":\"h-2\"}";
        String commandsJson = "[{\"id\":\"c-1\",\"parameters\":{\"targetHubId\":\"h-3\"}},"
                + "{\"id\":\"c-2\",\"parameters\":{\"targetHubId\":\"h-4\"}}]";

        ExchangeFunction exchange = request -> {
            URI uri = request.url();
            counter.record(request.method().name(), uri);
            String path = uri.getRawPath();
            String body = switch (path) {
                case "/api/v1/alerts/active" -> alertsJson;
                case "/api/v1/flights/batch" -> flightsBatchJson;
                case "/api/v1/drones/batch" -> dronesBatchJson;
                case "/api/v1/hubs/batch" -> hubsBatchJson;
                case "/api/v1/flights" -> flightsJson;
                case "/api/v1/hubs" -> hubsJson;
                case "/api/v1/drones" -> dronesJson;
                case "/api/v1/flights/f-1" -> flightDetailJson;
                case "/api/v1/flights/f-1/conformance" -> "{\"flightId\":\"f-1\",\"status\":\"conformant\"}";
                case "/api/v1/commands/flight/f-1" -> commandsJson;
                case "/api/v1/drones/d-1" -> "{\"id\":\"d-1\",\"registrationNumber\":\"VN-001\"}";
                default -> "[]";
            };
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body(body)
                    .build());
        };

        WebClient webClient = WebClient.builder().exchangeFunction(exchange).build();
        BffUpstreamWebClient upstream = new BffUpstreamWebClient(
                webClient, new BffUpstreamDegradationTracker(null), 5000L);
        UtmServiceUrlsProperties urls = new UtmServiceUrlsProperties();
        BffReactiveCache cache = new BffReactiveCache(Clock.systemUTC(), 5_000L, 15_000L, 15_000L, 2_048);

        LiveAlertsFeedService alertsFeed = new LiveAlertsFeedService(upstream, urls, cache);
        DashboardSnapshotService dashboard = new DashboardSnapshotService(upstream, urls, cache);
        FlightReplayDossierService replay = new FlightReplayDossierService(upstream, urls, cache);

        // Warm JIT
        alertsFeed.getLiveFeed("tok", "en").block();
        dashboard.getSnapshot("tok", "en").block();
        replay.getReplayDossier("f-1", "tok", "en").block();

        cache.clear();
        counter.reset();
        long t0 = System.nanoTime();
        LiveAlertsFeedVm feedCold = alertsFeed.getLiveFeed("tok", "en").block();
        double feedColdMs = (System.nanoTime() - t0) / 1_000_000.0;
        Snapshot feedColdSnap = counter.snapshot();
        assertThat(feedCold).isNotNull();
        assertThat(feedCold.flights()).hasSize(50);
        assertThat(feedCold.drones()).hasSize(50);
        assertThat(feedCold.hubs()).hasSize(50);
        assertThat(feedColdSnap.totalCalls()).isLessThanOrEqualTo(6);

        counter.reset();
        long t0w = System.nanoTime();
        LiveAlertsFeedVm feedWarm = alertsFeed.getLiveFeed("tok", "en").block();
        double feedWarmMs = (System.nanoTime() - t0w) / 1_000_000.0;
        Snapshot feedWarmSnap = counter.snapshot();
        assertThat(feedWarm.flights()).isEqualTo(feedCold.flights());
        assertThat(feedWarmSnap.totalCalls()).isLessThanOrEqualTo(3);

        System.out.printf(Locale.US,
                "[IO-BENCH] backoffice-bff LiveAlertsFeedService(50 alerts) cold => %.3f ms, http=%s | warm => %.3f ms, http=%s%n",
                feedColdMs, feedColdSnap.formatSummary(), feedWarmMs, feedWarmSnap.formatSummary());

        cache.clear();
        counter.reset();
        long t1 = System.nanoTime();
        DashboardSnapshotVm dashCold = dashboard.getSnapshot("tok", "en").block();
        double dashColdMs = (System.nanoTime() - t1) / 1_000_000.0;
        Snapshot dashColdSnap = counter.snapshot();
        assertThat(dashCold).isNotNull();
        assertThat(dashColdSnap.totalCalls()).isEqualTo(8);

        counter.reset();
        long t1w = System.nanoTime();
        DashboardSnapshotVm dashWarm = dashboard.getSnapshot("tok", "en").block();
        double dashWarmMs = (System.nanoTime() - t1w) / 1_000_000.0;
        Snapshot dashWarmSnap = counter.snapshot();
        assertThat(dashWarm.degradedSources()).isEmpty();
        assertThat(dashWarmSnap.totalCalls()).isLessThanOrEqualTo(4);
        assertThat(dashWarmSnap.countMatchingTarget("limit=0")).isZero();

        System.out.printf(Locale.US,
                "[IO-BENCH] backoffice-bff DashboardSnapshotService cold => %.3f ms, http=%s (limit0=%d) | warm => %.3f ms, http=%s (limit0=%d)%n",
                dashColdMs, dashColdSnap.formatSummary(), dashColdSnap.countMatchingTarget("limit=0"),
                dashWarmMs, dashWarmSnap.formatSummary(), dashWarmSnap.countMatchingTarget("limit=0"));

        cache.clear();
        counter.reset();
        long t2 = System.nanoTime();
        FlightReplayDossierVm replayCold = replay.getReplayDossier("f-1", "tok", "en").block();
        double replayColdMs = (System.nanoTime() - t2) / 1_000_000.0;
        Snapshot replayColdSnap = counter.snapshot();
        assertThat(replayCold).isNotNull();
        assertThat(replayCold.hubs()).hasSize(5);

        counter.reset();
        long t2w = System.nanoTime();
        FlightReplayDossierVm replayWarm = replay.getReplayDossier("f-1", "tok", "en").block();
        double replayWarmMs = (System.nanoTime() - t2w) / 1_000_000.0;
        Snapshot replayWarmSnap = counter.snapshot();
        assertThat(replayWarm.hubs()).hasSize(5);
        assertThat(replayWarmSnap.countByPathPrefix("/api/v1/hubs")).isZero();
        assertThat(replayWarmSnap.countMatchingTarget("limit=0")).isZero();

        System.out.printf(Locale.US,
                "[IO-BENCH] backoffice-bff FlightReplayDossierService(5 hubs) cold => %.3f ms, http=%s | warm => %.3f ms, http=%s%n",
                replayColdMs, replayColdSnap.formatSummary(), replayWarmMs, replayWarmSnap.formatSummary());
    }

    private static String buildAlertsJson(int count) {
        StringBuilder sb = new StringBuilder(count * 96);
        sb.append('[');
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"a-").append(i)
                    .append("\",\"flightId\":\"f-").append(i)
                    .append("\",\"droneId\":\"d-").append(i)
                    .append("\",\"hubId\":\"h-").append(i)
                    .append("\"}");
        }
        sb.append(']');
        return sb.toString();
    }

    private static String buildBatchItemsJson(String idPrefix, String codeField, String codePrefix, int count) {
        StringBuilder sb = new StringBuilder(count * 80).append("{\"items\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(idPrefix).append(i)
                    .append("\",\"").append(codeField).append("\":\"").append(codePrefix).append(i)
                    .append("\",\"name\":\"").append(codePrefix).append(i)
                    .append("\",\"status\":\"active\"}");
        }
        return sb.append("],\"total\":").append(count).append('}').toString();
    }
}
