package com.utm.weatherais.service;

import lombok.extern.slf4j.Slf4j;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@Slf4j
public class SingleFlightTtlCache<T> {

    private record CacheEntry<T>(T value, Instant expiresAt) {
        boolean isFresh() {
            return Instant.now().isBefore(expiresAt);
        }
    }

    private final long ttlMillis;
    private final long failureBackoffMillis;
    private final Map<String, CacheEntry<T>> store = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<T>> inFlight = new ConcurrentHashMap<>();

    public SingleFlightTtlCache(long ttlMillis) {
        this(ttlMillis, Math.max(ttlMillis, 15_000L));
    }

    public SingleFlightTtlCache(long ttlMillis, long failureBackoffMillis) {
        this.ttlMillis = Math.max(250L, ttlMillis);
        this.failureBackoffMillis = Math.max(this.ttlMillis, failureBackoffMillis);
    }

    public T getOrLoad(String key, Supplier<T> loader, Supplier<T> fallbackSupplier) {
        CacheEntry<T> existing = store.get(key);
        if (existing != null && existing.isFresh()) {
            return existing.value();
        }

        CompletableFuture<T> ownFuture = new CompletableFuture<>();
        CompletableFuture<T> running = inFlight.putIfAbsent(key, ownFuture);
        if (running != null) {
            return running.join();
        }

        try {
            T loaded = loader.get();
            store.put(key, new CacheEntry<>(loaded, Instant.now().plusMillis(ttlMillis)));
            ownFuture.complete(loaded);
            return loaded;
        } catch (Throwable ex) {
            log.warn("Cache loader failed for key '{}': {}", key, ex.getMessage());
            if (ex instanceof Error && !(ex instanceof LinkageError)) {
                ownFuture.completeExceptionally(ex);
                throw ex;
            }
            try {
                T fallback = existing != null ? existing.value() : fallbackSupplier.get();
                store.put(key, new CacheEntry<>(fallback, Instant.now().plusMillis(failureBackoffMillis)));
                ownFuture.complete(fallback);
                return fallback;
            } catch (Throwable fallbackEx) {
                ownFuture.completeExceptionally(fallbackEx);
                throw fallbackEx;
            }
        } finally {
            if (!ownFuture.isDone()) {
                ownFuture.completeExceptionally(new IllegalStateException("Cache loader terminated abnormally for key " + key));
            }
            inFlight.remove(key, ownFuture);
        }
    }
}
