package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.flightops.flight.api.CreateFlightCommand;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.flight.api.FlightWaypointInput;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.FlightBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutePostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionResultVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import com.utm.flightops.mission.domain.engine.HubStopoverPlanner;
import com.utm.flightops.mission.domain.engine.MissionEnergyCalculator;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.ExecutionMode;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.infrastructure.client.DroneClientService;
import com.utm.flightops.mission.infrastructure.client.HubClientService;
import com.utm.flightops.mission.infrastructure.mapper.MissionExecutionMapper;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionLegRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.WaypointRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@Slf4j
public class MissionExecutionUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final MissionExecutionRepository missionExecutionRepository;
    private final MissionExecutionMapper missionExecutionMapper;
    private final DroneClientService droneClientService;
    private final FlightCommandPort flightCommandPort;
    private final MissionExecutionLegRepository missionExecutionLegRepository;
    private final HubClientService hubClientService;
    private final MissionDroneAssignmentCoordinator assignmentCoordinator;
    private final MultiLegRouteSplitter routeSplitter;
    private final MissionEnergyCalculator energyCalculator;
    private final HubStopoverPlanner hubStopoverPlanner;
    private final TransactionTemplate transactionTemplate;

    public MissionExecutionUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionExecutionRepository missionExecutionRepository,
            MissionExecutionMapper missionExecutionMapper,
            DroneClientService droneClientService,
            FlightCommandPort flightCommandPort,
            ObjectProvider<MissionExecutionLegRepository> legRepositoryProvider,
            ObjectProvider<HubClientService> hubClientServiceProvider,
            MissionDroneAssignmentCoordinator assignmentCoordinator,
            MultiLegRouteSplitter routeSplitter,
            MissionEnergyCalculator energyCalculator,
            HubStopoverPlanner hubStopoverPlanner,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.missionExecutionRepository = missionExecutionRepository;
        this.missionExecutionMapper = missionExecutionMapper;
        this.droneClientService = droneClientService;
        this.flightCommandPort = flightCommandPort;
        this.missionExecutionLegRepository = legRepositoryProvider.getIfAvailable();
        this.hubClientService = hubClientServiceProvider.getIfAvailable();
        this.assignmentCoordinator = assignmentCoordinator;
        this.routeSplitter = routeSplitter;
        this.energyCalculator = energyCalculator;
        this.hubStopoverPlanner = hubStopoverPlanner;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public MissionExecutionResultVm executeMission(String missionId, MissionExecutePostVm postVm) {
        return executeMissionInternal(missionId, postVm, "MANUAL");
    }

    public MissionExecutionResultVm executeScheduledMission(String missionId, String droneId, String pilotId) {
        boolean hasPreAssignedDrone = droneId != null && !droneId.isBlank();
        MissionExecutePostVm postVm = new MissionExecutePostVm(
                hasPreAssignedDrone ? droneId.trim() : null, pilotId, !hasPreAssignedDrone,
                ExecutionMode.SAME_DRONE_SEQUENTIAL, null, false);
        return executeMissionInternal(missionId, postVm, "SCHEDULED");
    }

    private MissionExecutionResultVm executeMissionInternal(
            String missionId, MissionExecutePostVm postVm, String triggerType) {
        record LoadedMission(Mission mission, List<Waypoint> waypoints, MissionStatus previousStatus) {}
        LoadedMission loaded = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            Mission m = missionRepository.findById(missionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));
            if (m.getStatus() == MissionStatus.EXECUTING || m.getStatus() == MissionStatus.PAUSED) {
                throw new BadRequestException(MessageCode.CANNOT_EDIT_EXECUTING_MISSION,
                        "Mission is already executing or paused");
            }
            List<Waypoint> wps = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
            if (wps.size() < 2 || MissionExecutionSupport.isEmptySameHubLoop(m, wps)) {
                throw new BadRequestException(MessageCode.MISSION_WAYPOINTS_LESS_THAN_TWO,
                        "Mission must have at least 2 distinct route waypoints to execute");
            }
            return new LoadedMission(m, wps, m.getStatus());
        });

        Mission mission = loaded.mission();
        List<Waypoint> waypoints = loaded.waypoints();
        Map<String, HubBriefVm> hubMap;
        DroneBriefVm preloadedRefDrone = null;
        if (Boolean.TRUE.equals(postVm.autoSplitByRange()) && hubClientService != null) {
            MissionExecutionSupport.LoadedHubs loadedHubs =
                    MissionExecutionSupport.loadMissionHubsAndActive(mission, waypoints, hubClientService);
            hubMap = loadedHubs.hubMap();
            preloadedRefDrone = resolveReferenceDroneForSplit(mission, postVm);
            if (!loadedHubs.activeHubs().isEmpty()) {
                StopoverType splitStopover = postVm.executionMode() == ExecutionMode.MULTI_DRONE_RELAY
                        ? StopoverType.RELAY_HANDOFF : StopoverType.RECHARGE;
                MissionExecutionSupport.SplitWaypointsResult split = MissionExecutionSupport.splitWaypointsWithHubs(
                        hubStopoverPlanner, mission, waypoints, hubMap, loadedHubs.activeHubs(),
                        preloadedRefDrone, splitStopover);
                waypoints = split.plannedWaypoints();
                hubMap = split.enrichedHubMap();
            }
        } else {
            hubMap = MissionExecutionSupport.fetchRelevantHubs(mission, waypoints, hubClientService);
        }

        List<PlannedLegSpec> legs = MissionRouteSupport.decomposeIntoLegs(routeSplitter, mission, waypoints, hubMap);
        ExecutionMode mode = assignmentCoordinator.resolveExecutionMode(postVm, legs);
        ZonedDateTime initialDepTime = mission.getScheduledAt() != null && mission.getScheduledAt().isAfter(ZonedDateTime.now())
                ? mission.getScheduledAt() : ZonedDateTime.now();

        MissionDroneAssignmentCoordinator.ResolvedAssignments resolved = assignmentCoordinator.resolveLegDroneAssignments(
                mission, postVm, mode, legs, hubMap, initialDepTime, preloadedRefDrone);
        String primaryDroneId = resolved.legDroneIds().getOrDefault(0, postVm.droneId());

        MissionExecution savedExecution = persistInitialExecution(
                mission, missionId, postVm, mode, primaryDroneId, legs.size(), triggerType);
        return dispatchLegFlightsWithSaga(
                mission, missionId, postVm, loaded.previousStatus(), mode, legs, hubMap,
                initialDepTime, resolved, savedExecution);
    }

    private MissionExecution persistInitialExecution(
            Mission mission, String missionId, MissionExecutePostVm postVm, ExecutionMode mode,
            String primaryDroneId, int totalLegs, String triggerType) {
        return MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            mission.setStatus(MissionStatus.EXECUTING);
            missionRepository.saveAndFlush(mission);
            MissionExecution execution = missionExecutionMapper.toEntity(postVm, missionId);
            execution.setPilotId(postVm.pilotId() != null && !postVm.pilotId().isBlank() ? postVm.pilotId().trim() : null);
            execution.setExecutionMode(mode);
            execution.setPrimaryDroneId(primaryDroneId);
            execution.setCurrentLegIndex(0);
            execution.setTotalLegs(totalLegs);
            execution.setCompletedLegs(0);
            execution.setCurrentWaypointIndex(0);
            execution.setCompletedWaypoints(0);
            if (execution.getWaypointLogs() == null) {
                execution.setWaypointLogs(new ArrayList<>());
            }
            execution.setTriggerType(triggerType);
            return missionExecutionRepository.saveAndFlush(execution);
        });
    }

    private MissionExecutionResultVm dispatchLegFlightsWithSaga(
            Mission mission, String missionId, MissionExecutePostVm postVm, MissionStatus previousStatus,
            ExecutionMode mode, List<PlannedLegSpec> legs, Map<String, HubBriefVm> hubMap,
            ZonedDateTime initialDepTime, MissionDroneAssignmentCoordinator.ResolvedAssignments resolved,
            MissionExecution savedExecution) {
        record CreatedLegFlight(PlannedLegSpec leg, FlightBriefVm flight, String droneId) {}
        List<FlightBriefVm> createdFlights = new ArrayList<>();
        List<CreatedLegFlight> createdLegFlights = new ArrayList<>();
        Map<String, MissionHubNode> hubNodes = MissionDomainMapper.toHubNodeMap(hubMap);
        Map<Integer, Double> sequentialPcts = mode == ExecutionMode.SAME_DRONE_SEQUENTIAL
                ? routeSplitter.computeExpectedInitialBatteryPcts(
                        MissionDomainMapper.toLegDomains(legs),
                        MissionDomainMapper.toDroneProfile(resolved.legDrones().get(0)), 1.0)
                : Map.of();
        Map<String, Double> relayDroneSocPct = new HashMap<>();
        String previousFlightId = null;
        int requiredTurnaroundBeforeLeg = 0;
        ZonedDateTime currentDepTime = initialDepTime;

        try {
            for (PlannedLegSpec leg : legs) {
                String assignedDroneId = resolved.legDroneIds().get(leg.legIndex());
                DroneBriefVm assignedDrone = resolved.legDrones().get(leg.legIndex());
                DroneEnergyProfile droneProfile = MissionDomainMapper.toDroneProfile(assignedDrone);
                long durSec = routeSplitter.computeLegDurationSeconds(
                        MissionDomainMapper.toLegDomain(leg), droneProfile, hubNodes);
                ZonedDateTime scheduledArrival = currentDepTime.plusSeconds(durSec);
                Double expectedBatteryPct = computeExpectedLegBatteryPct(
                        mode, leg, assignedDroneId, assignedDrone, droneProfile, sequentialPcts, relayDroneSocPct);

                List<FlightWaypointInput> flightWps = leg.waypoints().stream()
                        .map(MissionExecutionSupport::toFlightWaypointPayload).toList();
                String flightNumber = BusinessCodeGenerator.generate(CodePatternRule.FLIGHT_NUMBER);
                String resolvedPilotId = postVm.pilotId() != null && !postVm.pilotId().isBlank()
                        ? postVm.pilotId().trim() : "SYSTEM";
                String notes = String.format("Generated from mission: %s (Leg %d/%d, mode=%s)",
                        mission.getName(), leg.legIndex() + 1, legs.size(), mode.getValue());

                CreateFlightCommand flightCmd = MissionExecutionSupport.createMissionProfileFlightCommand(
                        mission, flightNumber, assignedDroneId, leg.departureHubId(), leg.arrivalHubId(),
                        resolvedPilotId, currentDepTime, scheduledArrival,
                        MissionExecutionSupport.extractCruisingAltitude(leg.waypoints()), notes,
                        savedExecution.getId(), flightWps, missionId, leg.legIndex(), legs.size(), previousFlightId,
                        leg.payloadWeightKg(), expectedBatteryPct, requiredTurnaroundBeforeLeg,
                        leg.stopoverType() != null ? leg.stopoverType().getValue() : StopoverType.NONE.getValue());

                FlightBriefVm flightVm = flightCommandPort.createFlight(flightCmd)
                        .map(MissionExecutionSupport::toFlightBriefVm)
                        .orElseThrow(() -> new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED,
                                "flightNumber", flightNumber));
                createdFlights.add(flightVm);
                createdLegFlights.add(new CreatedLegFlight(leg, flightVm, assignedDroneId));
                previousFlightId = flightVm.id();
                requiredTurnaroundBeforeLeg = leg.stopoverType() == StopoverType.NONE ? 0 : Math.max(0, leg.groundTimeMinutes());
                currentDepTime = scheduledArrival.plusMinutes(requiredTurnaroundBeforeLeg);
            }
        } catch (RuntimeException ex) {
            for (FlightBriefVm created : createdFlights) {
                if (created.id() != null) { flightCommandPort.abortFlight(created.id(), "Saga compensation: downstream leg creation failed"); }
            }
            MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
                missionExecutionRepository.delete(savedExecution);
                mission.setStatus(previousStatus);
                missionRepository.saveAndFlush(mission);
                return null;
            });
            throw ex;
        }

        List<MissionExecutionLeg> persistedLegs = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            if (missionExecutionLegRepository == null) { return List.of(); }
            List<MissionExecutionLeg> toPersist = new ArrayList<>(createdLegFlights.size());
            for (CreatedLegFlight item : createdLegFlights) {
                PlannedLegSpec leg = item.leg();
                MissionExecutionLeg entity = missionExecutionMapper.toLegEntity(
                        savedExecution.getId(), leg.legIndex(), item.flight().id(), item.droneId(),
                        leg.departureHubId(), leg.arrivalHubId(), leg.stopoverType(),
                        leg.groundTimeMinutes(), leg.estimatedEnergyWh());
                if (entity != null) { toPersist.add(entity); }
            }
            if (toPersist.isEmpty()) { return List.of(); }
            List<MissionExecutionLeg> flushed = missionExecutionLegRepository.saveAllAndFlush(toPersist);
            return (flushed != null && !flushed.isEmpty()) ? flushed : toPersist;
        });

        MissionExecutionVm executionVm = MissionExecutionSupport.toExecutionVm(
                savedExecution, persistedLegs, missionExecutionMapper);
        return new MissionExecutionResultVm(executionVm, createdFlights.isEmpty() ? null : createdFlights.getFirst(), createdFlights);
    }

    private Double computeExpectedLegBatteryPct(
            ExecutionMode mode, PlannedLegSpec leg, String droneId, DroneBriefVm drone, DroneEnergyProfile profile,
            Map<Integer, Double> sequentialPcts, Map<String, Double> relayDroneSocPct) {
        if (mode == ExecutionMode.SAME_DRONE_SEQUENTIAL) { return sequentialPcts.get(leg.legIndex()); }
        double startSoc = relayDroneSocPct.containsKey(droneId) ? relayDroneSocPct.get(droneId)
                : (drone != null && drone.currentBatteryPct() != null
                        ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct())) : 100.0);
        if (leg.stopoverType() != null && leg.stopoverType().resetsBattery()) {
            relayDroneSocPct.put(droneId, 100.0);
        } else {
            double effectiveCapWh = Math.max(1.0, energyCalculator.effectiveBatteryCapacityWh(profile));
            double legWh = energyCalculator.estimateEnergyWh(
                    leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), profile, 1.0);
            relayDroneSocPct.put(droneId, Math.max(0.0, startSoc - (legWh / effectiveCapWh) * 100.0));
        }
        return Math.round(startSoc * 10.0) / 10.0;
    }

    private DroneBriefVm resolveReferenceDroneForSplit(Mission mission, MissionExecutePostVm postVm) {
        String id = (postVm.droneId() != null && !postVm.droneId().isBlank()) ? postVm.droneId().trim()
                : (mission.getDroneId() != null && !mission.getDroneId().isBlank() ? mission.getDroneId().trim() : null);
        return (id == null || Boolean.TRUE.equals(postVm.autoAssign()))
                ? null : droneClientService.getDroneById(id).orElse(null);
    }
}
