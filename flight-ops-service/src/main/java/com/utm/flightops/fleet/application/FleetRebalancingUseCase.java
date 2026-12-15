package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.ApproveRebalancingPostVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.CancelRebalancingPostVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.CreateRebalancingPostVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingRuleVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingTaskVm;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import com.utm.flightops.fleet.domain.model.RebalancingTrigger;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.infrastructure.mapper.FleetMapper;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.infrastructure.persistence.repository.RebalancingTaskRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

@Slf4j
@Service
public class FleetRebalancingUseCase {

    private final RebalancingTaskRepository rebalancingRepository;
    private final FleetInteropClientService interopClient;
    private final FleetConfigUseCase configUseCase;
    private final FleetMapper fleetMapper;
    private final TransactionTemplate transactionTemplate;
    private final TransactionTemplate requiresNewTransactionTemplate;

    public FleetRebalancingUseCase(
            RebalancingTaskRepository rebalancingRepository,
            FleetInteropClientService interopClient,
            FleetConfigUseCase configUseCase,
            FleetMapper fleetMapper,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.rebalancingRepository = rebalancingRepository;
        this.interopClient = interopClient;
        this.configUseCase = configUseCase;
        this.fleetMapper = fleetMapper;
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable()
                : null;
        this.requiresNewTransactionTemplate = toRequiresNewTemplate(this.transactionTemplate);
    }

