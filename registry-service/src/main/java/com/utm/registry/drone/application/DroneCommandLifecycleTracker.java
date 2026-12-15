package com.utm.registry.drone.application;

import com.utm.registry.drone.domain.model.CommandStatus;
import com.utm.registry.drone.domain.model.CommandType;
import com.utm.registry.drone.domain.policy.DroneCommandPriorityPolicy;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneCommandRepository;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZonedDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
@Slf4j
public class DroneCommandLifecycleTracker {

    private static final long DEFAULT_UNACKED_COMMAND_TIMEOUT_MS = 15_000L;

    private final DroneCommandRepository droneCommandRepository;
    private final ScheduledExecutorService commandScheduler = Executors.newScheduledThreadPool(2,
            Thread.ofVirtual().name("drone-cmd-sim-", 0).factory());
    private volatile long unackedCommandTimeoutMs = DEFAULT_UNACKED_COMMAND_TIMEOUT_MS;

    public void scheduleAfterCommit(String commandId, CommandType commandType) {
        Runnable task = () -> {
            if (DroneCommandPriorityPolicy.isConfigOnlyCommand(commandType)) {
                simulateConfigCommandExecution(commandId);
            } else {
                scheduleUnackedWatchdog(commandId);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    public void markFailedIfUnacknowledged(String commandId) {
        try {
            droneCommandRepository.findById(commandId).ifPresent(cmd -> {
                if (cmd.getStatus() == CommandStatus.PENDING || cmd.getStatus() == CommandStatus.SENT) {
                    cmd.setStatus(CommandStatus.FAILED);
                    cmd.setCompletedAt(ZonedDateTime.now());
                    cmd.setErrorMessage("No active aircraft or simulation runtime acknowledged command");
                    droneCommandRepository.save(cmd);
                    log.warn("Command {} ({}) timed out without runtime/device ACK", cmd.getId(), cmd.getCommandType());
                }
            });
        } catch (OptimisticLockingFailureException ex) {
            log.debug("Command {} updated concurrently during timeout check: {}", commandId, ex.getMessage());
        }
    }

    void setUnackedCommandTimeoutMs(long timeoutMs) {
        this.unackedCommandTimeoutMs = Math.max(50L, timeoutMs);
    }

    @PreDestroy
    public void destroy() {
        commandScheduler.shutdownNow();
    }

    private void scheduleUnackedWatchdog(String commandId) {
        commandScheduler.schedule(() -> {
            try {
                markFailedIfUnacknowledged(commandId);
            } catch (Exception e) {
                log.error("Error evaluating command ACK timeout for {}: {}", commandId, e.getMessage());
            }
        }, unackedCommandTimeoutMs, TimeUnit.MILLISECONDS);
    }

    private void simulateConfigCommandExecution(String commandId) {
        commandScheduler.schedule(() -> {
            try {
                if (!advanceCommandStatus(commandId, CommandStatus.ACKNOWLEDGED)) {
                    return;
                }
                commandScheduler.schedule(() -> {
                    try {
                        if (!advanceCommandStatus(commandId, CommandStatus.EXECUTING)) {
                            return;
                        }
                        commandScheduler.schedule(() -> {
                            try {
                                advanceCommandStatus(commandId, CommandStatus.COMPLETED);
                            } catch (Exception e) {
                                log.error("Error completing config command {}: {}", commandId, e.getMessage());
                            }
                        }, 500L, TimeUnit.MILLISECONDS);
                    } catch (Exception e) {
                        log.error("Error executing config command {}: {}", commandId, e.getMessage());
                    }
                }, 300L, TimeUnit.MILLISECONDS);
            } catch (Exception e) {
                log.error("Error acknowledging config command {}: {}", commandId, e.getMessage());
            }
        }, 200L, TimeUnit.MILLISECONDS);
    }

    private boolean advanceCommandStatus(String commandId, CommandStatus targetStatus) {
        try {
            return droneCommandRepository.findById(commandId).map(cmd -> {
                if (targetStatus == CommandStatus.ACKNOWLEDGED) {
                    if (cmd.getStatus() == CommandStatus.ACKNOWLEDGED) {
                        return true;
                    }
                    if (cmd.getStatus() == CommandStatus.PENDING || cmd.getStatus() == CommandStatus.SENT) {
                        cmd.setStatus(CommandStatus.ACKNOWLEDGED);
                        if (cmd.getAcknowledgedAt() == null) {
                            cmd.setAcknowledgedAt(ZonedDateTime.now());
                        }
                        droneCommandRepository.save(cmd);
                        return true;
                    }
                    return false;
                }
                if (targetStatus == CommandStatus.EXECUTING && cmd.getStatus() == CommandStatus.ACKNOWLEDGED) {
                    cmd.setStatus(CommandStatus.EXECUTING);
                    droneCommandRepository.save(cmd);
                    return true;
                }
                if (targetStatus == CommandStatus.COMPLETED && cmd.getStatus() == CommandStatus.EXECUTING) {
                    cmd.setStatus(CommandStatus.COMPLETED);
                    cmd.setCompletedAt(ZonedDateTime.now());
                    droneCommandRepository.save(cmd);
                    log.info("Command {} ({}) completed successfully", cmd.getId(), cmd.getCommandType());
                    return true;
                }
                return false;
            }).orElse(false);
        } catch (OptimisticLockingFailureException ex) {
            log.debug("Command {} was updated concurrently while advancing to {}: {}",
                    commandId, targetStatus, ex.getMessage());
            return false;
        }
    }
}
