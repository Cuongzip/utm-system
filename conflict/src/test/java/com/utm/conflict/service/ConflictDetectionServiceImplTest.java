package com.utm.conflict.service;

import com.utm.conflict.ConflictTestAssembler;
import com.utm.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.conflict.api.viewmodel.client.FlightListBriefVm;
import com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm;
import com.utm.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictScanResultVm;
import com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckPostVm;
import com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckResultVm;
import com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm;
import com.utm.conflict.application.ConflictDetectionServiceImpl;
import com.utm.conflict.application.ConflictSnapshotService;
import com.utm.conflict.domain.model.ConflictSeverity;
import com.utm.conflict.domain.model.ConflictStatus;
import com.utm.conflict.domain.model.ConflictType;
import com.utm.conflict.domain.model.EncounterGeometry;
import com.utm.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.conflict.infrastructure.config.ServiceUrlConfig;
import com.utm.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.conflict.infrastructure.persistence.repository.ConflictRepository;
import com.utm.conflict.infrastructure.redis.RedisConflictStateStore;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Unit Tests: ConflictDetectionServiceImpl (Specification-Driven)")
class ConflictDetectionServiceImplTest {

        private static final String FLIGHT_1_ID = "flight-001-uuid";
        private static final String FLIGHT_2_ID = "flight-002-uuid";
        private static final String DRONE_1_ID = "drone-001-uuid";
        private static final String DRONE_2_ID = "drone-002-uuid";
        private static final String HUB_ID = "hub-alpha-uuid";

        @Mock
        private ConflictRepository conflictRepository;

        @Mock
        private ConflictSnapshotService conflictSnapshotService;

        @Mock
        private RestClient restClient;

        @Mock
        private ServiceUrlConfig serviceUrlConfig;

        @Mock
        private ConflictDetectionMapper conflictDetectionMapper;

        @Mock
        private RestClient.RequestHeadersUriSpec<?> requestHeadersUriSpec;

        @Mock
        private RestClient.RequestHeadersSpec<?> requestHeadersSpec;

        @Mock
        private RestClient.ResponseSpec responseSpec;

        @Mock
        private RestClient.RequestBodyUriSpec requestBodyUriSpec;

        @Mock
        private RestClient.RequestBodySpec requestBodySpec;

        @Mock
        private RestClient.ResponseSpec postResponseSpec;

        private ConflictDetectionServiceImpl conflictDetectionService;
        private RedisConflictStateStore stateStore;
        private ConflictThresholdsProperties thresholdsProperties;

        private FlightBriefVm flight1;
        private FlightBriefVm flight2;
        private TelemetryBriefVm telemetry1;
        private TelemetryBriefVm telemetry2;
        private Conflict testConflict;

        @BeforeEach
        void setUp() {
                ConflictTestAssembler.DetectionAssembly assembly = ConflictTestAssembler.assembleDetection(
                                conflictRepository, conflictSnapshotService, restClient, serviceUrlConfig,
                                conflictDetectionMapper);
                conflictDetectionService = assembly.service();
                stateStore = assembly.stateStore();
                thresholdsProperties = assembly.thresholdsProperties();
                thresholdsProperties.getThreshold().setHorizontalM(150.0);
                thresholdsProperties.getThreshold().setVerticalM(30.0);
                thresholdsProperties.getThreshold().setCriticalHorizontalM(50.0);
                thresholdsProperties.getThreshold().setCriticalVerticalM(15.0);

                when(serviceUrlConfig.flight()).thenReturn("http://localhost:8081");
                when(serviceUrlConfig.telemetry()).thenReturn("http://localhost:8088");
                when(serviceUrlConfig.airspace()).thenReturn("http://localhost:8084");
                when(serviceUrlConfig.alert()).thenReturn("http://localhost:8086");

                when(serviceUrlConfig.getFlightUrl()).thenReturn("http://localhost:8081/flight");
                when(serviceUrlConfig.getTelemetryUrl()).thenReturn("http://localhost:8088/telemetry");
                when(serviceUrlConfig.getAirspaceUrl()).thenReturn("http://localhost:8084/airspace");
                when(serviceUrlConfig.getAlertUrl()).thenReturn("http://localhost:8086/alert");

                doReturn(requestHeadersUriSpec).when(restClient).get();
                doReturn(requestHeadersSpec).when(requestHeadersUriSpec).uri(anyString());
                doReturn(responseSpec).when(requestHeadersSpec).retrieve();

                doReturn(requestBodyUriSpec).when(restClient).post();
                doAnswer(inv -> requestBodySpec).when(requestBodyUriSpec).uri(anyString());
                doAnswer(inv -> requestBodySpec).when(requestBodySpec).contentType(any());
                doAnswer(inv -> requestBodySpec).when(requestBodySpec).body(any(Object.class));
                doAnswer(inv -> postResponseSpec).when(requestBodySpec).retrieve();
                doReturn(ResponseEntity.ok().build()).when(postResponseSpec).toBodilessEntity();

                flight1 = new FlightBriefVm(FLIGHT_1_ID, "FL-001", DRONE_1_ID, HUB_ID);
                flight2 = new FlightBriefVm(FLIGHT_2_ID, "FL-002", DRONE_2_ID, HUB_ID);

                telemetry1 = new TelemetryBriefVm(10.7769, 106.7009, 100.0, 15.0, 0.0);
                telemetry2 = new TelemetryBriefVm(10.7770, 106.7010, 105.0, 15.0, 180.0);

                testConflict = Conflict.builder()
                                .id("conflict-123-uuid")
                                .primaryFlightId(FLIGHT_1_ID)
                                .secondaryFlightId(FLIGHT_2_ID)
                                .status(ConflictStatus.DETECTED)
                                .severity(ConflictSeverity.CRITICAL)
                                .conflictType(ConflictType.LOSS_OF_SEPARATION)
                                .build();
        }

        @Nested
        @DisplayName("evaluateLiveTelemetry")
        class EvaluateLiveTelemetry {

                @Test
                @DisplayName("whenIncomingTelemetryNull_doesNothing")
                void whenIncomingTelemetryNull_doesNothing() {
                        conflictDetectionService.evaluateLiveTelemetry(null);

                        verify(restClient, never()).get();
                        verify(restClient, never()).post();
                        verify(conflictRepository, never()).save(any());
                }

                @Test
                @DisplayName("whenIncomingTelemetryMissingCoordinates_doesNothing")
                void whenIncomingTelemetryMissingCoordinates_doesNothing() {
                        TelemetryBriefVm invalid = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, null, null, null, 0.0, 0.0);

                        conflictDetectionService.evaluateLiveTelemetry(invalid);

                        verify(restClient, never()).get();
                        verify(conflictRepository, never()).save(any());
                }

