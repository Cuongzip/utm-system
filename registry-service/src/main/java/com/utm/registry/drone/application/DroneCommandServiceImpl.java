package com.utm.registry.drone.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.registry.drone.api.viewmodel.command.DroneCommandListVm;
import com.utm.registry.drone.api.viewmodel.command.DroneCommandPostVm;
import com.utm.registry.drone.api.viewmodel.command.DroneCommandVm;
import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.model.CommandType;
import com.utm.registry.drone.domain.model.DroneStatus;
import com.utm.registry.drone.domain.policy.DroneCommandPriorityPolicy;
import com.utm.registry.drone.domain.policy.DroneOperationalPolicy;
import com.utm.registry.drone.infrastructure.kafka.DroneCommandEventPublisher;
import com.utm.registry.drone.infrastructure.mapper.DroneCommandMapper;
import com.utm.registry.drone.infrastructure.persistence.entity.Drone;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneCommand;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneCommandRepository;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
@Slf4j
public class DroneCommandServiceImpl implements DroneCommandService {

    private final DroneRepository droneRepository;
    private final DroneCommandRepository droneCommandRepository;
    private final DroneCommandMapper droneCommandMapper;
    private final DroneCommandEventPublisher commandEventPublisher;
    private final DroneCommandLifecycleTracker lifecycleTracker;
    private final TransactionTemplate transactionTemplate;

    public DroneCommandServiceImpl(
            DroneRepository droneRepository,
            DroneCommandRepository droneCommandRepository,
            DroneCommandMapper droneCommandMapper,
            DroneCommandEventPublisher commandEventPublisher,
            DroneCommandLifecycleTracker lifecycleTracker,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.droneRepository = droneRepository;
        this.droneCommandRepository = droneCommandRepository;
        this.droneCommandMapper = droneCommandMapper;
        this.commandEventPublisher = commandEventPublisher;
        this.lifecycleTracker = lifecycleTracker;
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable()
                : null;
    }

    @Override
    @Transactional
    public DroneCommandVm sendCommand(String droneId, DroneCommandPostVm postVm) {
        Drone drone = droneRepository.findById(droneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId));

