package com.utm.telemetry.service;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.telemetry.mapper.TelemetryMapper;
import com.utm.telemetry.model.OperatorLocation;
import com.utm.telemetry.model.TelemetryRecord;
import com.utm.telemetry.model.enumeration.HeightReferenceType;
import com.utm.telemetry.model.enumeration.HorizontalAccuracy;
import com.utm.telemetry.model.enumeration.RidOperationalStatus;
import com.utm.telemetry.model.enumeration.SpeedAccuracy;
import com.utm.telemetry.model.enumeration.VerticalAccuracy;
import com.utm.telemetry.repository.TelemetryRecordRepository;
import com.utm.telemetry.viewmodel.telemetry.TelemetryIngestVm;
import com.utm.telemetry.viewmodel.telemetry.TelemetryRecordVm;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

@Service
@RequiredArgsConstructor
@Slf4j
public class TelemetryServiceImpl implements TelemetryService {

    private static final int MAX_TRACK_RECORDS = 5000;
    private static final long ACTIVE_WINDOW_MINUTES = 5L;
    private static final int MAX_LATEST_CACHE_ENTRIES = 2000;
    private static final long CACHE_STALE_MINUTES = 30L;

    private static final double SENTINEL_EPSILON = 1e-6;
    private static final double ASTM_UNKNOWN_HEIGHT_M = -1000.0;
    private static final double ASTM_UNKNOWN_SPEED_MS = 255.0;
    private static final double ASTM_MAX_SPEED_MS = 254.25;
    private static final double ASTM_UNKNOWN_VERTICAL_SPEED_MS = 63.0;
    private static final double ASTM_MAX_ABS_VERTICAL_SPEED_MS = 62.0;
    private static final double ASTM_UNKNOWN_HEADING_DEG = 361.0;

    private final TelemetryRecordRepository telemetryRecordRepository;
    private final TelemetryMapper telemetryMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    private final Map<String, TelemetryRecordVm> latestByDroneCache = new ConcurrentHashMap<>();
    private final Map<String, TelemetryRecordVm> latestByFlightCache = new ConcurrentHashMap<>();
    private final AtomicBoolean activeCacheHydrated = new AtomicBoolean(false);
    private final ReentrantLock activeCacheHydrationLock = new ReentrantLock();
    private final ExecutorService broadcastExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @Value("${utm.kafka.topic.telemetry-ingest:utm.telemetry.ingest}")
    private String telemetryTopic;

    @PreDestroy
    void shutdownBroadcastExecutor() {
        broadcastExecutor.shutdown();
    }

    @Override
    @Transactional
    public TelemetryRecordVm ingestTelemetry(TelemetryIngestVm ingestVm) {
        TelemetryRecord record = prepareEntity(ingestVm);
        TelemetryRecord saved = telemetryRecordRepository.save(record);
        TelemetryRecordVm vm = telemetryMapper.toVm(saved);

        if (vm != null) {
            scheduleSideEffects(List.of(vm));
        }
        return vm;
    }

    @Override
    @Transactional
    public List<TelemetryRecordVm> ingestTelemetryBatch(List<TelemetryIngestVm> batch) {
        if (batch == null || batch.isEmpty()) {
            return List.of();
        }
        List<TelemetryRecord> entities = new ArrayList<>(batch.size());
        for (TelemetryIngestVm ingestVm : batch) {
            entities.add(prepareEntity(ingestVm));
        }
        List<TelemetryRecord> saved = telemetryRecordRepository.saveAll(entities);
        List<TelemetryRecordVm> vms = telemetryMapper.toVmList(saved);

        scheduleSideEffects(vms);
        return vms;
    }

    @Override
    public List<TelemetryRecordVm> getActiveTelemetry() {
        ZonedDateTime cutoff = ZonedDateTime.now().minusMinutes(ACTIVE_WINDOW_MINUTES);
        if (activeCacheHydrated.get()) {
            return filterActiveCached(cutoff);
        }

        activeCacheHydrationLock.lock();
        try {
            if (!activeCacheHydrated.get()) {
                List<TelemetryRecord> recentRecords = telemetryRecordRepository.findLatestPerDroneSince(cutoff);
                if (recentRecords != null && !recentRecords.isEmpty()) {
                    Map<String, TelemetryRecord> latestPerDrone = new LinkedHashMap<>();
                    for (TelemetryRecord record : recentRecords) {
                        if (record != null && record.getDroneId() != null && !record.getDroneId().isBlank()) {
                            latestPerDrone.putIfAbsent(record.getDroneId(), record);
                        }
                    }

                    List<TelemetryRecordVm> vms = telemetryMapper.toVmList(new ArrayList<>(latestPerDrone.values()));
                    if (vms != null) {
                        for (TelemetryRecordVm vm : vms) {
                            cacheLatestIfNewer(vm);
                        }
                    }
                }
                activeCacheHydrated.set(true);
            }
        } finally {
            activeCacheHydrationLock.unlock();
        }
        return filterActiveCached(cutoff);
    }

