package com.utm.flightops.mission.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.flightops.flight.api.CreateFlightCommand;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.flight.api.FlightLegPlanUpdate;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.FlightBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionReassignLegPostVm;
import com.utm.flightops.mission.api.viewmodel.execution.MissionExecutionVm;
import com.utm.flightops.mission.domain.engine.MultiLegRouteSplitter;
import com.utm.flightops.mission.domain.model.ExecutionStatus;
import com.utm.flightops.mission.domain.model.LegStatus;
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
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Service
public class MissionLegRecoveryUseCase {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final MissionExecutionRepository missionExecutionRepository;
    private final MissionExecutionMapper missionExecutionMapper;
    private final DroneClientService droneClientService;
    private final FlightCommandPort flightCommandPort;
    private final MissionExecutionLegRepository missionExecutionLegRepository;
    private final HubClientService hubClientService;
    private final MultiLegRouteSplitter routeSplitter;
    private final TransactionTemplate transactionTemplate;

    public MissionLegRecoveryUseCase(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            MissionExecutionRepository missionExecutionRepository,
            MissionExecutionMapper missionExecutionMapper,
            DroneClientService droneClientService,
            FlightCommandPort flightCommandPort,
            ObjectProvider<MissionExecutionLegRepository> legRepositoryProvider,
            ObjectProvider<HubClientService> hubClientServiceProvider,
            MultiLegRouteSplitter routeSplitter,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.missionExecutionRepository = missionExecutionRepository;
        this.missionExecutionMapper = missionExecutionMapper;
        this.droneClientService = droneClientService;
        this.flightCommandPort = flightCommandPort;
        this.missionExecutionLegRepository = legRepositoryProvider.getIfAvailable();
        this.hubClientService = hubClientServiceProvider.getIfAvailable();
        this.routeSplitter = routeSplitter;
        this.transactionTemplate = transactionTemplateProvider.getIfAvailable();
    }

