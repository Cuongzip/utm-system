package com.utm.weatherais.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

@Slf4j
public class SingleFlightTtlCache<T> {

    private static final int DEFAULT_MAX_ENTRIES = 512;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private record CacheEntry<T>(T value, Instant expiresAt, Instant staleUntil) {
        boolean isFresh() {
            return Instant.now().isBefore(expiresAt);
        }

        boolean isWithinStaleWindow() {
            return Instant.now().isBefore(staleUntil);
        }
    }

    private final long ttlMillis;
    private final long failureBackoffMillis;
    private final long staleWindowMillis;
    private final int maxEntries;
    private final Map<String, CacheEntry<T>> store = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<T>> inFlight = new ConcurrentHashMap<>();

    public SingleFlightTtlCache(long ttlMillis) {
        this(ttlMillis, 15_000L, DEFAULT_MAX_ENTRIES);
    }

    public SingleFlightTtlCache(long ttlMillis, long failureBackoffMillis) {
        this(ttlMillis, failureBackoffMillis, DEFAULT_MAX_ENTRIES);
    }

    public SingleFlightTtlCache(long ttlMillis, long failureBackoffMillis, int maxEntries) {
        this.ttlMillis = Math.max(250L, ttlMillis);
        this.failureBackoffMillis = Math.max(250L, failureBackoffMillis);
        this.staleWindowMillis = Math.max(this.ttlMillis * 4L, 60_000L);
        this.maxEntries = Math.max(1, maxEntries);
    }

    public Optional<T> peekFresh(String key) {
        CacheEntry<T> existing = store.get(key);
        if (existing != null && existing.isFresh()) {
            return Optional.ofNullable(existing.value());
        }
        return Optional.empty();
    }

    public T getStaleWhileRevalidate(String key, Supplier<T> loader, Supplier<T> fallbackSupplier) {
        CacheEntry<T> existing = store.get(key);
        if (existing != null && existing.isFresh()) {
            return existing.value();
        }
        if (existing != null && existing.isWithinStaleWindow()) {
            triggerBackgroundRefresh(key, existing, loader, fallbackSupplier);
            return existing.value();
        }
        return getOrLoad(key, loader, fallbackSupplier);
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
        return executeLoad(key, existing, loader, fallbackSupplier, ownFuture);
    }

    private void triggerBackgroundRefresh(String key, CacheEntry<T> existing, Supplier<T> loader, Supplier<T> fallbackSupplier) {
        CompletableFuture<T> ownFuture = new CompletableFuture<>();
        if (inFlight.putIfAbsent(key, ownFuture) != null) {
            return;
        }
        SecurityContext ctx = SecurityContextHolder.getContext();
        VIRTUAL_EXECUTOR.execute(() -> {
            try {
                SecurityContextHolder.setContext(ctx);
                executeLoad(key, existing, loader, fallbackSupplier, ownFuture);
            } catch (Throwable ex) {
                log.debug("Background cache refresh failed for key '{}': {}", key, ex.getMessage());
            } finally {
                SecurityContextHolder.clearContext();
            }
        });
    }

    private T executeLoad(String key, CacheEntry<T> existing, Supplier<T> loader, Supplier<T> fallbackSupplier, CompletableFuture<T> ownFuture) {
        try {
            T loaded = loader.get();
            putEntry(key, loaded, ttlMillis, ttlMillis + staleWindowMillis);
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
                long staleDuration = existing != null ? failureBackoffMillis + staleWindowMillis : failureBackoffMillis;
                putEntry(key, fallback, failureBackoffMillis, staleDuration);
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

    private void putEntry(String key, T value, long durationMillis, long staleDurationMillis) {
        if (store.size() >= maxEntries) {
            store.entrySet().removeIf(entry -> !entry.getValue().isWithinStaleWindow());
            if (store.size() >= maxEntries) {
                store.entrySet().removeIf(entry -> !entry.getValue().isFresh());
            }
            if (store.size() >= maxEntries) {
                Iterator<String> it = store.keySet().iterator();
                int toRemove = store.size() - maxEntries + 1;
                while (it.hasNext() && toRemove-- > 0) {
                    it.next();
                    it.remove();
                }
            }
        }
        Instant now = Instant.now();
        store.put(key, new CacheEntry<>(value, now.plusMillis(durationMillis), now.plusMillis(Math.max(durationMillis, staleDurationMillis))));
    }
}