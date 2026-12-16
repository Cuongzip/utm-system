package com.utm.flightops.flight.infrastructure.redis;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateBatchScripts.LoadedFlight;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

final class ConformanceStateBatchBuffer {

    private record EntrySnapshot(
            Map<String, String> currentHash,
            Map<String, String> dirtyPuts,
            Map<String, String> dirtyPutIfAbsent,
            Set<String> dirtyDeletes,
            Set<String> reportedEmergencies,
            boolean emergencyAddedInBatch,
            boolean clearEmergency) {
    }

    private static final class FlightEntry {
        Map<String, String> baselineHash;
        Map<String, String> currentHash;
        Map<String, String> dirtyPuts = new LinkedHashMap<>();
        Map<String, String> dirtyPutIfAbsent = new LinkedHashMap<>();
        Set<String> dirtyDeletes = new LinkedHashSet<>();
        boolean baselineHadEmergencies;
        Set<String> baselineEmergencies;
        Set<String> reportedEmergencies;
        boolean emergencyAddedInBatch;
        boolean clearEmergency;
        boolean speculative;
        boolean speculativeEmergencyTriggered;
        EntrySnapshot snapshot;

        FlightEntry(Map<String, String> hash, Set<String> emergencies) {
            this.baselineHash = new HashMap<>(hash);
            this.currentHash = new HashMap<>(hash);
            this.baselineEmergencies = new HashSet<>(emergencies);
            this.reportedEmergencies = new HashSet<>(emergencies);
            this.baselineHadEmergencies = !emergencies.isEmpty();
        }

        boolean isDirty() {
            return !dirtyPuts.isEmpty() || !dirtyPutIfAbsent.isEmpty() || !dirtyDeletes.isEmpty() || clearEmergency;
        }

        void resetToBaseline() {
            currentHash = new HashMap<>(baselineHash);
            dirtyPuts.clear();
            dirtyPutIfAbsent.clear();
            dirtyDeletes.clear();
            reportedEmergencies = new HashSet<>(baselineEmergencies);
            emergencyAddedInBatch = false;
            clearEmergency = false;
            speculative = false;
            speculativeEmergencyTriggered = false;
            snapshot = null;
        }

        void markFlushed() {
            baselineHash = new HashMap<>(currentHash);
            baselineEmergencies = new HashSet<>(reportedEmergencies);
            baselineHadEmergencies = !baselineEmergencies.isEmpty();
            dirtyPuts.clear();
            dirtyPutIfAbsent.clear();
            dirtyDeletes.clear();
            emergencyAddedInBatch = false;
            clearEmergency = false;
        }

        Map<String, Object> toOpMap() {
            Map<String, Object> op = new LinkedHashMap<>(4);
            if (!dirtyPuts.isEmpty()) {
                op.put("p", flatten(dirtyPuts));
            }
            if (!dirtyPutIfAbsent.isEmpty()) {
                op.put("n", flatten(dirtyPutIfAbsent));
            }
            if (!dirtyDeletes.isEmpty()) {
                op.put("d", new ArrayList<>(dirtyDeletes));
            }
            if (clearEmergency) {
                op.put("c", 1);
            }
            return op;
        }

        private static List<String> flatten(Map<String, String> map) {
            List<String> flat = new ArrayList<>(map.size() * 2);
            map.forEach((k, v) -> { flat.add(k); flat.add(v); });
            return flat;
        }
    }

    private final Map<String, FlightEntry> entries = new LinkedHashMap<>();
    private final StringRedisTemplate redis;
    private final ConformanceStateCodec codec;
    private final Duration stateTtl;
    private final BiConsumer<String, ConformanceFlightState> localPut;
    private final Consumer<String> localEvict;
    private final boolean loadedFromRedis;
    private boolean flushed;

    private ConformanceStateBatchBuffer(
            List<String> flightIds, StringRedisTemplate redis, ConformanceStateCodec codec, Duration stateTtl,
            Function<String, ConformanceFlightState> localReader,
            BiConsumer<String, ConformanceFlightState> localPut, Consumer<String> localEvict) {
        this.redis = redis;
        this.codec = codec;
        this.stateTtl = stateTtl;
        this.localPut = localPut;
        this.localEvict = localEvict;
        Map<String, LoadedFlight> loaded = (redis != null && !flightIds.isEmpty())
                ? ConformanceStateBatchScripts.readBatch(redis, codec.objectMapper(), flightIds)
                : null;
        if (loaded != null) {
            loaded.forEach((id, lf) -> {
                entries.put(id, new FlightEntry(lf.hash(), lf.emergencies()));
                syncLocal(id, lf.hash(), lf.emergencies());
            });
            this.loadedFromRedis = true;
        } else {
            for (String id : flightIds) {
                ConformanceFlightState state = localReader.apply(id);
                entries.put(id, new FlightEntry(
                        codec.encodeStateFields(state),
                        state != null ? state.reportedEmergencyTypes() : Set.of()));
            }
            this.loadedFromRedis = false;
        }
    }