                @Test
                @DisplayName("whenAirspaceBreachDetected_createsSingleFlightConflictAndAlerts")
                void whenAirspaceBreachDetected_createsSingleFlightConflictAndAlerts() {
                        TelemetryBriefVm incoming = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.7769, 106.7009, 100.0, 15.0, 0.0);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(false, List.of("ZONE-NFZ-1")));
                        when(conflictRepository.findByPrimaryFlightIdAndStatusIn(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(Collections.emptyList());
                        when(conflictDetectionMapper.toLiveSingleFlightConflict(
                                        eq(FLIGHT_1_ID), eq(ConflictType.AIRSPACE_BREACH), eq(ConflictSeverity.CRITICAL),
                                        eq(10.7769), eq(106.7009), eq(100.0), anyString()))
                                        .thenReturn(testConflict);
                        when(conflictRepository.save(testConflict)).thenReturn(testConflict);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(Collections.emptyList(), 0));

                        conflictDetectionService.evaluateLiveTelemetry(incoming);

                        verify(conflictDetectionMapper).toLiveSingleFlightConflict(
                                        eq(FLIGHT_1_ID), eq(ConflictType.AIRSPACE_BREACH), eq(ConflictSeverity.CRITICAL),
                                        eq(10.7769), eq(106.7009), eq(100.0), anyString());
                        verify(conflictRepository).save(testConflict);
                        verify(conflictSnapshotService).recordSnapshot(any(), any(), any(), any(), any(), any(), any(),
                                        anyDouble(), anyDouble(), anyInt(), any());
                }

                @Test
                @DisplayName("whenTwoParallelFlightsMaintainSafeDcpa_doesNotTriggerPredictedConflict")
                void whenTwoParallelFlightsMaintainSafeDcpa_doesNotTriggerPredictedConflict() {
                        TelemetryBriefVm parallel1 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.7769, 106.7009,
                                        100.0, 15.0, 0.0);
                        TelemetryBriefVm parallel2 = new TelemetryBriefVm(FLIGHT_2_ID, DRONE_2_ID, 10.7778, 106.70273,
                                        100.0, 10.0, 0.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        conflictDetectionService.evaluateLiveTelemetry(parallel2);
                        conflictDetectionService.evaluateLiveTelemetry(parallel1);

                        verify(conflictRepository, never()).save(any());
                        verify(conflictDetectionMapper, never()).toLiveEntity(any(), any(), any(), any(), any(), any(),
                                        any(), any(), any(), any(), any());
                }

                @Test
                @DisplayName("whenCorridorFloorWarningDuringAuthorizedTerminalPhase_skipsFalseBreachButFlagsCeilingViolationAsHigh")
                void whenCorridorFloorWarningDuringAuthorizedTerminalPhase_skipsFalseBreachButFlagsCeilingViolationAsHigh() {
                        GeoJsonLineStringVm routeNode = GeoJsonLineStringVm.of(List.of(
                                        List.of(106.7009, 10.7769, 0.0),
                                        List.of(106.7009, 10.7769, 110.0),
                                        List.of(106.7350, 10.7850, 110.0),
                                        List.of(106.7350, 10.7850, 0.0)));
                        FlightBriefVm activeFlight = new FlightBriefVm(
                                        FLIGHT_1_ID, "FL-2026-006", DRONE_1_ID, HUB_ID, "hub-bravo-uuid",
                                        "active", 110.0, null, null, routeNode);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(activeFlight), 1));

                        TelemetryBriefVm landingTelemetry = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.785001, 106.735001, 18.4, 0.0, 75.0, -3.5,
                                        "LANDING");
                        java.util.Map<String, Object> corridorFloorViolation = java.util.Map.of(
                                        "zoneId", "c7352fe9-beb1-48d3-94ff-ae7ce4be0564",
                                        "zoneType", "hub_corridor",
                                        "severity", "warning",
                                        "altitudeFloor", 20.0,
                                        "altitudeCeiling", 150.0,
                                        "reason",
                                        "Point altitude (18.4m) falls below floor limit (20.0m) of zone 'Saigon River Low-Altitude Flight Corridor'");
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(false, List.of(corridorFloorViolation)));
                        when(conflictRepository.findByPrimaryFlightIdAndStatusIn(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        conflictDetectionService.evaluateLiveTelemetry(landingTelemetry);

                        verify(conflictRepository, never()).save(any());

                        TelemetryBriefVm overCeilingTelemetry = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7805, 106.7185, 223.0, 15.0, 75.0, 0.0,
                                        "AUTONOMOUS");
                        java.util.Map<String, Object> ceilingViolation = java.util.Map.of(
                                        "zoneId", "c7352fe9-beb1-48d3-94ff-ae7ce4be0564",
                                        "zoneType", "hub_corridor",
                                        "severity", "warning",
                                        "altitudeFloor", 20.0,
                                        "altitudeCeiling", 150.0,
                                        "reason",
                                        "Point altitude (223.0m) exceeds ceiling limit (150.0m) of zone 'Saigon River Low-Altitude Flight Corridor'");
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(false, List.of(ceilingViolation)));
                        Conflict ceilingConflict = Conflict.builder()
                                        .id("conflict-ceiling-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .conflictType(ConflictType.AIRSPACE_BREACH)
                                        .severity(ConflictSeverity.HIGH)
                                        .build();
                        when(conflictDetectionMapper.toLiveSingleFlightConflict(
                                        eq(FLIGHT_1_ID), eq(ConflictType.AIRSPACE_BREACH), eq(ConflictSeverity.HIGH),
                                        eq(10.7805), eq(106.7185), eq(223.0), anyString()))
                                        .thenReturn(ceilingConflict);
                        when(conflictRepository.save(ceilingConflict)).thenReturn(ceilingConflict);

                        conflictDetectionService.evaluateLiveTelemetry(overCeilingTelemetry);

                        verify(conflictDetectionMapper).toLiveSingleFlightConflict(
                                        eq(FLIGHT_1_ID),
                                        eq(ConflictType.AIRSPACE_BREACH),
                                        eq(ConflictSeverity.HIGH),
                                        eq(10.7805),
                                        eq(106.7185),
                                        eq(223.0),
                                        org.mockito.ArgumentMatchers.contains("exceeds ceiling limit (150.0m)"));
                        verify(conflictRepository).save(ceilingConflict);
                }

                @Test
                @DisplayName("whenConvergingFlightsWithin1000mAnd90sTcpa_createsPredictedConflictEarly")
                void whenConvergingFlightsWithin1000mAnd90sTcpa_createsPredictedConflictEarly() {
                        TelemetryBriefVm northBound = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 15.0, 0.0);
                        TelemetryBriefVm southBound = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7763, 106.7000, 100.0, 15.0, 180.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict earlyConflict = Conflict.builder()
                                        .id("early-cpa-uuid")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.HIGH)
                                        .maxSeverity(ConflictSeverity.HIGH)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), eq(ConflictType.HEAD_ON),
                                        eq(ConflictSeverity.HIGH), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(earlyConflict);
                        when(conflictRepository.save(earlyConflict)).thenReturn(earlyConflict);

                        conflictDetectionService.evaluateLiveTelemetry(southBound);
                        conflictDetectionService.evaluateLiveTelemetry(northBound);

                        verify(conflictDetectionMapper).toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), eq(ConflictType.HEAD_ON),
                                        eq(ConflictSeverity.HIGH), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any());
                        verify(conflictRepository).save(earlyConflict);
                        verify(requestBodyUriSpec).uri("http://localhost:8086/alert/api/v1/alerts");
                }

                @Test
                @DisplayName("whenExistingConflictEscalatesFromMediumToCritical_triggersAlertAndCollisionEmergency")
                void whenExistingConflictEscalatesFromMediumToCritical_triggersAlertAndCollisionEmergency() {
                        when(serviceUrlConfig.getEmergencyUrl()).thenReturn("http://localhost:8096/emergency");
                        TelemetryBriefVm close1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7769, 106.7009, 100.0, 15.0, 0.0);
                        TelemetryBriefVm close2 = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7770, 106.7010, 100.0, 15.0, 180.0);

                        Conflict existingMedium = Conflict.builder()
                                        .id("esc-conflict-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.MEDIUM)
                                        .maxSeverity(ConflictSeverity.MEDIUM)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(List.of(existingMedium));
                        when(conflictRepository.save(existingMedium)).thenReturn(existingMedium);

                        conflictDetectionService.evaluateLiveTelemetry(close2);
                        conflictDetectionService.evaluateLiveTelemetry(close1);

                        verify(conflictDetectionMapper).updateSeparation(
                                        eq(existingMedium), any(), any(), any(), any(), any(), any(),
                                        eq(ConflictSeverity.CRITICAL));
                        verify(requestBodyUriSpec).uri("http://localhost:8086/alert/api/v1/alerts");
                        verify(requestBodyUriSpec, org.mockito.Mockito.times(2))
                                        .uri("http://localhost:8096/emergency/api/v1/emergency/incidents");
                }

                @Test
                @DisplayName("whenConvergingFlightsReachAcasRaHorizon_dispatchesOppositeVerticalSeparationWithoutEmergency")
                void whenConvergingFlightsReachAcasRaHorizon_dispatchesOppositeVerticalSeparationWithoutEmergency() {
                        when(serviceUrlConfig.getDroneUrl()).thenReturn("http://localhost:8085/drone");
                        when(serviceUrlConfig.getEmergencyUrl()).thenReturn("http://localhost:8096/emergency");

                        TelemetryBriefVm northBound = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7740, 106.7000, 100.0, 15.0, 0.0);
                        TelemetryBriefVm southBound = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7767, 106.7000, 100.0, 15.0, 180.0);

                        Conflict detectedConflict = Conflict.builder()
                                        .id("acas-conflict-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.HIGH)
                                        .maxSeverity(ConflictSeverity.HIGH)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(List.of(detectedConflict));
                        when(conflictRepository.save(detectedConflict)).thenReturn(detectedConflict);

                        conflictDetectionService.evaluateLiveTelemetry(southBound);
                        conflictDetectionService.evaluateLiveTelemetry(northBound);

                        verify(conflictDetectionMapper).markAcasResolving(eq(detectedConflict), any());
                        verify(requestBodyUriSpec).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_1_ID + "/commands");
                        verify(requestBodyUriSpec).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_2_ID + "/commands");
                        verify(requestBodyUriSpec, never()).uri("http://localhost:8096/emergency/api/v1/emergency/incidents");
                }

                @Test
                @DisplayName("whenAcasResolvingFlightsDivergePastSafeBuffer_dispatchesResumeAndResolvesLinkedIncidents")
                void whenAcasResolvingFlightsDivergePastSafeBuffer_dispatchesResumeAndResolvesLinkedIncidents() {
                        when(serviceUrlConfig.getDroneUrl()).thenReturn("http://localhost:8085/drone");
                        when(serviceUrlConfig.getEmergencyUrl()).thenReturn("http://localhost:8096/emergency");

                        TelemetryBriefVm passedNorth = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7790, 106.7000, 130.0, 15.0, 0.0);
                        TelemetryBriefVm passedSouth = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7760, 106.7000, 70.0, 15.0, 180.0);

                        Conflict resolvingConflict = Conflict.builder()
                                        .id("coc-conflict-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.RESOLVING)
                                        .severity(ConflictSeverity.CRITICAL)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .resolutionActions(java.util.Map.of(
                                                        "mode", "ACAS_COORDINATED_VERTICAL",
                                                        "climberFlightId", FLIGHT_1_ID,
                                                        "climberDroneId", DRONE_1_ID,
                                                        "descenderFlightId", FLIGHT_2_ID,
                                                        "descenderDroneId", DRONE_2_ID))
                                        .build();

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActivePairConflictsForFlight(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(List.of(resolvingConflict));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(List.of(resolvingConflict));
                        when(conflictRepository.save(resolvingConflict)).thenReturn(resolvingConflict);

                        conflictDetectionService.evaluateLiveTelemetry(passedSouth);
                        conflictDetectionService.evaluateLiveTelemetry(passedNorth);

                        verify(conflictDetectionMapper).resolveConflictAuto(resolvingConflict, "SYSTEM_AUTO");
                        verify(requestBodyUriSpec).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_1_ID + "/commands");
                        verify(requestBodyUriSpec).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_2_ID + "/commands");
                        verify(requestBodyUriSpec)
                                        .uri("http://localhost:8096/emergency/api/v1/emergency/incidents/resolve-by-conflict/coc-conflict-1");
                }

                @Test
                @DisplayName("whenClearOfConflictWithoutActivePair_skipsPerPairDbQuery")
                void whenClearOfConflictWithoutActivePair_skipsPerPairDbQuery() {
                        TelemetryBriefVm clearNorth = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 15.0, 0.0);
                        TelemetryBriefVm clearSouth = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7900, 106.7200, 100.0, 15.0, 180.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActivePairConflictsForFlight(anyString(), anyList()))
                                        .thenReturn(Collections.emptyList());

                        conflictDetectionService.evaluateLiveTelemetry(clearSouth);
                        conflictDetectionService.evaluateLiveTelemetry(clearNorth);

                        verify(conflictRepository, never()).findActiveBetweenFlights(anyString(), anyString(), anyList());
                }
        }

        @Nested
        @DisplayName("runConflictScan")
        class RunConflictScan {

                @Test
                @DisplayName("whenNoActiveFlights_returnsEmptyScanResult")
                void whenNoActiveFlights_returnsEmptyScanResult() {
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(Collections.emptyList(), 0));
                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(0, 0, 0, 0, 0,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.activeFlightsCount()).isZero();
                        verify(conflictDetectionMapper).toScanResultVm(eq(0), eq(0), eq(0), eq(0), eq(0), any());
                }

                @Test
                @DisplayName("whenFlightHasNoTelemetry_skipsPairwiseEvaluation")
                void whenFlightHasNoTelemetry_skipsPairwiseEvaluation() {
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1), 1));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(null);
                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(0, 0, 0, 0, 0,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.activeFlightsCount()).isZero();
                }

                @Test
                @DisplayName("whenAirspaceBreachDetected_createsSingleFlightConflictAndAlert")
                void whenAirspaceBreachDetected_createsSingleFlightConflictAndAlert() {
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1), 1));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(telemetry1);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(false, List.of("Restricted zone")));
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict singleBreachConflict = Conflict.builder()
                                        .id("single-breach-uuid")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .conflictType(ConflictType.AIRSPACE_BREACH)
                                        .severity(ConflictSeverity.CRITICAL)
                                        .build();

                        when(conflictDetectionMapper.toSingleFlightConflict(
                                        eq(flight1), eq(ConflictType.AIRSPACE_BREACH), eq(ConflictSeverity.CRITICAL),
                                        any(), any(), any(), any())).thenReturn(singleBreachConflict);
                        when(conflictRepository.save(singleBreachConflict)).thenReturn(singleBreachConflict);

                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(1, 0, 1, 0, 0,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.newConflictsDetected()).isEqualTo(1);
                        verify(conflictRepository).save(singleBreachConflict);
                        verify(conflictSnapshotService).recordSnapshot(
                                        eq(singleBreachConflict),
                                        eq(telemetry1.latitude()), eq(telemetry1.longitude()),
                                        eq(telemetry1.altitude()),
                                        isNull(), isNull(), isNull(),
                                        eq(0.0), eq(0.0), eq(0), eq(ConflictSeverity.CRITICAL));
                }

                @Test
                @DisplayName("whenAirspaceBreachAlreadyActive_skipsCreatingDuplicateSingleConflict")
                void whenAirspaceBreachAlreadyActive_skipsCreatingDuplicateSingleConflict() {
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1), 1));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(telemetry1);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(false, List.of("Zone breach")));

                        Conflict existingSingle = Conflict.builder()
                                        .id("existing-single-uuid")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(null)
                                        .conflictType(ConflictType.AIRSPACE_BREACH)
                                        .status(ConflictStatus.DETECTED)
                                        .build();
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(List.of(existingSingle));

                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(1, 0, 0, 0, 0,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.newConflictsDetected()).isZero();
                        verify(conflictDetectionMapper, never()).toSingleFlightConflict(any(), any(), any(), any(),
                                        any(), any(),
                                        any());
                }

                @Test
                @DisplayName("whenTwoFlightsViolateSeparation_createsNewLossOfSeparationConflict")
                void whenTwoFlightsViolateSeparation_createsNewLossOfSeparationConflict() {
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(telemetry1, telemetry2);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(Collections.emptyList());

                        when(conflictDetectionMapper.toEntity(
                                        eq(flight1), eq(flight2), any(ConflictType.class), any(ConflictSeverity.class),
                                        eq(HUB_ID), any(), any(), any(), any(), any(), any())).thenReturn(testConflict);
                        when(conflictRepository.save(testConflict)).thenReturn(testConflict);

                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(2, 1, 1, 0, 0,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.newConflictsDetected()).isEqualTo(1);
                        assertThat(result.evaluatedPairsCount()).isEqualTo(1);
                        verify(conflictRepository).save(testConflict);
                        verify(conflictRepository, never()).findActiveBetweenFlights(anyString(), anyString(), anyList());
                        verify(conflictSnapshotService).recordSnapshot(
                                        eq(testConflict),
                                        eq(telemetry1.latitude()), eq(telemetry1.longitude()),
                                        eq(telemetry1.altitude()),
                                        eq(telemetry2.latitude()), eq(telemetry2.longitude()),
                                        eq(telemetry2.altitude()),
                                        anyDouble(), anyDouble(), anyInt(), any(ConflictSeverity.class));
                }

                @Test
                @DisplayName("whenActiveTelemetryBatchProvidesAllFlights_skipsPerFlightLatestTelemetryCalls")
                @SuppressWarnings("unchecked")
                void whenActiveTelemetryBatchProvidesAllFlights_skipsPerFlightLatestTelemetryCalls() {
                        TelemetryBriefVm active1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7769, 106.7009, 100.0, 15.0, 0.0);
                        TelemetryBriefVm active2 = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7900, 106.7200, 100.0, 15.0, 180.0);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(responseSpec.body(any(ParameterizedTypeReference.class)))
                                        .thenReturn(List.of(active1, active2));
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(Collections.emptyList());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(new ConflictScanResultVm(2, 1, 0, 0, 0, ZonedDateTime.now()));

                        conflictDetectionService.runConflictScan();

                        verify(responseSpec, never()).body(TelemetryBriefVm.class);
                }

                @Test
                @DisplayName("whenTwoFlightsViolateSeparationAndConflictActive_updatesSeparation")
                void whenTwoFlightsViolateSeparationAndConflictActive_updatesSeparation() {
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(telemetry1, telemetry2);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(List.of(testConflict));

                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(2, 1, 0, 1, 0,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.existingConflictsUpdated()).isEqualTo(1);
                        verify(conflictRepository, never()).findActiveBetweenFlights(anyString(), anyString(), anyList());
                        verify(conflictDetectionMapper).updateSeparation(
                                        eq(testConflict), any(), any(), any(), any(), any(), any(),
                                        any(ConflictSeverity.class));
                        verify(conflictRepository).save(testConflict);
                }

                @Test
                @DisplayName("whenTwoFlightsClearedSafeSeparationBuffer_autoResolvesConflict")
                void whenTwoFlightsClearedSafeSeparationBuffer_autoResolvesConflict() {
                        TelemetryBriefVm farTelemetry2 = new TelemetryBriefVm(10.7900, 106.7200, 100.0, 15.0, 180.0);

                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(telemetry1, farTelemetry2);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(List.of(testConflict));

                        ConflictScanResultVm expectedResult = new ConflictScanResultVm(2, 1, 0, 0, 1,
                                        ZonedDateTime.now());
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(expectedResult);

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result).isNotNull();
                        assertThat(result.resolvedConflictsCount()).isEqualTo(1);
                        verify(conflictRepository, never()).findActiveBetweenFlights(anyString(), anyString(), anyList());
                        verify(conflictDetectionMapper).resolveConflictAuto(testConflict, "SYSTEM_AUTO");
                        verify(conflictRepository).save(testConflict);
                }
        }

        @Nested
        @DisplayName("checkTrajectory4D")
        class CheckTrajectory4D {

                @Test
                @DisplayName("whenIntersectingInSpaceAndTime_reportsStrategicConflict")
                void whenIntersectingInSpaceAndTime_reportsStrategicConflict() {
                        ZonedDateTime departure = ZonedDateTime.parse("2026-11-24T09:00:00Z");
                        ZonedDateTime arrival = departure.plusMinutes(5);
                        GeoJsonLineStringVm otherRoute = GeoJsonLineStringVm.of(List.of(
                                        List.of(106.7000, 10.7700, 60.0),
                                        List.of(106.7100, 10.7700, 60.0)));
                        FlightBriefVm scheduledFlight = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-SCHED-02", DRONE_2_ID, HUB_ID, "scheduled", 60.0,
                                        departure, arrival, otherRoute);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(scheduledFlight), 1));

                        StrategicTrajectoryCheckPostVm request = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new StrategicTrajectoryPointVm(10.7650, 106.7050, 60.0),
                                                        new StrategicTrajectoryPointVm(10.7750, 106.7050, 60.0)),
                                        departure,
                                        arrival,
                                        15.0,
                                        null);

                        StrategicTrajectoryCheckResultVm result = conflictDetectionService.checkTrajectory4D(request);

                        assertThat(result.clear()).isFalse();
                        assertThat(result.evaluatedFlightsCount()).isEqualTo(1);
                        assertThat(result.conflicts()).hasSize(1);
                        assertThat(result.conflicts().getFirst().conflictingFlightId()).isEqualTo(FLIGHT_2_ID);
                        assertThat(result.conflicts().getFirst().horizontalDistanceM()).isLessThan(150.0);
                }

                @Test
                @DisplayName("whenSeparatedVerticallyOrInTime_returnsClearTrue")
                void whenSeparatedVerticallyOrInTime_returnsClearTrue() {
                        ZonedDateTime departure = ZonedDateTime.parse("2026-11-24T09:00:00Z");
                        ZonedDateTime arrival = departure.plusMinutes(5);
                        GeoJsonLineStringVm otherRoute = GeoJsonLineStringVm.of(List.of(
                                        List.of(106.7000, 10.7700, 110.0),
                                        List.of(106.7100, 10.7700, 110.0)));
                        FlightBriefVm scheduledFlight = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-SCHED-03", DRONE_2_ID, HUB_ID, "authorized", 110.0,
                                        departure, arrival, otherRoute);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(scheduledFlight), 1));

                        StrategicTrajectoryCheckPostVm request = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new StrategicTrajectoryPointVm(10.7650, 106.7050, 60.0),
                                                        new StrategicTrajectoryPointVm(10.7750, 106.7050, 60.0)),
                                        departure,
                                        arrival,
                                        15.0,
                                        null);

                        StrategicTrajectoryCheckResultVm result = conflictDetectionService.checkTrajectory4D(request);

                        assertThat(result.clear()).isTrue();
                        assertThat(result.conflicts()).isEmpty();
                }

                @Test
                @DisplayName("flightListBriefVm_deserializesFullFlightServicePayloadWithJackson3")
                void flightListBriefVm_deserializesFullFlightServicePayloadWithJackson3() {
                        JsonMapper jackson3Mapper = JsonMapper.builder().build();
                        String flightServiceJson = """
                                        {
                                          "items": [
                                            {
                                              "id": "cf54484c-90d6-44c5-a008-7d4b4e586161",
                                              "flightNumber": "FL-DEMO-FS1-3375",
                                              "droneId": "7cd69246-fbc3-4987-8fdb-799177b30bb2",
                                              "departureHubId": "76a06ff8-4ca7-418f-8077-c6c656fba3f5",
                                              "arrivalHubId": "c854d502-2c9b-4e4a-93c2-b8759521e962",
                                              "pilotId": "PLT-DEMO-FS",
                                              "status": "active",
                                              "cruisingAltitudeM": 100.0,
                                              "scheduledDeparture": "2026-12-01T23:43:11.378964Z",
                                              "scheduledArrival": "2026-12-02T00:08:11.378964Z",
                                              "plannedRoute": {
                                                "type": "LineString",
                                                "coordinates": [
                                                  [106.7009, 10.7769, 0.0],
                                                  [106.720529, 10.770472, 100.0],
                                                  [106.771, 10.849, 0.0]
                                                ]
                                              },
                                              "actualRoute": {
                                                "type": "LineString",
                                                "coordinates": []
                                              },
                                              "weatherConditions": {
                                                "verdict": "GO",
                                                "windSpeedMs": 1.5
                                              }
                                            }
                                          ],
                                          "total": 1
                                        }
                                        """;

                        FlightListBriefVm parsed = jackson3Mapper.readValue(flightServiceJson, FlightListBriefVm.class);

                        assertThat(parsed.total()).isEqualTo(1);
                        assertThat(parsed.items()).hasSize(1);
                        FlightBriefVm item = parsed.items().getFirst();
                        assertThat(item.id()).isEqualTo("cf54484c-90d6-44c5-a008-7d4b4e586161");
                        assertThat(item.plannedRoute()).isNotNull();
                        assertThat(item.plannedRoute().type()).isEqualTo("LineString");
                        assertThat(item.plannedRoute().coordinates()).hasSize(3);
                        assertThat(item.plannedRoute().coordinates().get(1))
                                        .containsExactly(106.720529, 10.770472, 100.0);
                }
        }

        @Nested
        @DisplayName("Safety Hardening Regression Tests")
        class SafetyHardeningRegressionTests {

                @Test
                @DisplayName("evaluateLiveTelemetry - auto-resolves active pair conflict when vertical separation reaches threshold + 10m")
                void evaluateLiveTelemetry_whenVerticalSeparationExceedsThresholdPlus10_autoResolvesActiveConflict() {
                        TelemetryBriefVm otherAt100m = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7769, 106.7009, 100.0, 15.0, 180.0);
                        TelemetryBriefVm primaryClimbedTo145m = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.77695, 106.70095, 145.0, 15.0, 0.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActivePairConflictsForFlight(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(List.of(testConflict));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(List.of(testConflict));
                        when(conflictRepository.save(testConflict)).thenReturn(testConflict);

                        conflictDetectionService.evaluateLiveTelemetry(otherAt100m);
                        conflictDetectionService.evaluateLiveTelemetry(primaryClimbedTo145m);

                        verify(conflictDetectionMapper).resolveConflictAuto(eq(testConflict), eq("SYSTEM_AUTO"));
                        verify(conflictRepository).save(testConflict);
                }

                @Test
                @DisplayName("evaluateLiveTelemetry - skips pairwise conflict detection during ground and terminal pad phases")
                void evaluateLiveTelemetry_whenEitherFlightInGroundOrTerminalPadPhase_skipsPairwiseConflictDetection() {
                        TelemetryBriefVm padDrone2 = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7769, 106.7009, 3.0, 0.0, 0.0, 0.0, "LANDED");
                        TelemetryBriefVm padDrone1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.77692, 106.70092, 12.0, 2.0, 0.0, 1.5, "TAKEOFF");

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));

                        conflictDetectionService.evaluateLiveTelemetry(padDrone2);
                        conflictDetectionService.evaluateLiveTelemetry(padDrone1);

                        verify(conflictRepository, never()).save(any());
                }

                @Test
                @DisplayName("evaluateLiveTelemetry - does not auto-resolve ACAS conflict on vertical separation alone while horizontally converging")
                void evaluateLiveTelemetry_whenAcasResolvingVerticallySeparatedButStillHorizontallyConverging_doesNotAutoResolveOrResume() {
                        Conflict acasConflict = Conflict.builder()
                                        .id("conflict-acas-converging")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.RESOLVING)
                                        .severity(ConflictSeverity.CRITICAL)
                                        .conflictType(ConflictType.LOSS_OF_SEPARATION)
                                        .resolutionActions(java.util.Map.of(
                                                        "mode", "ACAS_COORDINATED_VERTICAL",
                                                        "primaryDroneId", DRONE_1_ID,
                                                        "secondaryDroneId", DRONE_2_ID))
                                        .build();

                        TelemetryBriefVm otherAt60mHeadingNorth = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7769, 106.7009, 60.0, 15.0, 0.0);
                        TelemetryBriefVm primaryAt140mConvergingSouth = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7790, 106.7009, 140.0, 15.0, 180.0);
                        TelemetryBriefVm primaryAt140mPassedSouth = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7745, 106.7009, 140.0, 15.0, 180.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActivePairConflictsForFlight(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(List.of(acasConflict));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(List.of(acasConflict));
                        when(conflictRepository.save(acasConflict)).thenReturn(acasConflict);

                        conflictDetectionService.evaluateLiveTelemetry(otherAt60mHeadingNorth);
                        conflictDetectionService.evaluateLiveTelemetry(primaryAt140mConvergingSouth);

                        verify(conflictDetectionMapper, never()).resolveConflictAuto(any(), anyString());
                        verify(conflictRepository, never()).save(acasConflict);

                        conflictDetectionService.evaluateLiveTelemetry(primaryAt140mPassedSouth);

                        verify(conflictDetectionMapper).resolveConflictAuto(eq(acasConflict), eq("SYSTEM_AUTO"));
                        verify(conflictRepository).save(acasConflict);
                }
        }

        @Nested
        @DisplayName("Wave 3 Volume4D & Priority Arbitration Tests")
        class Volume4DPriorityArbitrationTests {

                @Test
                @DisplayName("Detects overlap when combined Volume4D corridor radii exceed base 150m threshold")
                void checkTrajectory4D_expandedVolume4DBuffer_blocksOverlap() {
                        ZonedDateTime dep = ZonedDateTime.now().plusHours(1);
                        ZonedDateTime arr = dep.plusMinutes(20);
                        com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm otherRoute = new com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm(
                                        "LineString",
                                        List.of(
                                                        List.of(106.7000, 10.7700, 80.0),
                                                        List.of(106.7200, 10.7700, 80.0)));
                        FlightBriefVm other = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-OTHER-BUF", DRONE_2_ID, HUB_ID, "hub-arr", "authorized", 80.0,
                                        dep, arr, otherRoute, 120.0, 15.0, 40, false, dep.minusMinutes(10));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(other), 1));

                        StrategicTrajectoryCheckPostVm req = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7717, 106.7000, 80.0),
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7717, 106.7200, 80.0)),
                                        dep, arr, 15.0, null, 100.0, 15.0, 20, false, dep.minusMinutes(5));

                        StrategicTrajectoryCheckResultVm result = conflictDetectionService.checkTrajectory4D(req);

                        assertThat(result.clear()).isFalse();
                        assertThat(result.conflicts()).hasSize(1);
                        assertThat(result.conflicts().getFirst().blocking()).isTrue();
                        assertThat(result.conflicts().getFirst().arbitration()).isEqualTo("BLOCKED_BY_HIGHER_PRIORITY");
                }

                @Test
                @DisplayName("Allows special operation or higher-priority flight to preempt lower-priority flight")
                void checkTrajectory4D_specialOperation_preemptsLowerPriorityAndRemainsClear() {
                        ZonedDateTime dep = ZonedDateTime.now().plusHours(1);
                        ZonedDateTime arr = dep.plusMinutes(20);
                        com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm otherRoute = new com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm(
                                        "LineString",
                                        List.of(
                                                        List.of(106.7000, 10.7700, 80.0),
                                                        List.of(106.7200, 10.7700, 80.0)));
                        FlightBriefVm routineFlight = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-ROUTINE-01", DRONE_2_ID, HUB_ID, "hub-arr", "authorized", 80.0,
                                        dep, arr, otherRoute, 15.0, 10.0, 30, false, dep.minusMinutes(10));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(routineFlight), 1));

                        StrategicTrajectoryCheckPostVm emergencyReq = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7700, 106.7000, 80.0),
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7700, 106.7200, 80.0)),
                                        dep, arr, 15.0, null, 15.0, 10.0, 50, true, dep.minusMinutes(2));

                        StrategicTrajectoryCheckResultVm result = conflictDetectionService.checkTrajectory4D(emergencyReq);

                        assertThat(result.clear()).isTrue();
                        assertThat(result.preemptedFlightIds()).containsExactly(FLIGHT_2_ID);
                        assertThat(result.conflicts()).hasSize(1);
                        assertThat(result.conflicts().getFirst().blocking()).isFalse();
                        assertThat(result.conflicts().getFirst().arbitration()).isEqualTo("PREEMPTS_LOWER_PRIORITY");
                }
        }

        @Nested
        @DisplayName("Wave 4 SERA.3210 & RTCA DO-365B DAA Tests")
        class Wave4SeraAndDaaTests {

                @Test
                @DisplayName("SUM accuracy padding expands horizontal threshold past 150m nominal buffer")
                void evaluateLiveTelemetry_withSumAccuracyPadding_detectsExpandedLossOfSeparation() {
                        TelemetryBriefVm t2 = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.77145, 106.7000, 100.0, 12.0, 180.0, 0.0,
                                        "AUTONOMOUS", 10.0, 4.0);
                        TelemetryBriefVm t1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 12.0, 0.0, 0.0,
                                        "AUTONOMOUS", 10.0, 4.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict created = Conflict.builder()
                                        .id("sum-conflict-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.MEDIUM)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), any(ConflictType.class),
                                        any(ConflictSeverity.class), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(created);
                        when(conflictRepository.save(created)).thenReturn(created);

                        conflictDetectionService.evaluateLiveTelemetry(t2);
                        conflictDetectionService.evaluateLiveTelemetry(t1);

                        verify(conflictRepository).save(created);
                        assertThat(created.getSumHorizontalPaddingM()).isGreaterThan(20.0);
                        assertThat(created.getSumVerticalPaddingM()).isGreaterThan(4.0);
                        assertThat(created.getEncounterGeometry()).isEqualTo(EncounterGeometry.HEAD_ON);
                        assertThat(created.getRightOfWayRule()).isEqualTo("SERA_3210_HEAD_ON_BOTH_RIGHT");
                }

                @Test
                @DisplayName("M-of-N persistence suppresses 1-frame long-range noise and promotes on 2nd hit")
                void evaluateLiveTelemetry_longRangePredictedConflict_requiresTwoOfFourPersistence() {
                        TelemetryBriefVm t2 = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7785, 106.7000, 100.0, 5.0, 180.0);
                        TelemetryBriefVm t1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 9.0, 0.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict persisted = Conflict.builder()
                                        .id("mofn-conflict-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.MEDIUM)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), any(ConflictType.class),
                                        any(ConflictSeverity.class), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(persisted);
                        when(conflictRepository.save(persisted)).thenReturn(persisted);

                        conflictDetectionService.evaluateLiveTelemetry(t2);
                        conflictDetectionService.evaluateLiveTelemetry(t1);
                        verify(conflictRepository, never()).save(any());

                        conflictDetectionService.evaluateLiveTelemetry(t1);
                        verify(conflictRepository).save(persisted);
                        assertThat(persisted.getDaaPersistenceCount()).isEqualTo(2);
                }

                @Test
                @DisplayName("Hysteresis holds freshly detected conflict (< 5s) from premature auto-clear")
                void runConflictScan_withinHysteresisHold_doesNotPrematurelyAutoResolve() {
                        TelemetryBriefVm farTelemetry2 = new TelemetryBriefVm(10.7900, 106.7200, 100.0, 15.0, 180.0);
                        testConflict.setDetectedAt(ZonedDateTime.now());

                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(responseSpec.body(TelemetryBriefVm.class)).thenReturn(telemetry1, farTelemetry2);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList()))
                                        .thenReturn(List.of(testConflict));
                        when(conflictDetectionMapper.toScanResultVm(anyInt(), anyInt(), anyInt(), anyInt(), anyInt(),
                                        any()))
                                        .thenReturn(new ConflictScanResultVm(2, 1, 0, 0, 0, ZonedDateTime.now()));

                        ConflictScanResultVm result = conflictDetectionService.runConflictScan();

                        assertThat(result.resolvedConflictsCount()).isZero();
                        verify(conflictDetectionMapper, never()).resolveConflictAuto(any(), anyString());
                }

                @Test
                @DisplayName("ASTM HA10m/VA10m + altitudeAgl triggers SUM check and FCFS earlier submittedAt preempts planned/scheduled equal priority")
                void telemetryAccuracyCodesAndFcfsTieBreaker_workPerSpec() {
                        TelemetryBriefVm t2 = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.77145, 106.7000, null, 12.0, 180.0, 0.0,
                                        "AUTONOMOUS", null, null, 100.0, "HA10m", "VA10m", "airborne");
                        TelemetryBriefVm t1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, null, 12.0, 0.0, 0.0,
                                        "AUTONOMOUS", null, null, 100.0, "HA10m", "VA10m", "airborne");

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict created = Conflict.builder()
                                        .id("sum-code-conflict")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.MEDIUM)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), any(ConflictType.class),
                                        any(ConflictSeverity.class), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(created);
                        when(conflictRepository.save(created)).thenReturn(created);

                        conflictDetectionService.evaluateLiveTelemetry(t2);
                        conflictDetectionService.evaluateLiveTelemetry(t1);

                        verify(conflictRepository).save(created);
                        assertThat(created.getSumHorizontalPaddingM()).isGreaterThan(20.0);
                        assertThat(created.getSumVerticalPaddingM()).isGreaterThan(10.0);

                        ZonedDateTime dep = ZonedDateTime.now().plusHours(1);
                        ZonedDateTime arr = dep.plusMinutes(20);
                        GeoJsonLineStringVm otherRoute = new GeoJsonLineStringVm(
                                        "LineString",
                                        List.of(
                                                        List.of(106.7000, 10.7700, 80.0),
                                                        List.of(106.7200, 10.7700, 80.0)));
                        FlightBriefVm laterScheduled = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-LATER", DRONE_2_ID, HUB_ID, "hub-arr", "scheduled", 80.0,
                                        dep, arr, otherRoute, 15.0, 10.0, 20, false, dep.minusMinutes(1));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(laterScheduled), 1));

                        StrategicTrajectoryCheckPostVm earlierReq = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new StrategicTrajectoryPointVm(10.7700, 106.7000, 80.0),
                                                        new StrategicTrajectoryPointVm(10.7700, 106.7200, 80.0)),
                                        dep, arr, 15.0, null, 15.0, 10.0, 20, false, dep.minusMinutes(10));

                        StrategicTrajectoryCheckResultVm res = conflictDetectionService.checkTrajectory4D(earlierReq);
                        assertThat(res.clear()).isTrue();
                        assertThat(res.conflicts()).hasSize(1);
                        assertThat(res.conflicts().getFirst().arbitration()).isEqualTo("PREEMPTS_FCFS_EARLIER_SUBMISSION");
                }

                @Test
                @DisplayName("Diverted flight receives SERA_3210_SPECIAL_OPS, single-sided ACAS, and no RESUME on clear-of-conflict")
                void divertedFlight_receivesSeraPrioritySingleSidedAcasAndProtectedFromResume() {
                        when(serviceUrlConfig.getDroneUrl()).thenReturn("http://localhost:8085/drone");
                        when(serviceUrlConfig.getEmergencyUrl()).thenReturn("http://localhost:8096/emergency");

                        FlightBriefVm divertedFlight = new FlightBriefVm(
                                        FLIGHT_1_ID, "FL-DIV", DRONE_1_ID, HUB_ID, "hub-arr", "diverted", 100.0,
                                        null, null, null, 15.0, 10.0, 0, false, null, "delivery");
                        TelemetryBriefVm divertTel = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7740, 106.7000, 100.0, 15.0, 0.0, 0.0,
                                        "DIVERT", null, null, 100.0, "HA3m", "VA3m", "airborne");
                        TelemetryBriefVm routineTel = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7767, 106.7000, 100.0, 15.0, 180.0, 0.0,
                                        "AUTONOMOUS", null, null, 100.0, "HA3m", "VA3m", "airborne");

                        Conflict active = Conflict.builder()
                                        .id("divert-acas-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.HIGH)
                                        .maxSeverity(ConflictSeverity.HIGH)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(divertedFlight, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(List.of(active));
                        when(conflictRepository.save(active)).thenReturn(active);

                        conflictDetectionService.evaluateLiveTelemetry(routineTel);
                        conflictDetectionService.evaluateLiveTelemetry(divertTel);

                        assertThat(active.getRightOfWayRule()).isEqualTo("SERA_3210_SPECIAL_OPS");
                        assertThat(active.getGiveWayFlightId()).isEqualTo(FLIGHT_2_ID);
                        verify(requestBodyUriSpec, never()).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_1_ID + "/commands");
                        verify(requestBodyUriSpec).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_2_ID + "/commands");

                        active.setStatus(ConflictStatus.RESOLVING);
                        active.setDetectedAt(ZonedDateTime.now().minusSeconds(30));
                        active.setResolutionActions(java.util.Map.of(
                                        "mode", "ACAS_COORDINATED_VERTICAL",
                                        "climberFlightId", FLIGHT_1_ID,
                                        "climberDroneId", DRONE_1_ID,
                                        "descenderFlightId", FLIGHT_2_ID,
                                        "descenderDroneId", DRONE_2_ID));
                        org.mockito.Mockito.clearInvocations(requestBodyUriSpec);

                        TelemetryBriefVm clearDivertTel = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7795, 106.7000, 100.0, 15.0, 0.0, 0.0,
                                        "DIVERT", null, null, 100.0, "HA3m", "VA3m", "airborne");
                        TelemetryBriefVm clearRoutineTel = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7755, 106.7000, 65.0, 15.0, 180.0, 0.0,
                                        "AUTONOMOUS", null, null, 65.0, "HA3m", "VA3m", "airborne");
                        when(conflictRepository.findActivePairConflictsForFlight(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(List.of(active));

                        conflictDetectionService.evaluateLiveTelemetry(clearRoutineTel);
                        thresholdsProperties.getDaa().setHysteresisTimeSec(0.0);
                        conflictDetectionService.evaluateLiveTelemetry(clearDivertTel);

                        verify(requestBodyUriSpec, never()).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_1_ID + "/commands");
                        verify(requestBodyUriSpec).uri("http://localhost:8085/drone/api/v1/drones/" + DRONE_2_ID + "/commands");
                }

                @Test
                @DisplayName("checkTrajectory4D evaluates diverted flights against contingencyRoute instead of abandoned plannedRoute")
                void checkTrajectory4D_divertedFlight_usesContingencyRoute() {
                        ZonedDateTime dep = ZonedDateTime.now().plusMinutes(5);
                        ZonedDateTime arr = dep.plusMinutes(15);
                        com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm abandonedRoute = new com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm(
                                        "LineString",
                                        List.of(
                                                        List.of(106.7000, 10.7700, 80.0),
                                                        List.of(106.7200, 10.7700, 80.0)));
                        com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm rthCorridor = new com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm(
                                        "LineString",
                                        List.of(
                                                        List.of(106.7000, 10.7900, 80.0),
                                                        List.of(106.7200, 10.7900, 80.0)));
                        FlightBriefVm divertedOther = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-DIV-4D", DRONE_2_ID, HUB_ID, "hub-arr", "diverted", 80.0,
                                        dep, arr, abandonedRoute, 15.0, 10.0, 40, false, dep.minusMinutes(10),
                                        "delivery", rthCorridor);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(divertedOther), 1));

                        StrategicTrajectoryCheckPostVm reqOnAbandonedRoute = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7700, 106.7000, 80.0),
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7700, 106.7200, 80.0)),
                                        dep, arr, 15.0, null, 15.0, 10.0, 20, false, dep.minusMinutes(5));
                        assertThat(conflictDetectionService.checkTrajectory4D(reqOnAbandonedRoute).clear()).isTrue();

                        StrategicTrajectoryCheckPostVm reqOnContingencyRoute = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7900, 106.7000, 80.0),
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7900, 106.7200, 80.0)),
                                        dep, arr, 15.0, null, 15.0, 10.0, 20, false, dep.minusMinutes(5));
                        assertThat(conflictDetectionService.checkTrajectory4D(reqOnContingencyRoute).clear()).isFalse();
                }

                @Test
                @DisplayName("checkTrajectory4D ignores terminated emergency_landing flights so subsequent flights are not blocked")
                void checkTrajectory4D_emergencyLandingFlight_isIgnoredAsTerminal() {
                        ZonedDateTime dep = ZonedDateTime.now().plusMinutes(2);
                        ZonedDateTime arr = dep.plusMinutes(25);
                        com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm corridor = new com.utm.conflict.api.viewmodel.client.GeoJsonLineStringVm(
                                        "LineString",
                                        List.of(
                                                        List.of(106.7000, 10.7700, 100.0),
                                                        List.of(106.7200, 10.7700, 100.0)));
                        FlightBriefVm terminatedEmergencyLanding = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-DEMO-FS2-OLD", DRONE_2_ID, HUB_ID, "hub-arr",
                                        "emergency_landing", 100.0, dep, arr, corridor, 15.0, 10.0, 95, false,
                                        dep.minusMinutes(1));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(terminatedEmergencyLanding), 1));

                        StrategicTrajectoryCheckPostVm newFlightReq = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7700, 106.7000, 100.0),
                                                        new com.utm.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm(10.7700, 106.7200, 100.0)),
                                        dep, arr, 15.0, null, 15.0, 10.0, 85, false, dep);

                        StrategicTrajectoryCheckResultVm result = conflictDetectionService.checkTrajectory4D(newFlightReq);

                        assertThat(result.clear()).isTrue();
                        assertThat(result.conflicts()).isEmpty();
                }
        }

        @Nested
        @DisplayName("Performance Optimization Tests")
        class PerformanceOptimizationTests {

                @Test
                @DisplayName("skips airspace and pair conflict DB queries on non-conflicting telemetry after hydration")
                void evaluateLiveTelemetry_afterHydrationWithNoOpenConflicts_skipsUnconditionalDbQueries() {
                        when(conflictRepository.findByStatusInOrderByDetectedAtDesc(anyList())).thenReturn(Collections.emptyList());
                        conflictDetectionService.hydrateActiveConflictSets();
                        TelemetryBriefVm clear1 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 15.0, 0.0);
                        TelemetryBriefVm clear2 = new TelemetryBriefVm(FLIGHT_2_ID, DRONE_2_ID, 10.7900, 106.7200, 100.0, 15.0, 180.0);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class)).thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class)).thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        conflictDetectionService.evaluateLiveTelemetry(clear2);
                        conflictDetectionService.evaluateLiveTelemetry(clear1);
                        verify(conflictRepository, never()).findByPrimaryFlightIdAndStatusIn(anyString(), anyList());
                        verify(conflictRepository, never()).findActivePairConflictsForFlight(anyString(), anyList());
                }

                @Test
                @DisplayName("caches safe airspace check within 15m horizontal, 3m vertical, and 2s TTL")
                void evaluateLiveTelemetry_safeAirspaceSmallMovement_reusesCachedResponse() {
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class)).thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class)).thenReturn(new FlightListBriefVm(List.of(flight1), 1));
                        TelemetryBriefVm p1 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.77000, 106.70000, 100.0, 2.0, 0.0);
                        TelemetryBriefVm p2 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.77004, 106.70000, 101.0, 2.0, 0.0);
                        TelemetryBriefVm p3 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.77050, 106.70000, 101.0, 2.0, 0.0);
                        conflictDetectionService.evaluateLiveTelemetry(p1);
                        conflictDetectionService.evaluateLiveTelemetry(p2);
                        verify(postResponseSpec, org.mockito.Mockito.times(1)).body(AirspaceCheckResponseVm.class);
                        conflictDetectionService.evaluateLiveTelemetry(p3);
                        verify(postResponseSpec, org.mockito.Mockito.times(2)).body(AirspaceCheckResponseVm.class);
                }

                @Test
                @DisplayName("throttles repeat pair snapshots within 2s unless severity changes")
                void evaluateLiveTelemetry_activePairUpdate_throttlesSameSeveritySnapshots() {
                        TelemetryBriefVm close2 = new TelemetryBriefVm(FLIGHT_2_ID, DRONE_2_ID, 10.7770, 106.7010, 100.0, 15.0, 180.0);
                        TelemetryBriefVm close1 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.7769, 106.7009, 100.0, 15.0, 0.0);
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class)).thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class)).thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList())).thenReturn(List.of(testConflict));
                        when(conflictRepository.save(testConflict)).thenReturn(testConflict);
                        conflictDetectionService.evaluateLiveTelemetry(close2);
                        conflictDetectionService.evaluateLiveTelemetry(close1);
                        conflictDetectionService.evaluateLiveTelemetry(close1);
                        verify(conflictSnapshotService, org.mockito.Mockito.times(1)).recordSnapshot(any(), any(), any(), any(), any(), any(), any(), anyDouble(), anyDouble(), anyInt(), any());
                        TelemetryBriefVm med1 = new TelemetryBriefVm(FLIGHT_1_ID, DRONE_1_ID, 10.7781, 106.7010, 100.0, 15.0, 0.0);
                        conflictDetectionService.evaluateLiveTelemetry(med1);
                        verify(conflictSnapshotService, org.mockito.Mockito.times(2)).recordSnapshot(any(), any(), any(), any(), any(), any(), any(), anyDouble(), anyDouble(), anyInt(), any());
                }

                @Test
                @DisplayName("evicts oldest 20 percent of telemetry cache instead of clearing all entries at capacity")
                void evaluateLiveTelemetry_telemetryCacheAtCapacity_evictsOnlyOldest20Percent() {
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class)).thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class)).thenReturn(new FlightListBriefVm(Collections.emptyList(), 0));
                        for (int i = 0; i < 501; i++) {
                                conflictDetectionService.evaluateLiveTelemetry(new TelemetryBriefVm("fl-" + i, "dr-" + i, 10.77, 106.70, 100.0, 0.0, 0.0));
                        }
                        assertThat(stateStore.cachedTelemetrySize()).isEqualTo(401);
                        assertThat(stateStore.hasCachedTelemetry("fl-500")).isTrue();
                }

                @Test
                @DisplayName("checkTrajectory4D queries only non-terminal statuses and filters multi-segment routes")
                void checkTrajectory4D_filtersStatusQueryParamAndHandlesMultiSegmentRoute() {
                        ZonedDateTime dep = ZonedDateTime.parse("2026-11-24T09:00:00Z");
                        ZonedDateTime arr = dep.plusMinutes(10);
                        GeoJsonLineStringVm otherRoute = GeoJsonLineStringVm.of(List.of(List.of(106.7000, 10.7700, 70.0), List.of(106.7050, 10.7700, 70.0), List.of(106.7100, 10.7700, 70.0)));
                        GeoJsonLineStringVm farRoute = GeoJsonLineStringVm.of(List.of(List.of(106.9000, 10.9500, 70.0), List.of(106.9200, 10.9500, 70.0)));
                        FlightBriefVm nearFlight = new FlightBriefVm(FLIGHT_2_ID, "FL-NEAR", DRONE_2_ID, HUB_ID, "scheduled", 70.0, dep, arr, otherRoute);
                        FlightBriefVm farFlight = new FlightBriefVm("flight-far", "FL-FAR", "drone-far", HUB_ID, "authorized", 70.0, dep, arr, farRoute);
                        when(responseSpec.body(FlightListBriefVm.class)).thenReturn(new FlightListBriefVm(List.of(nearFlight, farFlight), 2));
                        StrategicTrajectoryCheckPostVm req = new StrategicTrajectoryCheckPostVm(List.of(new StrategicTrajectoryPointVm(10.7650, 106.7050, 70.0), new StrategicTrajectoryPointVm(10.7700, 106.7050, 70.0), new StrategicTrajectoryPointVm(10.7750, 106.7050, 70.0)), dep, arr, 15.0, null);
                        StrategicTrajectoryCheckResultVm res = conflictDetectionService.checkTrajectory4D(req);
                        verify(requestHeadersUriSpec).uri("http://localhost:8081/flight/api/v1/flights?status=planned,scheduled,authorized,active,diverted&limit=0");
                        assertThat(res.clear()).isFalse();
                        assertThat(res.evaluatedFlightsCount()).isEqualTo(2);
                        assertThat(res.conflicts()).hasSize(1);
                        assertThat(res.conflicts().getFirst().conflictingFlightId()).isEqualTo(FLIGHT_2_ID);
                }
        }

        @Nested
        @DisplayName("Algorithmic Optimization & Exact 3D/4D CPA Tests")
        class AlgorithmicOptimizationTests {

                @Test
                @DisplayName("3D cylinder-overlap detects vertical crossing occurring before horizontal t_cpa")
                void evaluateLiveTelemetry_verticalCrossingBeforeHorizontalTcpa_detectsPredictedConflict() {
                        TelemetryBriefVm descendingOther = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7727, 106.7000, 135.0, 0.0, 180.0, -2.5);
                        TelemetryBriefVm climbingPrimary = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 60.0, 10.0, 0.0, 2.5);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict created = Conflict.builder()
                                        .id("vert-cross-cpa-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.MEDIUM)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), any(ConflictType.class),
                                        any(ConflictSeverity.class), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(created);
                        when(conflictRepository.save(created)).thenReturn(created);

                        conflictDetectionService.evaluateLiveTelemetry(descendingOther);
                        conflictDetectionService.evaluateLiveTelemetry(climbingPrimary);

                        org.mockito.ArgumentCaptor<Integer> tcpaCaptor = org.mockito.ArgumentCaptor.forClass(Integer.class);
                        verify(conflictDetectionMapper).toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), any(ConflictType.class),
                                        any(ConflictSeverity.class), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        tcpaCaptor.capture());
                        assertThat(tcpaCaptor.getValue()).isBetween(14, 21);
                        verify(conflictRepository).save(created);
                }

                @Test
                @DisplayName("3D cylinder-overlap detects vertical-only convergence with zero horizontal relative speed")
                void evaluateLiveTelemetry_verticalOnlyConvergence_detectsConflictAndTriggersAcasRa() {
                        when(serviceUrlConfig.getDroneUrl()).thenReturn("http://localhost:8085/drone");

                        TelemetryBriefVm hoveringUpper = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.77018, 106.7000, 120.0, 0.0, 0.0, -2.0);
                        TelemetryBriefVm hoveringLower = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 60.0, 0.0, 0.0, 2.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict created = Conflict.builder()
                                        .id("vert-only-cpa-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.CRITICAL)
                                        .conflictType(ConflictType.CONVERGENCE)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        eq(FLIGHT_1_ID), eq(flight2), any(ConflictType.class),
                                        eq(ConflictSeverity.CRITICAL), eq(HUB_ID), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(created);
                        when(conflictRepository.save(created)).thenReturn(created);

                        conflictDetectionService.evaluateLiveTelemetry(hoveringUpper);
                        conflictDetectionService.evaluateLiveTelemetry(hoveringLower);

                        verify(conflictDetectionMapper).markAcasResolving(eq(created), any());
                        verify(conflictRepository).save(created);
                }

                @Test
                @DisplayName("3D cylinder-overlap triggers ACAS RA when critical cylinder entry occurs within 18s despite tcpa > 18s")
                void evaluateLiveTelemetry_slowClosingEarlyCriticalCylinderEntry_triggersAcasRa() {
                        when(serviceUrlConfig.getDroneUrl()).thenReturn("http://localhost:8085/drone");

                        TelemetryBriefVm slowSouth = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7718, 106.7000, 100.0, 5.0, 180.0);
                        TelemetryBriefVm slowNorth = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 5.0, 0.0);

                        Conflict active = Conflict.builder()
                                        .id("slow-entry-ra-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.HIGH)
                                        .maxSeverity(ConflictSeverity.HIGH)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(List.of(active));
                        when(conflictRepository.save(active)).thenReturn(active);

                        conflictDetectionService.evaluateLiveTelemetry(slowSouth);
                        conflictDetectionService.evaluateLiveTelemetry(slowNorth);

                        verify(conflictDetectionMapper).markAcasResolving(eq(active), any());
                        verify(conflictRepository).save(active);
                }

                @Test
                @DisplayName("checkTrajectory4D detects fast head-on crossing that 10s discrete sampling would tunnel past")
                void checkTrajectory4D_fastHeadOnCrossingBetweenDiscreteSamples_detectsExactCollision() {
                        ZonedDateTime dep = ZonedDateTime.parse("2026-12-07T09:00:00Z");
                        ZonedDateTime arr = dep.plusSeconds(100);
                        GeoJsonLineStringVm southBoundRoute = GeoJsonLineStringVm.of(List.of(
                                        List.of(106.7000, 10.78305, 80.0),
                                        List.of(106.7000, 10.75157, 80.0)));
                        FlightBriefVm headOnOther = new FlightBriefVm(
                                        FLIGHT_2_ID, "FL-FAST-S", DRONE_2_ID, HUB_ID, "authorized", 80.0,
                                        dep, arr, southBoundRoute);
                        FlightBriefVm nonOverlapping = new FlightBriefVm(
                                        "flight-past", "FL-PAST", "drn-past", HUB_ID, "authorized", 80.0,
                                        dep.minusHours(2), dep.minusHours(1), null);
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(nonOverlapping, headOnOther), 2));

                        StrategicTrajectoryCheckPostVm northBoundReq = new StrategicTrajectoryCheckPostVm(
                                        List.of(
                                                        new StrategicTrajectoryPointVm(10.7500, 106.7000, 80.0),
                                                        new StrategicTrajectoryPointVm(10.78148, 106.7000, 80.0)),
                                        dep, arr, 35.0, null);

                        StrategicTrajectoryCheckResultVm result = conflictDetectionService.checkTrajectory4D(northBoundReq);

                        assertThat(result.clear()).isFalse();
                        assertThat(result.evaluatedFlightsCount()).isEqualTo(1);
                        assertThat(result.conflicts()).hasSize(1);
                        assertThat(result.conflicts().getFirst().conflictingFlightId()).isEqualTo(FLIGHT_2_ID);
                        assertThat(result.conflicts().getFirst().horizontalDistanceM()).isLessThan(1.0);
                        assertThat(result.conflicts().getFirst().verticalDistanceM()).isZero();
                        assertThat(result.conflicts().getFirst().conflictTimestamp())
                                        .isAfter(dep.plusSeconds(51))
                                        .isBefore(dep.plusSeconds(54));
                }

                @Test
                @DisplayName("M-of-N persistence coalesces opposite-flight packet 100ms later into single epoch and promotes on next epoch")
                void evaluateLiveTelemetry_singleEpochOppositePacket_doesNotDoubleCountPersistence() {
                        ZonedDateTime t0 = ZonedDateTime.parse("2026-12-07T10:00:00.000Z");
                        TelemetryBriefVm f2Initial = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7785, 106.7000, 100.0, 5.0, 180.0, 0.0,
                                        "AUTONOMOUS", null, null, null, null, null, "airborne", t0);
                        TelemetryBriefVm f1Epoch1 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7700, 106.7000, 100.0, 9.0, 0.0, 0.0,
                                        "AUTONOMOUS", null, null, null, null, null, "airborne", t0.plusNanos(50_000_000L));
                        TelemetryBriefVm f2SameEpoch = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.77849, 106.7000, 100.0, 5.0, 180.0, 0.0,
                                        "AUTONOMOUS", null, null, null, null, null, "airborne", t0.plusNanos(150_000_000L));
                        TelemetryBriefVm f1Epoch2 = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.77008, 106.7000, 100.0, 9.0, 0.0, 0.0,
                                        "AUTONOMOUS", null, null, null, null, null, "airborne", t0.plusNanos(1_050_000_000L));

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(Collections.emptyList());

                        Conflict persisted = Conflict.builder()
                                        .id("mofn-epoch-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.MEDIUM)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();
                        when(conflictDetectionMapper.toLiveEntity(
                                        anyString(), any(FlightBriefVm.class), any(ConflictType.class),
                                        any(ConflictSeverity.class), any(), any(), any(), any(), any(), any(),
                                        any()))
                                        .thenReturn(persisted);
                        when(conflictRepository.save(persisted)).thenReturn(persisted);

                        conflictDetectionService.evaluateLiveTelemetry(f2Initial);
                        conflictDetectionService.evaluateLiveTelemetry(f1Epoch1);
                        verify(conflictRepository, never()).save(any());

                        conflictDetectionService.evaluateLiveTelemetry(f2SameEpoch);
                        verify(conflictRepository, never()).save(any());

                        conflictDetectionService.evaluateLiveTelemetry(f1Epoch2);
                        verify(conflictRepository).save(persisted);
                        assertThat(persisted.getDaaPersistenceCount()).isEqualTo(2);
                }

                @Test
                @DisplayName("Single-sided ACAS RA avoids commanding higher yielding aircraft to descend through lower keeper on tcpa < 12s")
                @SuppressWarnings("unchecked")
                void evaluateLiveTelemetry_imminentSingleSidedAcasRa_preservesNonCrossingClimbForHigherYielder() {
                        when(serviceUrlConfig.getDroneUrl()).thenReturn("http://localhost:8085/drone");

                        FlightBriefVm keeperSpecial = new FlightBriefVm(
                                        FLIGHT_1_ID, "FL-MED-1", DRONE_1_ID, HUB_ID, "hub-arr", "active", 115.0,
                                        null, null, null, 15.0, 10.0, 100, true, null, "emergency");
                        TelemetryBriefVm keeperTel = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.7740, 106.7000, 115.0, 15.0, 0.0);
                        TelemetryBriefVm higherYielderTel = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7767, 106.7000, 125.0, 15.0, 180.0);

                        Conflict active = Conflict.builder()
                                        .id("non-crossing-ra-1")
                                        .primaryFlightId(FLIGHT_1_ID)
                                        .secondaryFlightId(FLIGHT_2_ID)
                                        .status(ConflictStatus.DETECTED)
                                        .severity(ConflictSeverity.HIGH)
                                        .maxSeverity(ConflictSeverity.HIGH)
                                        .conflictType(ConflictType.HEAD_ON)
                                        .build();

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(keeperSpecial, flight2), 2));
                        when(conflictRepository.findActiveBetweenFlights(anyString(), anyString(), anyList()))
                                        .thenReturn(List.of(active));
                        when(conflictRepository.save(active)).thenReturn(active);

                        conflictDetectionService.evaluateLiveTelemetry(higherYielderTel);
                        conflictDetectionService.evaluateLiveTelemetry(keeperTel);

                        org.mockito.ArgumentCaptor<java.util.Map<String, Object>> actionsCaptor =
                                        org.mockito.ArgumentCaptor.forClass(java.util.Map.class);
                        verify(conflictDetectionMapper).markAcasResolving(eq(active), actionsCaptor.capture());
                        assertThat(actionsCaptor.getValue())
                                        .containsEntry("climberFlightId", FLIGHT_2_ID)
                                        .containsEntry("climberTargetAltM", 145.0)
                                        .doesNotContainKey("descenderFlightId");
                }

                @Test
                @DisplayName("autoResolvePairConflictsLive prunes cleared flights from flightsWithActivePairConflicts set")
                @SuppressWarnings("unchecked")
                void evaluateLiveTelemetry_whenPairAutoResolved_prunesClearedFlightsFromActivePairSet() {
                        TelemetryBriefVm otherAt100m = new TelemetryBriefVm(
                                        FLIGHT_2_ID, DRONE_2_ID, 10.7769, 106.7009, 100.0, 15.0, 180.0);
                        TelemetryBriefVm primaryClimbedTo145m = new TelemetryBriefVm(
                                        FLIGHT_1_ID, DRONE_1_ID, 10.77695, 106.70095, 145.0, 15.0, 0.0);

                        when(postResponseSpec.body(AirspaceCheckResponseVm.class))
                                        .thenReturn(new AirspaceCheckResponseVm(true, Collections.emptyList()));
                        when(responseSpec.body(FlightListBriefVm.class))
                                        .thenReturn(new FlightListBriefVm(List.of(flight1, flight2), 2));
                        when(conflictRepository.findActivePairConflictsForFlight(eq(FLIGHT_1_ID), anyList()))
                                        .thenReturn(List.of(testConflict));
                        when(conflictRepository.findActiveBetweenFlights(eq(FLIGHT_1_ID), eq(FLIGHT_2_ID), anyList()))
                                        .thenReturn(List.of(testConflict));
                        when(conflictRepository.save(testConflict)).thenReturn(testConflict);

                        conflictDetectionService.evaluateLiveTelemetry(otherAt100m);
                        conflictDetectionService.evaluateLiveTelemetry(primaryClimbedTo145m);

                        assertThat(stateStore.hasActivePairFlight(FLIGHT_1_ID)).isFalse();
                        assertThat(stateStore.hasActivePairFlight(FLIGHT_2_ID)).isFalse();
                }
        }
}
