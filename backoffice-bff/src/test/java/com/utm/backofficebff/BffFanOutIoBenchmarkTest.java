package com.utm.backofficebff;

import com.utm.backofficebff.infrastructure.BffUpstreamDegradationTracker;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.service.DashboardSnapshotService;
import com.utm.backofficebff.service.LiveAlertsFeedService;
import com.utm.backofficebff.viewmodel.DashboardSnapshotVm;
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
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("I/O Benchmark: backoffice-bff Upstream HTTP Fan-Out")
@EnabledIfSystemProperty(named = "benchmark.run", matches = "true")
class BffFanOutIoBenchmarkTest {

    @Test
    void measureLiveAlertsFeedAndDashboardSnapshotFanOut() {
        HttpCallCounter counter = new HttpCallCounter();
        String alertsJson = buildAlertsJson(50);
        String flightsJson = "[{\"id\":\"f-1\",\"status\":\"active\"},{\"id\":\"f-2\",\"status\":\"completed\"}]";
        String hubsJson = "[{\"id\":\"h-1\",\"status\":\"active\"}]";
        String dronesJson = "[{\"id\":\"d-1\",\"status\":\"available\"}]";

        ExchangeFunction exchange = request -> {
            URI uri = request.url();
            counter.record(request.method().name(), uri);
            String path = uri.getRawPath();
            String body;
            if ("/api/v1/alerts/active".equals(path)) {
                body = alertsJson;
            } else if (path.startsWith("/api/v1/flights/")) {
                body = "{\"flightNumber\":\"FL-100\",\"status\":\"active\"}";
            } else if (path.startsWith("/api/v1/drones/")) {
                body = "{\"registrationNumber\":\"VN-001\",\"model\":\"M300\",\"status\":\"available\"}";
            } else if (path.startsWith("/api/v1/hubs/")) {
                body = "{\"code\":\"HUB-01\",\"name\":\"Central\",\"status\":\"active\"}";
            } else if ("/api/v1/flights".equals(path)) {
                body = flightsJson;
            } else if ("/api/v1/hubs".equals(path)) {
                body = hubsJson;
            } else if ("/api/v1/drones".equals(path)) {
                body = dronesJson;
            } else {
                body = "[]";
            }
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body(body)
                    .build());
        };

        WebClient webClient = WebClient.builder().exchangeFunction(exchange).build();
        BffUpstreamWebClient upstream = new BffUpstreamWebClient(
                webClient, new BffUpstreamDegradationTracker(null), 5000L);
        UtmServiceUrlsProperties urls = new UtmServiceUrlsProperties();

        LiveAlertsFeedService alertsFeed = new LiveAlertsFeedService(upstream, urls);
        DashboardSnapshotService dashboard = new DashboardSnapshotService(upstream, urls);

        alertsFeed.getLiveFeed("tok", "en").block();
        counter.reset();

        long t0 = System.nanoTime();
        LiveAlertsFeedVm feed = alertsFeed.getLiveFeed("tok", "en").block();
        double feedMs = (System.nanoTime() - t0) / 1_000_000.0;
        Snapshot feedSnap = counter.snapshot();

        assertThat(feed).isNotNull();
        assertThat(feed.alerts()).hasSize(50);
        assertThat(feed.flights()).hasSize(50);
        assertThat(feed.drones()).hasSize(50);
        assertThat(feed.hubs()).hasSize(50);
        System.out.printf(Locale.US,
                "[IO-BENCH] backoffice-bff LiveAlertsFeedService(50 alerts) => %.3f ms, http=%s (flights=%d, drones=%d, hubs=%d)%n",
                feedMs, feedSnap.formatSummary(),
                feedSnap.countByPathPrefix("/api/v1/flights/"),
                feedSnap.countByPathPrefix("/api/v1/drones/"),
                feedSnap.countByPathPrefix("/api/v1/hubs/"));

        counter.reset();
        long t1 = System.nanoTime();
        DashboardSnapshotVm snap = dashboard.getSnapshot("tok", "en").block();
        double dashMs = (System.nanoTime() - t1) / 1_000_000.0;
        Snapshot dashSnap = counter.snapshot();

        assertThat(snap).isNotNull();
        assertThat(snap.degradedSources()).isEmpty();
        System.out.printf(Locale.US,
                "[IO-BENCH] backoffice-bff DashboardSnapshotService => %.3f ms, http=%s (limit0Calls=%d)%n",
                dashMs, dashSnap.formatSummary(), dashSnap.countMatchingTarget("limit=0"));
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
}
