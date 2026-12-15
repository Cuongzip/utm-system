package com.utm.simulation.simulation.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.DuplicatedException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.kafka.event.DroneCommandEvent;
import com.utm.contracts.kafka.event.FlightLifecycleEvent;
import com.utm.simulation.simulation.infrastructure.mapper.SimulationMapper;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationEvent;
import com.utm.simulation.simulation.infrastructure.persistence.entity.SimulationSession;
import com.utm.simulation.simulation.domain.engine.EmergencyScenarioInjector;
import com.utm.simulation.simulation.domain.model.EmergencyScenarioType;
import com.utm.simulation.simulation.domain.model.SimulationStatus;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationEventRepository;
import com.utm.simulation.simulation.infrastructure.persistence.repository.SimulationSessionRepository;
import com.utm.simulation.simulation.infrastructure.client.ConnectivityClientService;
import com.utm.simulation.simulation.infrastructure.client.FlightClientService;
import com.utm.simulation.simulation.infrastructure.client.MissionClientService;
import com.utm.simulation.simulation.infrastructure.client.TelemetryClientService;
import com.utm.simulation.simulation.api.viewmodel.client.FlightDetailVm;
import com.utm.simulation.simulation.api.viewmodel.client.GeoJsonLineStringVm;
import com.utm.simulation.simulation.api.viewmodel.client.MissionSimulationVm;
import com.utm.simulation.simulation.api.viewmodel.client.MissionWaypointItemVm;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryLatestVm;
import com.utm.simulation.simulation.api.viewmodel.client.WaypointVm;
import com.utm.simulation.simulation.api.viewmodel.scenario.InjectScenarioResultVm;
import com.utm.simulation.simulation.api.viewmodel.scenario.InjectScenarioVm;
import com.utm.simulation.simulation.api.viewmodel.scenario.ScenarioCatalogVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationEventVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionCreateVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionListVm;
import com.utm.simulation.simulation.api.viewmodel.session.SimulationSessionVm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: SimulationServiceImpl (Specification-Driven)")
class SimulationServiceImplTest {

    private static final String SESSION_ID = "550e8400-e29b-41d4-a716-446655440000";
    private static final String FLIGHT_ID = "f1b2c3d4-e5f6-7890-abcd-ef1234567890";
    private static final String DRONE_ID = "drone-sim-01";
    private static final String EVENT_ID = "e1b2c3d4-e5f6-7890-abcd-ef1234567890";

    @Mock
    private SimulationSessionRepository sessionRepository;

    @Mock
    private SimulationEventRepository eventRepository;

    @Mock
    private SimulationMapper simulationMapper;

    @Mock
    private TelemetryClientService telemetryClientService;

    @Mock
    private FlightClientService flightClientService;

    @Mock
    private ConnectivityClientService connectivityClientService;

    @Mock
    private MissionClientService missionClientService;

    @Spy
    private ObjectMapper objectMapper = new ObjectMapper();

    private final AtomicLong clockOffsetMs = new AtomicLong(0L);
    private SimulationServiceImpl simulationService;

    private SimulationSession testSession;
    private SimulationSessionVm testSessionVm;
    private FlightDetailVm testFlight;
    private SimulationEvent testEvent;
    private SimulationEventVm testEventVm;

