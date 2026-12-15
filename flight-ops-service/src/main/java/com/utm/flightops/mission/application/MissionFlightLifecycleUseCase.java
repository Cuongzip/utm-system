package com.utm.flightops.mission.application;

import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.mission.domain.model.ExecutionStatus;
import com.utm.flightops.mission.domain.model.LegStatus;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.flight.api.FlightCommandPort;
import com.utm.flightops.flight.api.FlightLegPlanUpdate;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecution;
import com.utm.flightops.mission.infrastructure.persistence.entity.MissionExecutionLeg;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionLegRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionExecutionRepository;
import com.utm.flightops.mission.infrastructure.persistence.repository.MissionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@Slf4j
public class MissionFlightLifecycleUseCase {

    private final MissionRepository missionRepository;
    private final MissionExecutionRepository missionExecutionRepository;
    private final MissionExecutionLegRepository missionExecutionLegRepository;
    private final FlightCommandPort flightCommandPort;
    private final TransactionTemplate transactionTemplate;

    public MissionFlightLifecycleUseCase(
            MissionRepository missionRepository,
            MissionExecutionRepository missionExecutionRepository,
            ObjectProvider<MissionExecutionLegRepository> legRepositoryProvider,
            FlightCommandPort flightCommandPort,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.missionRepository = missionRepository;
        this.missionExecutionRepository = missionExecutionRepository;
        this.missionExecutionLegRepository = legRepositoryProvider != null ? legRepositoryProvider.getIfAvailable() : null;
        this.flightCommandPort = flightCommandPort;
        this.transactionTemplate = toRequiresNewTemplate(
                transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null);
    }