    private List<TelemetryRecordVm> filterActiveCached(ZonedDateTime cutoff) {
        return latestByDroneCache.values().stream()
                .filter(vm -> vm != null && (vm.timestamp() == null || !vm.timestamp().isBefore(cutoff)))
                .sorted(Comparator.comparing(
                        TelemetryRecordVm::timestamp,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
    }

    private TelemetryRecord prepareEntity(TelemetryIngestVm ingestVm) {
        TelemetryRecord record = telemetryMapper.toEntity(ingestVm);
        if (record.getFlightId() != null && record.getFlightId().isBlank()) {
            record.setFlightId(null);
        }
        if (record.getRecordedAt() == null) {
            record.setRecordedAt(ingestVm.recordedAt() != null ? ingestVm.recordedAt() : ZonedDateTime.now());
        }

        normalizeAstmSentinelsAndBounds(record);
        record.setOperationalStatus(resolveOperationalStatus(ingestVm, record));
        if (record.getHorizontalAccuracy() == null) {
            record.setHorizontalAccuracy(HorizontalAccuracy.HA_UNKNOWN);
        }
        if (record.getVerticalAccuracy() == null) {
            record.setVerticalAccuracy(VerticalAccuracy.VA_UNKNOWN);
        }
        if (record.getSpeedAccuracy() == null) {
            record.setSpeedAccuracy(SpeedAccuracy.SA_UNKNOWN);
        }
        if (record.getHeightReference() == null) {
            record.setHeightReference(HeightReferenceType.GROUND_LEVEL);
        }
        return record;
    }

    private void normalizeAstmSentinelsAndBounds(TelemetryRecord record) {
        if (record.getAltitude() != null && Math.abs(record.getAltitude() - ASTM_UNKNOWN_HEIGHT_M) < SENTINEL_EPSILON) {
            record.setAltitude(null);
        }
        if (record.getAltitudeAgl() != null && Math.abs(record.getAltitudeAgl() - ASTM_UNKNOWN_HEIGHT_M) < SENTINEL_EPSILON) {
            record.setAltitudeAgl(null);
        }
        OperatorLocation operatorLoc = record.getOperatorLocation();
        if (operatorLoc != null && operatorLoc.getAltitudeM() != null
                && Math.abs(operatorLoc.getAltitudeM() - ASTM_UNKNOWN_HEIGHT_M) < SENTINEL_EPSILON) {
            operatorLoc.setAltitudeM(null);
        }

        Double speed = record.getSpeed();
        if (speed != null) {
            if (Math.abs(speed - ASTM_UNKNOWN_SPEED_MS) < SENTINEL_EPSILON) {
                record.setSpeed(null);
            } else if (speed < 0.0 || speed > ASTM_MAX_SPEED_MS) {
                throw new BadRequestException(MessageCode.INVALID_TELEMETRY_VALUE, Map.of("field", "speed", "value", speed));
            }
        }

        Double verticalSpeed = record.getVerticalSpeed();
        if (verticalSpeed != null) {
            if (Math.abs(Math.abs(verticalSpeed) - ASTM_UNKNOWN_VERTICAL_SPEED_MS) < SENTINEL_EPSILON) {
                record.setVerticalSpeed(null);
            } else if (Math.abs(verticalSpeed) > ASTM_MAX_ABS_VERTICAL_SPEED_MS) {
                throw new BadRequestException(MessageCode.INVALID_TELEMETRY_VALUE,
                        Map.of("field", "verticalSpeed", "value", verticalSpeed));
            }
        }

        Double heading = record.getHeading();
        if (heading != null) {
            if (Math.abs(heading - ASTM_UNKNOWN_HEADING_DEG) < SENTINEL_EPSILON) {
                record.setHeading(null);
            } else if (Math.abs(heading - 360.0) < SENTINEL_EPSILON) {
                record.setHeading(0.0);
            } else if (heading < 0.0 || heading > 360.0) {
                throw new BadRequestException(MessageCode.INVALID_TELEMETRY_VALUE,
                        Map.of("field", "heading", "value", heading));
            }
        }

        Double timestampAccuracyS = record.getTimestampAccuracyS();
        if (timestampAccuracyS != null && timestampAccuracyS < 0.0) {
            throw new BadRequestException(MessageCode.INVALID_TELEMETRY_VALUE,
                    Map.of("field", "timestampAccuracyS", "value", timestampAccuracyS));
        }
    }

    private RidOperationalStatus resolveOperationalStatus(TelemetryIngestVm ingestVm, TelemetryRecord record) {
        RidOperationalStatus explicit = ingestVm != null ? ingestVm.operationalStatus() : null;
        String systemStatusUpper = record.getSystemStatus() != null ? record.getSystemStatus().trim().toUpperCase() : "";
        String flightModeUpper = record.getFlightMode() != null ? record.getFlightMode().trim().toUpperCase() : "";

        // ASTM F3411-22a emergency status overrides all other operational modes.
        if (explicit == RidOperationalStatus.EMERGENCY
                || "EMERGENCY".equals(systemStatusUpper)
                || "CRITICAL".equals(systemStatusUpper)
                || "EMERGENCY_STOP".equals(flightModeUpper)) {
            return RidOperationalStatus.EMERGENCY;
        }
        if (explicit != null) {
            return explicit;
        }
        if ("LANDED".equals(flightModeUpper)
                || "STANDBY".equals(flightModeUpper)
                || "IDLE".equals(flightModeUpper)
                || "AUTO_READY".equals(flightModeUpper)) {
            return RidOperationalStatus.GROUND;
        }
        Double altAgl = record.getAltitudeAgl();
        Double speed = record.getSpeed();
        if (altAgl != null && altAgl <= 0.5 && (speed == null || speed < 0.5)) {
            return RidOperationalStatus.GROUND;
        }
        if ((record.getFlightId() != null && !record.getFlightId().isBlank())
                || (altAgl != null && altAgl > 0.5)
                || (speed != null && speed >= 0.5)) {
            return RidOperationalStatus.AIRBORNE;
        }
        return RidOperationalStatus.UNDECLARED;
    }

    private void scheduleSideEffects(List<TelemetryRecordVm> vms) {
        if (vms == null || vms.isEmpty()) {
            return;
        }
        List<TelemetryRecordVm> snapshot = new ArrayList<>(vms);
        Runnable emitSideEffects = () -> {
            for (TelemetryRecordVm vm : snapshot) {
                cacheLatestIfNewer(vm);
                publishTelemetryToKafka(vm);
            }
            dispatchBroadcastAsync(snapshot);
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    emitSideEffects.run();
                }
            });
        } else {
            emitSideEffects.run();
        }
    }

    private void cacheLatestIfNewer(TelemetryRecordVm vm) {
        if (vm == null) {
            return;
        }
        ZonedDateTime staleCutoff = ZonedDateTime.now().minusMinutes(CACHE_STALE_MINUTES);
        if (vm.droneId() != null && !vm.droneId().isBlank()) {
            pruneCacheIfOversized(latestByDroneCache, staleCutoff);
            latestByDroneCache.merge(vm.droneId(), vm, TelemetryServiceImpl::pickNewerRecord);
        }
        if (vm.flightId() != null && !vm.flightId().isBlank()) {
            pruneCacheIfOversized(latestByFlightCache, staleCutoff);
            latestByFlightCache.merge(vm.flightId(), vm, TelemetryServiceImpl::pickNewerRecord);
        }
    }

    private static TelemetryRecordVm pickNewerRecord(TelemetryRecordVm existing, TelemetryRecordVm candidate) {
        if (existing == null) {
            return candidate;
        }
        if (candidate == null) {
            return existing;
        }
        if (existing.timestamp() == null) {
            return candidate;
        }
        if (candidate.timestamp() == null) {
            return existing;
        }
        return candidate.timestamp().isAfter(existing.timestamp()) ? candidate : existing;
    }

    private static void pruneCacheIfOversized(Map<String, TelemetryRecordVm> cache, ZonedDateTime staleCutoff) {
        if (cache.size() <= MAX_LATEST_CACHE_ENTRIES) {
            return;
        }
        cache.entrySet().removeIf(entry -> {
            TelemetryRecordVm val = entry.getValue();
            return val == null || val.timestamp() == null || val.timestamp().isBefore(staleCutoff);
        });
        if (cache.size() > MAX_LATEST_CACHE_ENTRIES) {
            int excess = cache.size() - MAX_LATEST_CACHE_ENTRIES;
            var iterator = cache.keySet().iterator();
            while (excess > 0 && iterator.hasNext()) {
                iterator.next();
                iterator.remove();
                excess--;
            }
        }
    }

    private void publishTelemetryToKafka(TelemetryRecordVm vm) {
        try {
            var future = kafkaTemplate.send(telemetryTopic, vm.droneId(), vm);
            if (future != null) {
                future.whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Async failure publishing telemetry to Kafka topic '{}' for drone '{}': {}",
                                telemetryTopic, vm.droneId(), ex.getMessage());
                    }
                });
            }
        } catch (Exception ex) {
            log.error("Failed to publish telemetry to Kafka topic '{}' for drone '{}': {}", telemetryTopic, vm.droneId(), ex.getMessage());
        }
    }

    private void dispatchBroadcastAsync(List<TelemetryRecordVm> vms) {
        try {
            broadcastExecutor.execute(() -> {
                for (TelemetryRecordVm vm : vms) {
                    broadcastTelemetry(vm);
                }
            });
        } catch (RejectedExecutionException ex) {
            log.warn("Dropped WebSocket telemetry broadcast for {} record(s) during shutdown: {}",
                    vms.size(), ex.getMessage());
        }
    }

    private void broadcastTelemetry(TelemetryRecordVm vm) {
        if (vm == null) {
            return;
        }
        try {
            messagingTemplate.convertAndSend("/topic/telemetry/live", vm);
            messagingTemplate.convertAndSend("/topic/telemetry/drone/" + vm.droneId(), vm);
            if (vm.flightId() != null && !vm.flightId().isBlank()) {
                messagingTemplate.convertAndSend("/topic/telemetry/flight/" + vm.flightId(), vm);
            }
        } catch (Exception ex) {
            log.error("Failed to broadcast telemetry via WebSocket for drone '{}': {}", vm.droneId(), ex.getMessage());
        }
    }

    @Override
    public TelemetryRecordVm getLatestByDroneId(String droneId) {
        TelemetryRecordVm cached = latestByDroneCache.get(droneId);
        if (cached != null) {
            return cached;
        }
        TelemetryRecord record = telemetryRecordRepository.findTopByDroneIdOrderByRecordedAtDesc(droneId)
                .orElseThrow(() -> new NotFoundException(MessageCode.TELEMETRY_NOT_FOUND, "droneId", droneId));
        TelemetryRecordVm vm = telemetryMapper.toVm(record);
        cacheLatestIfNewer(vm);
        return vm;
    }

    @Override
    public TelemetryRecordVm getLatestByFlightId(String flightId) {
        TelemetryRecordVm cached = latestByFlightCache.get(flightId);
        if (cached != null) {
            return cached;
        }
        TelemetryRecord record = telemetryRecordRepository.findTopByFlightIdOrderByRecordedAtDesc(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.TELEMETRY_NOT_FOUND, "flightId", flightId));
        TelemetryRecordVm vm = telemetryMapper.toVm(record);
        cacheLatestIfNewer(vm);
        return vm;
    }

    @Override
    @Transactional(readOnly = true)
    public List<TelemetryRecordVm> getFlightTrackHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        if (from != null && to == null) {
            to = ZonedDateTime.now();
        } else if (from == null && to != null) {
            from = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        }

        PageRequest cap = PageRequest.of(0, MAX_TRACK_RECORDS);
        List<TelemetryRecord> records;
        if (from != null && to != null) {
            records = telemetryRecordRepository.findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    flightId, from, to, cap);
        } else {
            records = telemetryRecordRepository.findByFlightIdOrderByRecordedAtAsc(flightId, cap);
        }

        return telemetryMapper.toVmList(records);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TelemetryRecordVm> getDroneTrackHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        if (from != null && to == null) {
            to = ZonedDateTime.now();
        } else if (from == null && to != null) {
            from = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        }

        PageRequest cap = PageRequest.of(0, MAX_TRACK_RECORDS);
        List<TelemetryRecord> records;
        if (from != null && to != null) {
            records = telemetryRecordRepository.findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                    droneId, from, to, cap);
        } else {
            records = telemetryRecordRepository.findByDroneIdOrderByRecordedAtAsc(droneId, cap);
        }

        return telemetryMapper.toVmList(records);
    }
}
