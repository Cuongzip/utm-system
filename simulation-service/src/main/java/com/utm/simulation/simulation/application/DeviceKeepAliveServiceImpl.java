package com.utm.simulation.simulation.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.simulation.simulation.infrastructure.client.ConnectivityClientService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

@Service
@Slf4j
public class DeviceKeepAliveServiceImpl implements DeviceKeepAliveService {

    private static final long CYCLE_TIMEOUT_SECONDS = 8L;
    private static final long MAX_STAGGER_MS = 2_000L;
    private static final long PER_DEVICE_STAGGER_MS = 50L;

    private final ConnectivityClientService connectivityClientService;
    private final Set<String> activeDeviceIds = ConcurrentHashMap.newKeySet();
    private final Set<String> inFlightDeviceIds = ConcurrentHashMap.newKeySet();

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon(true).name("sim-device-keepalive-timer-", 0).factory());
    private final ExecutorService heartbeatExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public DeviceKeepAliveServiceImpl(ConnectivityClientService connectivityClientService) {
        this.connectivityClientService = connectivityClientService;
    }

    @PostConstruct
    public void init() {
        scheduler.scheduleAtFixedRate(this::dispatchKeepAliveCycle, 10, 10, TimeUnit.SECONDS);
    }

    private void dispatchKeepAliveCycle() {
        try {
            heartbeatExecutor.execute(this::tickKeepAlive);
        } catch (RejectedExecutionException ignored) {
        }
    }

    private void tickKeepAlive() {
        List<String> deviceIds = List.copyOf(activeDeviceIds);
        if (deviceIds.isEmpty()) {
            return;
        }
        long maxJitterMs = deviceIds.size() > 1
                ? Math.min(MAX_STAGGER_MS, deviceIds.size() * PER_DEVICE_STAGGER_MS)
                : 0L;
        List<CompletableFuture<Void>> futures = new ArrayList<>(deviceIds.size());
        for (String id : deviceIds) {
            if (!inFlightDeviceIds.add(id)) {
                log.debug("Skipping keepalive heartbeat for device '{}': previous request still in flight", id);
                continue;
            }
            long delayMs = maxJitterMs > 0 ? ThreadLocalRandom.current().nextLong(maxJitterMs + 1) : 0L;
            try {
                futures.add(CompletableFuture.runAsync(() -> {
                    try {
                        if (delayMs > 0) {
                            Thread.sleep(delayMs);
                        }
                        if (!activeDeviceIds.contains(id)) {
                            return;
                        }
                        connectivityClientService.sendHeartbeat(id);
                    } catch (NotFoundException ex) {
                        log.warn(
                                "Device '{}' not found in connectivity service during keepalive tick. Removing from active simulation.",
                                id);
                        activeDeviceIds.remove(id);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                    } catch (Exception ex) {
                        log.warn("Error sending periodic heartbeat for device '{}': {}", id, ex.getMessage());
                    } finally {
                        inFlightDeviceIds.remove(id);
                    }
                }, heartbeatExecutor));
            } catch (RejectedExecutionException ex) {
                inFlightDeviceIds.remove(id);
            }
        }
        if (!futures.isEmpty()) {
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                    .orTimeout(CYCLE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .exceptionally(ex -> {
                        log.warn("Device keepalive cycle exceeded {}s with {} device(s) still in flight",
                                CYCLE_TIMEOUT_SECONDS, inFlightDeviceIds.size());
                        return null;
                    })
                    .join();
        }
    }

    @Override
    public void powerOn(String id) {
        if (id == null || id.isBlank()) {
            throw new BadRequestException(MessageCode.DEVICE_REGISTRATION_NOT_FOUND, "id", "blank");
        }
        String cleanId = id.trim();
        boolean ok = connectivityClientService.sendHeartbeat(cleanId);
        if (!ok) {
            throw new BadRequestException(MessageCode.DEVICE_HEARTBEAT_FAILED, "id", cleanId);
        }
        activeDeviceIds.add(cleanId);
        log.info("Device '{}' powered ON in simulation. Periodic keepalive pulse activated.", cleanId);
    }

    @Override
    public void powerOff(String id) {
        if (id == null || id.isBlank()) {
            throw new BadRequestException(MessageCode.DEVICE_REGISTRATION_NOT_FOUND, "id", "blank");
        }
        String cleanId = id.trim();
        activeDeviceIds.remove(cleanId);
        connectivityClientService.disconnectDevice(cleanId);
        log.info("Device '{}' powered OFF in simulation. Periodic keepalive pulse deactivated.", cleanId);
    }

    @PreDestroy
    public void destroy() {
        shutdownExecutor(scheduler);
        shutdownExecutor(heartbeatExecutor);
    }

    private void shutdownExecutor(ExecutorService executor) {
        try {
            executor.shutdown();
            if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
