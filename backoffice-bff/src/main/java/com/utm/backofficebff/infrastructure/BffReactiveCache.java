package com.utm.backofficebff.infrastructure;

import com.utm.backofficebff.infrastructure.BffUpstreamWebClient.UpstreamResult;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

@Component
public class BffReactiveCache {

    public static final int MAX_BATCH_LOOKUP_SIZE = 200;
    private static final int MAX_CATALOG_KEYS = 64;
    private static final Object ABSENT = new Object();

    private final Clock clock;
    private final long catalogTtlMs;
    private final long catalogStaleMs;
    private final long entityTtlMs;
    private final int maxEntitiesPerNamespace;

    private final ConcurrentHashMap<String, CatalogSlot> catalogSlots = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, CachedEntity>> entityNamespaces =
            new ConcurrentHashMap<>();

    public BffReactiveCache(
            Clock clock,
            @Value("${bff.cache.catalog-ttl-ms:5000}") long catalogTtlMs,
            @Value("${bff.cache.catalog-stale-ms:15000}") long catalogStaleMs,
            @Value("${bff.cache.entity-ttl-ms:15000}") long entityTtlMs,
            @Value("${bff.cache.max-entities-per-namespace:2048}") int maxEntitiesPerNamespace) {
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.catalogTtlMs = Math.max(0L, catalogTtlMs);
        this.catalogStaleMs = Math.max(this.catalogTtlMs, catalogStaleMs);
        this.entityTtlMs = Math.max(0L, entityTtlMs);
        this.maxEntitiesPerNamespace = Math.max(64, maxEntitiesPerNamespace);
    }

    public Mono<UpstreamResult<List<Map<String, Object>>>> getCatalogList(
            String key,
            Supplier<Mono<UpstreamResult<List<Map<String, Object>>>>> loader) {
        return Mono.defer(() -> {
            if (catalogTtlMs <= 0L || key == null || key.isBlank()) {
                return loader.get();
            }
            if (catalogSlots.size() >= MAX_CATALOG_KEYS && !catalogSlots.containsKey(key)) {
                return loader.get();
            }
            CatalogSlot slot = catalogSlots.computeIfAbsent(key, ignored -> new CatalogSlot());
            long now = clock.millis();
            CatalogEntry current = slot.entry.get();
            if (current != null && now < current.freshUntilMs()) {
                return Mono.just(current.result());
            }
            if (current != null && now < current.staleUntilMs()) {
                if (slot.inFlight.get() == null) {
                    startCatalogRefresh(slot, loader).subscribe(ignored -> {}, ignored -> {});
                }
                return Mono.just(current.result());
            }
            return startCatalogRefresh(slot, loader);
        });
    }

    @SuppressWarnings("unchecked")
    public <T> Mono<UpstreamResult<Map<String, T>>> getOrLoadEntities(
            String namespace,
            Collection<String> ids,
            Function<List<String>, Mono<UpstreamResult<Map<String, T>>>> batchLoader) {
        return Mono.defer(() -> {
            if (ids == null || ids.isEmpty()) {
                return Mono.just(UpstreamResult.live(Map.of()));
            }
            List<String> orderedIds = new ArrayList<>(new LinkedHashSet<>(ids));
            if (entityTtlMs <= 0L) {
                return loadChunked(orderedIds, Map.of(), null, batchLoader);
            }
            ConcurrentHashMap<String, CachedEntity> nsMap =
                    entityNamespaces.computeIfAbsent(namespace, ignored -> new ConcurrentHashMap<>());
            long now = clock.millis();
            Map<String, T> hits = new LinkedHashMap<>();
            List<String> misses = new ArrayList<>();
            for (String id : orderedIds) {
                CachedEntity cached = nsMap.get(id);
                if (cached != null && now < cached.expiresAtMs()) {
                    if (cached.value() != ABSENT) {
                        hits.put(id, (T) cached.value());
                    }
                } else {
                    if (cached != null) {
                        nsMap.remove(id, cached);
                    }
                    misses.add(id);
                }
            }
            if (misses.isEmpty()) {
                return Mono.just(UpstreamResult.live(hits));
            }
            return loadChunked(orderedIds, hits, nsMap, misses, batchLoader);
        });
    }

    public void clear() {
        catalogSlots.clear();
        entityNamespaces.clear();
    }

    private Mono<UpstreamResult<List<Map<String, Object>>>> startCatalogRefresh(
            CatalogSlot slot,
            Supplier<Mono<UpstreamResult<List<Map<String, Object>>>>> loader) {
        while (true) {
            Mono<UpstreamResult<List<Map<String, Object>>>> existing = slot.inFlight.get();
            if (existing != null) {
                return existing;
            }
            Sinks.One<UpstreamResult<List<Map<String, Object>>>> sink = Sinks.one();
            AtomicBoolean started = new AtomicBoolean(false);
            AtomicReference<Mono<UpstreamResult<List<Map<String, Object>>>>> handleRef = new AtomicReference<>();
            Mono<UpstreamResult<List<Map<String, Object>>>> shared = sink.asMono().doOnSubscribe(sub -> {
                if (started.compareAndSet(false, true)) {
                    executeCatalogLoad(slot, handleRef.get(), sink, loader);
                }
            });
            handleRef.set(shared);
            if (slot.inFlight.compareAndSet(null, shared)) {
                return shared;
            }
        }
    }