    static ConformanceStateSession open(
            ThreadLocal<ConformanceStateBatchBuffer> slot, Collection<String> flightIds,
            StringRedisTemplate redis, ConformanceStateCodec codec, Duration ttl,
            Function<String, ConformanceFlightState> localReader,
            BiConsumer<String, ConformanceFlightState> localPut, Consumer<String> localEvict) {
        if (flightIds == null || flightIds.isEmpty()) {
            return ConformanceStateSession.NOOP;
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>(flightIds.size());
        for (String id : flightIds) {
            if (id != null && !id.isBlank()) {
                normalized.add(id.trim());
            }
        }
        if (normalized.isEmpty()) {
            return ConformanceStateSession.NOOP;
        }
        ConformanceStateBatchBuffer existing = slot.get();
        if (existing != null && existing.entries.keySet().containsAll(normalized)) {
            return new ConformanceStateSession() {
                @Override public void beginSpeculative(String id) { existing.beginSpeculative(trim(id)); }
                @Override public void commitSpeculative(String id) { existing.commitSpeculative(trim(id)); }
                @Override public void rollbackSpeculative(String id) { existing.rollbackSpeculative(trim(id)); }
                @Override public boolean hasSpeculativeEmergency(String id) { return existing.hasSpeculativeEmergency(trim(id)); }
                @Override public void discardFlight(String id) { existing.discardFlight(trim(id)); }
                @Override public void close() {}
            };
        }
        ConformanceStateBatchBuffer buffer = new ConformanceStateBatchBuffer(
                new ArrayList<>(normalized), redis, codec, ttl, localReader, localPut, localEvict);
        slot.set(buffer);
        return new ConformanceStateSession() {
            @Override public void beginSpeculative(String id) { buffer.beginSpeculative(trim(id)); }
            @Override public void commitSpeculative(String id) { buffer.commitSpeculative(trim(id)); }
            @Override public void rollbackSpeculative(String id) { buffer.rollbackSpeculative(trim(id)); }
            @Override public boolean hasSpeculativeEmergency(String id) { return buffer.hasSpeculativeEmergency(trim(id)); }
            @Override public void discardFlight(String id) { buffer.discardFlight(trim(id)); }
            @Override public void flush() { buffer.flush(); }
            @Override public void close() {
                try { if (!buffer.flushed) buffer.flush(); }
                finally { if (existing != null) slot.set(existing); else slot.remove(); }
            }
        };
    }

    boolean containsFlight(String key) {
        return entries.containsKey(key);
    }

    ConformanceFlightState decodeFullState(String key) {
        FlightEntry e = entries.get(key);
        return e == null ? ConformanceFlightState.empty() : decode(e.currentHash, e.reportedEmergencies);
    }

    String getField(String key, String field) {
        FlightEntry e = entries.get(key);
        return e != null ? e.currentHash.get(field) : null;
    }

    void putField(String key, String field, String encodedValue) {
        FlightEntry e = entries.get(key);
        if (e == null) {
            return;
        }
        e.dirtyPutIfAbsent.remove(field);
        if (encodedValue == null) {
            e.dirtyPuts.remove(field);
            e.currentHash.remove(field);
            if (e.baselineHash.containsKey(field)) {
                e.dirtyDeletes.add(field);
            } else {
                e.dirtyDeletes.remove(field);
            }
            return;
        }
        e.currentHash.put(field, encodedValue);
        e.dirtyDeletes.remove(field);
        if (encodedValue.equals(e.baselineHash.get(field))) {
            e.dirtyPuts.remove(field);
        } else {
            e.dirtyPuts.put(field, encodedValue);
        }
    }

    void putFieldIfAbsent(String key, String field, String encodedValue) {
        FlightEntry e = entries.get(key);
        if (e == null || encodedValue == null || e.currentHash.containsKey(field)) {
            return;
        }
        e.currentHash.put(field, encodedValue);
        e.dirtyDeletes.remove(field);
        e.dirtyPuts.remove(field);
        e.dirtyPutIfAbsent.put(field, encodedValue);
    }

    boolean isEmergencyReported(String key, String type) {
        FlightEntry e = entries.get(key);
        return e != null && e.reportedEmergencies.contains(type);
    }

    boolean isSpeculative(String key) {
        FlightEntry e = entries.get(key);
        return e != null && e.speculative;
    }

    void recordSpeculativeEmergency(String key, String type) {
        FlightEntry e = entries.get(key);
        if (e != null) {
            e.reportedEmergencies.add(type);
            e.speculativeEmergencyTriggered = true;
        }
    }

    void recordConfirmedEmergency(String key, String type) {
        FlightEntry e = entries.get(key);
        if (e != null) {
            e.reportedEmergencies.add(type);
            e.emergencyAddedInBatch = true;
            e.clearEmergency = false;
        }
    }

    void clearEmergencies(String key) {
        FlightEntry e = entries.get(key);
        if (e == null) {
            return;
        }
        e.reportedEmergencies.clear();
        if (e.baselineHadEmergencies || e.emergencyAddedInBatch) {
            e.clearEmergency = true;
            e.emergencyAddedInBatch = false;
        }
    }

    void beginSpeculative(String key) {
        FlightEntry e = entries.get(key);
        if (e == null) {
            return;
        }
        e.snapshot = new EntrySnapshot(
                new HashMap<>(e.currentHash), new LinkedHashMap<>(e.dirtyPuts),
                new LinkedHashMap<>(e.dirtyPutIfAbsent), new LinkedHashSet<>(e.dirtyDeletes),
                new HashSet<>(e.reportedEmergencies), e.emergencyAddedInBatch, e.clearEmergency);
        e.speculative = true;
        e.speculativeEmergencyTriggered = false;
    }

    void commitSpeculative(String key) {
        FlightEntry e = entries.get(key);
        if (e != null) {
            e.speculative = false;
            e.speculativeEmergencyTriggered = false;
            e.snapshot = null;
        }
    }

    void rollbackSpeculative(String key) {
        FlightEntry e = entries.get(key);
        if (e == null || e.snapshot == null) {
            return;
        }
        e.currentHash = e.snapshot.currentHash();
        e.dirtyPuts = e.snapshot.dirtyPuts();
        e.dirtyPutIfAbsent = e.snapshot.dirtyPutIfAbsent();
        e.dirtyDeletes = e.snapshot.dirtyDeletes();
        e.reportedEmergencies = e.snapshot.reportedEmergencies();
        e.emergencyAddedInBatch = e.snapshot.emergencyAddedInBatch();
        e.clearEmergency = e.snapshot.clearEmergency();
        e.speculative = false;
        e.speculativeEmergencyTriggered = false;
        e.snapshot = null;
    }

    boolean hasSpeculativeEmergency(String key) {
        FlightEntry e = entries.get(key);
        return e != null && e.speculativeEmergencyTriggered;
    }

    void discardFlight(String key) {
        FlightEntry e = entries.get(key);
        if (e != null) {
            e.resetToBaseline();
        }
    }

    void flush() {
        List<String> dirtyIds = null;
        List<Map<String, Object>> opsPayload = null;
        for (Map.Entry<String, FlightEntry> entry : entries.entrySet()) {
            FlightEntry fe = entry.getValue();
            if (fe.isDirty()) {
                if (dirtyIds == null) {
                    dirtyIds = new ArrayList<>();
                    opsPayload = new ArrayList<>();
                }
                dirtyIds.add(entry.getKey());
                opsPayload.add(fe.toOpMap());
            }
        }
        if (dirtyIds == null) {
            flushed = true;
            return;
        }
        if (redis != null && loadedFromRedis) {
            ConformanceStateBatchScripts.writeBatch(redis, codec.objectMapper(), stateTtl, dirtyIds, opsPayload);
        }
        for (String id : dirtyIds) {
            FlightEntry fe = entries.get(id);
            syncLocal(id, fe.currentHash, fe.reportedEmergencies);
            fe.markFlushed();
        }
        flushed = true;
    }

    private void syncLocal(String id, Map<String, String> hash, Set<String> emergencies) {
        if (hash.isEmpty() && emergencies.isEmpty()) {
            localEvict.accept(id);
            return;
        }
        ConformanceFlightState decoded = decode(hash, emergencies);
        if (decoded.hasNoState()) {
            localEvict.accept(id);
        } else {
            localPut.accept(id, decoded);
        }
    }

    private ConformanceFlightState decode(Map<String, String> hash, Set<String> emergencies) {
        return codec.decodeState(new HashMap<>(hash), emergencies);
    }

    private static String trim(String id) {
        return id != null ? id.trim() : null;
    }
}
