package com.utm.safety.conflict.infrastructure.client;

import com.utm.contracts.client.RegistryClient.AirspaceCheckBatchResponse;
import com.utm.contracts.client.RegistryClient.AirspaceCheckPointResponse;
import com.utm.safety.conflict.ConflictTestAssembler;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightListBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckResultVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm;
import com.utm.safety.conflict.application.ActiveFlightSnapshotProvider;
import com.utm.safety.conflict.application.AirspaceBreachUseCase;
import com.utm.safety.conflict.application.ConflictDomainAdapter;
import com.utm.safety.conflict.application.ConflictScanUseCase;
import com.utm.safety.conflict.application.ConflictSnapshotService;
import com.utm.safety.conflict.application.PairConflictPersistenceHandler;
import com.utm.safety.conflict.application.PairConflictResolutionHandler;
import com.utm.safety.conflict.application.PairConflictSideEffectDispatcher;
import com.utm.safety.conflict.application.StrategicTrajectoryUseCase;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.AcasVerticalCoordinator;
import com.utm.safety.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.infrastructure.config.ConflictServiceUrlConfig;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.safety.conflict.infrastructure.redis.RedisConflictStateStore;
import com.utm.safety.emergency.api.EmergencyCommandPort;
import com.utm.contracts.common.DegradedData;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DisplayName("Unit Tests: Conflict Upstream HTTP 404 vs Degraded Classification & Fail-Safe Behavior")
class ConflictUpstreamDegradationTest {

    @Test
    @DisplayName("404 Not Found returns live empty Optional without incrementing utm_upstream_degraded_total")
    void httpAdapters_on404_returnLiveEmptyWithoutIncrementingDegradedMetric() {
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
        when(getResp.body(FlightBriefVm.class)).thenThrow(notFound);
        when(getResp.body(TelemetryBriefVm.class)).thenThrow(notFound);

        doReturn(postUri).when(restClient).post();
        doReturn(postBody).when(postUri).uri(anyString());
        doReturn(postBody).when(postBody).contentType(MediaType.APPLICATION_JSON);
        doReturn(postBody).when(postBody).body(any(Object.class));
        doReturn(postResp).when(postBody).retrieve();
        when(postResp.body(AirspaceCheckResponseVm.class)).thenThrow(notFound);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ConflictUpstreamDegradationTracker tracker = ConflictUpstreamDegradationTracker.forRegistry(meterRegistry);
        ConflictServiceUrlConfig urls = new ConflictServiceUrlConfig(
                "http://flight-ops-service:8086", "http://telemetry-gateway-service:8089",
                "http://registry-service:8083", "http://registry-service:8083");

        ConflictFlightClientImpl flightClient = new ConflictFlightClientImpl(restClient, urls, tracker);
        ConflictTelemetryClientImpl telemetryClient = new ConflictTelemetryClientImpl(restClient, urls, tracker);
        ConflictAirspaceClientImpl airspaceClient = new ConflictAirspaceClientImpl(restClient, urls, tracker);

        DegradedData<Optional<FlightBriefVm>> flightRes = flightClient.fetchFlightById("fl-missing");
        DegradedData<Optional<TelemetryBriefVm>> telRes = telemetryClient.fetchLatestTelemetry("fl-missing");
        DegradedData<Optional<AirspaceCheckResponseVm>> airRes = airspaceClient.fetchCheckPoint(10.77, 106.70, 60.0);

        assertThat(flightRes.isLive()).isTrue();
        assertThat(flightRes.data()).isEmpty();
        assertThat(telRes.isLive()).isTrue();
        assertThat(telRes.data()).isEmpty();
        assertThat(airRes.isLive()).isTrue();
        assertThat(airRes.data()).isEmpty();
        assertThat(meterRegistry.find(ConflictUpstreamDegradationTracker.METRIC_NAME).counters()).isEmpty();
    }

