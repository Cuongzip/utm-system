package com.utm.simulation.demo.application;

import com.utm.contracts.common.DegradedData;
import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.simulation.demo.api.viewmodel.DemoStateVm;
import com.utm.simulation.demo.api.viewmodel.client.ConflictClientVm;
import com.utm.simulation.demo.api.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.simulation.demo.api.viewmodel.client.DroneClientVm;
import com.utm.simulation.demo.api.viewmodel.client.FlightClientVm;
import com.utm.simulation.demo.api.viewmodel.client.HubClientVm;
import com.utm.simulation.demo.api.viewmodel.client.LaunchedDemoFlightVm;
import com.utm.simulation.demo.api.viewmodel.client.RoutePointVm;
import com.utm.simulation.demo.application.port.DemoScenarioInteropPort;
import com.utm.simulation.demo.application.port.DemoStateStore;
import com.utm.simulation.demo.domain.DemoRouteGeometry;
import com.utm.simulation.demo.infrastructure.client.DemoDegradationTracker;
import com.utm.simulation.demo.infrastructure.client.DemoFlightLauncherAdapter;
import com.utm.simulation.demo.infrastructure.client.DemoRegistryFlightHttpClient;
import com.utm.simulation.demo.infrastructure.client.DemoSafetyCleanupHttpClient;
import com.utm.simulation.demo.infrastructure.client.DemoScenarioCleanupAdapter;
import com.utm.simulation.demo.infrastructure.client.DemoSystemAuthHeaderSupport;
import com.utm.simulation.demo.infrastructure.config.DemoServiceUrlConfig;
import com.utm.simulation.simulation.api.SimulationSessionPort;
import com.utm.simulation.simulation.api.SimulationSessionPort.SimulationSessionSummary;
import com.utm.starter.service.SystemTokenService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: Simulation Service Demo Launcher & In-Process Simulation Wiring")
class ForesightDemoLauncherUseCaseTest {

    @Mock
    private DemoScenarioInteropPort interopPort;

    private InMemoryDemoStateStore stateStore;
    private ForesightDemoLauncherUseCase demoLauncherUseCase;

    @BeforeEach
    void setUp() {
        stateStore = new InMemoryDemoStateStore();
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-16T00:00:00Z"), ZoneOffset.UTC);
        demoLauncherUseCase = new ForesightDemoLauncherUseCase(interopPort, stateStore, fixedClock);
    }

    @Test
    @DisplayName("ForesightDemoLauncherUseCase - launches X-crossing demo flights, resets safety tactical state, and cleans up on reset")
    void demoLauncher_startsRealFlightsAndResetsTacticalStateInSafetyService() {
        HubClientVm d1 = new HubClientVm("hub-d1", "HUB-SGN-D1", "Saigon Central", "ACTIVE", 10.7769, 106.7009);
        HubClientVm tt = new HubClientVm("hub-tt", "HUB-SGN-TT", "Thu Thiem", "ACTIVE", 10.7850, 106.7350);
        HubClientVm td = new HubClientVm("hub-td", "HUB-SGN-TD", "Thu Duc Hub", "ACTIVE", 10.8490, 106.7710);
        HubClientVm d7 = new HubClientVm("hub-d7", "HUB-SGN-D7", "Phu My Hung", "ACTIVE", 10.7290, 106.7210);
        when(interopPort.getAllHubs()).thenReturn(List.of(d1, tt, td, d7));

        List<DemoFlightLaunchSpec> capturedSpecs = new ArrayList<>();
        doAnswer(inv -> {
            DemoFlightLaunchSpec spec = inv.getArgument(0);
            capturedSpecs.add(spec);
            String fid = spec.flightNumberPrefix().endsWith("1") ? "flt-demo-1" : "flt-demo-2";
            String did = spec.flightNumberPrefix().endsWith("1") ? "drn-demo-1" : "drn-demo-2";
            return Optional.of(new LaunchedDemoFlightVm(
                    fid, spec.flightNumberPrefix() + "-1001", did, spec.departureHubId(), "sim-" + fid));
        }).when(interopPort).createAndLaunchDemoFlight(any(DemoFlightLaunchSpec.class));

        DemoStateVm started = demoLauncherUseCase.startDemo();
        assertThat(started.active()).isTrue();
        assertThat(started.flightIds()).containsExactly("flt-demo-1", "flt-demo-2");
        assertThat(demoLauncherUseCase.isDemoActive()).isTrue();
        assertThat(capturedSpecs).hasSize(2);
        assertThat(capturedSpecs.get(0).arrivalHubId()).isEqualTo("hub-td");
        assertThat(capturedSpecs.get(1).arrivalHubId()).isEqualTo("hub-d7");

        DemoStateVm afterReset = demoLauncherUseCase.resetDemo();
        assertThat(afterReset.active()).isFalse();
        assertThat(demoLauncherUseCase.isDemoActive()).isFalse();
        verify(interopPort, times(2)).resetForesightTacticalState();
        verify(interopPort, atLeastOnce()).cleanupDemoScenario(anyCollection(), anyMap());
    }

