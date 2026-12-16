package com.utm.telemetrygw.connectivity.application;

import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityDeviceEventPublisher;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.DeviceRegistrationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Slf4j
final class DevicePresenceBatcher {

    static final int PRESENCE_BATCH_SIZE = 100;
    private static final int PRESENCE_CHUNK_SIZE = 500;
    private static final long PRESENCE_FLUSH_INTERVAL_MS = 1_000L;
    private static final long ONLINE_REVERIFY_INTERVAL_MS = 60_000L;
    private static final Consumer<String> NO_OP_CALLBACK = id -> {
    };

    private final DeviceRegistrationRepository deviceRegistrationRepository;
    private final ConnectivityDeviceEventPublisher deviceEventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final BiConsumer<String, TelemetryMode> modeConsumer;

    private final ConcurrentHashMap<String, Consumer<String>> pendingTouches = new ConcurrentHashMap<>();
    private final Set<String> pendingUnverified = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Instant> knownOnlineAt = new ConcurrentHashMap<>();
    private final AtomicLong lastFlushMs = new AtomicLong(System.currentTimeMillis());
    private final ReentrantLock flushLock = new ReentrantLock();

    DevicePresenceBatcher(
            DeviceRegistrationRepository deviceRegistrationRepository,
            ConnectivityDeviceEventPublisher deviceEventPublisher,
            TransactionTemplate transactionTemplate,
            BiConsumer<String, TelemetryMode> modeConsumer) {
        this.deviceRegistrationRepository = deviceRegistrationRepository;
        this.deviceEventPublisher = deviceEventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.modeConsumer = modeConsumer;
    }

    boolean recordTouch(String deviceId, Instant now, Consumer<String> onRevokedDevice) {
        pendingTouches.put(deviceId, onRevokedDevice != null ? onRevokedDevice : NO_OP_CALLBACK);
        boolean unverified = !isKnownOnlineFresh(deviceId, now);
        if (unverified) {
            pendingUnverified.add(deviceId);
        }
        return unverified || pendingTouches.size() >= PRESENCE_BATCH_SIZE;
    }

    boolean hasPendingFlushDue() {
        if (pendingTouches.isEmpty()) {
            return false;
        }
        if (!pendingUnverified.isEmpty() || pendingTouches.size() >= PRESENCE_BATCH_SIZE) {
            return true;
        }
        return (System.currentTimeMillis() - lastFlushMs.get()) >= PRESENCE_FLUSH_INTERVAL_MS;
    }

    Set<String> flushIfDue(boolean force) {
        if (pendingTouches.isEmpty() || (!force && !hasPendingFlushDue())) {
            return Set.of();
        }
        Map<String, Consumer<String>> drained;
        flushLock.lock();
        try {
            if (pendingTouches.isEmpty() || (!force && !hasPendingFlushDue())) {
                return Set.of();
            }
            drained = new LinkedHashMap<>(pendingTouches.size());
            for (String deviceId : pendingTouches.keySet()) {
                Consumer<String> callback = pendingTouches.remove(deviceId);
                if (callback != null) {
                    pendingUnverified.remove(deviceId);
                    drained.put(deviceId, callback);
                }
            }
            lastFlushMs.set(System.currentTimeMillis());
        } finally {
            flushLock.unlock();
        }
        if (drained.isEmpty()) {
            return Set.of();
        }
        return executeBatchFlush(drained);
    }

