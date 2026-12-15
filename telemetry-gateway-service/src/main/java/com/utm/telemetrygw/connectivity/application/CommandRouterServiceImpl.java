package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.CommandStatsVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ConnectivityStatusVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ProtocolStatsVm;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedCommandAck;
import com.utm.telemetrygw.connectivity.domain.model.OutboundDroneCommand;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy.PriorityTierSpec;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.CommandAckPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Service
@Slf4j
public class CommandRouterServiceImpl implements CommandRouterService {

    private static final long NON_TERMINAL_HARD_TTL_MS = TimeUnit.MINUTES.toMillis(10);
    private static final long NON_TERMINAL_DISCONNECTED_TTL_MS = TimeUnit.MINUTES.toMillis(1);
    private static final CommandPriorityPolicy DEFAULT_POLICY = new CommandPriorityPolicy();

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final ConnectivityStatsQueryService statsQueryService;
    private final CommandPriorityPolicy priorityPolicy;
    private final CommandAckPublisher ackPublisher;
    private final ProtocolGatewayService protocolGatewayService;

    private final AtomicLong totalRouted = new AtomicLong();
    private final AtomicLong totalSimulated = new AtomicLong();
    private final AtomicLong totalAcknowledged = new AtomicLong();
    private final AtomicLong totalFailed = new AtomicLong();
    private final Map<String, AtomicLong> routedByProtocol = new ConcurrentHashMap<>();
    private final Map<String, PendingCommand> pendingCommands = new ConcurrentHashMap<>();
    private final Map<Integer, AtomicLong> countByPriority = new ConcurrentHashMap<>(Map.of(
            0, new AtomicLong(), 1, new AtomicLong(), 2, new AtomicLong(), 3, new AtomicLong()));

