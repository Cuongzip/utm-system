package com.utm.connectivity.service;

import com.utm.commonlibrary.kafka.event.DroneCommandAckEvent;
import com.utm.commonlibrary.kafka.event.DroneCommandEvent;
import com.utm.connectivity.model.DeviceRegistration;
import com.utm.connectivity.model.enumeration.DeviceConnectionStatus;
import com.utm.connectivity.model.enumeration.DeviceRegistrationStatus;
import com.utm.connectivity.protocol.ProtocolAdapter;
import com.utm.connectivity.protocol.ProtocolGatewayService;
import com.utm.connectivity.protocol.model.ConnectedAdapterSession;
import com.utm.connectivity.protocol.model.NormalizedCommandAck;
import com.utm.connectivity.protocol.model.OutboundDroneCommand;
import com.utm.connectivity.repository.DeviceRegistrationRepository;
import com.utm.connectivity.viewmodel.stats.CommandPriorityConfigVm;
import com.utm.connectivity.viewmodel.stats.CommandStatsVm;
import com.utm.connectivity.viewmodel.stats.ConnectedDeviceBriefVm;
import com.utm.connectivity.viewmodel.stats.ConnectivityStatusVm;
import com.utm.connectivity.viewmodel.stats.ProtocolAdapterStatsVm;
import com.utm.connectivity.viewmodel.stats.ProtocolStatsVm;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    private static final Map<Integer, CommandPriorityConfigVm> PRIORITY_CONFIGS = Map.of(
            0, new CommandPriorityConfigVm(0, 500, 3, List.of("emergency_stop", "land_now")),
            1, new CommandPriorityConfigVm(1, 1000, 2, List.of("rtl", "hover", "pause")),
            2, new CommandPriorityConfigVm(2, 2000, 2, List.of("takeoff", "land", "goto", "set_altitude", "resume")),
            3, new CommandPriorityConfigVm(3, 5000, 1, List.of("update_mission", "set_home", "configure"))
    );
    private static final Set<String> MAVLINK_MISSION_COMMANDS = Set.of(
            "rtl", "rth", "goto", "set_altitude", "climb", "descend", "resume", "update_mission");
    private static final long MAVLINK_MISSION_MIN_TIMEOUT_MS = 5000L;
    private static final long NON_TERMINAL_HARD_TTL_MS = TimeUnit.MINUTES.toMillis(10);
    private static final long NON_TERMINAL_DISCONNECTED_TTL_MS = TimeUnit.MINUTES.toMillis(1);

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final AdaptiveRateService adaptiveRateService;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ProtocolGatewayService protocolGatewayService;
    private final String commandAcksTopic;

    private final AtomicLong totalRouted = new AtomicLong();
    private final AtomicLong totalSimulated = new AtomicLong();
    private final AtomicLong totalAcknowledged = new AtomicLong();
    private final AtomicLong totalFailed = new AtomicLong();
    private final Map<String, AtomicLong> routedByProtocol = new ConcurrentHashMap<>();
    private final Map<String, PendingCommand> pendingCommands = new ConcurrentHashMap<>();
    private final Map<Integer, AtomicLong> countByPriority = new ConcurrentHashMap<>(Map.of(
            0, new AtomicLong(),
            1, new AtomicLong(),
            2, new AtomicLong(),
            3, new AtomicLong()
    ));

    private final ScheduledExecutorService retryScheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("cmd-retry-timer-", 0).factory());
    private final ExecutorService retryExecutor = Executors.newVirtualThreadPerTaskExecutor();
    private volatile Long retryTimeoutOverrideMs;

    public CommandRouterServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            AdaptiveRateService adaptiveRateService,
            KafkaTemplate<String, Object> kafkaTemplate,
            String commandAcksTopic) {
        this(deviceRegistrationRepository, adaptiveRateService, kafkaTemplate, null, commandAcksTopic);
    }

    @Autowired
    public CommandRouterServiceImpl(
            DeviceRegistrationRepository deviceRegistrationRepository,
            AdaptiveRateService adaptiveRateService,
            @Autowired(required = false) KafkaTemplate<String, Object> kafkaTemplate,
            @Autowired(required = false) ProtocolGatewayService protocolGatewayService,
            @Value("${utm.kafka.topic.drone-command-acks:utm.drone.command.acks}") String commandAcksTopic) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.adaptiveRateService = adaptiveRateService;
        this.kafkaTemplate = kafkaTemplate;
        this.protocolGatewayService = protocolGatewayService;
        this.commandAcksTopic = commandAcksTopic;
    }

    @PreDestroy
    public void shutdownScheduler() {
        for (PendingCommand pending : pendingCommands.values()) {
            if (pending.timeoutFuture != null) {
                pending.timeoutFuture.cancel(false);
            }
        }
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
        int priority = resolvePriority(commandEvent.priority(), commandEvent.commandType());
        countByPriority.computeIfAbsent(priority, p -> new AtomicLong()).incrementAndGet();
        CommandPriorityConfigVm prioConfig = PRIORITY_CONFIGS.getOrDefault(priority, PRIORITY_CONFIGS.get(2));

        Optional<DeviceRegistration> regOpt = deviceRegistrationRepository
                .findByDroneIdAndRegistrationStatusNot(commandEvent.droneId(), DeviceRegistrationStatus.REVOKED);

        if (regOpt.isPresent() && protocolGatewayService != null) {
            String deviceId = regOpt.get().getId();
            if (protocolGatewayService.isDeviceConnected(deviceId)) {
                OutboundDroneCommand outbound = new OutboundDroneCommand(
                        commandEvent.commandId(),
                        commandEvent.droneId(),
                        commandEvent.flightId(),
                        commandEvent.commandType(),
                        commandEvent.parameters(),
                        priority,
                        prioConfig.timeoutMs()
                );
                Optional<String> adapterOpt = protocolGatewayService.sendCommand(deviceId, outbound);
                if (adapterOpt.isPresent()) {
                    String protocol = adapterOpt.get();
                    totalRouted.incrementAndGet();
                    routedByProtocol.computeIfAbsent(protocol.toLowerCase(Locale.ROOT), k -> new AtomicLong())
                            .incrementAndGet();

                    long timeoutMs = effectiveTimeoutMs(
                            prioConfig.timeoutMs(), protocol, commandEvent.commandType());
                    PendingCommand pending = new PendingCommand(
                            commandEvent,
                            outbound,
                            deviceId,
                            protocol,
                            prioConfig.maxRetries(),
                            timeoutMs
                    );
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

        String status = normalizeAckStatus(ack.status());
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
        Map<Integer, Long> byPrio = new LinkedHashMap<>();
        for (int p = 0; p <= 3; p++) {
            byPrio.put(p, countByPriority.getOrDefault(p, new AtomicLong()).get());
        }
        return new CommandStatsVm(
                pendingCommands.size(),
                totalRouted.get(),
                totalSimulated.get(),
                totalAcknowledged.get(),
                totalFailed.get(),
                byPrio,
                PRIORITY_CONFIGS
        );
    }

    @Override
    public ProtocolStatsVm getProtocolStats() {
        List<DeviceRegistration> active = deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED);
        return buildProtocolStats(active);
    }

    private ProtocolStatsVm buildProtocolStats(List<DeviceRegistration> active) {
        Map<String, long[]> counts = new LinkedHashMap<>();
        for (String p : List.of("mavlink", "websocket", "dji_sdk", "rest_api", "custom_api")) {
            counts.put(p, new long[]{0L, 0L});
        }

        Map<String, ConnectedDeviceBriefVm> connectedByDeviceId = new LinkedHashMap<>();
        Map<String, ConnectedAdapterSession> liveSessionByDevice = new LinkedHashMap<>();

        if (protocolGatewayService != null) {
            for (ConnectedAdapterSession session : protocolGatewayService.getAllConnectedSessions()) {
                liveSessionByDevice.put(session.deviceId(), session);
            }
        }

        for (DeviceRegistration dev : active) {
            ConnectedAdapterSession liveSession = liveSessionByDevice.get(dev.getId());
            String liveProto = liveSession != null && liveSession.protocol() != null
                    ? liveSession.protocol().toLowerCase(Locale.ROOT)
                    : null;
            String proto = liveProto != null ? liveProto : resolveAdapterName(dev);
            long[] bucket = counts.computeIfAbsent(proto, k -> new long[]{0L, 0L});
            bucket[1]++;
            boolean isOnline = liveSession != null || dev.getConnectionStatus() == DeviceConnectionStatus.ONLINE;
            if (isOnline) {
                bucket[0]++;
                connectedByDeviceId.put(dev.getId(), new ConnectedDeviceBriefVm(
                        dev.getId(),
                        dev.getDeviceIdentifier(),
                        dev.getDeviceType(),
                        dev.getDroneId(),
                        dev.getHubId(),
                        dev.getSupportedProtocols(),
                        liveSession != null ? liveSession.endpoint() : dev.getSocketId(),
                        liveSession != null ? liveSession.lastSeenAt() : dev.getLastSeenAt()
                ));
            }
        }

        Map<String, ProtocolAdapter> liveAdapters = protocolGatewayService != null
                ? protocolGatewayService.getAdaptersByName()
                : Map.of();

        List<ProtocolAdapterStatsVm> adapters = counts.entrySet().stream()
                .map(e -> {
                    String proto = e.getKey();
                    ProtocolAdapter liveAdapter = liveAdapters.get(proto);
                    String status = resolveAdapterStatus(liveAdapter);
                    long routedCount = resolveAdapterMessageCount(proto, liveAdapter);
                    return new ProtocolAdapterStatsVm(
                            proto,
                            status,
                            e.getValue()[0],
                            e.getValue()[1],
                            routedCount);
                })
                .toList();

        return new ProtocolStatsVm(adapters, new ArrayList<>(connectedByDeviceId.values()));
    }

    @Override
    public ConnectivityStatusVm getConnectivityStatus() {
        List<DeviceRegistration> active = deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED);
        ProtocolStatsVm protoStats = buildProtocolStats(active);
        long online = protoStats.connectedDevices().size();
        long totalRegistered = protoStats.adapters().stream()
                .mapToLong(ProtocolAdapterStatsVm::registeredDevices)
                .sum();
        return new ConnectivityStatusVm(
                "OPERATIONAL",
                online,
                totalRegistered,
                protoStats.adapters(),
                adaptiveRateService.getTelemetryStats(active),
                getCommandStats()
        );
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
            if (disconnectedExpired || ageMs >= NON_TERMINAL_HARD_TTL_MS) {
                if (pendingCommands.remove(pending.event.commandId(), pending)) {
                    ScheduledFuture<?> f = pending.timeoutFuture;
                    if (f != null) {
                        f.cancel(false);
                    }
                    pruned++;
                }
            }
        }
        if (pruned > 0) {
            log.warn("Pruned {} stale non-terminal pending command(s) without terminal ACK", pruned);
        }
    }

    private void scheduleTimeout(PendingCommand pending) {
        pending.timeoutFuture = retryScheduler.schedule(
                () -> dispatchRetryTask(() -> handleCommandTimeout(pending)),
                pending.timeoutMs,
                TimeUnit.MILLISECONDS);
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
                NON_TERMINAL_HARD_TTL_MS,
                TimeUnit.MILLISECONDS);
    }

    private void dispatchRetryTask(Runnable task) {
        try {
            retryExecutor.execute(task);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void handleCommandTimeout(PendingCommand pending) {
        String commandId = pending.event.commandId();
        PendingCommand current = pendingCommands.get(commandId);
        if (current != pending) {
            return;
        }

        if (pending.retryCount < pending.maxRetries && protocolGatewayService != null) {
            pending.retryCount++;
            log.warn("Command {} ({}) timed out after {}ms, retry {}/{} via {}",
                    commandId, pending.event.commandType(), pending.timeoutMs,
                    pending.retryCount, pending.maxRetries, pending.protocol);

            Optional<String> resent = protocolGatewayService.sendCommand(pending.deviceId, pending.outbound);
            if (resent.isPresent()) {
                scheduleTimeout(pending);
                return;
            }
            pendingCommands.remove(commandId, pending);
            totalFailed.incrementAndGet();
            publishAck(pending.event, "FAILED", pending.retryCount,
                    "Device disconnected during command retry (" + pending.protocol + ")");
            return;
        }

        pendingCommands.remove(commandId, pending);
        totalFailed.incrementAndGet();
        publishAck(pending.event, "FAILED", pending.retryCount,
                "Command timed out waiting for hardware ACK after " + pending.retryCount + " retries");
    }

    private long effectiveTimeoutMs(int configuredTimeoutMs, String protocol, String commandType) {
        Long override = this.retryTimeoutOverrideMs;
        if (override != null && override > 0) {
            return override;
        }
        if ("mavlink".equalsIgnoreCase(protocol)
                && commandType != null
                && MAVLINK_MISSION_COMMANDS.contains(commandType.trim().toLowerCase(Locale.ROOT))) {
            return Math.max(configuredTimeoutMs, MAVLINK_MISSION_MIN_TIMEOUT_MS);
        }
        return configuredTimeoutMs;
    }

    private String resolveAdapterStatus(ProtocolAdapter liveAdapter) {
        if (liveAdapter != null) {
            return liveAdapter.isEnabled() ? "ACTIVE" : "DISABLED";
        }
        return "ACTIVE";
    }

    private long resolveAdapterMessageCount(String proto, ProtocolAdapter liveAdapter) {
        long cmdCount = routedByProtocol.getOrDefault(proto, new AtomicLong()).get();
        long telemetryCount = protocolGatewayService != null
                ? protocolGatewayService.getTelemetryCountForProtocol(proto)
                : 0L;
        long adapterCount = liveAdapter != null ? liveAdapter.getMessagesRoutedCount() : 0L;
        return Math.max(adapterCount, telemetryCount) + cmdCount;
    }

    private void publishAck(DroneCommandEvent cmd, String status, int retryCount, String message) {
        publishAck(cmd.commandId(), cmd.droneId(), cmd.flightId(), cmd.commandType(), status, retryCount, message);
    }

    private void publishAck(
            String commandId,
            String droneId,
            String flightId,
            String commandType,
            String status,
            int retryCount,
            String message) {
        if (kafkaTemplate == null || commandId == null || droneId == null) {
            return;
        }
        try {
            DroneCommandAckEvent ack = new DroneCommandAckEvent(
                    commandId,
                    droneId,
                    flightId,
                    commandType,
                    status,
                    retryCount,
                    message,
                    ZonedDateTime.now(ZoneOffset.UTC)
            );
            var future = kafkaTemplate.send(commandAcksTopic, droneId, ack);
            if (future != null) {
                future.whenComplete((res, ex) -> {
                    if (ex != null) {
                        log.error("Async Kafka send failed for DroneCommandAckEvent {} (topic={}): {}",
                                commandId, commandAcksTopic, ex.getMessage());
                    }
                });
            }
        } catch (Exception ex) {
            log.warn("Failed to publish DroneCommandAckEvent for command {}: {}", commandId, ex.getMessage());
        }
    }

    private static String normalizeAckStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "ACKNOWLEDGED";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "RECEIVED", "ACKNOWLEDGED" -> "ACKNOWLEDGED";
            case "EXECUTING", "IN_PROGRESS" -> "EXECUTING";
            case "COMPLETED" -> "COMPLETED";
            case "FAILED" -> "FAILED";
            default -> raw.trim().toUpperCase(Locale.ROOT);
        };
    }

    public static int resolvePriority(Integer explicitPriority, String commandType) {
        if (explicitPriority != null && explicitPriority >= 0 && explicitPriority <= 3) {
            return explicitPriority;
        }
        if (commandType == null) {
            return 2;
        }
        String normalized = commandType.trim().toLowerCase(Locale.ROOT);
        for (var entry : PRIORITY_CONFIGS.entrySet()) {
            if (entry.getValue().commands().contains(normalized)) {
                return entry.getKey();
            }
        }
        return 2;
    }

    private static String resolveAdapterName(DeviceRegistration dev) {
        if (dev.getSupportedProtocols() != null && !dev.getSupportedProtocols().isEmpty()) {
            return dev.getSupportedProtocols().getFirst().toLowerCase(Locale.ROOT);
        }
        return "websocket";
    }

    private static final class PendingCommand {
        final DroneCommandEvent event;
        final OutboundDroneCommand outbound;
        final String deviceId;
        final String protocol;
        final int maxRetries;
        final long timeoutMs;
        final AtomicBoolean ackCounted = new AtomicBoolean(false);
        volatile int retryCount = 0;
        volatile boolean awaitingTerminal = false;
        volatile long lastUpdatedAtMs = System.currentTimeMillis();
        volatile ScheduledFuture<?> timeoutFuture;

        PendingCommand(
                DroneCommandEvent event,
                OutboundDroneCommand outbound,
                String deviceId,
                String protocol,
                int maxRetries,
                long timeoutMs) {
            this.event = event;
            this.outbound = outbound;
            this.deviceId = deviceId;
            this.protocol = protocol;
            this.maxRetries = maxRetries;
            this.timeoutMs = timeoutMs;
        }
    }
}