    @BeforeEach
    void setUp() {
        clockOffsetMs.set(0L);
        Clock controllableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.systemDefault();
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.now().plusMillis(clockOffsetMs.get());
            }
        };
        simulationService = SimulationServiceTestAssembler.assemble(
                sessionRepository,
                eventRepository,
                simulationMapper,
                telemetryClientService,
                flightClientService,
                connectivityClientService,
                missionClientService,
                null,
                objectMapper,
                controllableClock,
                10_000L);
        testSession = SimulationSession.builder()
                .id(SESSION_ID)
                .flightId(FLIGHT_ID)
                .droneId(DRONE_ID)
                .status(SimulationStatus.RUNNING)
                .speed(15.0)
                .timeScale(1.0)
                .currentLat(10.7769)
                .currentLon(106.7009)
                .currentAlt(50.0)
                .currentHeading(45.0)
                .currentBattery(100.0)
                .progress(0.0)
                .totalDistance(1500.0)
                .traveledDistance(0.0)
                .currentSegment(0)
                .build();

        testSessionVm = new SimulationSessionVm(
                SESSION_ID,
                FLIGHT_ID,
                DRONE_ID,
                SimulationStatus.RUNNING,
                15.0,
                1.0,
                10.7769,
                106.7009,
                50.0,
                45.0,
                100.0,
                0.0,
                1500.0,
                0.0,
                0,
                null,
                ZonedDateTime.now(),
                ZonedDateTime.now());

        List<List<Double>> coords = List.of(
                List.of(106.7009, 10.7769, 50.0),
                List.of(106.7050, 10.7800, 60.0),
                List.of(106.7100, 10.7850, 60.0));
        GeoJsonLineStringVm plannedRoute = new GeoJsonLineStringVm("LineString", coords);
        testFlight = new FlightDetailVm(
                FLIGHT_ID,
                "FL-SIM-001",
                DRONE_ID,
                "hub-alpha",
                "hub-bravo",
                50.0,
                plannedRoute,
                3,
                Collections.emptyList());

        testEvent = SimulationEvent.builder()
                .id(EVENT_ID)
                .sessionId(SESSION_ID)
                .eventType("SCENARIO_INJECTED")
                .scenario("battery_drain")
                .message("Injected emergency scenario Critical Battery Drain")
                .severity("CRITICAL")
                .build();
        testEvent.setCreatedOn(ZonedDateTime.now());
        testEvent.setCreatedBy("admin");

        testEventVm = new SimulationEventVm(
                EVENT_ID,
                "SCENARIO_INJECTED",
                "battery_drain",
                "Injected emergency scenario Critical Battery Drain",
                "CRITICAL",
                ZonedDateTime.now());
    }

    @AfterEach
    void tearDown() {
        simulationService.cleanup();
        clockOffsetMs.set(0L);
    }

    @Nested
    @DisplayName("createSession")
    class CreateSession {

        @Test
        @DisplayName("whenFlightIdNullOrBlank_throwsBadRequestException")
        void whenFlightIdNullOrBlank_throwsBadRequestException() {
            SimulationSessionCreateVm invalidVm = new SimulationSessionCreateVm(null, 15.0, 1.0, 100.0);

            assertThatThrownBy(() -> simulationService.createSession(invalidVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("whenFlightNotFound_throwsNotFoundException")
        void whenFlightNotFound_throwsNotFoundException() {
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm("flight-missing", 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail("flight-missing")).thenReturn(null);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(NotFoundException.class)
                    .satisfies(ex -> {
                        NotFoundException nfe = (NotFoundException) ex;
                        assertThat(nfe.getErrorCode()).isEqualTo(MessageCode.FLIGHT_NOT_FOUND);
                        assertThat(nfe.getParams()).containsEntry("id", "flight-missing");
                    });
        }

        @Test
        @DisplayName("whenFlightIsCompletedOrScheduled_throwsBadRequestException")
        void whenFlightIsCompletedOrScheduled_throwsBadRequestException() {
            FlightDetailVm completedFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-DONE", DRONE_ID, "hub-1", "hub-2", 50.0, testFlight.plannedRoute(), 3,
                    Collections.emptyList(), "completed");
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(completedFlight);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.FLIGHT_NOT_SIMULATABLE);
                    });

            FlightDetailVm unapprovedScheduledFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-SCHED", DRONE_ID, "hub-1", "hub-2", 50.0, testFlight.plannedRoute(), 3,
                    Collections.emptyList(), "scheduled");
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(unapprovedScheduledFlight);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.FLIGHT_NOT_SIMULATABLE);
                    });
        }

        @Test
        @DisplayName("whenFlightIsAlreadyActiveWithoutRunningSession_createsSessionWithoutCallingStartFlight")
        void whenFlightIsAlreadyActiveWithoutRunningSession_createsSessionWithoutCallingStartFlight() {
            FlightDetailVm activeFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-ACTIVE", DRONE_ID, "hub-1", "hub-2", 50.0, testFlight.plannedRoute(), 3,
                    Collections.emptyList(), "active");
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(activeFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(simulationMapper.toEntity(createVm)).thenReturn(testSession);
            when(sessionRepository.saveAndFlush(testSession)).thenReturn(testSession);
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            SimulationSessionVm result = simulationService.createSession(createVm);

            assertThat(result).isNotNull();
            assertThat(result.status()).isEqualTo(SimulationStatus.RUNNING);
            verify(flightClientService, never()).startFlight(anyString());
        }

        @Test
        @DisplayName("whenFlightHasNoDroneId_throwsBadRequestException")
        void whenFlightHasNoDroneId_throwsBadRequestException() {
            FlightDetailVm noDroneFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-001", null, "hub-1", "hub-2", 50.0, null, 0, Collections.emptyList());
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(noDroneFlight);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("whenDroneAlreadyHasActiveSimulation_throwsDuplicatedException")
        void whenDroneAlreadyHasActiveSimulation_throwsDuplicatedException() {
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(testFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(true);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(DuplicatedException.class)
                    .satisfies(ex -> {
                        DuplicatedException de = (DuplicatedException) ex;
                        assertThat(de.getErrorCode()).isEqualTo(MessageCode.SIMULATION_ALREADY_ACTIVE);
                        assertThat(de.getParams()).containsEntry("droneId", DRONE_ID);
                    });
        }

        @Test
        @DisplayName("whenFlightAlreadyHasActiveSimulation_throwsDuplicatedException")
        void whenFlightAlreadyHasActiveSimulation_throwsDuplicatedException() {
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(testFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(true);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(DuplicatedException.class)
                    .satisfies(ex -> {
                        DuplicatedException de = (DuplicatedException) ex;
                        assertThat(de.getErrorCode()).isEqualTo(MessageCode.SIMULATION_ALREADY_ACTIVE);
                        assertThat(de.getParams()).containsEntry("flightId", FLIGHT_ID);
                    });
        }

        @Test
        @DisplayName("whenFlightRouteHasInsufficientWaypoints_throwsBadRequestException")
        void whenFlightRouteHasInsufficientWaypoints_throwsBadRequestException() {
            GeoJsonLineStringVm singlePointRoute = new GeoJsonLineStringVm("LineString",
                    List.of(List.of(106.7009, 10.7769, 50.0)));
            FlightDetailVm badRouteFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-001", DRONE_ID, "hub-1", "hub-2", 50.0, singlePointRoute, 1,
                    Collections.emptyList());
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(badRouteFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("whenRouteDistanceUnderTenMeters_throwsBadRequestException")
        void whenRouteDistanceUnderTenMeters_throwsBadRequestException() {
            GeoJsonLineStringVm microRoute = new GeoJsonLineStringVm("LineString", List.of(
                    List.of(106.7009000, 10.7769000, 50.0),
                    List.of(106.7009001, 10.7769001, 50.0)));
            FlightDetailVm shortFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-001", DRONE_ID, "hub-1", "hub-2", 50.0, microRoute, 2, Collections.emptyList());
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(shortFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(BadRequestException.class);
        }

        @Test
        @DisplayName("whenValidWithGeoJsonPlannedRoute_createsSessionAndStartsRuntime")
        void whenValidWithGeoJsonPlannedRoute_createsSessionAndStartsRuntime() {
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 2.0, 95.0);

            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(testFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(simulationMapper.toEntity(createVm)).thenReturn(testSession);
            when(sessionRepository.saveAndFlush(testSession)).thenReturn(testSession);
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            SimulationSessionVm result = simulationService.createSession(createVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(SESSION_ID);
            assertThat(result.flightId()).isEqualTo(FLIGHT_ID);
            assertThat(result.droneId()).isEqualTo(DRONE_ID);
            assertThat(result.status()).isEqualTo(SimulationStatus.RUNNING);
            verify(sessionRepository).saveAndFlush(testSession);
        }

        @Test
        @DisplayName("whenValidWithWaypointsList_createsSessionAndStartsRuntime")
        void whenValidWithWaypointsList_createsSessionAndStartsRuntime() {
            List<WaypointVm> waypointsList = List.of(
                    new WaypointVm(10.7769, 106.7009, 50.0),
                    new WaypointVm(10.7850, 106.7100, 60.0));
            FlightDetailVm waypointsFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-002", DRONE_ID, "hub-1", "hub-2", 50.0, null, 2, waypointsList);
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 12.0, 1.0, 100.0);

            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(waypointsFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(simulationMapper.toEntity(createVm)).thenReturn(testSession);
            when(sessionRepository.saveAndFlush(testSession)).thenReturn(testSession);
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            SimulationSessionVm result = simulationService.createSession(createVm);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(SESSION_ID);
            verify(sessionRepository).saveAndFlush(testSession);
        }
    }

    @Nested
    @DisplayName("getSessions")
    class GetSessions {

        @Test
        @DisplayName("whenLimitZeroOrNegative_queriesUnpagedAndReturnsList")
        void whenLimitZeroOrNegative_queriesUnpagedAndReturnsList() {
            when(sessionRepository.findAll(ArgumentMatchers.<Specification<SimulationSession>>any(), any(Sort.class)))
                    .thenReturn(List.of(testSession));
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            SimulationSessionListVm result = simulationService.getSessions(null, null, null, null, 0, 0);

            assertThat(result).isNotNull();
            assertThat(result.items()).hasSize(1);
            assertThat(result.total()).isEqualTo(1);
            verify(sessionRepository).findAll(ArgumentMatchers.<Specification<SimulationSession>>any(),
                    any(Sort.class));
        }

        @Test
        @DisplayName("whenLimitPositive_queriesPagedWithSpecification")
        void whenLimitPositive_queriesPagedWithSpecification() {
            Page<SimulationSession> page = new PageImpl<>(List.of(testSession), Pageable.ofSize(10), 1);
            when(sessionRepository.findAll(ArgumentMatchers.<Specification<SimulationSession>>any(),
                    any(Pageable.class)))
                    .thenReturn(page);
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            SimulationSessionListVm result = simulationService.getSessions(
                    SimulationStatus.RUNNING, DRONE_ID, FLIGHT_ID, "test-search", 10, 0);

            assertThat(result).isNotNull();
            assertThat(result.items()).hasSize(1);
            assertThat(result.total()).isEqualTo(1);
            verify(sessionRepository).findAll(ArgumentMatchers.<Specification<SimulationSession>>any(),
                    any(Pageable.class));
        }
    }

    @Nested
    @DisplayName("getAllSessions & getActiveSessions")
    class GetActiveAndAllSessions {

        @Test
        @DisplayName("getAllSessions_returnsAllSessionsAsList")
        void getAllSessions_returnsAllSessionsAsList() {
            when(sessionRepository.findAll(ArgumentMatchers.<Specification<SimulationSession>>any(), any(Sort.class)))
                    .thenReturn(List.of(testSession));
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            List<SimulationSessionVm> result = simulationService.getAllSessions();

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().id()).isEqualTo(SESSION_ID);
        }

        @Test
        @DisplayName("getActiveSessions_returnsRunningAndPausedSessionsOrdered")
        void getActiveSessions_returnsRunningAndPausedSessionsOrdered() {
            when(sessionRepository.findByStatusInOrderByCreatedOnDesc(anyList()))
                    .thenReturn(List.of(testSession));
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            List<SimulationSessionVm> result = simulationService.getActiveSessions();

            assertThat(result).hasSize(1);
            assertThat(result.getFirst().status()).isEqualTo(SimulationStatus.RUNNING);
            verify(sessionRepository).findByStatusInOrderByCreatedOnDesc(anyList());
        }
    }

    @Nested
    @DisplayName("getSessionById")
    class GetSessionById {

        @Test
        @DisplayName("whenFound_returnsMappedVm")
        void whenFound_returnsMappedVm() {
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            SimulationSessionVm result = simulationService.getSessionById(SESSION_ID);

            assertThat(result).isNotNull();
            assertThat(result.id()).isEqualTo(SESSION_ID);
            assertThat(result.droneId()).isEqualTo(DRONE_ID);
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.getSessionById("unknown-id"))
                    .isInstanceOf(NotFoundException.class)
                    .satisfies(ex -> {
                        NotFoundException nfe = (NotFoundException) ex;
                        assertThat(nfe.getErrorCode()).isEqualTo(MessageCode.SIMULATION_NOT_FOUND);
                        assertThat(nfe.getParams()).containsEntry("id", "unknown-id");
                    });
        }
    }

    @Nested
    @DisplayName("deleteSession")
    class DeleteSession {

        @Test
        @DisplayName("whenFound_cancelsRuntimeDeletesEventsAndDeletesSession")
        void whenFound_cancelsRuntimeDeletesEventsAndDeletesSession() {
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(eventRepository.findBySessionIdOrderByCreatedOnAsc(SESSION_ID)).thenReturn(List.of(testEvent));

            simulationService.deleteSession(SESSION_ID);

            verify(eventRepository).deleteAll(List.of(testEvent));
            verify(sessionRepository).delete(testSession);
            verify(flightClientService).abortFlight(eq(FLIGHT_ID), anyString());
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.deleteSession("unknown-id"))
                    .isInstanceOf(NotFoundException.class)
                    .satisfies(ex -> {
                        NotFoundException nfe = (NotFoundException) ex;
                        assertThat(nfe.getErrorCode()).isEqualTo(MessageCode.SIMULATION_NOT_FOUND);
                        assertThat(nfe.getParams()).containsEntry("id", "unknown-id");
                    });

            verify(sessionRepository, never()).delete(any(SimulationSession.class));
        }
    }

    @Nested
    @DisplayName("pauseSession")
    class PauseSession {

        @Test
        @DisplayName("whenRunning_pausesSessionAndRecordsEvent")
        void whenRunning_pausesSessionAndRecordsEvent() {
            testSession.setStatus(SimulationStatus.RUNNING);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(sessionRepository.save(testSession)).thenReturn(testSession);
            when(simulationMapper.toEventEntity(eq(SESSION_ID), eq("SESSION_PAUSED"), isNull(), anyString(), eq("LOW"),
                    isNull()))
                    .thenReturn(testEvent);
            when(eventRepository.save(testEvent)).thenReturn(testEvent);

            SimulationSessionVm pausedVm = new SimulationSessionVm(
                    SESSION_ID, FLIGHT_ID, DRONE_ID, SimulationStatus.PAUSED,
                    15.0, 1.0, 10.7769, 106.7009, 50.0, 45.0, 100.0, 0.0, 1500.0, 0.0, 0, null,
                    ZonedDateTime.now(), ZonedDateTime.now());
            when(simulationMapper.toVm(testSession)).thenReturn(pausedVm);

            SimulationSessionVm result = simulationService.pauseSession(SESSION_ID);

            assertThat(result).isNotNull();
            assertThat(result.status()).isEqualTo(SimulationStatus.PAUSED);
            assertThat(testSession.getStatus()).isEqualTo(SimulationStatus.PAUSED);
            verify(sessionRepository).save(testSession);
            verify(eventRepository).save(testEvent);
        }

        @Test
        @DisplayName("whenAlreadyPaused_throwsBadRequestException")
        void whenAlreadyPaused_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.PAUSED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.pauseSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString().contains("already paused");
                    });

            verify(sessionRepository, never()).save(any());
        }

        @Test
        @DisplayName("whenStoppedOrCompleted_throwsBadRequestException")
        void whenStoppedOrCompleted_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.STOPPED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.pauseSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString().contains("Cannot pause a stopped");
                    });

            verify(sessionRepository, never()).save(any());
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.pauseSession("unknown-id"))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("resumeSession")
    class ResumeSession {

        @Test
        @DisplayName("whenNotPaused_throwsBadRequestException")
        void whenNotPaused_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.RUNNING);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.resumeSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString().contains("already running");
                    });
        }

        @Test
        @DisplayName("whenStopped_throwsBadRequestException")
        void whenStopped_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.STOPPED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.resumeSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString().contains("Cannot resume a stopped");
                    });
        }

        @Test
        @DisplayName("whenPausedButRuntimeMissing_throwsBadRequestException")
        void whenPausedButRuntimeMissing_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.PAUSED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.resumeSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString()
                                .contains("No active in-memory runtime found");
                    });
        }

        @Test
        @DisplayName("whenPausedAndRuntimeExists_resumesSessionAndRecordsEvent")
        void whenPausedAndRuntimeExists_resumesSessionAndRecordsEvent() {
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(testFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(simulationMapper.toEntity(createVm)).thenReturn(testSession);
            when(sessionRepository.saveAndFlush(testSession)).thenReturn(testSession);
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);

            simulationService.createSession(createVm);
            simulationService.suspendScheduledTicker(SESSION_ID);

            testSession.setStatus(SimulationStatus.PAUSED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(sessionRepository.save(testSession)).thenReturn(testSession);
            when(simulationMapper.toEventEntity(eq(SESSION_ID), eq("SESSION_RESUMED"), isNull(), anyString(), eq("LOW"),
                    isNull()))
                    .thenReturn(testEvent);
            when(eventRepository.save(testEvent)).thenReturn(testEvent);

            SimulationSessionVm resumedVm = new SimulationSessionVm(
                    SESSION_ID, FLIGHT_ID, DRONE_ID, SimulationStatus.RUNNING,
                    15.0, 1.0, 10.7769, 106.7009, 50.0, 45.0, 100.0, 0.0, 1500.0, 0.0, 0, null,
                    ZonedDateTime.now(), ZonedDateTime.now());
            when(simulationMapper.toVm(testSession)).thenReturn(resumedVm);

            SimulationSessionVm result = simulationService.resumeSession(SESSION_ID);

            assertThat(result).isNotNull();
            assertThat(result.status()).isEqualTo(SimulationStatus.RUNNING);
            assertThat(testSession.getStatus()).isEqualTo(SimulationStatus.RUNNING);
            verify(sessionRepository).save(testSession);
            verify(eventRepository).save(testEvent);
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.resumeSession("unknown-id"))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("updateTimeScale")
    class UpdateTimeScale {

        @Test
        @DisplayName("whenRunningOrPaused_updatesTimeScaleAndRecordsEvent")
        void whenRunningOrPaused_updatesTimeScaleAndRecordsEvent() {
            testSession.setStatus(SimulationStatus.RUNNING);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(sessionRepository.save(testSession)).thenReturn(testSession);
            when(simulationMapper.toEventEntity(eq(SESSION_ID), eq("TIME_SCALE_CHANGED"), isNull(), anyString(),
                    eq("LOW"), isNull()))
                    .thenReturn(testEvent);
            when(eventRepository.save(testEvent)).thenReturn(testEvent);

            SimulationSessionVm updatedVm = new SimulationSessionVm(
                    SESSION_ID, FLIGHT_ID, DRONE_ID, SimulationStatus.RUNNING,
                    15.0, 5.0, 10.7769, 106.7009, 50.0, 45.0, 100.0, 0.0, 1500.0, 0.0, 0, null,
                    ZonedDateTime.now(), ZonedDateTime.now());
            when(simulationMapper.toVm(testSession)).thenReturn(updatedVm);

            SimulationSessionVm result = simulationService.updateTimeScale(SESSION_ID, 5.0);

            assertThat(result).isNotNull();
            assertThat(result.timeScale()).isEqualTo(5.0);
            assertThat(testSession.getTimeScale()).isEqualTo(5.0);
            verify(sessionRepository).save(testSession);
            verify(eventRepository).save(testEvent);
        }

        @Test
        @DisplayName("whenStoppedOrCompleted_throwsBadRequestException")
        void whenStoppedOrCompleted_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.STOPPED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.updateTimeScale(SESSION_ID, 2.0))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString()
                                .contains("Cannot update time scale on a stopped");
                    });
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.updateTimeScale("unknown-id", 2.0))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("injectScenario")
    class InjectScenario {

        @Test
        @DisplayName("whenRunning_injectsScenarioAndRecordsEventWithSerializedConfig")
        void whenRunning_injectsScenarioAndRecordsEvent() {
            testSession.setStatus(SimulationStatus.RUNNING);
            InjectScenarioVm injectVm = new InjectScenarioVm(EmergencyScenarioType.BATTERY_DRAIN,
                    Map.of("dischargeRate", 5.0));

            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(sessionRepository.save(testSession)).thenReturn(testSession);
            when(simulationMapper.toEventEntity(eq(SESSION_ID), eq("SCENARIO_INJECTED"), eq("battery_drain"),
                    anyString(), eq("CRITICAL"), eq(Map.of("dischargeRate", 5.0))))
                    .thenReturn(testEvent);
            when(eventRepository.save(testEvent)).thenReturn(testEvent);
            when(simulationMapper.toVm(testEvent)).thenReturn(testEventVm);

            InjectScenarioResultVm result = simulationService.injectScenario(SESSION_ID, injectVm);

            assertThat(result).isNotNull();
            assertThat(result.success()).isTrue();
            assertThat(result.event().scenario()).isEqualTo("battery_drain");
            assertThat(testSession.getActiveScenario()).isEqualTo("battery_drain");
            verify(sessionRepository).save(testSession);
            verify(eventRepository).save(testEvent);
        }

        @Test
        @DisplayName("whenStoppedOrCompleted_throwsBadRequestException")
        void whenStoppedOrCompleted_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.COMPLETED);
            InjectScenarioVm injectVm = new InjectScenarioVm(EmergencyScenarioType.GPS_FAILURE, Map.of());

            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.injectScenario(SESSION_ID, injectVm))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString()
                                .contains("Cannot inject scenario into a completed");
                    });
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            InjectScenarioVm injectVm = new InjectScenarioVm(EmergencyScenarioType.GPS_FAILURE, Map.of());
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.injectScenario("unknown-id", injectVm))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("stopSession")
    class StopSession {

        @Test
        @DisplayName("whenRunning_stopsSessionAndCancelsRuntime")
        void whenRunning_stopsSessionAndCancelsRuntime() {
            testSession.setStatus(SimulationStatus.RUNNING);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(sessionRepository.save(testSession)).thenReturn(testSession);
            when(simulationMapper.toEventEntity(eq(SESSION_ID), eq("SESSION_STOPPED"), isNull(), anyString(), eq("LOW"),
                    isNull()))
                    .thenReturn(testEvent);
            when(eventRepository.save(testEvent)).thenReturn(testEvent);

            SimulationSessionVm stoppedVm = new SimulationSessionVm(
                    SESSION_ID, FLIGHT_ID, DRONE_ID, SimulationStatus.STOPPED,
                    15.0, 1.0, 10.7769, 106.7009, 50.0, 45.0, 100.0, 0.0, 1500.0, 0.0, 0, null,
                    ZonedDateTime.now(), ZonedDateTime.now());
            when(simulationMapper.toVm(testSession)).thenReturn(stoppedVm);

            SimulationSessionVm result = simulationService.stopSession(SESSION_ID);

            assertThat(result).isNotNull();
            assertThat(result.status()).isEqualTo(SimulationStatus.STOPPED);
            assertThat(testSession.getStatus()).isEqualTo(SimulationStatus.STOPPED);
            verify(sessionRepository).save(testSession);
            verify(eventRepository).save(testEvent);
            verify(flightClientService).abortFlight(eq(FLIGHT_ID), anyString());
        }

        @Test
        @DisplayName("whenAlreadyStopped_throwsBadRequestException")
        void whenAlreadyStopped_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.STOPPED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.stopSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString().contains("already stopped");
                    });
        }

        @Test
        @DisplayName("whenAlreadyCompleted_throwsBadRequestException")
        void whenAlreadyCompleted_throwsBadRequestException() {
            testSession.setStatus(SimulationStatus.COMPLETED);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));

            assertThatThrownBy(() -> simulationService.stopSession(SESSION_ID))
                    .isInstanceOf(BadRequestException.class)
                    .satisfies(ex -> {
                        BadRequestException bre = (BadRequestException) ex;
                        assertThat(bre.getErrorCode()).isEqualTo(MessageCode.INVALID_SIMULATION_STATE);
                        assertThat(bre.getParams().get("reason")).asString()
                                .contains("Cannot stop an already completed");
                    });
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.findById("unknown-id")).thenReturn(Optional.empty());

            assertThatThrownBy(() -> simulationService.stopSession("unknown-id"))
                    .isInstanceOf(NotFoundException.class);
        }
    }

    @Nested
    @DisplayName("getScenarioCatalog")
    class GetScenarioCatalog {

        @Test
        @DisplayName("whenCalled_returnsAllEmergencyScenariosWithParameters")
        void whenCalled_returnsAllEmergencyScenariosWithParameters() {
            List<ScenarioCatalogVm> catalog = simulationService.getScenarioCatalog();

            assertThat(catalog).hasSize(EmergencyScenarioType.values().length);
            assertThat(catalog).extracting(ScenarioCatalogVm::type)
                    .contains("gps_failure", "battery_drain", "c2_lost", "motor_failure", "geofence_breach");
            assertThat(catalog.getFirst().parameters()).isNotEmpty();
        }
    }

    @Nested
    @DisplayName("getSessionEvents")
    class GetSessionEvents {

        @Test
        @DisplayName("whenCalled_returnsOrderedSessionEvents")
        void whenCalled_returnsOrderedSessionEvents() {
            when(sessionRepository.existsById(SESSION_ID)).thenReturn(true);
            when(eventRepository.findBySessionIdOrderByCreatedOnAsc(SESSION_ID)).thenReturn(List.of(testEvent));
            when(simulationMapper.toEventVmList(List.of(testEvent))).thenReturn(List.of(testEventVm));

            List<SimulationEventVm> events = simulationService.getSessionEvents(SESSION_ID);

            assertThat(events).hasSize(1);
            assertThat(events.getFirst().id()).isEqualTo(EVENT_ID);
            assertThat(events.getFirst().scenario()).isEqualTo("battery_drain");
            verify(eventRepository).findBySessionIdOrderByCreatedOnAsc(SESSION_ID);
            verify(simulationMapper).toEventVmList(List.of(testEvent));
        }

        @Test
        @DisplayName("whenNotFound_throwsNotFoundException")
        void whenNotFound_throwsNotFoundException() {
            when(sessionRepository.existsById("unknown-session")).thenReturn(false);

            assertThatThrownBy(() -> simulationService.getSessionEvents("unknown-session"))
                    .isInstanceOf(NotFoundException.class);

            verify(eventRepository, never()).findBySessionIdOrderByCreatedOnAsc(anyString());
        }
    }

    @Test
    @DisplayName("recoverOrphanedSessions marks leftover RUNNING and PAUSED sessions as STOPPED")
    void recoverOrphanedSessions_marksLeftoverActiveSessionsStopped() {
        testSession.setStatus(SimulationStatus.RUNNING);
        when(sessionRepository.findByStatusIn(List.of(SimulationStatus.RUNNING, SimulationStatus.PAUSED)))
                .thenReturn(List.of(testSession));

        simulationService.recoverOrphanedSessions();

        assertThat(testSession.getStatus()).isEqualTo(SimulationStatus.STOPPED);
        verify(sessionRepository).saveAll(List.of(testSession));
    }

    @Test
    @DisplayName("evaluateScenarioTrigger evaluates time, waypoint, battery, and position trigger rules")
    void evaluateScenarioTrigger_allTriggerTypes_workAccurately() {
        assertThat(EmergencyScenarioInjector.evaluateScenarioTrigger(
                java.util.Map.of("type", "time", "value", 30), 25.0, 0, 90.0, 10.77, 106.70)).isFalse();
        assertThat(EmergencyScenarioInjector.evaluateScenarioTrigger(
                java.util.Map.of("type", "time", "value", 30), 30.0, 0, 90.0, 10.77, 106.70)).isTrue();
        assertThat(EmergencyScenarioInjector.evaluateScenarioTrigger(
                java.util.Map.of("type", "waypoint", "value", 2), 10.0, 2, 90.0, 10.77, 106.70)).isTrue();
        assertThat(EmergencyScenarioInjector.evaluateScenarioTrigger(
                java.util.Map.of("type", "battery", "value", 25), 10.0, 0, 22.0, 10.77, 106.70)).isTrue();
        assertThat(EmergencyScenarioInjector.evaluateScenarioTrigger(
                java.util.Map.of("type", "position", "value", java.util.Map.of("lat", 10.7701, "lon", 106.7001)),
                10.0, 0, 90.0, 10.7700, 106.7000)).isTrue();
    }

    @Nested
    @DisplayName("ExternalHardwareGuard")
    class ExternalHardwareGuard {

        @Test
        @DisplayName("createSession with flightId blocks when connectivity reports active external socket without starting flight")
        void createSession_withFlightIdAndActiveExternalConnection_throwsBlockedExceptionWithoutStartingFlight() {
            FlightDetailVm authorizedFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-EXT-01", DRONE_ID, "hub-alpha", "hub-bravo", 50.0,
                    testFlight.plannedRoute(), 3, Collections.emptyList(), "authorized");
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);

            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(authorizedFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(true);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(DuplicatedException.class)
                    .satisfies(ex -> {
                        DuplicatedException de = (DuplicatedException) ex;
                        assertThat(de.getErrorCode()).isEqualTo(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE);
                        assertThat(de.getParams()).containsEntry("droneId", DRONE_ID);
                    });

            verify(flightClientService, never()).startFlight(anyString());
            verify(sessionRepository, never()).saveAndFlush(any(SimulationSession.class));
        }

        @Test
        @DisplayName("createSession with flightId blocks when drone has recent mavlink telemetry without starting flight")
        void createSession_withFlightIdAndRecentExternalTelemetry_throwsBlockedExceptionWithoutStartingFlight() {
            FlightDetailVm authorizedFlight = new FlightDetailVm(
                    FLIGHT_ID, "FL-EXT-02", DRONE_ID, "hub-alpha", "hub-bravo", 50.0,
                    testFlight.plannedRoute(), 3, Collections.emptyList(), "authorized");
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            TelemetryLatestVm recentMavlink = new TelemetryLatestVm(
                    DRONE_ID, null, 10.7769, 106.7009, 12.5, 0.0, 90.0, 100.0, ZonedDateTime.now(), "mavlink");

            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(authorizedFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(false);
            when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.empty());
            when(telemetryClientService.getLatestDroneTelemetry(DRONE_ID)).thenReturn(Optional.of(recentMavlink));

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(DuplicatedException.class)
                    .satisfies(ex -> {
                        DuplicatedException de = (DuplicatedException) ex;
                        assertThat(de.getErrorCode()).isEqualTo(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE);
                        assertThat(de.getParams()).containsEntry("droneId", DRONE_ID);
                    });

            verify(flightClientService, never()).startFlight(anyString());
            verify(sessionRepository, never()).saveAndFlush(any(SimulationSession.class));
        }

        @Test
        @DisplayName("createSession with missionId blocks when drone is connected to external device")
        void createSession_withMissionIdAndExternalDevice_throwsBlockedException() {
            String missionId = "mission-ext-01";
            MissionSimulationVm mission = new MissionSimulationVm(
                    missionId,
                    DRONE_ID,
                    List.of(
                            new MissionWaypointItemVm(1, 10.7769, 106.7009, 40.0, 12.0, null, null),
                            new MissionWaypointItemVm(2, 10.7850, 106.7100, 40.0, 12.0, null, null)));
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(
                    null, 15.0, 1.0, 100.0, missionId, null, null, 1.0);

            when(missionClientService.getMissionById(missionId)).thenReturn(Optional.of(mission));
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(true);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(DuplicatedException.class)
                    .satisfies(ex -> {
                        DuplicatedException de = (DuplicatedException) ex;
                        assertThat(de.getErrorCode()).isEqualTo(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE);
                        assertThat(de.getParams()).containsEntry("droneId", DRONE_ID);
                    });

            verify(sessionRepository, never()).saveAndFlush(any(SimulationSession.class));
        }

        @Test
        @DisplayName("createSession with manual waypoints blocks when drone is connected to external device")
        void createSession_withManualWaypointsAndExternalDevice_throwsBlockedException() {
            List<WaypointVm> manualWaypoints = List.of(
                    new WaypointVm(10.7769, 106.7009, 50.0),
                    new WaypointVm(10.7850, 106.7100, 50.0));
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(
                    null, 15.0, 1.0, 100.0, null, DRONE_ID, manualWaypoints, 1.0);

            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(true);

            assertThatThrownBy(() -> simulationService.createSession(createVm))
                    .isInstanceOf(DuplicatedException.class)
                    .satisfies(ex -> {
                        DuplicatedException de = (DuplicatedException) ex;
                        assertThat(de.getErrorCode()).isEqualTo(MessageCode.SIMULATION_BLOCKED_EXTERNAL_DEVICE);
                        assertThat(de.getParams()).containsEntry("droneId", DRONE_ID);
                    });

            verify(sessionRepository, never()).saveAndFlush(any(SimulationSession.class));
        }

        @Test
        @DisplayName("handleFlightStarted and handleDroneCommand skip auto-bootstrap when connectivity has active external connection even without telemetry")
        void handleFlightStartedAndCommand_whenExternalConnectionActiveWithoutTelemetry_skipsAutoBootstrap() {
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.empty());
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(true);

            FlightLifecycleEvent startedEvent = new FlightLifecycleEvent(
                    FlightLifecycleEvent.FLIGHT_STARTED, FLIGHT_ID, "FLT-EXT-LIVE", null, null,
                    null, null, DRONE_ID, "hub-alpha", "hub-bravo", null, "active",
                    null, null, null, ZonedDateTime.now());
            DroneCommandEvent takeoffCommand = new DroneCommandEvent(
                    "cmd-ext-tkof", DRONE_ID, FLIGHT_ID, "TAKEOFF", 2, "{}", "PENDING", ZonedDateTime.now());

            simulationService.handleFlightStarted(startedEvent);
            simulationService.handleDroneCommand(takeoffCommand);

            verify(sessionRepository, never()).saveAndFlush(any(SimulationSession.class));
            verify(flightClientService, never()).startFlight(anyString());
        }

        @Test
        @DisplayName("running simulation tick stops session cleanly on external hardware takeover without aborting flight")
        void runningTick_whenExternalDeviceConnectsMidFlight_stopsSessionWithoutAbortingFlight() {
            SimulationSessionCreateVm createVm = new SimulationSessionCreateVm(FLIGHT_ID, 15.0, 1.0, 100.0);
            SimulationEvent takeoverEvent = SimulationEvent.builder()
                    .id("evt-takeover-1")
                    .sessionId(SESSION_ID)
                    .eventType("EXTERNAL_HARDWARE_TAKEOVER")
                    .message("Simulation session automatically stopped because external hardware is active for drone '"
                            + DRONE_ID + "'")
                    .severity("MEDIUM")
                    .build();

            when(flightClientService.getFlightDetail(FLIGHT_ID)).thenReturn(testFlight);
            when(sessionRepository.existsByDroneIdAndStatusIn(eq(DRONE_ID), anyList())).thenReturn(false);
            when(sessionRepository.existsByFlightIdAndStatusIn(eq(FLIGHT_ID), anyList())).thenReturn(false);
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(false);
            when(telemetryClientService.getLatestFlightTelemetry(FLIGHT_ID)).thenReturn(Optional.empty());
            when(telemetryClientService.getLatestDroneTelemetry(DRONE_ID)).thenReturn(Optional.empty());
            when(simulationMapper.toEntity(createVm)).thenReturn(testSession);
            when(sessionRepository.saveAndFlush(testSession)).thenReturn(testSession);
            when(simulationMapper.toVm(testSession)).thenReturn(testSessionVm);
            when(sessionRepository.findById(SESSION_ID)).thenReturn(Optional.of(testSession));
            when(sessionRepository.save(testSession)).thenReturn(testSession);
            when(simulationMapper.toEventEntity(
                    eq(SESSION_ID), eq("EXTERNAL_HARDWARE_TAKEOVER"), isNull(), anyString(), eq("MEDIUM"), isNull()))
                    .thenReturn(takeoverEvent);
            when(eventRepository.save(takeoverEvent)).thenReturn(takeoverEvent);

            SimulationSessionVm created = simulationService.createSession(createVm);
            assertThat(created.status()).isEqualTo(SimulationStatus.RUNNING);

            simulationService.suspendScheduledTicker(SESSION_ID);
            clockOffsetMs.addAndGet(11_000L);
            when(connectivityClientService.hasActiveExternalConnection(DRONE_ID)).thenReturn(true);

            simulationService.stepSessionOnce(SESSION_ID);

            assertThat(testSession.getStatus()).isEqualTo(SimulationStatus.STOPPED);
            verify(sessionRepository).save(testSession);
            verify(eventRepository).save(takeoverEvent);
            verify(flightClientService, never()).abortFlight(anyString(), anyString());
            verify(flightClientService, never()).abortFlight(anyString(), anyString(), any());

            org.mockito.Mockito.clearInvocations(telemetryClientService);
            simulationService.stepSessionOnce(SESSION_ID);
            verify(telemetryClientService, never()).pushTelemetry(any());
        }
    }
}