    public MissionExecutionVm reassignLegDrone(
            String executionId, int legIndex, MissionExecutionReassignLegPostVm reassignVm) {
        record ReassignRead(
                MissionExecution execution, MissionExecutionLeg leg, boolean incidentRecovery,
                Mission mission, List<Waypoint> missionWps, List<MissionExecutionLeg> allLegs) {}
        ReassignRead snap = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            MissionExecution execution = missionExecutionRepository.findById(executionId)
                    .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId));
            if (execution.getStatus() == ExecutionStatus.COMPLETED || execution.getStatus() == ExecutionStatus.ABORTED
                    || execution.getStatus() == ExecutionStatus.FAILED) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                        "Cannot reassign drone on a finished mission execution");
            }
            if (missionExecutionLegRepository == null) {
                throw new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex));
            }
            MissionExecutionLeg leg = missionExecutionLegRepository.findByExecutionIdAndLegIndex(executionId, legIndex)
                    .orElseThrow(() -> new NotFoundException(
                            MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex)));
            boolean incident = leg.getStatus() == LegStatus.CANCELLED
                    || leg.getStatus() == LegStatus.EMERGENCY_LANDING || leg.getStatus() == LegStatus.DIVERTED;
            if (leg.getStatus() != LegStatus.PLANNED && leg.getStatus() != LegStatus.AUTHORIZED && !incident) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_INVALID_STATE,
                        "Only PLANNED, AUTHORIZED, or failed/incident legs can be reassigned to a replacement drone");
            }
            Mission m = missionRepository.findById(execution.getMissionId()).orElse(null);
            List<Waypoint> wps = m != null ? waypointRepository.findByMissionIdOrderBySequenceAsc(execution.getMissionId()) : List.of();
            List<MissionExecutionLeg> allLegs = missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId);
            return new ReassignRead(execution, leg, incident, m, wps, allLegs);
        });

        String newDroneId = reassignVm.droneId().trim();
        DroneBriefVm drone = droneClientService.getDroneById(newDroneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", newDroneId));
        Map<String, HubBriefVm> hubMap = snap.mission() != null
                ? MissionExecutionSupport.fetchRelevantHubs(snap.mission(), snap.missionWps(), hubClientService) : Map.of();
        List<PlannedLegSpec> specs = snap.mission() != null
                ? MissionRouteSupport.decomposeIntoLegs(routeSplitter, snap.mission(), snap.missionWps(), hubMap) : List.of();
        double requiredPayloadKg = legIndex >= 0 && legIndex < specs.size() ? specs.get(legIndex).payloadWeightKg()
                : (snap.mission() != null && snap.mission().getPayloadWeightKg() != null ? snap.mission().getPayloadWeightKg() : 0.0);
        MissionExecutionSupport.validateDroneAvailability(drone, newDroneId, requiredPayloadKg);

        if (drone.currentHubId() != null && !drone.currentHubId().isBlank()
                && snap.leg().getDepartureHubId() != null && !snap.leg().getDepartureHubId().equals(drone.currentHubId())) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                    "droneHubId", drone.currentHubId(), "departureHubId", snap.leg().getDepartureHubId());
        }

        if (snap.incidentRecovery()) {
            return spawnRecoveryFlightAndCommit(
                    executionId, legIndex, newDroneId, drone, snap.execution(), snap.leg(),
                    snap.mission(), snap.missionWps(), snap.allLegs(), specs, hubMap, requiredPayloadKg);
        }

        if (snap.leg().getFlightId() != null && !snap.leg().getFlightId().isBlank()
                && !flightCommandPort.reassignFlightDrone(snap.leg().getFlightId(), newDroneId)) {
            throw new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED,
                    "Failed to update drone assignment in flight service for flight " + snap.leg().getFlightId());
        }
        return MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            MissionExecution managedExec = transactionTemplate != null
                    ? MissionExecutionSupport.lockExecution(missionExecutionRepository, executionId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId))
                    : snap.execution();
            MissionExecutionLeg managedLeg = transactionTemplate != null
                    ? missionExecutionLegRepository.findByExecutionIdAndLegIndex(executionId, legIndex)
                            .orElseThrow(() -> new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex)))
                    : snap.leg();
            managedLeg.setDroneId(newDroneId);
            if (managedLeg.getStatus() == LegStatus.AUTHORIZED) {
                managedLeg.setStatus(LegStatus.PLANNED);
            }
            missionExecutionLegRepository.saveAndFlush(managedLeg);
            if (legIndex == 0) {
                managedExec.setPrimaryDroneId(newDroneId);
                missionExecutionRepository.saveAndFlush(managedExec);
            }
            return MissionExecutionSupport.toExecutionVm(
                    managedExec, missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId),
                    missionExecutionMapper);
        });
    }

    private MissionExecutionVm spawnRecoveryFlightAndCommit(
            String executionId, int legIndex, String newDroneId, DroneBriefVm drone,
            MissionExecution execution, MissionExecutionLeg leg, Mission mission, List<Waypoint> missionWps,
            List<MissionExecutionLeg> allLegs, List<PlannedLegSpec> specs, Map<String, HubBriefVm> hubMap,
            double requiredPayloadKg) {
        String prevFlightId = null;
        if (legIndex > 0) {
            for (MissionExecutionLeg c : allLegs) {
                if (c.getLegIndex() == legIndex - 1 && c.getStatus() == LegStatus.COMPLETED) {
                    prevFlightId = c.getFlightId();
                    break;
                }
            }
        }
        List<Waypoint> legWps = legIndex < specs.size() ? specs.get(legIndex).waypoints() : missionWps;
        long durationSec = legIndex < specs.size()
                ? routeSplitter.computeLegDurationSeconds(
                        MissionDomainMapper.toLegDomain(specs.get(legIndex)),
                        MissionDomainMapper.toDroneProfile(drone), MissionDomainMapper.toHubNodeMap(hubMap))
                : 600L;
        ZonedDateTime depTime = ZonedDateTime.now().plusMinutes(2);
        String flightNumber = BusinessCodeGenerator.generate(CodePatternRule.FLIGHT_NUMBER);
        String pilotId = execution.getPilotId() != null && !execution.getPilotId().isBlank()
                ? execution.getPilotId() : "SYSTEM_RECOVERY";

        CreateFlightCommand recoveryCmd = MissionExecutionSupport.createMissionProfileFlightCommand(
                mission, flightNumber, newDroneId, leg.getDepartureHubId(), leg.getArrivalHubId(),
                pilotId, depTime, depTime.plusSeconds(durationSec),
                MissionExecutionSupport.extractCruisingAltitude(legWps),
                "Recovery flight for leg " + (legIndex + 1) + " of execution " + executionId, executionId,
                legWps.stream().map(MissionExecutionSupport::toFlightWaypointPayload).toList(),
                execution.getMissionId(), legIndex, execution.getTotalLegs(), prevFlightId, requiredPayloadKg,
                drone.currentBatteryPct() != null ? drone.currentBatteryPct() : 100.0, 0,
                leg.getStopoverType() != null ? leg.getStopoverType().getValue() : StopoverType.NONE.getValue());

        FlightBriefVm createdRecovery = flightCommandPort.createFlight(recoveryCmd)
                .map(MissionExecutionSupport::toFlightBriefVm)
                .orElseThrow(() -> new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED, "flightNumber", flightNumber));

        record RecoveryCommit(MissionExecutionVm vm, String nextFlightId) {}
        RecoveryCommit committed = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            MissionExecution managedExec = transactionTemplate != null
                    ? MissionExecutionSupport.lockExecution(missionExecutionRepository, executionId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_EXECUTION_NOT_FOUND, "id", executionId))
                    : execution;
            MissionExecutionLeg managedLeg = transactionTemplate != null
                    ? missionExecutionLegRepository.findByExecutionIdAndLegIndex(executionId, legIndex)
                            .orElseThrow(() -> new NotFoundException(MessageCode.EXECUTION_LEG_NOT_FOUND, "legIndex", String.valueOf(legIndex)))
                    : leg;
            managedLeg.setFlightId(createdRecovery.id());
            managedLeg.setDroneId(newDroneId);
            managedLeg.setStatus(LegStatus.PLANNED);
            missionExecutionLegRepository.saveAndFlush(managedLeg);
            String nextFlightId = null;
            List<MissionExecutionLeg> curLegs = transactionTemplate != null
                    ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : allLegs;
            for (MissionExecutionLeg nextLeg : curLegs) {
                if (nextLeg.getLegIndex() == legIndex + 1
                        && (nextLeg.getStatus() == LegStatus.PLANNED || nextLeg.getStatus() == LegStatus.AUTHORIZED)
                        && nextLeg.getFlightId() != null && !nextLeg.getFlightId().isBlank()) {
                    nextFlightId = nextLeg.getFlightId();
                    break;
                }
            }
            managedExec.setErrorMessage(null);
            if (legIndex == 0) { managedExec.setPrimaryDroneId(newDroneId); }
            missionExecutionRepository.saveAndFlush(managedExec);
            return new RecoveryCommit(MissionExecutionSupport.toExecutionVm(
                    managedExec, missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId),
                    missionExecutionMapper), nextFlightId);
        });
        if (committed.nextFlightId() != null) {
            flightCommandPort.updateFlightLegPlan(
                    committed.nextFlightId(), FlightLegPlanUpdate.forDependsOnFlight(createdRecovery.id()));
        }
        return committed.vm();
    }
}