    boolean touchDevicePresenceNow(String deviceId, Consumer<String> onRevokedDevice) {
        if (deviceId == null || deviceId.isBlank()) {
            return false;
        }
        pendingTouches.remove(deviceId);
        pendingUnverified.remove(deviceId);
        try {
            return Boolean.TRUE.equals(runInTransactionResult(() -> {
                Instant nowInstant = Instant.now();
                ZonedDateTime now = ZonedDateTime.ofInstant(nowInstant, ZoneOffset.UTC);
                Optional<DeviceRegistration> regOpt = deviceRegistrationRepository.findById(deviceId);
                if (regOpt.isPresent()) {
                    DeviceRegistration reg = regOpt.get();
                    if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                        knownOnlineAt.remove(deviceId);
                        if (onRevokedDevice != null) {
                            onRevokedDevice.accept(deviceId);
                        }
                        return false;
                    }
                    if (reg.getTelemetryMode() != null) {
                        modeConsumer.accept(deviceId, reg.getTelemetryMode());
                    }
                    if (reg.getConnectionStatus() != DeviceConnectionStatus.ONLINE) {
                        reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                        reg.setLastSeenAt(now);
                        DeviceRegistration saved = deviceRegistrationRepository.save(reg);
                        knownOnlineAt.put(deviceId, nowInstant);
                        if (deviceEventPublisher != null) {
                            deviceEventPublisher.publishDeviceConnected(saved != null ? saved : reg);
                        }
                        return true;
                    }
                    knownOnlineAt.put(deviceId, nowInstant);
                }
                deviceRegistrationRepository.touchPresence(deviceId, DeviceConnectionStatus.ONLINE, now);
                return true;
            }));
        } catch (Exception ex) {
            log.debug("Failed periodic presence update for device {}: {}", deviceId, ex.getMessage());
            return true;
        }
    }

    void evict(String deviceId) {
        knownOnlineAt.remove(deviceId);
        pendingTouches.remove(deviceId);
        pendingUnverified.remove(deviceId);
    }

    void cleanupStale(Instant cutoff) {
        knownOnlineAt.entrySet().removeIf(entry -> entry.getValue().isBefore(cutoff));
    }

    private Set<String> executeBatchFlush(Map<String, Consumer<String>> drained) {
        Instant nowInstant = Instant.now();
        ZonedDateTime now = ZonedDateTime.ofInstant(nowInstant, ZoneOffset.UTC);
        List<String> knownOnline = new ArrayList<>(drained.size());
        List<String> unverified = new ArrayList<>();
        for (String deviceId : drained.keySet()) {
            if (isKnownOnlineFresh(deviceId, nowInstant)) {
                knownOnline.add(deviceId);
            } else {
                unverified.add(deviceId);
            }
        }
        Set<String> revokedIds = new HashSet<>();
        try {
            runInTransactionResult(() -> {
                if (!knownOnline.isEmpty()) {
                    for (int start = 0; start < knownOnline.size(); start += PRESENCE_CHUNK_SIZE) {
                        List<String> chunk = knownOnline.subList(
                                start, Math.min(knownOnline.size(), start + PRESENCE_CHUNK_SIZE));
                        int updated = deviceRegistrationRepository.touchPresenceBatch(
                                chunk, DeviceConnectionStatus.ONLINE, now);
                        if (updated < chunk.size()) {
                            chunk.forEach(knownOnlineAt::remove);
                            unverified.addAll(chunk);
                        }
                    }
                }
                if (!unverified.isEmpty()) {
                    reconcileUnverified(unverified, nowInstant, now, revokedIds);
                }
                return null;
            });
        } catch (Exception ex) {
            log.debug("Failed batched presence update for {} device(s): {}", drained.size(), ex.getMessage());
        }
        for (String revokedId : revokedIds) {
            drained.getOrDefault(revokedId, NO_OP_CALLBACK).accept(revokedId);
        }
        return revokedIds;
    }

    private void reconcileUnverified(
            List<String> unverified,
            Instant nowInstant,
            ZonedDateTime now,
            Set<String> revokedIds) {
        for (int start = 0; start < unverified.size(); start += PRESENCE_CHUNK_SIZE) {
            List<String> chunk = unverified.subList(start, Math.min(unverified.size(), start + PRESENCE_CHUNK_SIZE));
            List<DeviceRegistration> registrations = deviceRegistrationRepository.findAllById(chunk);
            if (registrations == null || registrations.isEmpty()) {
                continue;
            }
            List<DeviceRegistration> newlyOnline = new ArrayList<>();
            List<String> stillOnlineIds = new ArrayList<>(registrations.size());
            for (DeviceRegistration reg : registrations) {
                if (reg == null || reg.getId() == null) {
                    continue;
                }
                String id = reg.getId();
                if (reg.getRegistrationStatus() == DeviceRegistrationStatus.REVOKED) {
                    knownOnlineAt.remove(id);
                    revokedIds.add(id);
                    continue;
                }
                if (reg.getTelemetryMode() != null) {
                    modeConsumer.accept(id, reg.getTelemetryMode());
                }
                knownOnlineAt.put(id, nowInstant);
                if (reg.getConnectionStatus() != DeviceConnectionStatus.ONLINE) {
                    reg.setConnectionStatus(DeviceConnectionStatus.ONLINE);
                    reg.setLastSeenAt(now);
                    newlyOnline.add(reg);
                } else {
                    stillOnlineIds.add(id);
                }
            }
            if (!newlyOnline.isEmpty()) {
                List<DeviceRegistration> saved = deviceRegistrationRepository.saveAll(newlyOnline);
                if (deviceEventPublisher != null) {
                    for (DeviceRegistration reg : (saved != null ? saved : newlyOnline)) {
                        deviceEventPublisher.publishDeviceConnected(reg);
                    }
                }
            }
            if (!stillOnlineIds.isEmpty()) {
                deviceRegistrationRepository.touchPresenceBatch(stillOnlineIds, DeviceConnectionStatus.ONLINE, now);
            }
        }
    }

    private boolean isKnownOnlineFresh(String deviceId, Instant now) {
        Instant verifiedAt = knownOnlineAt.get(deviceId);
        return verifiedAt != null && (now.toEpochMilli() - verifiedAt.toEpochMilli()) < ONLINE_REVERIFY_INTERVAL_MS;
    }

    private <T> T runInTransactionResult(Supplier<T> supplier) {
        if (transactionTemplate != null) {
            return transactionTemplate.execute(status -> supplier.get());
        }
        return supplier.get();
    }
}