        if (postVm.commandType() == CommandType.TAKEOFF
                && DroneOperationalPolicy.isUnavailableForTakeoff(drone.getStatus())) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE, "registrationNumber",
                    drone.getRegistrationNumber() != null ? drone.getRegistrationNumber() : droneId);
        }

        int priority = postVm.priority() != null
                ? postVm.priority()
                : DroneCommandPriorityPolicy.defaultPriority(postVm.commandType());
        int timeoutMs = postVm.timeoutMs() != null
                ? postVm.timeoutMs()
                : DroneCommandPriorityPolicy.defaultTimeoutMs(priority);
        int maxRetries = DroneCommandPriorityPolicy.defaultMaxRetries(priority);

        String issuedBy = resolveIssuedBy();
        DroneCommand entity = droneCommandMapper.toEntity(
                postVm, drone.getId(), issuedBy, priority, timeoutMs, maxRetries);

        DroneCommand saved = droneCommandRepository.save(entity);
        log.info("Issued command {} (type={}) to drone {}", saved.getId(), saved.getCommandType(), droneId);

        if (priority <= 1) {
            preemptLowerPriorityCommands(droneId, saved.getId(), priority, saved.getCommandType());
        }
        applyDroneStatusTransition(drone, postVm);

        if (commandEventPublisher != null) {
            commandEventPublisher.publishAfterCommit(saved);
        }
        lifecycleTracker.scheduleAfterCommit(saved.getId(), saved.getCommandType());
        return droneCommandMapper.toVm(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public DroneCommandListVm getCommands(String droneId, CommandStatus status, CommandType commandType, int limit,
            int offset) {
        return queryCommands(droneId, status, commandType, null, limit, offset);
    }

    @Override
    @Transactional(readOnly = true)
    public DroneCommandListVm getCommands(String droneId, CommandStatus status, CommandType commandType,
            String flightId, int limit, int offset) {
        return queryCommands(droneId, status, commandType, flightId, limit, offset);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DroneCommandVm> getCommandsByFlightId(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return List.of();
        }
        return droneCommandMapper.toVmList(droneCommandRepository.findByFlightIdOrderByIssuedAtDesc(flightId.trim()));
    }

    @Override
    @Transactional(readOnly = true)
    public DroneCommandVm getCommandById(String droneId, String commandId) {
        DroneCommand cmd = droneCommandRepository.findByIdAndDroneId(commandId, droneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.COMMAND_NOT_FOUND, "id", commandId));
        return droneCommandMapper.toVm(cmd);
    }

    @Override
    public DroneCommandVm cancelCommand(String droneId, String commandId) {
        OptimisticLockingFailureException lastConflict = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                if (transactionTemplate != null) {
                    return transactionTemplate.execute(status -> cancelCommandOnce(droneId, commandId));
                }
                return cancelCommandOnce(droneId, commandId);
            } catch (OptimisticLockingFailureException ex) {
                lastConflict = ex;
                log.warn("Optimistic lock conflict cancelling command {} (attempt {}/3): {}",
                        commandId, attempt, ex.getMessage());
            }
        }
        throw new BadRequestException(MessageCode.CANNOT_CANCEL_EXECUTING_COMMAND,
                "Command state changed concurrently and can no longer be cancelled",
                lastConflict != null ? lastConflict.getMessage() : "");
    }

    @Override
    @Transactional(readOnly = true)
    public List<DroneCommandVm> getActiveCommands(String droneId) {
        if (!droneRepository.existsById(droneId)) {
            throw new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId);
        }
        List<CommandStatus> activeStatuses = List.of(
                CommandStatus.PENDING, CommandStatus.SENT, CommandStatus.ACKNOWLEDGED, CommandStatus.EXECUTING);
        List<DroneCommand> commands = droneCommandRepository.findByDroneIdAndStatusInOrderByIssuedAtDesc(
                droneId, activeStatuses);
        return droneCommandMapper.toVmList(commands);
    }

    void markFailedIfUnacknowledged(String commandId) {
        lifecycleTracker.markFailedIfUnacknowledged(commandId);
    }

    void destroy() {
        lifecycleTracker.destroy();
    }

    private DroneCommandListVm queryCommands(String droneId, CommandStatus status, CommandType commandType,
            String flightId, int limit, int offset) {
        if (!droneRepository.existsById(droneId)) {
            throw new NotFoundException(MessageCode.DRONE_NOT_FOUND, "id", droneId);
        }
        int pageSize = limit > 0 ? limit : 20;
        int pageIndex = Math.max(0, offset) / pageSize;
        Pageable pageable = PageRequest.of(pageIndex, pageSize, Sort.by(Sort.Direction.DESC, "issuedAt"));

        Specification<DroneCommand> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("droneId"), droneId));
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (commandType != null) {
                predicates.add(cb.equal(root.get("commandType"), commandType));
            }
            if (flightId != null && !flightId.isBlank()) {
                predicates.add(cb.equal(root.get("flightId"), flightId.trim()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<DroneCommand> pageResult = droneCommandRepository.findAll(spec, pageable);
        return DroneCommandListVm.of(droneCommandMapper.toVmList(pageResult.getContent()), pageResult.getTotalElements());
    }

    private void preemptLowerPriorityCommands(String droneId, String savedCommandId, int priority, CommandType type) {
        List<DroneCommand> pendingCommands = droneCommandRepository.findByDroneIdAndStatusInOrderByIssuedAtDesc(
                droneId, List.of(CommandStatus.PENDING, CommandStatus.SENT));
        if (pendingCommands == null || pendingCommands.isEmpty()) {
            return;
        }
        List<DroneCommand> preempted = new ArrayList<>();
        ZonedDateTime now = ZonedDateTime.now();
        for (DroneCommand existing : pendingCommands) {
            if (existing != null
                    && !Objects.equals(existing.getId(), savedCommandId)
                    && existing.getPriority() != null
                    && existing.getPriority() > priority) {
                existing.setStatus(CommandStatus.CANCELLED);
                existing.setCompletedAt(now);
                preempted.add(existing);
            }
        }
        if (!preempted.isEmpty()) {
            droneCommandRepository.saveAll(preempted);
            log.info("Preempted {} lower-priority command(s) for drone {} due to priority-{} command {}",
                    preempted.size(), droneId, priority, type);
        }
    }

    private void applyDroneStatusTransition(Drone drone, DroneCommandPostVm postVm) {
        if (postVm.commandType() == CommandType.EMERGENCY_STOP) {
            drone.setStatus(DroneStatus.MAINTENANCE);
            droneRepository.save(drone);
            log.warn("Emergency stop command issued for drone {}, setting status to MAINTENANCE", drone.getId());
        } else if (postVm.commandType() == CommandType.TAKEOFF) {
            drone.setStatus(DroneStatus.IN_FLIGHT);
            if (postVm.flightId() == null || postVm.flightId().isBlank()) {
                drone.setCurrentHubId(null);
            }
            droneRepository.save(drone);
        }
    }

    private DroneCommandVm cancelCommandOnce(String droneId, String commandId) {
        DroneCommand cmd = droneCommandRepository.findByIdAndDroneId(commandId, droneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.COMMAND_NOT_FOUND, "id", commandId));
        if (!DroneCommandPriorityPolicy.isCancellable(cmd.getStatus())) {
            throw new BadRequestException(MessageCode.CANNOT_CANCEL_EXECUTING_COMMAND,
                    "Cannot cancel command that is already executing or completed");
        }
        cmd.setStatus(CommandStatus.CANCELLED);
        cmd.setCompletedAt(ZonedDateTime.now());
        DroneCommand saved = droneCommandRepository.save(cmd);
        log.info("Command {} for drone {} has been cancelled", commandId, droneId);
        return droneCommandMapper.toVm(saved);
    }

    private static String resolveIssuedBy() {
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception e) {
            return "system";
        }
    }
}
