package com.utm.safety.emergency.infrastructure.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPointClientVm;
import com.utm.safety.emergency.api.viewmodel.client.DroneBriefVm;
import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.api.viewmodel.client.HubLocationVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.application.EmergencyDiversionPlanner;
import com.utm.safety.emergency.application.EmergencyExecutionCache;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.policy.ContingencyActionValidator;
import com.utm.safety.emergency.infrastructure.config.EmergencyServiceUrlConfig;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: Emergency Upstream HTTP 404 vs Degraded Classification & Fail-Safe Diversion")
class EmergencyUpstreamDegradationTest {

    @Test
    @DisplayName("404 Not Found returns live empty Optional without incrementing utm_upstream_degraded_total")
    void httpAdapters_on404_returnLiveEmptyWithoutDegradedMetric() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUri = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdr = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);
        RestClient.RequestBodyUriSpec postUri = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec postBody = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec postResp = mock(RestClient.ResponseSpec.class);

        HttpClientErrorException notFound = HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);

        doReturn(getUri).when(restClient).get();
        doReturn(getHdr).when(getUri).uri(anyString());
        doReturn(getResp).when(getHdr).retrieve();
        when(getResp.body(FlightSummaryVm.class)).thenThrow(notFound);
        when(getResp.body(HubLocationVm.class)).thenThrow(notFound);
        when(getResp.body(TelemetryStreamVm.class)).thenThrow(notFound);
        when(getResp.body(DroneBriefVm.class)).thenThrow(notFound);

        doReturn(postUri).when(restClient).post();
        doReturn(postBody).when(postUri).uri(anyString());
        doReturn(postBody).when(postBody).contentType(MediaType.APPLICATION_JSON);
        doReturn(postBody).when(postBody).body(any(Object.class));
        doReturn(postResp).when(postBody).retrieve();
        when(postResp.body(AirspaceCheckPathResponseVm.class)).thenThrow(notFound);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        EmergencyUpstreamDegradationTracker tracker = EmergencyUpstreamDegradationTracker.forRegistry(meterRegistry);
        EmergencyServiceUrlConfig urls = new EmergencyServiceUrlConfig(
                "http://flight-ops-service:8086", "http://registry-service:8083", "http://registry-service:8083",
                "http://telemetry-gateway-service:8089", "http://registry-service:8083");

        AirspaceClientServiceImpl airspaceClient = new AirspaceClientServiceImpl(restClient, urls, tracker);
        FlightClientServiceImpl flightClient = new FlightClientServiceImpl(restClient, urls, tracker);
        HubClientServiceImpl hubClient = new HubClientServiceImpl(restClient, urls, tracker);
        TelemetryClientServiceImpl telemetryClient = new TelemetryClientServiceImpl(restClient, urls, tracker);
        DroneClientServiceImpl droneClient = new DroneClientServiceImpl(restClient, urls, new ObjectMapper(), tracker);

        AirspaceCheckPathRequestVm req = new AirspaceCheckPathRequestVm(
                List.of(new AirspaceCheckPointClientVm(10.77, 106.70, 60.0),
                        new AirspaceCheckPointClientVm(10.78, 106.71, 60.0)), 200.0);

        assertThat(airspaceClient.checkPathWithStatus(req).isLive()).isTrue();
        assertThat(flightClient.fetchFlightById("fl-missing").isLive()).isTrue();
        assertThat(hubClient.fetchHubById("hub-missing").isLive()).isTrue();
        assertThat(telemetryClient.fetchLatestByDroneId("dr-missing").isLive()).isTrue();
        assertThat(droneClient.fetchDroneById("dr-missing").isLive()).isTrue();
        assertThat(meterRegistry.find(EmergencyUpstreamDegradationTracker.METRIC_NAME).counters()).isEmpty();
    }

    @Test
    @DisplayName("5xx and timeout failures increment utm_upstream_degraded_total and return UNAVAILABLE")
    void httpAdapters_on5xxAndTimeout_incrementDegradedMetricAndReturnUnavailable() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUri = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdr = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);
        RestClient.RequestBodyUriSpec postUri = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec postBody = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec postResp = mock(RestClient.ResponseSpec.class);

        HttpServerErrorException serverError = HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE, "Unavailable", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
        ResourceAccessException timeout = new ResourceAccessException("Connection timed out");

        doReturn(getUri).when(restClient).get();
        doReturn(getHdr).when(getUri).uri(anyString());
        doReturn(getResp).when(getHdr).retrieve();
        when(getResp.body(FlightSummaryVm.class)).thenThrow(timeout);

        doReturn(postUri).when(restClient).post();
        doReturn(postBody).when(postUri).uri(anyString());
        doReturn(postBody).when(postBody).contentType(MediaType.APPLICATION_JSON);
        doReturn(postBody).when(postBody).body(any(Object.class));
        doReturn(postResp).when(postBody).retrieve();
        when(postResp.body(AirspaceCheckPathResponseVm.class)).thenThrow(serverError);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        EmergencyUpstreamDegradationTracker tracker = EmergencyUpstreamDegradationTracker.forRegistry(meterRegistry);
        EmergencyServiceUrlConfig urls = new EmergencyServiceUrlConfig(
                "http://flight-ops-service:8086", "http://registry-service:8083", "http://registry-service:8083",
                "http://telemetry-gateway-service:8089", "http://registry-service:8083");

        AirspaceClientServiceImpl airspaceClient = new AirspaceClientServiceImpl(restClient, urls, tracker);
        FlightClientServiceImpl flightClient = new FlightClientServiceImpl(restClient, urls, tracker);

        AirspaceCheckPathRequestVm req = new AirspaceCheckPathRequestVm(
                List.of(new AirspaceCheckPointClientVm(10.77, 106.70, 60.0),
                        new AirspaceCheckPointClientVm(10.78, 106.71, 60.0)), 200.0);

        assertThat(airspaceClient.checkPathWithStatus(req).status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(flightClient.fetchFlightById("fl-1").status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(meterRegistry.find(EmergencyUpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "airspace").tag("operation", "checkPath").counter().count()).isEqualTo(1.0);
        assertThat(meterRegistry.find(EmergencyUpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "flight").tag("operation", "getFlightById").counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("EmergencyDiversionPlanner fails safely to LAND when airspace service is degraded on RTH and DIVERT")
    void diversionPlanner_whenAirspaceDegraded_failsSafelyToLandInsteadOfAssumingClear() {
        HubClientService hubClient = mock(HubClientService.class);
        FlightClientService flightClient = mock(FlightClientService.class);
        TelemetryClientService telemetryClient = mock(TelemetryClientService.class);
        DroneClientService droneClient = mock(DroneClientService.class);
        AirspaceClientService airspaceClient = mock(AirspaceClientService.class);

        when(flightClient.getFlightById("fl-deg-1")).thenReturn(Optional.of(
                new FlightSummaryVm("fl-deg-1", "FL-DEG-1", "dr-deg-1", "hub-1", "hub-2", "active")));
        HubLocationVm hub = new HubLocationVm("hub-1", "HUB1", "Hub 1", 10.7680, 106.6650, "active", null, 8, 1);
        when(hubClient.getHubById("hub-1")).thenReturn(Optional.of(hub));
        when(hubClient.getActiveHubs()).thenReturn(List.of(hub));
        when(airspaceClient.checkPathWithStatus(any())).thenReturn(DegradedData.unavailable("airspace"));

        EmergencyDiversionPlanner planner = new EmergencyDiversionPlanner(
                hubClient, telemetryClient, EmergencyTestAssembler.providerOf(airspaceClient), new ContingencyActionValidator());
        EmergencyExecutionCache cache = new EmergencyExecutionCache(null, flightClient, hubClient, droneClient, telemetryClient);

        EmergencyIncident incident = EmergencyIncident.builder()
                .id("inc-deg-1")
                .droneId("dr-deg-1")
                .flightId("fl-deg-1")
                .latitude(10.7626)
                .longitude(106.6601)
                .altitude(80.0)
                .detectionData(Map.of("batteryPercentage", 85.0))
                .build();

        var rthResult = planner.validateRth(incident, cache);
        assertThat(rthResult.safe()).isFalse();
        assertThat(rthResult.recommendedAction()).isEqualTo(ResponseAction.LAND);
        assertThat(rthResult.reason()).containsIgnoringCase("degraded");
        assertThat(incident.getDiversionAirspaceVerified()).isFalse();

        var divertResult = planner.validateDivert(incident, cache);
        assertThat(divertResult.safe()).isFalse();
        assertThat(divertResult.recommendedAction()).isEqualTo(ResponseAction.LAND);
        assertThat(divertResult.reason()).containsIgnoringCase("degraded");
        assertThat(incident.getDiversionAirspaceVerified()).isFalse();
    }
}