    @Transactional(readOnly = true)
    public List<RebalancingTaskVm> getPendingRebalancingTasks() {
        return fleetMapper.toRebalancingVmList(
                rebalancingRepository.findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus.PENDING));
    }

    @Transactional(readOnly = true)
    public List<RebalancingTaskVm> getActiveRebalancingTasks() {
        return fleetMapper.toRebalancingVmList(
                rebalancingRepository.findByStatusInOrderByPriorityDescCreatedOnAsc(
                        List.of(RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS)));
    }

    @Transactional(readOnly = true)
    public List<RebalancingTaskVm> getRebalancingHistory(int limit, int offset) {
        int safeLimit = Math.min(Math.max(limit > 0 ? limit : 20, 1), 200);
        int page = Math.max(0, offset) / safeLimit;
        return fleetMapper.toRebalancingVmList(
                rebalancingRepository.findAllByOrderByCreatedOnDesc(PageRequest.of(page, safeLimit)));
    }

    public RebalancingTaskVm createRebalancingTask(CreateRebalancingPostVm postVm) {
        if (postVm == null || postVm.sourceHubId() == null || postVm.sourceHubId().isBlank()
                || postVm.targetHubId() == null || postVm.targetHubId().isBlank()
                || postVm.droneId() == null || postVm.droneId().isBlank()) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Source hub, target hub, and drone ID are required");
        }
        if (postVm.sourceHubId().trim().equals(postVm.targetHubId().trim())) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Source and target hubs must be different");
        }
        HubClientVm sourceHub = interopClient.getHubById(postVm.sourceHubId())
                .orElseThrow(() -> new NotFoundException(MessageCode.DEPARTURE_HUB_NOT_FOUND, "id", postVm.sourceHubId()));
        HubClientVm targetHub = interopClient.getHubById(postVm.targetHubId())
                .orElseThrow(() -> new NotFoundException(MessageCode.ARRIVAL_HUB_NOT_FOUND, "id", postVm.targetHubId()));
        if (sourceHub.id().equals(targetHub.id())) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Source and target hubs must be different");
        }
        DroneClientVm drone = interopClient.getDroneById(postVm.droneId())
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", postVm.droneId()));

        int targetAvailable = (int) interopClient.getAllDrones(targetHub.id()).stream()
                .filter(d -> d.status() != null && "available".equalsIgnoreCase(d.status().trim()))
                .count();
        boolean autoApprove = Boolean.TRUE.equals(postVm.autoApprove());

        RebalancingTask saved = executeInTransaction(() -> {
            FleetConfiguration config = configUseCase.ensureActiveConfig();
            int minDrones = config.getThresholds() != null ? config.getThresholds().minDronesPerHub() : 2;
            RebalancingRuleVm rule = new RebalancingRuleVm(
                    "manual",
                    "Manual rebalancing transfer from " + sourceHub.name() + " to " + targetHub.name(),
                    minDrones, targetAvailable);
            RebalancingTask task = fleetMapper.toRebalancingEntity(
                    sourceHub.id(), targetHub.id(), drone.id(), RebalancingTrigger.MANUAL, rule, 50,
                    autoApprove ? RebalancingStatus.APPROVED : RebalancingStatus.PENDING,
                    autoApprove ? ZonedDateTime.now() : null,
                    autoApprove ? resolveActorId("system") : null);
            return rebalancingRepository.save(task);
        });
        return fleetMapper.toRebalancingVm(saved);
    }

    @Transactional
    public RebalancingTaskVm approveRebalancingTask(String id, ApproveRebalancingPostVm postVm) {
        RebalancingTask task = rebalancingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
        if (task.getStatus() != RebalancingStatus.PENDING) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Cannot approve rebalancing task in " + task.getStatus() + " status");
        }
        task.setStatus(RebalancingStatus.APPROVED);
        task.setApprovedBy(resolveActorId(postVm != null ? postVm.operatorId() : null));
        task.setApprovedAt(ZonedDateTime.now());
        return fleetMapper.toRebalancingVm(rebalancingRepository.save(task));
    }

    public RebalancingTaskVm executeRebalancingTask(String id) {
        ZonedDateTime startedAt = ZonedDateTime.now();
        RebalancingTask snapshot = executeInTransaction(() -> {
            RebalancingTask task = rebalancingRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
            if (task.getStatus() != RebalancingStatus.APPROVED) {
                throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                        "Only approved rebalancing tasks can be executed");
            }
            if (rebalancingRepository.transitionStatus(id, RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS, startedAt) == 0) {
                throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                        "Only approved rebalancing tasks can be executed");
            }
            return task;
        });

        Optional<String> missionId;
        Optional<String> flightId;
        try {
            HubClientVm sourceHub = interopClient.getHubById(snapshot.getSourceHubId())
                    .orElseThrow(() -> new NotFoundException(MessageCode.DEPARTURE_HUB_NOT_FOUND, "id", snapshot.getSourceHubId()));
            HubClientVm targetHub = interopClient.getHubById(snapshot.getTargetHubId())
                    .orElseThrow(() -> new NotFoundException(MessageCode.ARRIVAL_HUB_NOT_FOUND, "id", snapshot.getTargetHubId()));
            missionId = interopClient.createRepositioningMission(snapshot.getDroneId(), sourceHub, targetHub);
            flightId = interopClient.createRepositioningFlight(missionId.orElse(null), snapshot.getDroneId(), sourceHub, targetHub);
            if (missionId.isEmpty() && flightId.isEmpty()) {
                throw new BadRequestException(MessageCode.FLIGHT_CREATION_FAILED,
                        "Failed to create repositioning mission or flight");
            }
        } catch (RuntimeException ex) {
            executeInTransaction(() -> rebalancingRepository.transitionStatus(
                    id, RebalancingStatus.IN_PROGRESS, RebalancingStatus.APPROVED, null));
            throw ex;
        }

        RebalancingTask saved = executeInTransaction(() -> {
            RebalancingTask task = rebalancingRepository.findById(id)
                    .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
            task.setRepositioningMissionId(missionId.orElse(null));
            task.setRepositioningFlightId(flightId.orElse(null));
            task.setStatus(RebalancingStatus.IN_PROGRESS);
            task.setStartedAt(startedAt);
            return rebalancingRepository.save(task);
        });
        interopClient.updateDroneStatus(saved.getDroneId(), "standby");
        return fleetMapper.toRebalancingVm(saved);
    }

    @Transactional
    public RebalancingTaskVm cancelRebalancingTask(String id, CancelRebalancingPostVm postVm) {
        RebalancingTask task = rebalancingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
        if (task.getStatus() == RebalancingStatus.COMPLETED
                || task.getStatus() == RebalancingStatus.CANCELLED
                || task.getStatus() == RebalancingStatus.FAILED) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Cannot cancel rebalancing task in " + task.getStatus() + " status");
        }
        task.setStatus(RebalancingStatus.CANCELLED);
        task.setCancelledReason(postVm != null && postVm.reason() != null && !postVm.reason().isBlank()
                ? postVm.reason().trim() : "Cancelled by operator");
        return fleetMapper.toRebalancingVm(rebalancingRepository.save(task));
    }

    public RebalancingTaskVm completeRebalancingTask(String id) {
        RebalancingTask saved = executeInTransaction(() -> markRebalancingTaskCompleted(id));
        notifyDroneRebalancingCompleted(saved);
        return fleetMapper.toRebalancingVm(saved);
    }

    public void handleFlightLifecycleEvent(FlightLifecycleEvent event) {
        if (event == null || event.eventType() == null) return;
        if (FlightLifecycleEvent.FLIGHT_COMPLETED.equals(event.eventType())) {
            Optional<RebalancingTask> completed = executeInNewTransaction(() -> {
                Optional<RebalancingTask> matching = event.flightId() != null
                        ? rebalancingRepository.findFirstByRepositioningFlightIdAndStatus(
                                event.flightId(), RebalancingStatus.IN_PROGRESS)
                        : Optional.empty();
                if (matching.isEmpty() && event.droneId() != null) {
                    matching = rebalancingRepository.findFirstByDroneIdAndStatusOrderByCreatedOnDesc(
                                    event.droneId(), RebalancingStatus.IN_PROGRESS)
                            .filter(t -> t.getRepositioningFlightId() == null || t.getRepositioningFlightId().isBlank()
                                    || Objects.equals(t.getRepositioningFlightId(), event.flightId()));
                }
                return matching.map(task -> {
                    log.info("Auto-completing rebalancing task {} upon flight {} completion",
                            task.getId(), event.flightId());
                    return markRebalancingTaskCompleted(task.getId());
                });
            });
            completed.ifPresent(this::notifyDroneRebalancingCompleted);
        } else if ((FlightLifecycleEvent.FLIGHT_CANCELLED.equals(event.eventType())
                || FlightLifecycleEvent.FLIGHT_EMERGENCY_LANDING.equals(event.eventType()))
                && event.flightId() != null) {
            Optional<RebalancingTask> failed = executeInNewTransaction(() -> {
                Optional<RebalancingTask> opt = rebalancingRepository.findFirstByRepositioningFlightIdAndStatus(
                        event.flightId(), RebalancingStatus.IN_PROGRESS);
                opt.ifPresent(task -> {
                    task.setStatus(RebalancingStatus.FAILED);
                    task.setFailureReason("Repositioning flight terminated with event: " + event.eventType());
                    rebalancingRepository.save(task);
                });
                return opt;
            });
            failed.ifPresent(task -> interopClient.updateDroneStatus(task.getDroneId(), "available"));
        }
    }

    private RebalancingTask markRebalancingTaskCompleted(String id) {
        RebalancingTask task = rebalancingRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.REBALANCING_TASK_NOT_FOUND, "id", id));
        if (task.getStatus() == RebalancingStatus.CANCELLED || task.getStatus() == RebalancingStatus.FAILED
                || task.getStatus() == RebalancingStatus.COMPLETED || task.getStatus() == RebalancingStatus.PENDING) {
            throw new BadRequestException(MessageCode.REBALANCING_INVALID_STATE,
                    "Cannot complete rebalancing task in " + task.getStatus() + " status");
        }
        task.setStatus(RebalancingStatus.COMPLETED);
        task.setCompletedAt(ZonedDateTime.now());
        return rebalancingRepository.save(task);
    }

    private void notifyDroneRebalancingCompleted(RebalancingTask saved) {
        interopClient.updateDroneHub(saved.getDroneId(), saved.getTargetHubId());
        interopClient.updateDroneStatus(saved.getDroneId(), "available");
    }

    private <T> T executeInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(s -> work.get()) : work.get();
    }

    private <T> T executeInNewTransaction(Supplier<T> work) {
        return requiresNewTransactionTemplate != null
                ? requiresNewTransactionTemplate.execute(s -> work.get()) : work.get();
    }

    private static TransactionTemplate toRequiresNewTemplate(TransactionTemplate base) {
        if (base == null || base.getTransactionManager() == null) {
            return base;
        }
        TransactionTemplate requiresNew = new TransactionTemplate(base.getTransactionManager());
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return requiresNew;
    }

    private String resolveActorId(String fallback) {
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception ignored) {
            return fallback != null && !fallback.isBlank() ? fallback.trim() : "system";
        }
    }
}
