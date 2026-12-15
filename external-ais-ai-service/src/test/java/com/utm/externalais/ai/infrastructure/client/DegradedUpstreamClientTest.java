package com.utm.externalais.ai.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceZoneClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceZoneListClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightListClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubClientVm;
import com.utm.externalais.ai.api.viewmodel.client.MetarReportClientVm;
import com.utm.externalais.ai.api.viewmodel.client.TelemetryClientVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import com.utm.externalais.ai.application.BriefingService;
import com.utm.externalais.ai.application.CopilotSummaryFormatter;
import com.utm.externalais.ai.application.CopilotToolRegistry;
import com.utm.externalais.ai.application.port.AiInteropClientService;
import com.utm.externalais.ai.infrastructure.config.AiServiceUrlConfig;
import com.utm.externalais.weather.api.WeatherAisFeedPort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SuppressWarnings("unchecked")
@DisplayName("Unit Tests: Degraded Upstream Clients, In-Process Weather Fallback & Micrometer Counter Reporting")
class DegradedUpstreamClientTest {

    @Test
    @DisplayName("AiFlightOperationsHttpClient returns UNAVAILABLE and increments utm_upstream_degraded_total on failure")
    void flightOperationsClient_whenUpstreamFails_returnsUnavailableAndIncrementsCounter() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);

        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString());
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(FlightListClientVm.class)).thenThrow(new IllegalStateException("flight service timeout"));

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        UpstreamDegradationTracker tracker = UpstreamDegradationTracker.forRegistry(meterRegistry);
        AiFlightOperationsHttpClient client = new AiFlightOperationsHttpClient(restClient, new AiServiceUrlConfig(), tracker);

        DegradedData<List<FlightClientVm>> result = client.fetchFlights("active", null);

        assertThat(result.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(result.isDegraded()).isTrue();
        assertThat(result.degradedSources()).containsExactly("flight");

        Counter counter = meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "flight")
                .tag("operation", "getFlights")
                .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("AiAirspaceHttpClient serves STALE_CACHE after TTL expiry on upstream failure and records metric")
    void airspaceClient_whenUpstreamFailsAfterWarmCache_returnsStaleCacheAndIncrementsCounter() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);

        AirspaceZoneClientVm zone = new AirspaceZoneClientVm(
                "z-1", "NFZ-01", "Restricted Zone", "no_fly_zone", 0.0, 150.0, "active", null);
        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString());
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(AirspaceZoneListClientVm.class))
                .thenReturn(new AirspaceZoneListClientVm(List.of(zone), 1L))
                .thenThrow(new IllegalStateException("airspace upstream unreachable"));

        TestMutableClock clock = new TestMutableClock(Instant.parse("2026-12-04T02:00:00Z"));
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AiAirspaceHttpClient client = new AiAirspaceHttpClient(
                restClient, new AiServiceUrlConfig(), UpstreamDegradationTracker.forRegistry(meterRegistry), clock);

        DegradedData<List<AirspaceZoneClientVm>> warm = client.fetchActiveAirspaceZones();
        assertThat(warm.status()).isEqualTo(DegradedData.Status.LIVE);
        assertThat(warm.data()).hasSize(1);

        clock.advanceSeconds(45);
        DegradedData<List<AirspaceZoneClientVm>> stale = client.fetchActiveAirspaceZones();
        assertThat(stale.status()).isEqualTo(DegradedData.Status.STALE_CACHE);
        assertThat(stale.isDegraded()).isTrue();
        assertThat(stale.data()).hasSize(1);

        Counter counter = meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "airspace")
                .tag("operation", "getActiveAirspaceZones")
                .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("InProcessWeatherAisAdapter returns UNAVAILABLE on cold METAR failure and increments counter")
    void weatherAdapter_whenColdMetarFails_returnsUnavailableAndIncrementsCounter() {
        WeatherAisFeedPort feedPort = mock(WeatherAisFeedPort.class);
        when(feedPort.getMetarReports()).thenThrow(new IllegalStateException("AWC feed unreachable"));

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        InProcessWeatherAisAdapter adapter = new InProcessWeatherAisAdapter(
                feedPort, UpstreamDegradationTracker.forRegistry(meterRegistry),
                new TestMutableClock(Instant.parse("2026-12-04T02:00:00Z")));

        DegradedData<List<MetarReportClientVm>> res = adapter.fetchMetarReports();

        assertThat(res.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(res.isDegraded()).isTrue();

        Counter counter = meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "weather-ais")
                .tag("operation", "getMetarReports")
                .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("404 Not Found and empty in-process weather return live empty Optional without incrementing utm_upstream_degraded_total")
    void clients_whenNotFound_returnLiveEmptyWithoutDegradedCounter() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);
        HttpClientErrorException notFound = HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);

        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString(), any(Object[].class));
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(FlightClientVm.class)).thenThrow(notFound);
        when(getResp.body(HubClientVm.class)).thenThrow(notFound);
        when(getResp.body(TelemetryClientVm.class)).thenThrow(notFound);

        WeatherAisFeedPort feedPort = mock(WeatherAisFeedPort.class);
        when(feedPort.getWeatherGoNoGo("22222222-2222-4222-8222-222222222222")).thenReturn(Optional.empty());

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        UpstreamDegradationTracker tracker = UpstreamDegradationTracker.forRegistry(meterRegistry);
        AiFlightOperationsHttpClient flightOps = new AiFlightOperationsHttpClient(restClient, new AiServiceUrlConfig(), tracker);
        InProcessWeatherAisAdapter weatherAdapter = new InProcessWeatherAisAdapter(
                feedPort, tracker, new TestMutableClock(Instant.parse("2026-12-04T02:00:00Z")));

        DegradedData<Optional<FlightClientVm>> flightRes = flightOps.fetchFlightById("11111111-1111-4111-8111-111111111111");
        DegradedData<Optional<HubClientVm>> hubRes = flightOps.fetchHubById("22222222-2222-4222-8222-222222222222");
        DegradedData<Optional<TelemetryClientVm>> telRes = flightOps.fetchLatestTelemetryByFlight("11111111-1111-4111-8111-111111111111");
        DegradedData<Optional<WeatherGoNoGoClientVm>> wxRes = weatherAdapter.fetchWeatherGoNoGo("22222222-2222-4222-8222-222222222222");

        assertThat(flightRes.isLive()).isTrue();
        assertThat(flightRes.data()).isEmpty();
        assertThat(hubRes.isLive()).isTrue();
        assertThat(hubRes.data()).isEmpty();
        assertThat(telRes.isLive()).isTrue();
        assertThat(telRes.data()).isEmpty();
        assertThat(wxRes.isLive()).isTrue();
        assertThat(wxRes.data()).isEmpty();
        assertThat(meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME).counters()).isEmpty();
    }

    @Test
    @DisplayName("5xx and in-process weather errors increment utm_upstream_degraded_total and return UNAVAILABLE")
    void clients_whenServerError_incrementDegradedCounter() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);
        HttpServerErrorException serverError = HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE, "Unavailable", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);

        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString(), any(Object[].class));
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(FlightClientVm.class)).thenThrow(serverError);

        WeatherAisFeedPort feedPort = mock(WeatherAisFeedPort.class);
        when(feedPort.getWeatherGoNoGo("22222222-2222-4222-8222-222222222222"))
                .thenThrow(new IllegalStateException("weather upstream failed"));

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        UpstreamDegradationTracker tracker = UpstreamDegradationTracker.forRegistry(meterRegistry);
        AiFlightOperationsHttpClient flightOps = new AiFlightOperationsHttpClient(restClient, new AiServiceUrlConfig(), tracker);
        InProcessWeatherAisAdapter weatherAdapter = new InProcessWeatherAisAdapter(
                feedPort, tracker, new TestMutableClock(Instant.parse("2026-12-04T02:00:00Z")));

        assertThat(flightOps.fetchFlightById("11111111-1111-4111-8111-111111111111").status())
                .isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(weatherAdapter.fetchWeatherGoNoGo("22222222-2222-4222-8222-222222222222").status())
                .isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "flight").tag("operation", "getFlightById").counter().count()).isEqualTo(1.0);
        assertThat(meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "weather-ais").tag("operation", "getWeatherGoNoGo").counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("CopilotToolRegistry skips getFlightById for non-UUID flight number and calls it for valid UUID")
    void copilotToolRegistry_resolveFlight_guardsGetFlightByIdWithUuidPattern() {
        AiInteropClientService interop = mock(AiInteropClientService.class);
        BriefingService briefing = mock(BriefingService.class);
        CopilotToolRegistry registry = new CopilotToolRegistry(interop, briefing, new CopilotSummaryFormatter());

        String uuid = "11111111-1111-4111-8111-111111111111";
        FlightClientVm flight = new FlightClientVm(
                uuid, "FL-DEMO-01", "dr-1", "hub-1", "hub-2", "active", 80.0, 100.0, null);
        when(interop.getFlights(null, null)).thenReturn(List.of(flight));
        when(interop.getFlightById(uuid)).thenReturn(Optional.of(flight));

        var byNumber = registry.dispatchTool("get_flight", Map.of("flightId", "FL-DEMO-01"));
        assertThat(byNumber.result()).isInstanceOf(Map.class);
        assertThat((Map<String, Object>) byNumber.result()).containsEntry("flightNumber", "FL-DEMO-01");
        verify(interop, never()).getFlightById("FL-DEMO-01");

        var byUuid = registry.dispatchTool("get_flight", Map.of("flightId", uuid));
        assertThat((Map<String, Object>) byUuid.result()).containsEntry("id", uuid);
        verify(interop).getFlightById(uuid);
    }

    private static final class TestMutableClock extends Clock {
        private Instant current;

        TestMutableClock(Instant initial) {
            this.current = initial;
        }

        void advanceSeconds(long seconds) {
            this.current = this.current.plusSeconds(seconds);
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
            return current;
        }
    }
}
