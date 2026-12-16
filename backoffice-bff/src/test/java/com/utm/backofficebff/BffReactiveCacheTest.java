package com.utm.backofficebff;

import com.utm.backofficebff.infrastructure.BffReactiveCache;
import com.utm.backofficebff.infrastructure.BffUpstreamDegradationTracker;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient;
import com.utm.backofficebff.infrastructure.BffUpstreamWebClient.UpstreamResult;
import com.utm.backofficebff.service.LiveAlertsFeedService;
import com.utm.backofficebff.viewmodel.LiveAlertsFeedVm;
import com.utm.contracts.config.UtmServiceUrlsProperties;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Unit Tests: BffReactiveCache & LiveAlertsFeedService Batching")
class BffReactiveCacheTest {

    private static final class MutableClock extends Clock {
        private final AtomicLong millis = new AtomicLong(1_700_000_000_000L);

        void advanceMs(long delta) {
            millis.addAndGet(delta);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }
    }

    @Test
    @DisplayName("Single-flight catalog loader coalesces concurrent subscribers and supports SWR background refresh")
    void catalogCache_singleFlightAndSwrRefresh() {
        MutableClock clock = new MutableClock();
        BffReactiveCache cache = new BffReactiveCache(clock, 5_000L, 15_000L, 15_000L, 128);
        AtomicInteger loads = new AtomicInteger();
        Sinks.One<UpstreamResult<List<Map<String, Object>>>> firstSink = Sinks.one();

        Mono<UpstreamResult<List<Map<String, Object>>>> loaderCall = cache.getCatalogList("catalog:hubs", () -> {
            int n = loads.incrementAndGet();
            if (n == 1) {
                return firstSink.asMono();
            }
            return Mono.just(UpstreamResult.live(List.of(Map.of("version", n))));
        });

        List<UpstreamResult<List<Map<String, Object>>>> results = new CopyOnWriteArrayList<>();
        for (int i = 0; i < 8; i++) {
            loaderCall.subscribe(results::add);
        }
        assertThat(loads.get()).isEqualTo(1);
        firstSink.tryEmitValue(UpstreamResult.live(List.of(Map.of("version", 1))));
        assertThat(results).hasSize(8).allSatisfy(r -> assertThat(r.value()).containsExactly(Map.of("version", 1)));

        clock.advanceMs(2_000L);
        assertThat(loaderCall.block().value()).containsExactly(Map.of("version", 1));
        assertThat(loads.get()).isEqualTo(1);

        clock.advanceMs(5_000L);
        assertThat(loaderCall.block().value()).containsExactly(Map.of("version", 1));
        assertThat(loads.get()).isEqualTo(2);
        assertThat(loaderCall.block().value()).containsExactly(Map.of("version", 2));

        clock.advanceMs(20_000L);
        assertThat(loaderCall.block().value()).containsExactly(Map.of("version", 3));
        assertThat(loads.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("Degraded catalog results and errors are never cached and clear in-flight state")
    void catalogCache_degradedAndErrorAreNotCached() {
        MutableClock clock = new MutableClock();
        BffReactiveCache cache = new BffReactiveCache(clock, 5_000L, 15_000L, 15_000L, 128);
        AtomicInteger calls = new AtomicInteger();

        Mono<UpstreamResult<List<Map<String, Object>>>> degraded = cache.getCatalogList("catalog:drones", () -> {
            calls.incrementAndGet();
            return Mono.just(UpstreamResult.degraded(List.of(), "registry-drones"));
        });
        assertThat(degraded.block().degraded()).isTrue();
        assertThat(degraded.block().degraded()).isTrue();
        assertThat(calls.get()).isEqualTo(2);

        Mono<UpstreamResult<List<Map<String, Object>>>> failing = cache.getCatalogList(
                "catalog:err", () -> Mono.error(new IllegalStateException("boom")));
        assertThatThrownBy(failing::block).isInstanceOf(IllegalStateException.class);
        UpstreamResult<List<Map<String, Object>>> recovered = cache.getCatalogList(
                "catalog:err", () -> Mono.just(UpstreamResult.live(List.of(Map.of("ok", true))))).block();
        assertThat(recovered.degraded()).isFalse();
        assertThat(recovered.value()).hasSize(1);
    }

    @Test
    @DisplayName("Entity cache batches 50 distinct alerts into 6 cold and 3 warm HTTP calls with partial-miss & absent caching")
    void liveAlertsFeed_50DistinctAlerts_batchesColdAndReusesWarmCache() {
        MutableClock clock = new MutableClock();
        BffReactiveCache cache = new BffReactiveCache(clock, 5_000L, 15_000L, 15_000L, 256);
        String alertsJson = buildAlertsJson(50);
        String flightsBatch = buildItemsJson("f-", "flightNumber", "FL-", 50);
        String dronesBatch = buildItemsJson("d-", "registrationNumber", "VN-", 50);
        String hubsBatch = buildItemsJson("h-", "code", "HUB-", 49);
        AtomicInteger totalCalls = new AtomicInteger();
        List<String> paths = new CopyOnWriteArrayList<>();

        ExchangeFunction exchange = request -> {
            totalCalls.incrementAndGet();
            URI uri = request.url();
            String path = uri.getRawPath();
            paths.add(request.method().name() + " " + path);
            String body = switch (path) {
                case "/api/v1/alerts/active" -> alertsJson;
                case "/api/v1/flights/batch" -> flightsBatch;
                case "/api/v1/drones/batch" -> dronesBatch;
                case "/api/v1/hubs/batch" -> hubsBatch;
                default -> "[]";
            };
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .body(body)
                    .build());
        };

        BffUpstreamWebClient upstream = new BffUpstreamWebClient(
                WebClient.builder().exchangeFunction(exchange).build(),
                new BffUpstreamDegradationTracker(null),
                5_000L);
        LiveAlertsFeedService service = new LiveAlertsFeedService(upstream, new UtmServiceUrlsProperties(), cache);

        LiveAlertsFeedVm cold = service.getLiveFeed("tok", "en").block();
        assertThat(cold).isNotNull();
        assertThat(cold.flights()).hasSize(50);
        assertThat(cold.drones()).hasSize(50);
        assertThat(cold.hubs()).hasSize(49);
        assertThat(cold.degradedSources()).isEmpty();
        assertThat(totalCalls.get()).isEqualTo(6);
        assertThat(paths).contains("POST /api/v1/flights/batch", "POST /api/v1/drones/batch", "POST /api/v1/hubs/batch");

        totalCalls.set(0);
        LiveAlertsFeedVm warm = service.getLiveFeed("tok", "en").block();
        assertThat(warm.flights()).isEqualTo(cold.flights());
        assertThat(warm.drones()).isEqualTo(cold.drones());
        assertThat(warm.hubs()).isEqualTo(cold.hubs());
        assertThat(totalCalls.get()).isEqualTo(3);

        clock.advanceMs(16_000L);
        totalCalls.set(0);
        service.getLiveFeed("tok", "en").block();
        assertThat(totalCalls.get()).isEqualTo(6);
    }

    @Test
    @DisplayName("Entity cache fetches only missing IDs on partial miss and skips caching on degraded batch")
    void entityCache_partialMissAndDegradedBatchAndEviction() {
        MutableClock clock = new MutableClock();
        BffReactiveCache cache = new BffReactiveCache(clock, 5_000L, 15_000L, 15_000L, 64);
        List<List<String>> requested = new ArrayList<>();

        UpstreamResult<Map<String, String>> first = cache.<String>getOrLoadEntities(
                "ns", List.of("a", "b"), ids -> {
                    requested.add(List.copyOf(ids));
                    return Mono.just(UpstreamResult.live(Map.of("a", "A", "b", "B")));
                }).block();
        assertThat(first.value()).containsExactly(Map.entry("a", "A"), Map.entry("b", "B"));

        UpstreamResult<Map<String, String>> second = cache.<String>getOrLoadEntities(
                "ns", List.of("a", "c"), ids -> {
                    requested.add(List.copyOf(ids));
                    return Mono.just(UpstreamResult.degraded(Map.of(), "src"));
                }).block();
        assertThat(second.degraded()).isTrue();
        assertThat(second.value()).containsExactly(Map.entry("a", "A"));
        assertThat(requested).containsExactly(List.of("a", "b"), List.of("c"));

        UpstreamResult<Map<String, String>> third = cache.<String>getOrLoadEntities(
                "ns", List.of("a", "c"), ids -> {
                    requested.add(List.copyOf(ids));
                    return Mono.just(UpstreamResult.live(Map.of("c", "C")));
                }).block();
        assertThat(third.degraded()).isFalse();
        assertThat(third.value()).containsExactly(Map.entry("a", "A"), Map.entry("c", "C"));
        assertThat(requested).hasSize(3);

        List<String> many = Flux.range(0, 100).map(i -> "k-" + i).collectList().block();
        UpstreamResult<Map<String, String>> bulk = cache.<String>getOrLoadEntities(
                "ns", many, ids -> Mono.just(UpstreamResult.live(Map.of("k-0", "V0")))).block();
        assertThat(bulk.value()).containsEntry("k-0", "V0");
    }

    private static String buildAlertsJson(int count) {
        StringBuilder sb = new StringBuilder(count * 80).append('[');
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"a-").append(i)
                    .append("\",\"flightId\":\"f-").append(i)
                    .append("\",\"droneId\":\"d-").append(i)
                    .append("\",\"hubId\":\"h-").append(i).append("\"}");
        }
        return sb.append(']').toString();
    }

    private static String buildItemsJson(String idPrefix, String codeField, String codePrefix, int count) {
        StringBuilder sb = new StringBuilder(count * 72).append("{\"items\":[");
        for (int i = 0; i < count; i++) {
            if (i > 0) sb.append(',');
            sb.append("{\"id\":\"").append(idPrefix).append(i)
                    .append("\",\"").append(codeField).append("\":\"").append(codePrefix).append(i)
                    .append("\",\"status\":\"active\"}");
        }
        return sb.append("],\"total\":").append(count).append('}').toString();
    }
}
