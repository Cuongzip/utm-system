package com.utm.simulation.simulation.infrastructure.external;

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
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

@Component
@Slf4j
public class ExternalTakeoverDetector {

    private static final long EXTERNAL_TELEMETRY_FRESH_SEC = 15L;

    private final ConnectivityClientService connectivityClientService;
    private final TelemetryClientService telemetryClientService;
    private final Clock clock;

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
