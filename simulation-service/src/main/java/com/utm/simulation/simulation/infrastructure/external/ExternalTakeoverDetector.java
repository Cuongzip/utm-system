package com.utm.simulation.simulation.infrastructure.external;

import com.utm.simulation.simulation.api.viewmodel.client.ConnectivityDeviceBriefVm;
import com.utm.simulation.simulation.api.viewmodel.client.TelemetryLatestVm;
import com.utm.simulation.simulation.infrastructure.client.ConnectivityClientService;
import com.utm.simulation.simulation.infrastructure.client.TelemetryClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

@Component
@Slf4j
public class ExternalTakeoverDetector {

    private static final long EXTERNAL_TELEMETRY_FRESH_SEC = 15L;
    private static final long EXTERNAL_HEARTBEAT_STALE_SEC = 30L;

    private final ConnectivityClientService connectivityClientService;
    private final TelemetryClientService telemetryClientService;
    private final Clock clock;
    private final ReentrantLock sweepLock = new ReentrantLock();
    private volatile TakeoverSweepSnapshot cachedSweep;

    public ExternalTakeoverDetector(
            ConnectivityClientService connectivityClientService,
            TelemetryClientService telemetryClientService,
            Clock clock) {
        this.connectivityClientService = connectivityClientService;
        this.telemetryClientService = telemetryClientService;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public long currentTimeMillis() {
        return clock.millis();
    }

    public boolean isExternalHardwareActive(
            String droneId,
            String flightId,
            ExecutorService parallelExecutor) {
        return isExternalHardwareActive(droneId, flightId, null, parallelExecutor);
    }

    public boolean isExternalHardwareActiveForSweep(
            String droneId,
            String flightId,
            long sweepWindowMs,
            ExecutorService parallelExecutor) {
        boolean hasDroneId = droneId != null && !droneId.isBlank();
        boolean hasFlightId = flightId != null && !flightId.isBlank();
        if (!hasDroneId && !hasFlightId) {
            return false;
        }
        if (sweepWindowMs <= 0L) {
            return isExternalHardwareActive(droneId, flightId, null, parallelExecutor);
        }
        TakeoverSweepSnapshot sweep = getOrRefreshSweep(sweepWindowMs, parallelExecutor);
        if (sweep == null) {
            return isExternalHardwareActive(droneId, flightId, null, parallelExecutor);
        }
        String cleanDroneId = hasDroneId ? droneId.trim() : null;
        String cleanFlightId = hasFlightId ? flightId.trim() : null;
        if (cleanDroneId != null && sweep.isExternalConnected(cleanDroneId)) {
            log.info("External device connection active on connectivity sweep for drone '{}' (flight='{}')",
                    cleanDroneId, cleanFlightId);
            return true;
        }
        if (cleanFlightId != null) {
            TelemetryLatestVm flightTel = sweep.latestByFlight().get(cleanFlightId);
            if (isRecentExternalTelemetry(flightTel, cleanFlightId)) {
                return true;
            }
            if (isRecentSimulationTelemetry(flightTel)) {
                return false;
            }
            return cleanDroneId != null
                    && isRecentExternalTelemetry(sweep.latestByDrone().get(cleanDroneId), cleanFlightId);
        }
        return isRecentExternalTelemetry(sweep.latestByDrone().get(cleanDroneId), cleanDroneId);
    }

    public boolean isExternalHardwareActive(
            String droneId,
            String flightId,
            Optional<TelemetryLatestVm> preloadedFlightTel,
            ExecutorService parallelExecutor) {
        boolean hasDroneId = droneId != null && !droneId.isBlank();
        boolean hasFlightId = flightId != null && !flightId.isBlank();
        boolean canCheckConnectivity = hasDroneId && connectivityClientService != null;
        boolean canCheckTelemetry = telemetryClientService != null;
        boolean canParallelize = parallelExecutor != null && !parallelExecutor.isShutdown();

        if (hasFlightId) {
            boolean connActive;
            TelemetryLatestVm flightTel;
            if (preloadedFlightTel == null && canCheckConnectivity && canCheckTelemetry && canParallelize) {
                SecurityContext callerContext = SecurityContextHolder.getContext();
                CompletableFuture<Boolean> connFuture = supplyVirtualWithContext(
                        () -> safeHasActiveExternalConnection(droneId, flightId), callerContext, parallelExecutor);
                CompletableFuture<TelemetryLatestVm> flightTelFuture = supplyVirtualWithContext(
                        () -> safeGetLatestFlightTelemetry(flightId).orElse(null), callerContext, parallelExecutor);
                connActive = Boolean.TRUE.equals(connFuture.join());
                flightTel = flightTelFuture.join();
            } else {
                connActive = safeHasActiveExternalConnection(droneId, flightId);
                if (connActive) {
                    return true;
                }
                flightTel = preloadedFlightTel != null
                        ? preloadedFlightTel.orElse(null)
                        : safeGetLatestFlightTelemetry(flightId).orElse(null);
            }
            if (connActive || isRecentExternalTelemetry(flightTel, flightId)) {
                return true;
            }
            if (isRecentSimulationTelemetry(flightTel)) {
                return false;
            }
            if (hasDroneId) {
                return isRecentExternalTelemetry(safeGetLatestDroneTelemetry(droneId).orElse(null), flightId);
            }
            return false;
        }

        if (hasDroneId) {
            if (canCheckConnectivity && canCheckTelemetry && canParallelize) {
                SecurityContext callerContext = SecurityContextHolder.getContext();
                CompletableFuture<Boolean> connFuture = supplyVirtualWithContext(
                        () -> safeHasActiveExternalConnection(droneId, null), callerContext, parallelExecutor);
                CompletableFuture<TelemetryLatestVm> droneTelFuture = supplyVirtualWithContext(
                        () -> safeGetLatestDroneTelemetry(droneId).orElse(null), callerContext, parallelExecutor);
                boolean connActive = Boolean.TRUE.equals(connFuture.join());
                TelemetryLatestVm droneTel = droneTelFuture.join();
                return connActive || isRecentExternalTelemetry(droneTel, droneId);
            }
            if (safeHasActiveExternalConnection(droneId, null)) {
                return true;
            }
            return isRecentExternalTelemetry(safeGetLatestDroneTelemetry(droneId).orElse(null), droneId);
        }
        return false;
    }

    public Optional<TelemetryLatestVm> safeGetLatestFlightTelemetry(String flightId) {
        if (flightId == null || flightId.isBlank() || telemetryClientService == null) {
            return Optional.empty();
        }
        try {
            Optional<TelemetryLatestVm> result = telemetryClientService.getLatestFlightTelemetry(flightId);
            return result != null ? result : Optional.empty();
        } catch (Exception ex) {
            log.debug("Could not fetch latest telemetry for flight '{}': {}", flightId, ex.getMessage());
            return Optional.empty();
        }
    }

    public Optional<TelemetryLatestVm> safeGetLatestDroneTelemetry(String droneId) {
        if (droneId == null || droneId.isBlank() || telemetryClientService == null) {
            return Optional.empty();
        }
        try {
            Optional<TelemetryLatestVm> result = telemetryClientService.getLatestDroneTelemetry(droneId);
            return result != null ? result : Optional.empty();
        } catch (Exception ex) {
            log.debug("Could not fetch latest telemetry for drone '{}': {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    public boolean safeHasActiveExternalConnection(String droneId, String flightId) {
        if (droneId == null || droneId.isBlank() || connectivityClientService == null) {
            return false;
        }
        String cleanDroneId = droneId.trim();
        try {
            if (connectivityClientService.hasActiveExternalConnection(cleanDroneId)) {
                log.info("External device connection active on connectivity service for drone '{}' (flight='{}')",
                        cleanDroneId, flightId);
                return true;
            }
        } catch (Exception ex) {
            log.debug("Could not check external connectivity for drone '{}': {}", cleanDroneId, ex.getMessage());
        }
        return false;
    }

    public boolean isRecentExternalTelemetry(TelemetryLatestVm tel, String flightId) {
        if (tel == null || tel.timestamp() == null || tel.source() == null || tel.source().isBlank()) {
            return false;
        }
        String src = tel.source().trim();
        if ("simulation".equalsIgnoreCase(src) || "simulator".equalsIgnoreCase(src)) {
            return false;
        }
        if (Duration.between(tel.timestamp(), ZonedDateTime.now(clock)).abs().toSeconds()
                <= EXTERNAL_TELEMETRY_FRESH_SEC) {
            log.info("Skipping simulation auto-bootstrap for flight '{}': active external telemetry detected (source='{}', timestamp={})",
                    flightId, src, tel.timestamp());
            return true;
        }
        return false;
    }

    public boolean isRecentSimulationTelemetry(TelemetryLatestVm tel) {
        if (tel == null || tel.timestamp() == null || tel.source() == null || tel.source().isBlank()) {
            return false;
        }
        String src = tel.source().trim();
        return ("simulation".equalsIgnoreCase(src) || "simulator".equalsIgnoreCase(src))
                && Duration.between(tel.timestamp(), ZonedDateTime.now(clock)).abs().toSeconds()
                        <= EXTERNAL_TELEMETRY_FRESH_SEC;
    }

    private TakeoverSweepSnapshot getOrRefreshSweep(long sweepWindowMs, ExecutorService parallelExecutor) {
        long nowMs = clock.millis();
        TakeoverSweepSnapshot current = cachedSweep;
        if (current != null && nowMs < current.expiresAtMs()) {
            return current;
        }
        sweepLock.lock();
        try {
            nowMs = clock.millis();
            current = cachedSweep;
            if (current != null && nowMs < current.expiresAtMs()) {
                return current;
            }
            Optional<List<ConnectivityDeviceBriefVm>> connOpt;
            Optional<List<TelemetryLatestVm>> telOpt;
            boolean canParallelize = parallelExecutor != null && !parallelExecutor.isShutdown()
                    && connectivityClientService != null && telemetryClientService != null;
            if (canParallelize) {
                SecurityContext callerContext = SecurityContextHolder.getContext();
                CompletableFuture<Optional<List<ConnectivityDeviceBriefVm>>> connFuture =
                        supplyVirtualWithContext(this::safeGetOnlineDevices, callerContext, parallelExecutor);
                CompletableFuture<Optional<List<TelemetryLatestVm>>> telFuture =
                        supplyVirtualWithContext(this::safeGetActiveTelemetry, callerContext, parallelExecutor);
                connOpt = connFuture.join();
                telOpt = telFuture.join();
            } else {
                connOpt = safeGetOnlineDevices();
                telOpt = safeGetActiveTelemetry();
            }
            boolean connBulkOk = connectivityClientService == null
                    || connOpt.isPresent()
                    || connectivityClientService.supportsBulkOnlineDevices();
            boolean telBulkOk = telemetryClientService == null
                    || telOpt.isPresent()
                    || telemetryClientService.supportsBulkActiveTelemetry();
            if (!connBulkOk || !telBulkOk) {
                return null;
            }
            ZonedDateTime now = ZonedDateTime.now(clock);
            Set<String> activeKeys = new HashSet<>();
            Set<String> activeIdsLower = new HashSet<>();
            for (ConnectivityDeviceBriefVm device : connOpt.orElse(List.of())) {
                if (isActiveExternalDevice(device, now)) {
                    if (device.droneId() != null && !device.droneId().isBlank()) {
                        activeKeys.add(device.droneId().trim());
                    }
                    if (device.id() != null && !device.id().isBlank()) {
                        activeKeys.add(device.id().trim());
                    }
                    if (device.deviceIdentifier() != null && !device.deviceIdentifier().isBlank()) {
                        activeIdsLower.add(device.deviceIdentifier().trim().toLowerCase(Locale.ROOT));
                    }
                }
            }
            List<TelemetryLatestVm> activeTel = telOpt.orElse(List.of());
            Map<String, TelemetryLatestVm> byFlight = HashMap.newHashMap(activeTel.size());
            Map<String, TelemetryLatestVm> byDrone = HashMap.newHashMap(activeTel.size());
            for (TelemetryLatestVm tel : activeTel) {
                if (tel == null) {
                    continue;
                }
                if (tel.flightId() != null && !tel.flightId().isBlank()) {
                    byFlight.merge(tel.flightId().trim(), tel, ExternalTakeoverDetector::pickNewer);
                }
                if (tel.droneId() != null && !tel.droneId().isBlank()) {
                    byDrone.merge(tel.droneId().trim(), tel, ExternalTakeoverDetector::pickNewer);
                }
            }
            long refreshedAt = clock.millis();
            TakeoverSweepSnapshot next = new TakeoverSweepSnapshot(
                    refreshedAt + sweepWindowMs, activeKeys, activeIdsLower, byFlight, byDrone);
            cachedSweep = next;
            return next;
        } finally {
            sweepLock.unlock();
        }
    }

    private Optional<List<ConnectivityDeviceBriefVm>> safeGetOnlineDevices() {
        if (connectivityClientService == null) {
            return Optional.of(List.of());
        }
        try {
            Optional<List<ConnectivityDeviceBriefVm>> res = connectivityClientService.getOnlineDevices();
            return res != null ? res : Optional.empty();
        } catch (Exception ex) {
            log.debug("Failed to fetch online devices snapshot: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<List<TelemetryLatestVm>> safeGetActiveTelemetry() {
        if (telemetryClientService == null) {
            return Optional.of(List.of());
        }
        try {
            Optional<List<TelemetryLatestVm>> res = telemetryClientService.getActiveTelemetry();
            return res != null ? res : Optional.empty();
        } catch (Exception ex) {
            log.debug("Failed to fetch active telemetry snapshot: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private static boolean isActiveExternalDevice(ConnectivityDeviceBriefVm device, ZonedDateTime now) {
        if (device == null
                || "revoked".equalsIgnoreCase(device.registrationStatus())
                || !"online".equalsIgnoreCase(device.connectionStatus())
                || device.socketId() == null || device.socketId().isBlank()
                || device.lastSeenAt() == null) {
            return false;
        }
        return Duration.between(device.lastSeenAt(), now).abs().toSeconds() <= EXTERNAL_HEARTBEAT_STALE_SEC;
    }

    private static TelemetryLatestVm pickNewer(TelemetryLatestVm existing, TelemetryLatestVm candidate) {
        if (existing == null || existing.timestamp() == null) {
            return candidate;
        }
        if (candidate == null || candidate.timestamp() == null) {
            return existing;
        }
        return candidate.timestamp().isAfter(existing.timestamp()) ? candidate : existing;
    }

    private record TakeoverSweepSnapshot(
            long expiresAtMs,
            Set<String> activeKeys,
            Set<String> activeIdentifiersLower,
            Map<String, TelemetryLatestVm> latestByFlight,
            Map<String, TelemetryLatestVm> latestByDrone) {
        boolean isExternalConnected(String key) {
            return activeKeys.contains(key) || activeIdentifiersLower.contains(key.toLowerCase(Locale.ROOT));
        }
    }

    private <T> CompletableFuture<T> supplyVirtualWithContext(
            Supplier<T> supplier,
            SecurityContext callerContext,
            ExecutorService executor) {
        try {
            return CompletableFuture.supplyAsync(() -> {
                SecurityContext previous = SecurityContextHolder.getContext();
                try {
                    if (callerContext != null) {
                        SecurityContextHolder.setContext(callerContext);
                    }
                    return supplier.get();
                } finally {
                    SecurityContextHolder.setContext(previous);
                }
            }, executor);
        } catch (RejectedExecutionException ex) {
            return CompletableFuture.completedFuture(supplier.get());
        }
    }
}