    private void executeCatalogLoad(
            CatalogSlot slot,
            Mono<UpstreamResult<List<Map<String, Object>>>> own,
            Sinks.One<UpstreamResult<List<Map<String, Object>>>> sink,
            Supplier<Mono<UpstreamResult<List<Map<String, Object>>>>> loader) {
        try {
            loader.get().subscribe(
                    res -> {
                        UpstreamResult<List<Map<String, Object>>> safe =
                                res != null ? res : UpstreamResult.live(List.of());
                        if (!safe.degraded()) {
                            long doneMs = clock.millis();
                            slot.entry.set(new CatalogEntry(safe, doneMs + catalogTtlMs, doneMs + catalogStaleMs));
                        }
                        slot.inFlight.compareAndSet(own, null);
                        sink.tryEmitValue(safe);
                    },
                    err -> {
                        slot.inFlight.compareAndSet(own, null);
                        sink.tryEmitError(err);
                    },
                    () -> {
                        slot.inFlight.compareAndSet(own, null);
                        sink.tryEmitValue(UpstreamResult.live(List.of()));
                    });
        } catch (Throwable ex) {
            slot.inFlight.compareAndSet(own, null);
            sink.tryEmitError(ex);
        }
    }

    private <T> Mono<UpstreamResult<Map<String, T>>> loadChunked(
            List<String> orderedIds,
            Map<String, T> hits,
            ConcurrentHashMap<String, CachedEntity> nsMap,
            Function<List<String>, Mono<UpstreamResult<Map<String, T>>>> batchLoader) {
        return loadChunked(orderedIds, hits, nsMap, orderedIds, batchLoader);
    }

    private <T> Mono<UpstreamResult<Map<String, T>>> loadChunked(
            List<String> orderedIds,
            Map<String, T> hits,
            ConcurrentHashMap<String, CachedEntity> nsMap,
            List<String> misses,
            Function<List<String>, Mono<UpstreamResult<Map<String, T>>>> batchLoader) {
        if (misses.size() <= MAX_BATCH_LOOKUP_SIZE) {
            return batchLoader.apply(misses)
                    .map(res -> mergeAndCache(orderedIds, hits, nsMap, List.of(new ChunkOutcome<>(misses, res))));
        }
        List<List<String>> chunks = new ArrayList<>((misses.size() + MAX_BATCH_LOOKUP_SIZE - 1) / MAX_BATCH_LOOKUP_SIZE);
        for (int i = 0; i < misses.size(); i += MAX_BATCH_LOOKUP_SIZE) {
            chunks.add(misses.subList(i, Math.min(misses.size(), i + MAX_BATCH_LOOKUP_SIZE)));
        }
        return Flux.fromIterable(chunks)
                .concatMap(chunk -> batchLoader.apply(chunk).map(res -> new ChunkOutcome<>(chunk, res)))
                .collectList()
                .map(outcomes -> mergeAndCache(orderedIds, hits, nsMap, outcomes));
    }

    private <T> UpstreamResult<Map<String, T>> mergeAndCache(
            List<String> orderedIds,
            Map<String, T> hits,
            ConcurrentHashMap<String, CachedEntity> nsMap,
            List<ChunkOutcome<T>> outcomes) {
        Map<String, T> fetched = new LinkedHashMap<>();
        String degradedSource = null;
        long now = clock.millis();
        long expiresAt = now + entityTtlMs;
        for (ChunkOutcome<T> outcome : outcomes) {
            UpstreamResult<Map<String, T>> res = outcome.result();
            if (res == null || res.degraded()) {
                if (degradedSource == null && res != null) {
                    degradedSource = res.source();
                }
                continue;
            }
            Map<String, T> values = res.value() != null ? res.value() : Map.of();
            if (nsMap != null) {
                evictIfNeeded(nsMap, outcome.ids().size(), now);
                for (String id : outcome.ids()) {
                    T val = values.get(id);
                    nsMap.put(id, new CachedEntity(val != null ? val : ABSENT, expiresAt));
                    if (val != null) {
                        fetched.put(id, val);
                    }
                }
            } else {
                fetched.putAll(values);
            }
        }
        Map<String, T> merged = new LinkedHashMap<>(hits.size() + fetched.size());
        for (String id : orderedIds) {
            T val = hits.get(id);
            if (val == null) {
                val = fetched.get(id);
            }
            if (val != null) {
                merged.put(id, val);
            }
        }
        return degradedSource != null
                ? UpstreamResult.degraded(merged, degradedSource)
                : UpstreamResult.live(merged);
    }

    private void evictIfNeeded(ConcurrentHashMap<String, CachedEntity> nsMap, int incoming, long now) {
        if (nsMap.size() + incoming <= maxEntitiesPerNamespace) {
            return;
        }
        nsMap.entrySet().removeIf(entry -> now >= entry.getValue().expiresAtMs());
        int overflow = (nsMap.size() + incoming) - maxEntitiesPerNamespace;
        if (overflow <= 0) {
            return;
        }
        Iterator<String> keys = nsMap.keySet().iterator();
        while (overflow > 0 && keys.hasNext()) {
            keys.next();
            keys.remove();
            overflow--;
        }
    }

    private record CatalogEntry(
            UpstreamResult<List<Map<String, Object>>> result,
            long freshUntilMs,
            long staleUntilMs) {
    }

    private static final class CatalogSlot {
        final AtomicReference<CatalogEntry> entry = new AtomicReference<>();
        final AtomicReference<Mono<UpstreamResult<List<Map<String, Object>>>>> inFlight = new AtomicReference<>();
    }

    private record CachedEntity(Object value, long expiresAtMs) {
    }

    private record ChunkOutcome<T>(List<String> ids, UpstreamResult<Map<String, T>> result) {
    }
}