    private final ScheduledExecutorService retryScheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("cmd-retry-timer-", 0).factory());
    private final ExecutorService retryExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private volatile Long retryTimeoutOverrideMs;

    public CommandRouterServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            ConnectivityStatsQueryService statsQueryService,
            CommandPriorityPolicy priorityPolicy,
            CommandAckPublisher ackPublisher,
            ProtocolGatewayService protocolGatewayService) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.statsQueryService = statsQueryService;
        this.priorityPolicy = priorityPolicy != null ? priorityPolicy : DEFAULT_POLICY;
        this.ackPublisher = ackPublisher;
        this.protocolGatewayService = protocolGatewayService;
    }

    @PreDestroy
    public void shutdownScheduler() {
        pendingCommands.values().forEach(p -> { if (p.timeoutFuture != null) p.timeoutFuture.cancel(false); });
        pendingCommands.clear();
        retryScheduler.shutdownNow();
        retryExecutor.shutdownNow();
    }

    public void setRetryTimeoutOverrideMs(Long timeoutMs) {
        this.retryTimeoutOverrideMs = timeoutMs;
    }

    @Override
    public void routeCommand(DroneCommandEvent commandEvent) {
        if (commandEvent == null || commandEvent.commandId() == null || commandEvent.droneId() == null) {
            return;
        }
        int priority = priorityPolicy.resolvePriority(commandEvent.priority(), commandEvent.commandType());
        countByPriority.computeIfAbsent(priority, p -> new AtomicLong()).incrementAndGet();
        PriorityTierSpec prioConfig = priorityPolicy.specFor(priority);

        Optional<DeviceRegistration> regOpt = deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(commandEvent.droneId(), DeviceRegistrationStatus.REVOKED);

        if (regOpt.isPresent() && protocolGatewayService != null) {
            String deviceId = regOpt.get().getId();
            if (protocolGatewayService.isDeviceConnected(deviceId)) {
                OutboundDroneCommand outbound = new OutboundDroneCommand(
                        commandEvent.commandId(), commandEvent.droneId(), commandEvent.flightId(),
                        commandEvent.commandType(), commandEvent.parameters(), priority, prioConfig.timeoutMs());
                Optional<String> adapterOpt = protocolGatewayService.sendCommand(deviceId, outbound);
                if (adapterOpt.isPresent()) {
                    String protocol = adapterOpt.get();
                    totalRouted.incrementAndGet();
                    routedByProtocol.computeIfAbsent(protocol.toLowerCase(Locale.ROOT), k -> new AtomicLong()).incrementAndGet();
                    long timeoutMs = priorityPolicy.effectiveTimeoutMs(
                            prioConfig.timeoutMs(), protocol, commandEvent.commandType(), retryTimeoutOverrideMs);
                    PendingCommand pending = new PendingCommand(
                            commandEvent, outbound, deviceId, protocol, prioConfig.maxRetries(), timeoutMs);
                    pendingCommands.put(commandEvent.commandId(), pending);
                    publishAck(commandEvent, "SENT", 0, "Command dispatched via " + protocol);
                    scheduleTimeout(pending);
                    return;
                }
            }
        }

        totalSimulated.incrementAndGet();
        publishAck(commandEvent, "SENT", 0, "Device offline or virtual; routed to simulation fallback");
    }

    @Override
    public void handleAdapterAck(NormalizedCommandAck ack) {
        if (ack == null || ack.commandId() == null || ack.commandId().isBlank()) {
            return;
        }
        String commandId = ack.commandId().trim();
        PendingCommand pending = pendingCommands.get(commandId);
        if (pending != null && pending.timeoutFuture != null) {
            pending.timeoutFuture.cancel(false);
        }

        String status = priorityPolicy.normalizeAckStatus(ack.status());
        boolean terminal = "COMPLETED".equals(status) || "FAILED".equals(status);
        if (pending != null) {
            pending.lastUpdatedAtMs = System.currentTimeMillis();
            if (terminal) {
                pendingCommands.remove(commandId, pending);
            } else {
                pending.awaitingTerminal = true;
                scheduleTerminalExpiry(pending);
            }
        }

        if ("FAILED".equals(status)) {
            totalFailed.incrementAndGet();
        } else if ("ACKNOWLEDGED".equals(status) || "COMPLETED".equals(status)) {
            if (pending == null || pending.ackCounted.compareAndSet(false, true)) {
                totalAcknowledged.incrementAndGet();
            }
        }

        String droneId = ack.droneId() != null ? ack.droneId() : (pending != null ? pending.event.droneId() : null);
        String flightId = pending != null ? pending.event.flightId() : null;
        String commandType = pending != null ? pending.event.commandType() : null;
        int retryCount = pending != null ? pending.retryCount : 0;
        String message = ack.message() != null ? ack.message() : "Hardware ACK: " + status;
        publishAck(commandId, droneId, flightId, commandType, status, retryCount, message);
    }

    @Override
    public CommandStatsVm getCommandStats() {
        return statsQueryService.buildCommandStats(
                pendingCommands.size(), totalRouted.get(), totalSimulated.get(),
                totalAcknowledged.get(), totalFailed.get(), countByPriority, priorityPolicy);
    }

    @Override
    public ProtocolStatsVm getProtocolStats() {
        return statsQueryService.getProtocolStats(this::routedCountFor);
    }

    @Override
    public ConnectivityStatusVm getConnectivityStatus() {
        return statsQueryService.getConnectivityStatus(getCommandStats(), this::routedCountFor);
    }

    @Scheduled(fixedDelay = 60_000)
    public void pruneStalePendingCommands() {
        if (pendingCommands.isEmpty()) {
            return;
        }
        long nowMs = System.currentTimeMillis();
        int pruned = 0;
        for (PendingCommand pending : pendingCommands.values()) {
            if (!pending.awaitingTerminal) {
                continue;
            }
            long ageMs = nowMs - pending.lastUpdatedAtMs;
            boolean disconnectedExpired = protocolGatewayService != null
                    && !protocolGatewayService.isDeviceConnected(pending.deviceId)
                    && ageMs >= NON_TERMINAL_DISCONNECTED_TTL_MS;
            if ((disconnectedExpired || ageMs >= NON_TERMINAL_HARD_TTL_MS)
                    && pendingCommands.remove(pending.event.commandId(), pending)) {
                ScheduledFuture<?> f = pending.timeoutFuture;
                if (f != null) {
                    f.cancel(false);
                }
                pruned++;
            }
        }
        if (pruned > 0) {
            log.warn("Pruned {} stale non-terminal pending command(s) without terminal ACK", pruned);
        }
    }

    private long routedCountFor(String protocol) {
        return routedByProtocol.getOrDefault(protocol, new AtomicLong()).get();
    }

    private void scheduleTimeout(PendingCommand pending) {
        pending.timeoutFuture = retryScheduler.schedule(
                () -> dispatchRetryTask(() -> handleCommandTimeout(pending)),
                pending.timeoutMs, TimeUnit.MILLISECONDS);
    }

    private void scheduleTerminalExpiry(PendingCommand pending) {
        pending.timeoutFuture = retryScheduler.schedule(
                () -> dispatchRetryTask(() -> {
                    if (pending.awaitingTerminal
                            && System.currentTimeMillis() - pending.lastUpdatedAtMs >= NON_TERMINAL_HARD_TTL_MS
                            && pendingCommands.remove(pending.event.commandId(), pending)) {
                        log.warn("Evicted stale non-terminal command {} ({}) for device {} after {}ms without terminal ACK",
                                pending.event.commandId(), pending.event.commandType(),
                                pending.deviceId, NON_TERMINAL_HARD_TTL_MS);
                    }
                }),
                NON_TERMINAL_HARD_TTL_MS, TimeUnit.MILLISECONDS);
    }

    private void dispatchRetryTask(Runnable task) {
        try {
            retryExecutor.execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void handleCommandTimeout(PendingCommand pending) {
        String commandId = pending.event.commandId();
        if (pendingCommands.get(commandId) != pending) {
            return;
        }
        if (pending.retryCount < pending.maxRetries && protocolGatewayService != null) {
            pending.retryCount++;
            log.warn("Command {} ({}) timed out after {}ms, retry {}/{} via {}",
                    commandId, pending.event.commandType(), pending.timeoutMs,
                    pending.retryCount, pending.maxRetries, pending.protocol);
            if (protocolGatewayService.sendCommand(pending.deviceId, pending.outbound).isPresent()) {
                scheduleTimeout(pending);
                return;
            }
            failPending(pending, "Device disconnected during command retry (" + pending.protocol + ")");
            return;
        }
        failPending(pending, "Command timed out waiting for hardware ACK after " + pending.retryCount + " retries");
    }

    private void failPending(PendingCommand pending, String reason) {
        pendingCommands.remove(pending.event.commandId(), pending);
        totalFailed.incrementAndGet();
        publishAck(pending.event, "FAILED", pending.retryCount, reason);
    }

    private void publishAck(DroneCommandEvent cmd, String status, int retryCount, String message) {
        publishAck(cmd.commandId(), cmd.droneId(), cmd.flightId(), cmd.commandType(), status, retryCount, message);
    }

    private void publishAck(
            String commandId, String droneId, String flightId, String commandType,
            String status, int retryCount, String message) {
        if (ackPublisher != null) {
            ackPublisher.publishAck(commandId, droneId, flightId, commandType, status, retryCount, message);
        }
    }

    private static final class PendingCommand {
        final DroneCommandEvent event;
        final OutboundDroneCommand outbound;
        final String deviceId, protocol;
        final int maxRetries;
        final long timeoutMs;
        final AtomicBoolean ackCounted = new AtomicBoolean(false);
        volatile int retryCount;
        volatile boolean awaitingTerminal;
        volatile long lastUpdatedAtMs = System.currentTimeMillis();
        volatile ScheduledFuture<?> timeoutFuture;

        PendingCommand(DroneCommandEvent event, OutboundDroneCommand outbound,
                       String deviceId, String protocol, int maxRetries, long timeoutMs) {
            this.event = event; this.outbound = outbound; this.deviceId = deviceId;
            this.protocol = protocol; this.maxRetries = maxRetries; this.timeoutMs = timeoutMs;
        }
    }
}