    @Test
    @DisplayName("ForesightDemoLauncherUseCase - short-circuits and skips FL-DEMO-FS2 when FL-DEMO-FS1 fails")
    void startDemo_whenFirstFlightFails_doesNotLaunchSecondDemoFlight() {
        when(interopPort.getAllHubs()).thenReturn(List.of(
                new HubClientVm("hub-d1", "HUB-SGN-D1", "D1", "active", 10.7769, 106.7009),
                new HubClientVm("hub-tt", "HUB-SGN-TT", "TT", "active", 10.7800, 106.7250)));
        when(interopPort.createAndLaunchDemoFlight(any())).thenReturn(Optional.empty());

        DemoStateVm state = demoLauncherUseCase.startDemo();

        assertThat(state.active()).isTrue();
        assertThat(state.flightIds()).isEmpty();
        verify(interopPort, times(1)).createAndLaunchDemoFlight(any());
    }

    @Test
    @DisplayName("DemoRouteGeometry - computes an equidistant crossing point offset from hub midpoint")
    void demoRouteGeometry_computesEquidistantCrossingPoint() {
        double lat1 = 10.7769;
        double lon1 = 106.7009;
        double lat2 = 10.7850;
        double lon2 = 106.7350;
        DemoRouteGeometry.GeoPoint crossing = DemoRouteGeometry.computeEquidistantCrossingPoint(
                lat1, lon1, lat2, lon2, 1200.0);

        double midLat = (lat1 + lat2) / 2.0;
        double midLon = (lon1 + lon2) / 2.0;
        double cosMid = Math.cos(Math.toRadians(midLat));
        double d1 = Math.hypot((crossing.lat() - lat1) * 111320.0, (crossing.lon() - lon1) * 111320.0 * cosMid);
        double d2 = Math.hypot((crossing.lat() - lat2) * 111320.0, (crossing.lon() - lon2) * 111320.0 * cosMid);
        double offsetFromMid = Math.hypot((crossing.lat() - midLat) * 111320.0, (crossing.lon() - midLon) * 111320.0 * cosMid);

        assertThat(Math.abs(d1 - d2)).isLessThan(1.0);
        assertThat(offsetFromMid).isBetween(1190.0, 1210.0);
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("DemoFlightLauncherAdapter - invokes SimulationSessionPort in-process and retries with -SIM virtual drone on external device block")
    void demoFlightLauncherAdapter_usesInProcessPortAndRetriesOnExternalDeviceBlock() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestBodyUriSpec postUriSpec = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec postSpec = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec postResp = mock(RestClient.ResponseSpec.class);

        doReturn(postUriSpec).when(restClient).post();
        doReturn(postSpec).when(postUriSpec).uri(anyString());
        doReturn(postSpec).when(postUriSpec).uri(anyString(), anyString());
        doReturn(postSpec).when(postSpec).headers(any());
        doReturn(postSpec).when(postSpec).contentType(any());
        doReturn(postSpec).when(postSpec).body(any(Object.class));
        doReturn(postResp).when(postSpec).retrieve();
        doReturn(ResponseEntity.ok().build()).when(postResp).toBodilessEntity();
        when(postResp.body(FlightClientVm.class))
                .thenReturn(new FlightClientVm("flt-1", "FL-DEMO-FS1-1001", "drn-1", "hub-d1", "hub-td", "scheduled", 90.0, 90.0, null))
                .thenReturn(new FlightClientVm("flt-2", "FL-DEMO-FS1-1002", "drn-sim-1", "hub-d1", "hub-td", "scheduled", 90.0, 90.0, null));

        DemoScenarioCleanupAdapter cleanupAdapter = mock(DemoScenarioCleanupAdapter.class);
        when(cleanupAdapter.searchDrones("VN-DEMO-FS1"))
                .thenReturn(List.of(new DroneClientVm("drn-1", "VN-DEMO-FS1", "owner-1", "hub-d1", "hub-d1", "available")));
        when(cleanupAdapter.searchDrones("VN-DEMO-FS1-SIM"))
                .thenReturn(List.of(new DroneClientVm("drn-sim-1", "VN-DEMO-FS1-SIM", "owner-1", "hub-d1", "hub-d1", "available")));

        DemoRegistryFlightHttpClient registryFlightClient = mock(DemoRegistryFlightHttpClient.class);
        SimulationSessionPort simulationSessionPort = mock(SimulationSessionPort.class);
        when(simulationSessionPort.createFlightSimulation(eq("flt-1"), anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenThrow(new DuplicatedException(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE, "droneId", "drn-1"));
        when(simulationSessionPort.createFlightSimulation(eq("flt-2"), anyDouble(), anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(Optional.of(new SimulationSessionSummary("sim-2", "flt-2", "drn-sim-1", "running")));

        DemoFlightLauncherAdapter adapter = new DemoFlightLauncherAdapter(
                restClient,
                new DemoServiceUrlConfig(),
                DemoSystemAuthHeaderSupport.of(mock(SystemTokenService.class)),
                DemoDegradationTracker.forRegistry(new SimpleMeterRegistry()),
                registryFlightClient,
                cleanupAdapter,
                simulationSessionPort);

        DemoFlightLaunchSpec spec = new DemoFlightLaunchSpec(
                "FL-DEMO-FS1", "VN-DEMO-FS1", "hub-d1", "hub-td", 90.0, 16.0,
                List.of(new RoutePointVm(10.79, 106.71, 90.0)), 85);

        DegradedData<Optional<LaunchedDemoFlightVm>> result = adapter.createAndLaunchDemoFlight(spec);

        assertThat(result.isAvailable()).isTrue();
        assertThat(result.data()).isPresent();
        assertThat(result.data().get().flightId()).isEqualTo("flt-2");
        assertThat(result.data().get().droneId()).isEqualTo("drn-sim-1");
        assertThat(result.data().get().simulationSessionId()).isEqualTo("sim-2");
        verify(cleanupAdapter).abortFlightIfNonTerminal("flt-1");
        verify(simulationSessionPort, times(2))
                .createFlightSimulation(anyString(), anyDouble(), anyDouble(), anyDouble(), anyDouble());
    }

    @Test
    @DisplayName("DemoScenarioCleanupAdapter - stops active simulation sessions via in-process SimulationSessionPort")
    void demoScenarioCleanupAdapter_stopsSimulationSessionsInProcess() {
        RestClient restClient = mock(RestClient.class);
        DemoRegistryFlightHttpClient registryFlightClient = mock(DemoRegistryFlightHttpClient.class);
        when(registryFlightClient.fetchAllFlights()).thenReturn(DegradedData.live(List.of()));
        when(registryFlightClient.fetchFlightById("flt-demo-1"))
                .thenReturn(DegradedData.live(Optional.of(
                        new FlightClientVm("flt-demo-1", "FL-DEMO-FS1-1001", "drn-demo-1", "hub-d1", "hub-td", "completed", 90.0, 90.0, null))));

        DemoSafetyCleanupHttpClient safetyCleanupClient = mock(DemoSafetyCleanupHttpClient.class);
        SimulationSessionPort simulationSessionPort = mock(SimulationSessionPort.class);
        when(simulationSessionPort.findSessionsByFlightId("flt-demo-1", 10))
                .thenReturn(List.of(new SimulationSessionSummary("sim-1", "flt-demo-1", "drn-demo-1", "running")));
        when(simulationSessionPort.getActiveSessions())
                .thenReturn(List.of(new SimulationSessionSummary("sim-2", "flt-other", "drn-demo-1", "running")));

        DemoScenarioCleanupAdapter cleanupAdapter = new DemoScenarioCleanupAdapter(
                restClient,
                new DemoServiceUrlConfig(),
                DemoSystemAuthHeaderSupport.of(mock(SystemTokenService.class)),
                DemoDegradationTracker.forRegistry(new SimpleMeterRegistry()),
                registryFlightClient,
                safetyCleanupClient,
                simulationSessionPort);

        cleanupAdapter.cleanupDemoScenario(List.of("flt-demo-1"), Map.of("drn-demo-1", "hub-d1"));

        verify(simulationSessionPort).stopSession("sim-1");
        verify(simulationSessionPort).stopSession("sim-2");
        verify(safetyCleanupClient).resolveConflictsForDemoFlights(Set.of("flt-demo-1"));
        verify(safetyCleanupClient).resolveAlertsForDemoTargets(Set.of("flt-demo-1"), Set.of("drn-demo-1"));
        verify(safetyCleanupClient).resolveEmergenciesForDemoTargets(Set.of("flt-demo-1"), Set.of("drn-demo-1"));
    }

    @Test
    @SuppressWarnings("unchecked")
    @DisplayName("DemoSafetyCleanupHttpClient - routes foresight reset and demo conflict cleanup to safety-service:8092")
    void demoSafetyCleanupHttpClient_routesResetAndConflictCleanupToSafetyService() {
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestHeadersUriSpec<?> getUriSpec = mock(RestClient.RequestHeadersUriSpec.class);
        RestClient.RequestHeadersSpec<?> getHdrSpec = mock(RestClient.RequestHeadersSpec.class);
        RestClient.ResponseSpec getResp = mock(RestClient.ResponseSpec.class);
        RestClient.RequestBodyUriSpec postUriSpec = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec postSpec = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec postResp = mock(RestClient.ResponseSpec.class);

        doReturn(getUriSpec).when(restClient).get();
        doReturn(getHdrSpec).when(getUriSpec).uri(anyString());
        doReturn(getResp).when(getHdrSpec).retrieve();
        when(getResp.body(any(ParameterizedTypeReference.class))).thenReturn(List.of(
                new ConflictClientVm("cnf-demo", "loss_of_separation", "critical", "DETECTED", "flt-demo-1", "flt-demo-2", null),
                new ConflictClientVm("cnf-other", "loss_of_separation", "low", "DETECTED", "flt-real", "flt-other", null)));

        doReturn(postUriSpec).when(restClient).post();
        doReturn(postSpec).when(postUriSpec).uri(anyString());
        doReturn(postSpec).when(postUriSpec).uri(anyString(), anyString());
        doReturn(postSpec).when(postSpec).headers(any());
        doReturn(postSpec).when(postSpec).contentType(any());
        doReturn(postSpec).when(postSpec).body(any(Object.class));
        doReturn(postResp).when(postSpec).retrieve();
        doReturn(ResponseEntity.ok().build()).when(postResp).toBodilessEntity();

        DemoSafetyCleanupHttpClient client = new DemoSafetyCleanupHttpClient(
                restClient,
                new DemoServiceUrlConfig(),
                DemoSystemAuthHeaderSupport.of(mock(SystemTokenService.class)),
                DemoDegradationTracker.forRegistry(new SimpleMeterRegistry()));

        client.resetForesightTacticalState();
        client.resolveConflictsForDemoFlights(Set.of("flt-demo-1"));

        verify(postUriSpec).uri("http://safety-service:8092/api/v1/foresight/reset-state");
        verify(postUriSpec).uri("http://safety-service:8092/api/v1/conflicts/{id}/resolve", "cnf-demo");
        verify(postUriSpec, never()).uri("http://safety-service:8092/api/v1/conflicts/{id}/resolve", "cnf-other");
    }

    private static final class InMemoryDemoStateStore implements DemoStateStore {

        private final List<String> flightIds = new ArrayList<>();
        private final Map<String, String> droneHubs = new LinkedHashMap<>();
        private Long demoStartedAtMs;

        @Override
        public List<String> getActiveDemoFlightIds() {
            return List.copyOf(flightIds);
        }

        @Override
        public void addActiveDemoFlightId(String flightId) {
            flightIds.add(flightId);
        }

        @Override
        public void clearActiveDemoFlightIds() {
            flightIds.clear();
        }

        @Override
        public Map<String, String> getActiveDemoDroneHubs() {
            return Map.copyOf(droneHubs);
        }

        @Override
        public void putActiveDemoDroneHub(String droneId, String hubId) {
            droneHubs.put(droneId, hubId);
        }

        @Override
        public void clearActiveDemoDroneHubs() {
            droneHubs.clear();
        }

        @Override
        public Long getDemoStartedAtMs() {
            return demoStartedAtMs;
        }

        @Override
        public void setDemoStartedAtMs(Long epochMs) {
            this.demoStartedAtMs = epochMs;
        }
    }
}
