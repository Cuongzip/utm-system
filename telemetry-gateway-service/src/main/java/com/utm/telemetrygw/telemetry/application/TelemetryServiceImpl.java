package com.utm.telemetrygw.telemetry.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.BadRequestException;
import com.utm.contracts.exception.NotFoundException;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryIngestVm;
import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.EncodedTelemetry;
import com.utm.telemetrygw.telemetry.application.port.TelemetryLatestStore;
import com.utm.telemetrygw.telemetry.application.port.TelemetrySideEffectPublisher;
import com.utm.telemetrygw.telemetry.domain.model.HeightReferenceType;
import com.utm.telemetrygw.telemetry.domain.model.HorizontalAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.OperatorLocation;
import com.utm.telemetrygw.telemetry.domain.model.SpeedAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.VerticalAccuracy;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import com.utm.telemetrygw.telemetry.domain.policy.InvalidTelemetryValueException;
import com.utm.telemetrygw.telemetry.infrastructure.mapper.TelemetryMapper;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.entity.TelemetryRecord;
import com.utm.telemetrygw.telemetry.infrastructure.persistence.repository.TelemetryRecordRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class TelemetryServiceImpl implements TelemetryService {

    private static final int MAX_TRACK_RECORDS = 5000;
    private static final long ACTIVE_WINDOW_MINUTES = 5L;

    private final TelemetryRecordRepository telemetryRecordRepository;
    private final TelemetryMapper telemetryMapper;
    private final AstmTelemetryNormalizationPolicy normalizationPolicy;
    private final TelemetryLatestStore latestStore;
    private final TelemetrySideEffectPublisher sideEffectPublisher;

    public TelemetryServiceImpl(
            TelemetryRecordRepository telemetryRecordRepository,
            TelemetryMapper telemetryMapper,
            AstmTelemetryNormalizationPolicy normalizationPolicy,
            TelemetryLatestStore latestStore,
            TelemetrySideEffectPublisher sideEffectPublisher) {
        this.telemetryRecordRepository = telemetryRecordRepository;
        this.telemetryMapper = telemetryMapper;
        this.normalizationPolicy = normalizationPolicy != null
                ? normalizationPolicy
                : new AstmTelemetryNormalizationPolicy();
        this.latestStore = latestStore;
        this.sideEffectPublisher = sideEffectPublisher;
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
        return latestStore.getActiveSnapshots(cutoff, () -> loadRecentActiveFromDb(cutoff));
    }

    @Override
    public TelemetryRecordVm getLatestByDroneId(String droneId) {
        return latestStore.getLatestByDroneId(droneId)
                .orElseGet(() -> {
                    TelemetryRecord record = telemetryRecordRepository.findTopByDroneIdOrderByRecordedAtDesc(droneId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.TELEMETRY_NOT_FOUND, "droneId", droneId));
                    TelemetryRecordVm vm = telemetryMapper.toVm(record);
                    latestStore.cacheLatestIfNewer(vm);
                    return vm;
                });
    }

    @Override
    public TelemetryRecordVm getLatestByFlightId(String flightId) {
        return latestStore.getLatestByFlightId(flightId)
                .orElseGet(() -> {
                    TelemetryRecord record = telemetryRecordRepository.findTopByFlightIdOrderByRecordedAtDesc(flightId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.TELEMETRY_NOT_FOUND, "flightId", flightId));
                    TelemetryRecordVm vm = telemetryMapper.toVm(record);
                    latestStore.cacheLatestIfNewer(vm);
                    return vm;
                });
    }

    @Override
    @Transactional(readOnly = true)
    public List<TelemetryRecordVm> getFlightTrackHistory(String flightId, ZonedDateTime from, ZonedDateTime to) {
        ZonedDateTime resolvedFrom = from;
        ZonedDateTime resolvedTo = to;
        if (resolvedFrom != null && resolvedTo == null) {
            resolvedTo = ZonedDateTime.now();
        } else if (resolvedFrom == null && resolvedTo != null) {
            resolvedFrom = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        }

        PageRequest cap = PageRequest.of(0, MAX_TRACK_RECORDS);
        List<TelemetryRecord> records = (resolvedFrom != null && resolvedTo != null)
                ? telemetryRecordRepository.findByFlightIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                        flightId, resolvedFrom, resolvedTo, cap)
                : telemetryRecordRepository.findByFlightIdOrderByRecordedAtAsc(flightId, cap);

        return telemetryMapper.toVmList(records);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TelemetryRecordVm> getDroneTrackHistory(String droneId, ZonedDateTime from, ZonedDateTime to) {
        ZonedDateTime resolvedFrom = from;
        ZonedDateTime resolvedTo = to;
        if (resolvedFrom != null && resolvedTo == null) {
            resolvedTo = ZonedDateTime.now();
        } else if (resolvedFrom == null && resolvedTo != null) {
            resolvedFrom = ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        }

        PageRequest cap = PageRequest.of(0, MAX_TRACK_RECORDS);
        List<TelemetryRecord> records = (resolvedFrom != null && resolvedTo != null)
                ? telemetryRecordRepository.findByDroneIdAndRecordedAtBetweenOrderByRecordedAtAsc(
                        droneId, resolvedFrom, resolvedTo, cap)
                : telemetryRecordRepository.findByDroneIdOrderByRecordedAtAsc(droneId, cap);

        return telemetryMapper.toVmList(records);
    }

    private List<TelemetryRecordVm> loadRecentActiveFromDb(ZonedDateTime cutoff) {
        List<TelemetryRecord> recentRecords = telemetryRecordRepository.findLatestPerDroneSince(cutoff);
        if (recentRecords == null || recentRecords.isEmpty()) {
            return List.of();
        }
        Map<String, TelemetryRecord> latestPerDrone = new LinkedHashMap<>();
        for (TelemetryRecord record : recentRecords) {
            if (record != null && record.getDroneId() != null && !record.getDroneId().isBlank()) {
                latestPerDrone.putIfAbsent(record.getDroneId(), record);
            }
        }
        List<TelemetryRecordVm> vms = telemetryMapper.toVmList(new ArrayList<>(latestPerDrone.values()));
        return vms != null ? vms : List.of();
    }

    private TelemetryRecord prepareEntity(TelemetryIngestVm ingestVm) {
        TelemetryRecord record = telemetryMapper.toEntity(ingestVm);
        if (record.getFlightId() != null && record.getFlightId().isBlank()) {
            record.setFlightId(null);
        }
        if (record.getRecordedAt() == null) {
            record.setRecordedAt(ingestVm.recordedAt() != null ? ingestVm.recordedAt() : ZonedDateTime.now());
        }

        try {
            record.setAltitude(normalizationPolicy.normalizeHeight(record.getAltitude()));
            record.setAltitudeAgl(normalizationPolicy.normalizeHeight(record.getAltitudeAgl()));
            OperatorLocation operatorLoc = record.getOperatorLocation();
            if (operatorLoc != null) {
                operatorLoc.setAltitudeM(normalizationPolicy.normalizeHeight(operatorLoc.getAltitudeM()));
            }
            record.setSpeed(normalizationPolicy.normalizeSpeed(record.getSpeed()));
            record.setVerticalSpeed(normalizationPolicy.normalizeVerticalSpeed(record.getVerticalSpeed()));
            record.setHeading(normalizationPolicy.normalizeHeading(record.getHeading()));
            normalizationPolicy.validateTimestampAccuracy(record.getTimestampAccuracyS());
        } catch (InvalidTelemetryValueException ex) {
            throw new BadRequestException(
                    MessageCode.INVALID_TELEMETRY_VALUE,
                    Map.of("field", ex.getField(), "value", ex.getValue()));
        }

        record.setOperationalStatus(normalizationPolicy.resolveOperationalStatus(
                ingestVm != null ? ingestVm.operationalStatus() : null,
                record.getSystemStatus(),
                record.getFlightMode(),
                record.getFlightId(),
                record.getAltitudeAgl(),
                record.getSpeed()));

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

    private void scheduleSideEffects(List<TelemetryRecordVm> vms) {
        if (vms == null || vms.isEmpty()) {
            return;
        }
        List<TelemetryRecordVm> snapshot = new ArrayList<>(vms);
        Runnable emitSideEffects = () -> {
            List<EncodedTelemetry> encoded = new ArrayList<>(snapshot.size());
            for (TelemetryRecordVm vm : snapshot) {
                if (vm == null) {
                    continue;
                }
                EncodedTelemetry item = latestStore.encode(vm);
                encoded.add(item != null ? item : EncodedTelemetry.unencoded(vm));
            }
            if (encoded.isEmpty()) {
                return;
            }
            latestStore.cacheLatestBatchIfNewer(encoded);
            sideEffectPublisher.publishBatchToKafka(encoded);
            sideEffectPublisher.broadcastEncodedAsync(encoded);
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
}
