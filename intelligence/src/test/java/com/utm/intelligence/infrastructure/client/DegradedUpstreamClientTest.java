package com.utm.intelligence.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.intelligence.foresight.infrastructure.benchmark.MutableSimClock;
import com.utm.intelligence.infrastructure.config.ServiceUrlConfig;
import com.utm.intelligence.shared.model.AirspaceZoneClientVm;
import com.utm.intelligence.shared.model.AirspaceZoneListClientVm;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.model.FlightListClientVm;
import com.utm.intelligence.shared.model.MetarReportClientVm;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: Degraded Upstream Clients & Micrometer Counter Reporting")
class DegradedUpstreamClientTest {

    @Test
    @DisplayName("FlightOperationsHttpClient returns UNAVAILABLE and increments utm_upstream_degraded_total on failure")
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
        FlightOperationsHttpClient client = new FlightOperationsHttpClient(restClient, new ServiceUrlConfig(), tracker);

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
    @DisplayName("AirspaceWeatherHttpClient serves STALE_CACHE after TTL expiry on upstream failure and records metric")
    void airspaceWeatherClient_whenUpstreamFailsAfterWarmCache_returnsStaleCacheAndIncrementsCounter() {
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

        MutableSimClock clock = new MutableSimClock(Instant.parse("2026-12-04T02:00:00Z"));
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AirspaceWeatherHttpClient client = new AirspaceWeatherHttpClient(
                restClient, new ServiceUrlConfig(), UpstreamDegradationTracker.forRegistry(meterRegistry), clock);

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
    @DisplayName("AirspaceWeatherHttpClient returns UNAVAILABLE on cold METAR failure and increments counter")
    void airspaceWeatherClient_whenColdMetarFails_returnsUnavailableAndIncrementsCounter() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);

        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString());
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(any(ParameterizedTypeReference.class)))
                .thenThrow(new IllegalStateException("weather-ais connection refused"));

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AirspaceWeatherHttpClient client = new AirspaceWeatherHttpClient(
                restClient, new ServiceUrlConfig(), UpstreamDegradationTracker.forRegistry(meterRegistry),
                new MutableSimClock(Instant.parse("2026-12-04T02:00:00Z")));

        DegradedData<List<MetarReportClientVm>> res = client.fetchMetarReports();

        assertThat(res.status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(res.isDegraded()).isTrue();

        Counter counter = meterRegistry.find(UpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "weather-ais")
                .tag("operation", "getMetarReports")
                .counter();
        assertThat(counter).isNotNull();
        assertThat(counter.count()).isEqualTo(1.0);
    }
}
