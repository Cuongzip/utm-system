package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.api.viewmodel.stats.CommandPriorityConfigVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.CommandStatsVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ConnectedDeviceBriefVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ConnectivityStatusVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ProtocolAdapterStatsVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.stats.ProtocolStatsVm;
import com.utm.telemetrygw.connectivity.application.port.ProtocolAdapter;
import com.utm.telemetrygw.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy;
import com.utm.telemetrygw.connectivity.domain.policy.CommandPriorityPolicy.PriorityTierSpec;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.ToLongFunction;

@Component
public class ConnectivityStatsQueryService {

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final AdaptiveRateService adaptiveRateService;
    private final ProtocolGatewayService protocolGatewayService;

    public ConnectivityStatsQueryService(
            DeviceRegistrationRepository deviceRegistrationRepository,
            AdaptiveRateService adaptiveRateService,
            ProtocolGatewayService protocolGatewayService) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.adaptiveRateService = adaptiveRateService;
        this.protocolGatewayService = protocolGatewayService;
    }

    public CommandStatsVm buildCommandStats(
            int pendingCount,
            long totalRouted,
            long totalSimulated,
            long totalAcknowledged,
            long totalFailed,
            Map<Integer, AtomicLong> countByPriority,
            CommandPriorityPolicy priorityPolicy) {
        Map<Integer, Long> byPrio = new LinkedHashMap<>();
        Map<Integer, CommandPriorityConfigVm> priorityConfigVms = new LinkedHashMap<>();
        for (int p = 0; p <= 3; p++) {
            byPrio.put(p, countByPriority.getOrDefault(p, new AtomicLong()).get());
            PriorityTierSpec spec = priorityPolicy.specFor(p);
            priorityConfigVms.put(p, new CommandPriorityConfigVm(
                    spec.priority(), spec.timeoutMs(), spec.maxRetries(), spec.commands()));
        }
        return new CommandStatsVm(
                pendingCount, totalRouted, totalSimulated, totalAcknowledged, totalFailed, byPrio, priorityConfigVms);
    }

    public ProtocolStatsVm getProtocolStats(ToLongFunction<String> routedCountByProtocol) {
        List<DeviceRegistration> active = deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED);
        return buildProtocolStats(active, routedCountByProtocol);
    }

    public ConnectivityStatusVm getConnectivityStatus(
            CommandStatsVm commandStats,
            ToLongFunction<String> routedCountByProtocol) {
        List<DeviceRegistration> active = deviceRegistrationRepository
                .findByRegistrationStatusNot(DeviceRegistrationStatus.REVOKED);
        ProtocolStatsVm protoStats = buildProtocolStats(active, routedCountByProtocol);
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
                commandStats);
    }

    private ProtocolStatsVm buildProtocolStats(
            List<DeviceRegistration> active,
            ToLongFunction<String> routedCountByProtocol) {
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
                        liveSession != null ? liveSession.lastSeenAt() : dev.getLastSeenAt()));
            }
        }

        Map<String, ProtocolAdapter> liveAdapters = protocolGatewayService != null
                ? protocolGatewayService.getAdaptersByName()
                : Map.of();

        List<ProtocolAdapterStatsVm> adapters = counts.entrySet().stream()
                .map(e -> {
                    String proto = e.getKey();
                    ProtocolAdapter liveAdapter = liveAdapters.get(proto);
                    String status = liveAdapter != null ? (liveAdapter.isEnabled() ? "ACTIVE" : "DISABLED") : "ACTIVE";
                    long cmdCount = routedCountByProtocol.applyAsLong(proto);
                    long telemetryCount = protocolGatewayService != null
                            ? protocolGatewayService.getTelemetryCountForProtocol(proto)
                            : 0L;
                    long adapterCount = liveAdapter != null ? liveAdapter.getMessagesRoutedCount() : 0L;
                    return new ProtocolAdapterStatsVm(
                            proto, status, e.getValue()[0], e.getValue()[1],
                            Math.max(adapterCount, telemetryCount) + cmdCount);
                })
                .toList();

        return new ProtocolStatsVm(adapters, new ArrayList<>(connectedByDeviceId.values()));
    }

    private static String resolveAdapterName(DeviceRegistration dev) {
        if (dev.getSupportedProtocols() != null && !dev.getSupportedProtocols().isEmpty()) {
            return dev.getSupportedProtocols().getFirst().toLowerCase(Locale.ROOT);
        }
        return "websocket";
    }
}