    @Test
    @DisplayName("5xx and timeout failures increment utm_upstream_degraded_total and return UNAVAILABLE")
    void httpAdapters_onServerErrorAndTimeout_incrementDegradedMetricAndReturnUnavailable() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUri = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdr = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);

        HttpServerErrorException serverErr = HttpServerErrorException.create(
                HttpStatus.BAD_GATEWAY, "Bad Gateway", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
        ResourceAccessException timeout = new ResourceAccessException("Read timed out");

        doReturn(getUri).when(restClient).get();
        doReturn(getHdr).when(getUri).uri(anyString());
        doReturn(getResp).when(getHdr).retrieve();
        when(getResp.body(FlightListBriefVm.class)).thenThrow(serverErr);
        when(getResp.body(TelemetryBriefVm.class)).thenThrow(timeout);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ConflictUpstreamDegradationTracker tracker = ConflictUpstreamDegradationTracker.forRegistry(meterRegistry);
        ConflictServiceUrlConfig urls = new ConflictServiceUrlConfig(
                "http://flight-ops-service:8086", "http://telemetry-gateway-service:8089",
                "http://registry-service:8083", "http://registry-service:8083");

        ConflictFlightClientImpl flightClient = new ConflictFlightClientImpl(restClient, urls, tracker);
        ConflictTelemetryClientImpl telemetryClient = new ConflictTelemetryClientImpl(restClient, urls, tracker);

        assertThat(flightClient.fetchNonTerminalFlights().status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(telemetryClient.fetchLatestTelemetry("fl-1").status()).isEqualTo(DegradedData.Status.UNAVAILABLE);
        assertThat(meterRegistry.find(ConflictUpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "flight").tag("operation", "getNonTerminalFlights").counter().count()).isEqualTo(1.0);
        assertThat(meterRegistry.find(ConflictUpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "telemetry").tag("operation", "getLatestTelemetry").counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("ConflictScanUseCase preserves spatial index and breach/pair state when active flight fetch is degraded")
    void runConflictScan_whenActiveFlightFetchDegraded_preservesSpatialIndexAndActiveStates() {
        Clock clock = Clock.fixed(Instant.parse("2026-12-14T08:00:00Z"), ZoneOffset.UTC);
        ConflictRepository conflictRepo = mock(ConflictRepository.class);
        ConflictSnapshotService snapshotService = mock(ConflictSnapshotService.class);
        ConflictFlightClient flightClient = mock(ConflictFlightClient.class);
        ConflictTelemetryClient telemetryClient = mock(ConflictTelemetryClient.class);
        ConflictAirspaceClient airspaceClient = mock(ConflictAirspaceClient.class);
        AlertCommandPort alertClient = mock(AlertCommandPort.class);
        EmergencyCommandPort emergencyClient = mock(EmergencyCommandPort.class);
        ConflictDroneCommandClient droneCommandClient = mock(ConflictDroneCommandClient.class);

        ConflictDetectionMapper mapper = Mappers.getMapper(ConflictDetectionMapper.class);
        ConflictThresholdsProperties thresholds = new ConflictThresholdsProperties();
        SeraPriorityPolicy seraPolicy = new SeraPriorityPolicy();
        LiveSeparationEvaluator separationEvaluator = new LiveSeparationEvaluator(
                new Trajectory4DEngine(), seraPolicy, new AcasVerticalCoordinator());
        PairPersistencePolicy persistencePolicy = new PairPersistencePolicy();
        ConflictDomainAdapter domainAdapter = new ConflictDomainAdapter();
        RedisConflictStateStore stateStore = new RedisConflictStateStore(
                ConflictTestAssembler.providerOf(null), ConflictTestAssembler.providerOf(null), clock);

        TelemetryBriefVm existingTel = new TelemetryBriefVm("fl-keep-1", "dr-1", 10.77, 106.70, 80.0, 10.0, 90.0);
        stateStore.cacheLatestTelemetry("fl-keep-1", existingTel, SeparationThresholds.defaults());
        stateStore.markOpenAirspaceBreach("fl-keep-1");
        stateStore.markActivePairFlight("fl-keep-1");

        ActiveFlightSnapshotProvider snapshotProvider = new ActiveFlightSnapshotProvider(flightClient, clock);
        ResolutionRuleAdvisor advisor = new ResolutionRuleAdvisor(separationEvaluator);
        AirspaceBreachUseCase airspaceBreachUseCase = new AirspaceBreachUseCase(
                conflictRepo, snapshotService, mapper, airspaceClient, alertClient,
                stateStore, domainAdapter, new AirspaceBreachClassifier(separationEvaluator),
                advisor, ConflictTestAssembler.providerOf(null));
        PairConflictSideEffectDispatcher sideEffects = new PairConflictSideEffectDispatcher(
                droneCommandClient, alertClient, emergencyClient, domainAdapter, advisor);
        PairConflictResolutionHandler resolutionHandler = new PairConflictResolutionHandler(
                conflictRepo, mapper, stateStore, separationEvaluator, persistencePolicy,
                sideEffects, ConflictTestAssembler.providerOf(null), clock);
        PairConflictPersistenceHandler persistenceHandler = new PairConflictPersistenceHandler(
                conflictRepo, snapshotService, mapper, stateStore, domainAdapter,
                separationEvaluator, persistencePolicy, resolutionHandler, ConflictTestAssembler.providerOf(null), clock);
        ConflictScanUseCase scanUseCase = new ConflictScanUseCase(
                conflictRepo, mapper, telemetryClient, alertClient, snapshotProvider,
                airspaceBreachUseCase, persistenceHandler, resolutionHandler, sideEffects,
                stateStore, domainAdapter, separationEvaluator, seraPolicy, persistencePolicy, thresholds, clock);

        when(flightClient.fetchActiveFlights()).thenReturn(DegradedData.unavailable("flight"));

        var result = scanUseCase.runConflictScan();

        assertThat(result.activeFlightsCount()).isZero();
        assertThat(stateStore.hasCachedTelemetry("fl-keep-1")).isTrue();
        assertThat(stateStore.hasOpenAirspaceBreach("fl-keep-1")).isTrue();
        assertThat(stateStore.hasActivePairFlight("fl-keep-1")).isTrue();
        verify(conflictRepo, never()).findByStatusInOrderByDetectedAtDesc(any());
    }

    @Test
    @DisplayName("StrategicTrajectoryUseCase fails safely with clear=false and degraded=true when flight upstream fails")
    void checkTrajectory4D_whenFlightUpstreamDegraded_doesNotSilentlyReportClear() {
        ConflictFlightClient flightClient = mock(ConflictFlightClient.class);
        when(flightClient.fetchNonTerminalFlights()).thenReturn(DegradedData.unavailable("flight"));

        StrategicTrajectoryUseCase useCase = new StrategicTrajectoryUseCase(
                flightClient,
                new ConflictDomainAdapter(),
                new LiveSeparationEvaluator(new Trajectory4DEngine(), new SeraPriorityPolicy(), new AcasVerticalCoordinator()),
                new ConflictThresholdsProperties());

        ZonedDateTime dep = ZonedDateTime.parse("2026-12-14T09:00:00Z");
        StrategicTrajectoryCheckPostVm request = new StrategicTrajectoryCheckPostVm(
                List.of(
                        new StrategicTrajectoryPointVm(10.7650, 106.7050, 60.0),
                        new StrategicTrajectoryPointVm(10.7750, 106.7050, 60.0)),
                dep, dep.plusMinutes(5), 15.0, null);

        StrategicTrajectoryCheckResultVm result = useCase.checkTrajectory4D(request);

        assertThat(result.clear()).isFalse();
        assertThat(result.degraded()).isTrue();
        assertThat(result.degradedSources()).containsExactly("flight");
        assertThat(result.recommendation()).containsIgnoringCase("degraded");
    }

    @Test
    @DisplayName("ConflictAirspaceClientImpl checkPointsBatch uses single POST, falls back on 404, and degrades on 5xx")
    void checkPointsBatch_handlesBatchSuccess404FallbackAnd5xxDegradation() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestBodyUriSpec postUri = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec postBody = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec postResp = mock(RestClient.ResponseSpec.class);
        doReturn(postUri).when(restClient).post();
        doReturn(postBody).when(postUri).uri(anyString());
        doReturn(postBody).when(postBody).contentType(MediaType.APPLICATION_JSON);
        doReturn(postBody).when(postBody).body(any(Object.class));
        doReturn(postResp).when(postBody).retrieve();

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        ConflictUpstreamDegradationTracker tracker = ConflictUpstreamDegradationTracker.forRegistry(meterRegistry);
        ConflictServiceUrlConfig urls = new ConflictServiceUrlConfig(
                "http://flight-ops-service:8086", "http://telemetry-gateway-service:8089",
                "http://registry-service:8083", "http://registry-service:8083");
        ConflictAirspaceClientImpl client = new ConflictAirspaceClientImpl(restClient, urls, tracker);
        List<AirspaceCheckPostVm> req = List.of(
                new AirspaceCheckPostVm(10.77, 106.70, 50.0),
                new AirspaceCheckPostVm(10.78, 106.71, 60.0));

        assertThat(client.checkPointsBatch(List.of())).isEmpty();

        when(postResp.body(AirspaceCheckBatchResponse.class)).thenReturn(new AirspaceCheckBatchResponse(List.of(
                new AirspaceCheckPointResponse(true, List.of()),
                new AirspaceCheckPointResponse(false, List.of("NFZ-1")))));
        List<AirspaceCheckResponseVm> ok = client.checkPointsBatch(req);
        assertThat(ok).hasSize(2);
        assertThat(ok.get(0).safe()).isTrue();
        assertThat(ok.get(1).safe()).isFalse();
        assertThat(ok.get(1).violations()).containsExactly("NFZ-1");

        HttpClientErrorException notFound = HttpClientErrorException.create(
                HttpStatus.NOT_FOUND, "Not Found", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
        doThrow(notFound).when(postResp).body(AirspaceCheckBatchResponse.class);
        doReturn(new AirspaceCheckResponseVm(true, List.of()), new AirspaceCheckResponseVm(false, List.of("NFZ-2")))
                .when(postResp).body(AirspaceCheckResponseVm.class);
        List<AirspaceCheckResponseVm> fallback = client.checkPointsBatch(req);
        assertThat(fallback).hasSize(2);
        assertThat(fallback.get(0).safe()).isTrue();
        assertThat(fallback.get(1).safe()).isFalse();

        HttpServerErrorException serverErr = HttpServerErrorException.create(
                HttpStatus.SERVICE_UNAVAILABLE, "Unavailable", HttpHeaders.EMPTY, new byte[0], StandardCharsets.UTF_8);
        doThrow(serverErr).when(postResp).body(AirspaceCheckBatchResponse.class);
        List<AirspaceCheckResponseVm> degraded = client.checkPointsBatch(req);
        assertThat(degraded).containsExactly(null, null);
        assertThat(meterRegistry.find(ConflictUpstreamDegradationTracker.METRIC_NAME)
                .tag("upstream", "airspace").tag("operation", "checkPointsBatch").counter().count()).isEqualTo(1.0);
    }
}
