package com.utm.flightops.fleet.infrastructure.concurrency;

import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;

@Component
public class FleetAsyncExecutor {

    private static final int MAX_CONCURRENT_TELEMETRY_LOOKUPS = 8;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private final FleetInteropClientService interopClient;

    public FleetAsyncExecutor(FleetInteropClientService interopClient) {
        this.interopClient = interopClient;
    }

    public <T> CompletableFuture<T> supplyAsync(Supplier<T> supplier) {
        SecurityContext ctx = SecurityContextHolder.getContext();
        return CompletableFuture.supplyAsync(() -> {
            try {
                SecurityContextHolder.setContext(ctx);
                return supplier.get();
            } finally {
                SecurityContextHolder.clearContext();
            }
        }, VIRTUAL_EXECUTOR);
    }

    public <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) {
                throw re;
            }
            if (ex.getCause() instanceof Error err) {
                throw err;
            }
            throw ex;
        }
    }

    public void prefetchBatteryLevels(
            List<String> droneIds,
            Map<String, Double> activeBatteries,
            Map<String, Optional<Double>> cache) {
        List<String> missing = droneIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .distinct()
                .filter(id -> (activeBatteries == null || activeBatteries.get(id) == null) && !cache.containsKey(id))
                .toList();
        if (missing.isEmpty()) {
            return;
        }
        if (missing.size() == 1) {
            String singleId = missing.getFirst();
            Optional<Double> val = interopClient.getLatestBatteryLevel(singleId);
            cache.put(singleId, val != null ? val : Optional.empty());
            return;
        }
        Semaphore limiter = new Semaphore(MAX_CONCURRENT_TELEMETRY_LOOKUPS);
        List<Map.Entry<String, CompletableFuture<Optional<Double>>>> futures = missing.stream()
                .map(id -> Map.entry(id, supplyAsync(() -> {
                    limiter.acquireUninterruptibly();
                    try {
                        Optional<Double> val = interopClient.getLatestBatteryLevel(id);
                        return val != null ? val : Optional.<Double>empty();
                    } finally {
                        limiter.release();
                    }
                })))
                .toList();
        for (var entry : futures) {
            cache.put(entry.getKey(), joinUnchecked(entry.getValue()));
        }
    }
}
