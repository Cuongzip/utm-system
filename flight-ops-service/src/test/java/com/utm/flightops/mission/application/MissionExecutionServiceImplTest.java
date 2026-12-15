package com.utm.flightops.mission.application;

import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.domain.model.ExecutionStatus;
import com.utm.flightops.mission.domain.model.FlightType;
import com.utm.flightops.mission.domain.model.LostC2LinkProcedure;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.OperationCategory;
import com.utm.flightops.mission.domain.model.VisualLineOfSightMode;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import com.utm.flightops.flight.api.CreateFlightCommand;
import com.utm.flightops.flight.api.FlightBriefSummary;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.application.FleetScoringService;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutePostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionResultVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: MissionExecutionServiceImpl (Specification-Driven)")
class MissionExecutionServiceImplTest {

        @Mock
        private MissionRepository missionRepository;

        @Mock
        private WaypointRepository waypointRepository;

        @Mock
        private MissionExecutionRepository missionExecutionRepository;

        @Mock
        private MissionExecutionMapper missionExecutionMapper;

        @Mock
        private DroneClientService droneClientService;

        @Mock
        private FlightCommandPort flightCommandPort;

        @Mock
        private FleetScoringService fleetScoringService;

        private MissionExecutionServiceImpl missionExecutionService;

        private static final String MISSION_ID = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
        private static final String DRONE_ID = "drone-123-uuid";
        private static final String PILOT_ID = "PILOT-VN-007";
        private static final String EXECUTION_ID = "exec-456-uuid";

        private Mission draftMission;
        private List<Waypoint> waypoints;
        private MissionExecution executionEntity;
        private MissionExecutionVm executionVm;

        @BeforeEach
        void setUp() {
                missionExecutionService = MissionServiceTestAssembler.executionService(
                                missionRepository, waypointRepository, missionExecutionRepository, missionExecutionMapper,
                                droneClientService, flightCommandPort, fleetScoringService, null, null, null);
                draftMission = Mission.builder()
                                .id(MISSION_ID)
                                .name("Supply Mission")
                                .departureHubId("dep-hub")
                                .arrivalHubId("arr-hub")
                                .status(MissionStatus.DRAFT)
                                .waypoints(new ArrayList<>())
                                .build();

                Waypoint w1 = Waypoint.builder()
                                .id("wp-1")
                                .sequence(1)
                                .latitude(10.7769)
                                .longitude(106.7009)
                                .altitude(50.0)
                                .build();

                Waypoint w2 = Waypoint.builder()
                                .id("wp-2")
                                .sequence(2)
                                .latitude(10.7554)
                                .longitude(106.6598)
                                .altitude(80.0)
                                .build();

                waypoints = List.of(w1, w2);

                executionEntity = MissionExecution.builder()
                                .id(EXECUTION_ID)
                                .missionId(MISSION_ID)
                                .pilotId(PILOT_ID)
                                .startedAt(ZonedDateTime.now())
                                .status(ExecutionStatus.IN_PROGRESS)
                                .build();

                executionVm = new MissionExecutionVm(
                                EXECUTION_ID,
                                MISSION_ID,
                                PILOT_ID,
                                executionEntity.getStartedAt(),
                                null,
                                ExecutionStatus.IN_PROGRESS,
                                executionEntity.getStartedAt(),
                                "pilot-user");
        }