    public void handleFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event == null || event.eventType() == null) {
            return;
        }
        record DownstreamDepartureSync(String flightId, String divertedHubId) {}
        DownstreamDepartureSync sync = MissionRouteSupport.runInTransaction(transactionTemplate, () -> {
            String executionId = event.executionId();
            MissionExecutionLeg leg = null;
            if (missionExecutionLegRepository != null && event.flightId() != null) {
                leg = missionExecutionLegRepository.findByFlightId(event.flightId()).orElse(null);
                if (leg != null && (executionId == null || executionId.isBlank())) {
                    executionId = leg.getExecutionId();
                }
            }
            if (executionId == null || executionId.isBlank()) {
                return null;
            }
            // Lock parent mission_execution row first to prevent cross-table deadlocks with HTTP control calls.
            Optional<MissionExecution> execOpt = MissionExecutionSupport.lockExecution(missionExecutionRepository, executionId);
            if (execOpt.isEmpty()) {
                return null;
            }
            if (missionExecutionLegRepository != null && event.flightId() != null) {
                leg = missionExecutionLegRepository.findByFlightId(event.flightId()).orElse(leg);
            }
            MissionExecution execution = execOpt.get();
            if (execution.getStatus() == ExecutionStatus.COMPLETED
                    || execution.getStatus() == ExecutionStatus.ABORTED
                    || execution.getStatus() == ExecutionStatus.FAILED) {
                log.debug("Ignoring flight lifecycle event [{}] for already terminal execution {} (status={})",
                        event.eventType(), executionId, execution.getStatus());
                return null;
            }

            DownstreamDepartureSync deferredSync = null;
            switch (event.eventType()) {
                case FlightLifecycleEvent.FLIGHT_AUTHORIZED -> handleAuthorized(leg);
                case FlightLifecycleEvent.FLIGHT_STARTED -> handleStarted(event, execution, leg);
                case FlightLifecycleEvent.FLIGHT_WAYPOINT_REACHED -> handleWaypointReached(event, execution, leg);
                case FlightLifecycleEvent.FLIGHT_COMPLETED -> handleCompleted(executionId, execution, leg);
                case FlightLifecycleEvent.FLIGHT_DIVERTED,
                        FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING,
                        FlightLifecycleEvent.FLIGHT_CANCELLED,
                        FlightLifecycleEvent.FLIGHT_REJECTED -> {
                    String[] syncPair = handleIncident(event, executionId, execution, leg);
                    if (syncPair != null) {
                        deferredSync = new DownstreamDepartureSync(syncPair[0], syncPair[1]);
                    }
                }
                default -> log.debug("Ignoring flight event type {}", event.eventType());
            }
            return deferredSync;
        });
        if (sync != null) {
            flightCommandPort.updateFlightLegPlan(sync.flightId(), FlightLegPlanUpdate.forDepartureHub(sync.divertedHubId()));
        }
    }

    private void handleAuthorized(MissionExecutionLeg leg) {
        if (leg != null && leg.getStatus() == LegStatus.PLANNED) {
            leg.setStatus(LegStatus.AUTHORIZED);
            missionExecutionLegRepository.save(leg);
        }
    }

    private void handleStarted(FlightLifecycleEvent event, MissionExecution execution, MissionExecutionLeg leg) {
        if (leg != null) {
            leg.setStatus(LegStatus.ACTIVE);
            missionExecutionLegRepository.save(leg);
            execution.setCurrentLegIndex(leg.getLegIndex());
        } else if (event.legIndex() != null) {
            execution.setCurrentLegIndex(event.legIndex());
        }
        if (execution.getStatus() != ExecutionStatus.IN_PROGRESS) {
            execution.setStatus(ExecutionStatus.IN_PROGRESS);
        }
        missionExecutionRepository.save(execution);
    }

    private void handleWaypointReached(FlightLifecycleEvent event, MissionExecution execution, MissionExecutionLeg leg) {
        Integer wpIdx = event.waypointIndex();
        if (wpIdx != null) {
            execution.setCurrentWaypointIndex(wpIdx);
        }
        int completedWps = execution.getCompletedWaypoints() != null ? execution.getCompletedWaypoints() : 0;
        execution.setCompletedWaypoints(completedWps + 1);

        List<Map<String, Object>> logs = execution.getWaypointLogs() != null
                ? new ArrayList<>(execution.getWaypointLogs()) : new ArrayList<>();
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("flightId", event.flightId());
        entry.put("legIndex", leg != null ? leg.getLegIndex() : event.legIndex());
        entry.put("waypointIndex", wpIdx);
        entry.put("reachedAt", event.timestamp() != null ? event.timestamp().toString() : ZonedDateTime.now().toString());
        if (Boolean.TRUE.equals(event.waitForConfirmation())) {
            entry.put("waitForConfirmation", true);
        }
        logs.add(entry);
        execution.setWaypointLogs(logs);
        missionExecutionRepository.save(execution);
    }

    private void handleCompleted(String executionId, MissionExecution execution, MissionExecutionLeg leg) {
        if (leg != null) {
            leg.setStatus(LegStatus.COMPLETED);
            missionExecutionLegRepository.save(leg);
        }
        List<MissionExecutionLeg> allLegs = missionExecutionLegRepository != null
                ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : List.of();
        int completedCount;
        boolean allCompleted;
        if (!allLegs.isEmpty()) {
            completedCount = (int) allLegs.stream().filter(l -> l.getStatus() == LegStatus.COMPLETED).count();
            allCompleted = completedCount >= allLegs.size();
        } else {
            completedCount = (execution.getCompletedLegs() != null ? execution.getCompletedLegs() : 0) + 1;
            allCompleted = completedCount >= (execution.getTotalLegs() != null ? execution.getTotalLegs() : 1);
        }
        execution.setCompletedLegs(completedCount);
        if (allCompleted) {
            execution.setStatus(ExecutionStatus.COMPLETED);
            execution.setCompletedAt(ZonedDateTime.now());
            missionRepository.findById(execution.getMissionId()).ifPresent(mission -> {
                if (mission.getScheduleType() == MissionScheduleType.RECURRING
                        && mission.getRecurringPattern() != null && !mission.getRecurringPattern().isBlank()) {
                    Optional<ZonedDateTime> nextRun = computeNextRecurringTime(mission.getRecurringPattern());
                    if (nextRun.isPresent()) {
                        mission.setScheduledAt(nextRun.get());
                        mission.setStatus(MissionStatus.SCHEDULED);
                    } else {
                        mission.setStatus(MissionStatus.COMPLETED);
                    }
                } else {
                    mission.setStatus(MissionStatus.COMPLETED);
                }
                missionRepository.save(mission);
            });
        }
        missionExecutionRepository.save(execution);
    }

    private String[] handleIncident(
            FlightLifecycleEvent event, String executionId, MissionExecution execution, MissionExecutionLeg leg) {
        LegStatus targetLegStatus = switch (event.eventType()) {
            case FlightLifecycleEvent.FLIGHT_DIVERTED -> LegStatus.DIVERTED;
            case FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING -> LegStatus.EMERGENCY_LANDING;
            default -> LegStatus.CANCELLED;
        };
        if (leg != null) {
            leg.setStatus(targetLegStatus);
            if (FlightLifecycleEvent.FLIGHT_DIVERTED.equals(event.eventType())
                    && event.actualLandingHubId() != null && !event.actualLandingHubId().isBlank()) {
                leg.setArrivalHubId(event.actualLandingHubId().trim());
            }
            missionExecutionLegRepository.save(leg);
        }

        List<MissionExecutionLeg> allLegs = missionExecutionLegRepository != null
                ? missionExecutionLegRepository.findByExecutionIdOrderByLegIndexAsc(executionId) : List.of();
        String[] syncPair = null;
        if (FlightLifecycleEvent.FLIGHT_DIVERTED.equals(event.eventType()) && leg != null
                && event.actualLandingHubId() != null && !event.actualLandingHubId().isBlank()) {
            String divertedHubId = event.actualLandingHubId().trim();
            int nextIdx = leg.getLegIndex() + 1;
            for (MissionExecutionLeg nextLeg : allLegs) {
                if (nextLeg.getLegIndex() == nextIdx
                        && (nextLeg.getStatus() == LegStatus.PLANNED || nextLeg.getStatus() == LegStatus.AUTHORIZED)) {
                    nextLeg.setDepartureHubId(divertedHubId);
                    if (nextLeg.getStatus() == LegStatus.AUTHORIZED) {
                        nextLeg.setStatus(LegStatus.PLANNED);
                    }
                    missionExecutionLegRepository.save(nextLeg);
                    if (nextLeg.getFlightId() != null && !nextLeg.getFlightId().isBlank()) {
                        syncPair = new String[] { nextLeg.getFlightId(), divertedHubId };
                    }
                    break;
                }
            }
        }

        boolean hasRemainingPlanned = allLegs.stream()
                .anyMatch(l -> l.getStatus() == LegStatus.PLANNED || l.getStatus() == LegStatus.AUTHORIZED);
        String detail = String.format("Flight %s ended with %s%s",
                event.flightNumber() != null ? event.flightNumber() : event.flightId(),
                event.eventType(), event.reason() != null ? ": " + event.reason() : "");
        execution.setErrorMessage(detail);

        if (hasRemainingPlanned) {
            execution.setStatus(ExecutionStatus.PAUSED);
            execution.setPausedAt(ZonedDateTime.now());
            missionRepository.findById(execution.getMissionId()).ifPresent(m -> {
                m.setStatus(MissionStatus.PAUSED);
                missionRepository.save(m);
            });
        } else {
            ExecutionStatus finalExec = FlightLifecycleEvent.FLIGHT_CANCELLED.equals(event.eventType())
                    || FlightLifecycleEvent.FLIGHT_REJECTED.equals(event.eventType())
                            ? ExecutionStatus.ABORTED : ExecutionStatus.FAILED;
            MissionStatus finalMission = finalExec == ExecutionStatus.ABORTED ? MissionStatus.ABORTED : MissionStatus.FAILED;
            execution.setStatus(finalExec);
            execution.setCompletedAt(ZonedDateTime.now());
            missionRepository.findById(execution.getMissionId()).ifPresent(m -> {
                m.setStatus(finalMission);
                missionRepository.save(m);
            });
        }
        missionExecutionRepository.save(execution);
        return syncPair;
    }

    private Optional<ZonedDateTime> computeNextRecurringTime(String cronPattern) {
        try {
            return Optional.ofNullable(CronExpression.parse(cronPattern.trim()).next(ZonedDateTime.now()));
        } catch (IllegalArgumentException ex) {
            log.warn("Invalid recurring cron pattern '{}': {}", cronPattern, ex.getMessage());
            return Optional.empty();
        }
    }

    private static TransactionTemplate toRequiresNewTemplate(TransactionTemplate base) {
        if (base == null || base.getTransactionManager() == null) {
            return base;
        }
        TransactionTemplate requiresNew = new TransactionTemplate(base.getTransactionManager());
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return requiresNew;
    }
}