        @Test
        @DisplayName("executeMission - when valid with available drone starts execution, creates flight and sets executing")
        void executeMission_whenValidWithAvailableDrone_shouldStartExecutionAndCreateFlight() {
                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm availableDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "available", "dep-hub");
                FlightBriefSummary flightSummary = new FlightBriefSummary("fl-uuid", "FL-1234567890", DRONE_ID, PILOT_ID, "planned",
                                "pending");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(waypoints);
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(availableDrone));
                when(missionExecutionMapper.toEntity(postVm, MISSION_ID)).thenReturn(executionEntity);
                when(missionExecutionRepository.saveAndFlush(executionEntity)).thenReturn(executionEntity);
                when(flightCommandPort.createFlight(any(CreateFlightCommand.class)))
                                .thenReturn(Optional.of(flightSummary));
                when(missionExecutionMapper.toVm(executionEntity)).thenReturn(executionVm);

                MissionExecutionResultVm result = missionExecutionService.executeMission(MISSION_ID, postVm);

                assertThat(result).isNotNull();
                assertThat(result.execution().id()).isEqualTo(EXECUTION_ID);
                assertThat(result.execution().pilotId()).isEqualTo(PILOT_ID);
                assertThat(result.flight().flightNumber()).isEqualTo("FL-1234567890");
                assertThat(result.flight().droneId()).isEqualTo(DRONE_ID);

                assertThat(draftMission.getStatus()).isEqualTo(MissionStatus.EXECUTING);
                verify(missionRepository).saveAndFlush(draftMission);
        }

        @Test
        @DisplayName("executeMission - when drone is idle proceeds successfully")
        void executeMission_whenDroneIsIdle_shouldProceedSuccessfully() {
                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm idleDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "idle", "dep-hub");
                FlightBriefSummary flightSummary = new FlightBriefSummary("fl-idle-uuid", "FL-IDLE-01", DRONE_ID, PILOT_ID, "planned",
                                "pending");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(waypoints);
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(idleDrone));
                when(missionExecutionMapper.toEntity(postVm, MISSION_ID)).thenReturn(executionEntity);
                when(missionExecutionRepository.saveAndFlush(executionEntity)).thenReturn(executionEntity);
                when(flightCommandPort.createFlight(any(CreateFlightCommand.class)))
                                .thenReturn(Optional.of(flightSummary));
                when(missionExecutionMapper.toVm(executionEntity)).thenReturn(executionVm);

                MissionExecutionResultVm result = missionExecutionService.executeMission(MISSION_ID, postVm);

                assertThat(result).isNotNull();
                assertThat(result.flight()).isNotNull();
                assertThat(result.flight().droneId()).isEqualTo(DRONE_ID);
                assertThat(result.flight().status()).isEqualTo("planned");
                assertThat(draftMission.getStatus()).isEqualTo(MissionStatus.EXECUTING);
        }

        @Test
        @DisplayName("executeMission - when flight service fails to create flight rolls back status to DRAFT")
        void executeMission_whenFlightCreationFails_shouldThrowBadRequestException() {
                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm idleDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "idle", "dep-hub");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(waypoints);
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(idleDrone));
                when(missionExecutionMapper.toEntity(postVm, MISSION_ID)).thenReturn(executionEntity);
                when(missionExecutionRepository.saveAndFlush(executionEntity)).thenReturn(executionEntity);
                when(flightCommandPort.createFlight(any(CreateFlightCommand.class))).thenReturn(Optional.empty());

                assertThatThrownBy(() -> missionExecutionService.executeMission(MISSION_ID, postVm))
                                .isInstanceOf(BadRequestException.class);

                assertThat(draftMission.getStatus()).isEqualTo(MissionStatus.DRAFT);
                verify(missionExecutionRepository).delete(executionEntity);
        }

        @Test
        @DisplayName("executeMission - when assigned drone is stationed at a different hub throws BadRequestException")
        void executeMission_whenDroneAtWrongHub_throwsBadRequestException() {
                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm misplacedDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "available", "other-hub");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(waypoints);
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(misplacedDrone));

                assertThatThrownBy(() -> missionExecutionService.executeMission(MISSION_ID, postVm))
                                .isInstanceOf(BadRequestException.class)
                                .satisfies(ex -> assertThat(((BadRequestException) ex).getErrorCode())
                                                .isEqualTo(com.utm.commonlibrary.constants.MessageCode.DRONE_NOT_AT_DEPARTURE_HUB));

                verify(missionExecutionRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("executeMission - when mission status is already executing throws BadRequestException")
        void executeMission_whenMissionStatusInvalid_shouldThrowBadRequestException() {
                draftMission.setStatus(MissionStatus.EXECUTING);
                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));

                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);

                assertThatThrownBy(() -> missionExecutionService.executeMission(MISSION_ID, postVm))
                                .isInstanceOf(BadRequestException.class);

                verify(missionExecutionRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("executeMission - when mission has fewer than 2 waypoints throws BadRequestException")
        void executeMission_whenFewerThanTwoWaypoints_shouldThrowBadRequestException() {
                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID))
                                .thenReturn(List.of(waypoints.get(0)));

                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);

                assertThatThrownBy(() -> missionExecutionService.executeMission(MISSION_ID, postVm))
                                .isInstanceOf(BadRequestException.class);

                verify(droneClientService, never()).getDroneById(any());
                verify(missionExecutionRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("executeMission - when drone is not available or idle throws BadRequestException")
        void executeMission_whenDroneNotAvailable_shouldThrowBadRequestException() {
                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm busyDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "in_flight", "hub-1");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(waypoints);
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(busyDrone));

                assertThatThrownBy(() -> missionExecutionService.executeMission(MISSION_ID, postVm))
                                .isInstanceOf(BadRequestException.class);

                verify(missionExecutionRepository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("executeMission - when mission not found throws NotFoundException")
        void executeMission_whenMissionNotFound_shouldThrowNotFoundException() {
                when(missionRepository.findById("unknown-mission")).thenReturn(Optional.empty());

                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);

                assertThatThrownBy(() -> missionExecutionService.executeMission("unknown-mission", postVm))
                                .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("getExecutionById - when found returns mapped execution VM")
        void getExecutionById_whenFound_shouldReturnVm() {
                when(missionExecutionRepository.findById(EXECUTION_ID)).thenReturn(Optional.of(executionEntity));
                when(missionExecutionMapper.toVm(executionEntity)).thenReturn(executionVm);

                MissionExecutionVm result = missionExecutionService.getExecutionById(EXECUTION_ID);

                assertThat(result).isNotNull();
                assertThat(result.id()).isEqualTo(EXECUTION_ID);
                assertThat(result.missionId()).isEqualTo(MISSION_ID);
                assertThat(result.status()).isEqualTo(ExecutionStatus.IN_PROGRESS);
        }

        @Test
        @DisplayName("getExecutionById - when not found throws NotFoundException")
        void getExecutionById_whenNotFound_shouldThrowNotFoundException() {
                when(missionExecutionRepository.findById("unknown-exec")).thenReturn(Optional.empty());

                assertThatThrownBy(() -> missionExecutionService.getExecutionById("unknown-exec"))
                                .isInstanceOf(NotFoundException.class);
        }

        @Test
        @DisplayName("getExecutionsByMissionId - returns list of executions ordered by startedAt desc")
        void getExecutionsByMissionId_shouldReturnListOrderedByStartedAtDesc() {
                when(missionExecutionRepository.findByMissionIdOrderByStartedAtDesc(MISSION_ID))
                                .thenReturn(List.of(executionEntity));
                when(missionExecutionMapper.toVmList(List.of(executionEntity)))
                                .thenReturn(List.of(executionVm));

                List<MissionExecutionVm> result = missionExecutionService.getExecutionsByMissionId(MISSION_ID);

                assertThat(result).hasSize(1);
                assertThat(result.get(0).id()).isEqualTo(EXECUTION_ID);
        }

        @Test
        @DisplayName("executeMission - should create flight leg for mission waypoints")
        void executeMission_whenValid_shouldCreateFlightLeg() {
                Waypoint w1 = Waypoint.builder().id("w1").sequence(1).latitude(10.77).longitude(106.70).altitude(50.0)
                                .build();
                Waypoint w2 = Waypoint.builder().id("w2").sequence(2).latitude(10.76).longitude(106.68).altitude(50.0)
                                .build();
                Waypoint w3 = Waypoint.builder().id("w3").sequence(3).latitude(10.75).longitude(106.66).altitude(50.0)
                                .build();
                List<Waypoint> threeWaypoints = List.of(w1, w2, w3);

                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm availableDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "available", "dep-hub");
                FlightBriefSummary flightSummary1 = new FlightBriefSummary("fl-1", "FL-LEG-01", DRONE_ID, PILOT_ID, "planned",
                                "pending");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(threeWaypoints);
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(availableDrone));
                when(missionExecutionMapper.toEntity(postVm, MISSION_ID)).thenReturn(executionEntity);
                when(missionExecutionRepository.saveAndFlush(executionEntity)).thenReturn(executionEntity);
                when(flightCommandPort.createFlight(any(CreateFlightCommand.class)))
                                .thenReturn(Optional.of(flightSummary1));
                when(missionExecutionMapper.toVm(executionEntity)).thenReturn(executionVm);

                MissionExecutionResultVm result = missionExecutionService.executeMission(MISSION_ID, postVm);

                assertThat(result).isNotNull();
                assertThat(result.flights()).hasSize(1);
                assertThat(result.flights().get(0).flightNumber()).isEqualTo("FL-LEG-01");
        }

        @Test
        @DisplayName("executeMission - when autoAssign is true should select best drone from fleet scoring service")
        void executeMission_whenAutoAssignIsTrue_shouldSelectBestDroneFromFleetScoring() {
                MissionExecutePostVm postVm = new MissionExecutePostVm(null, PILOT_ID, true);
                com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm bestDrone = new com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm(
                                "best-drone-uuid", "VN-BEST-01", "DJI", "M350", 3.0, 588.0, 100.0, 70.0, true, null,
                                95.5);
                FlightBriefSummary flightSummary = new FlightBriefSummary("fl-1", "FL-001", "best-drone-uuid", PILOT_ID, "planned",
                                "pending");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(waypoints);
                when(fleetScoringService.getBestCandidate(eq(draftMission), anyList())).thenReturn(bestDrone);
                when(missionExecutionMapper.toEntity(postVm, MISSION_ID)).thenReturn(executionEntity);
                when(missionExecutionRepository.saveAndFlush(executionEntity)).thenReturn(executionEntity);
                when(flightCommandPort.createFlight(any(CreateFlightCommand.class)))
                                .thenReturn(Optional.of(flightSummary));
                when(missionExecutionMapper.toVm(executionEntity)).thenReturn(executionVm);

                MissionExecutionResultVm result = missionExecutionService.executeMission(MISSION_ID, postVm);

                assertThat(result).isNotNull();
                assertThat(result.flight().droneId()).isEqualTo("best-drone-uuid");
                verify(fleetScoringService).getBestCandidate(eq(draftMission), anyList());
                verify(droneClientService, never()).getDroneById(any());
        }

        @Test
        @DisplayName("executeMission - propagates operational profile and enforces emergency priority >= 100")
        void executeMission_withOperationalProfile_propagatesFieldsToFlightCreateRequest() {
                draftMission.setFlightType(FlightType.EMERGENCY);
                draftMission.setOperationCategory(OperationCategory.SPECIFIC);
                draftMission.setVlosMode(VisualLineOfSightMode.BVLOS);
                draftMission.setLostC2LinkProcedure(LostC2LinkProcedure.LAND_IMMEDIATELY);
                draftMission.setPriority(25);
                draftMission.setSpecialOperation(true);

                Waypoint w1 = Waypoint.builder().id("w1").sequence(1).latitude(10.77).longitude(106.70).altitude(50.0)
                                .build();
                Waypoint w2 = Waypoint.builder().id("w2").sequence(2).latitude(10.76).longitude(106.68).altitude(50.0)
                                .build();
                MissionExecutePostVm postVm = new MissionExecutePostVm(DRONE_ID, PILOT_ID);
                DroneBriefVm availableDrone = new DroneBriefVm(DRONE_ID, "VN-D001", "available", "dep-hub");
                FlightBriefSummary createdFlight = new FlightBriefSummary("fl-emg", "FL-EMG-01", DRONE_ID, PILOT_ID, "planned",
                                "pending");

                when(missionRepository.findById(MISSION_ID)).thenReturn(Optional.of(draftMission));
                when(waypointRepository.findByMissionIdOrderBySequenceAsc(MISSION_ID)).thenReturn(List.of(w1, w2));
                when(droneClientService.getDroneById(DRONE_ID)).thenReturn(Optional.of(availableDrone));
                when(missionExecutionMapper.toEntity(postVm, MISSION_ID)).thenReturn(executionEntity);
                when(missionExecutionRepository.saveAndFlush(executionEntity)).thenReturn(executionEntity);
                when(flightCommandPort.createFlight(any(CreateFlightCommand.class)))
                                .thenReturn(Optional.of(createdFlight));
                when(missionExecutionMapper.toVm(executionEntity)).thenReturn(executionVm);

                missionExecutionService.executeMission(MISSION_ID, postVm);

                org.mockito.ArgumentCaptor<CreateFlightCommand> captor =
                                org.mockito.ArgumentCaptor.forClass(CreateFlightCommand.class);
                verify(flightCommandPort).createFlight(captor.capture());
                CreateFlightCommand sent = captor.getValue();
                assertThat(sent.flightType()).isEqualTo("emergency");
                assertThat(sent.operationCategory()).isEqualTo("specific");
                assertThat(sent.vlosMode()).isEqualTo("bvlos");
                assertThat(sent.lostC2LinkProcedure()).isEqualTo("land_immediately");
                assertThat(sent.priority()).isEqualTo(100);
                assertThat(sent.specialOperation()).isTrue();
        }
}
