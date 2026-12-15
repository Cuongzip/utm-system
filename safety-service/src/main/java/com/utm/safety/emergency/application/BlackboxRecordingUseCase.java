package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.blackbox.BlackboxEntryPostVm;
import com.utm.safety.emergency.api.viewmodel.blackbox.BlackboxEntryVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.infrastructure.client.TelemetryClientService;
import com.utm.safety.emergency.infrastructure.mapper.BlackboxEntryMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.BlackboxEntry;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.repository.BlackboxEntryRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
@Slf4j
public class BlackboxRecordingUseCase {

    // Preserve 10 Hz (100ms) blackbox recording fidelity per ICAO UTM Framework Ed. 4 p. 16.
    private static final long DEDUP_TOLERANCE_MS = 50L;

    private final BlackboxEntryRepository blackboxRepo;
    private final BlackboxEntryMapper blackboxMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final EmergencyTransactionSupport txSupport;
    private final EmergencyIncidentRepository incidentRepo;
    private final TelemetryClientService telemetryClient;

    public BlackboxRecordingUseCase(
            BlackboxEntryRepository blackboxRepo,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate,
            EmergencyTransactionSupport txSupport,
            ObjectProvider<EmergencyIncidentRepository> incidentRepoProvider,
            ObjectProvider<TelemetryClientService> telemetryClientProvider) {
        this.blackboxRepo = blackboxRepo;
        this.blackboxMapper = blackboxMapper;
        this.messagingTemplate = messagingTemplate;
        this.txSupport = txSupport;
        this.incidentRepo = incidentRepoProvider != null ? incidentRepoProvider.getIfAvailable() : null;
        this.telemetryClient = telemetryClientProvider != null ? telemetryClientProvider.getIfAvailable() : null;
    }

    @Transactional
    public BlackboxEntryVm recordEntry(BlackboxEntryPostVm postVm) {
        BlackboxEntry saved = blackboxRepo.save(blackboxMapper.toEntity(postVm));
        BlackboxEntryVm vm = blackboxMapper.toVm(saved);
        if (saved.getIncidentId() != null && !saved.getIncidentId().isBlank()) {
            messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + saved.getIncidentId(), vm);
        }
        return vm;
    }

    public List<BlackboxEntryVm> getIncidentBlackbox(String incidentId, ZonedDateTime from, ZonedDateTime to) {
        List<BlackboxEntry> list = (from != null && to != null)
                ? blackboxRepo.findByIncidentIdAndTimestampBetweenOrderByTimestampAsc(incidentId, from, to)
                : blackboxRepo.findByIncidentIdOrderByTimestampAsc(incidentId);
        List<BlackboxEntryVm> storedVms = blackboxMapper.toVmList(list);
        List<BlackboxEntryVm> merged = storedVms != null ? new ArrayList<>(storedVms) : new ArrayList<>();
        if (incidentRepo == null || telemetryClient == null || incidentId == null || incidentId.isBlank()) {
            return merged;
        }
        Optional<EmergencyIncident> incidentOpt = incidentRepo.findById(incidentId);
        if (incidentOpt.isEmpty()) {
            return merged;
        }
        EmergencyIncident incident = incidentOpt.get();
        ZonedDateTime anchor = incident.getDetectedAt() != null
                ? incident.getDetectedAt()
                : (incident.getCreatedOn() != null ? incident.getCreatedOn() : ZonedDateTime.now());
        ZonedDateTime effectiveFrom = (from != null && from.isAfter(anchor.minusMinutes(5))) ? from : anchor.minusMinutes(5);
        ZonedDateTime effectiveTo = (to != null && to.isBefore(anchor.plusMinutes(2))) ? to : anchor.plusMinutes(2);
        if (effectiveFrom.isAfter(effectiveTo)) {
            return merged;
        }
        List<TelemetryStreamVm> history = fetchRawTelemetryHistory(incident, effectiveFrom, effectiveTo);
        if (history.isEmpty()) {
            return merged;
        }
        return mergeStoredWithBackfill(incident, merged, history, effectiveFrom, effectiveTo);
    }

    @Transactional(readOnly = true)
    public List<BlackboxEntryVm> getFlightBlackbox(String flightId, ZonedDateTime from, ZonedDateTime to, int limit) {
        int pageLimit = (limit > 0 && limit <= 2000) ? limit : 1000;
        List<BlackboxEntry> list = (from != null && to != null)
                ? blackboxRepo.findByFlightIdAndTimestampBetweenOrderByTimestampAsc(flightId, from, to, PageRequest.of(0, pageLimit))
                : blackboxRepo.findByFlightIdOrderByTimestampAsc(flightId, PageRequest.of(0, pageLimit));
        return blackboxMapper.toVmList(list);
    }

    public void recordEmergencyBlackbox(EmergencyIncident incident, ResponseAction action, EmergencyExecutionCache cache) {
        try {
            List<TelemetryStreamVm> windowSamples = fetchDedupedTelemetryWindow(incident, cache);
            if (!windowSamples.isEmpty()) {
                persistBackfilledBlackboxWindow(incident, action, windowSamples);
                return;
            }
            Optional<TelemetryStreamVm> latest = cache.getLatestTelemetry(incident.getDroneId());
            BlackboxEntry entry = latest.isPresent()
                    ? blackboxMapper.toEmergencyEntity(incident, action, latest.get())
                    : blackboxMapper.toEmergencyEntity(incident, action);
            BlackboxEntry saved = txSupport.runInTransaction(() -> blackboxRepo.save(entry));
            if (incident.getId() != null && saved != null) {
                BlackboxEntryVm bbVm = blackboxMapper.toVm(saved);
                txSupport.runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + incident.getId(), bbVm));
            }
        } catch (Exception e) {
            log.error("Failed to record emergency blackbox entry: {}", e.getMessage());
        }
    }

    private List<TelemetryStreamVm> fetchRawTelemetryHistory(EmergencyIncident incident, ZonedDateTime from, ZonedDateTime to) {
        if (telemetryClient == null || incident == null) {
            return List.of();
        }
        String flightId = trimOrNull(incident.getFlightId());
        String droneId = trimOrNull(incident.getDroneId());
        List<TelemetryStreamVm> raw = flightId != null ? telemetryClient.getFlightHistory(flightId, from, to) : List.of();
        if ((raw == null || raw.isEmpty()) && droneId != null) {
            List<TelemetryStreamVm> droneRaw = telemetryClient.getDroneHistory(droneId, from, to);
            if (droneRaw != null && !droneRaw.isEmpty()) {
                raw = droneRaw.stream()
                        .filter(s -> s != null && (flightId == null || s.flightId() == null
                                || s.flightId().isBlank() || flightId.equals(s.flightId().trim())))
                        .toList();
            }
        }
        return raw != null ? raw : List.of();
    }

    private List<TelemetryStreamVm> fetchDedupedTelemetryWindow(EmergencyIncident incident, EmergencyExecutionCache cache) {
        if (telemetryClient == null || incident == null) {
            return List.of();
        }
        ZonedDateTime anchor = incident.getDetectedAt() != null ? incident.getDetectedAt() : ZonedDateTime.now();
        ZonedDateTime start = anchor.minusMinutes(5);
        ZonedDateTime end = anchor.plusMinutes(2);
        List<TelemetryStreamVm> raw = fetchRawTelemetryHistory(incident, start, end);
        if (raw.isEmpty()) {
            return List.of();
        }
        String flightId = trimOrNull(incident.getFlightId());
        String droneId = trimOrNull(incident.getDroneId());
        List<TelemetryStreamVm> validSorted = new ArrayList<>();
        for (TelemetryStreamVm s : raw) {
            if (isValidSampleInWindow(s, start, end)) {
                validSorted.add(s);
            }
        }
        if (droneId != null) {
            cache.getLatestTelemetry(droneId).ifPresent(latest -> {
                if (isValidSampleInWindow(latest, start, end)
                        && (flightId == null || latest.flightId() == null || latest.flightId().isBlank()
                                || flightId.equals(latest.flightId().trim()))) {
                    validSorted.add(latest);
                }
            });
        }
        validSorted.sort(Comparator.comparing(s -> s.timestamp().toInstant()));
        List<TelemetryStreamVm> deduped = new ArrayList<>();
        Long lastKeptMs = null;
        for (TelemetryStreamVm s : validSorted) {
            long tsMs = s.timestamp().toInstant().toEpochMilli();
            if (lastKeptMs == null || (tsMs - lastKeptMs) >= DEDUP_TOLERANCE_MS) {
                deduped.add(s);
                lastKeptMs = tsMs;
            }
        }
        return deduped;
    }

    private void persistBackfilledBlackboxWindow(
            EmergencyIncident incident, ResponseAction action, List<TelemetryStreamVm> samples) {
        BlackboxEntry latestSaved = txSupport.runInTransaction(() -> {
            List<BlackboxEntry> existing = incident.getId() != null
                    ? blackboxRepo.findByIncidentIdOrderByTimestampAsc(incident.getId())
                    : List.of();
            if (existing == null) existing = List.of();
            int actionIdx = findClosestSampleIndex(samples, ZonedDateTime.now().toInstant().toEpochMilli());
            List<BlackboxEntry> validExisting = existing.stream().filter(ex -> ex != null && ex.getTimestamp() != null).toList();
            long[] existingMs = validExisting.stream().mapToLong(ex -> ex.getTimestamp().toInstant().toEpochMilli()).toArray();
            List<BlackboxEntry> toSave = new ArrayList<>(samples.size());
            int ei = 0;
            Long lastInsertedMs = null;
            for (int i = 0; i < samples.size(); i++) {
                TelemetryStreamVm sample = samples.get(i);
                long sampleMs = sample.timestamp().toInstant().toEpochMilli();
                ResponseAction sampleAction = (i == actionIdx) ? action : null;
                while (ei < existingMs.length && existingMs[ei] <= sampleMs - DEDUP_TOLERANCE_MS) ei++;
                if (ei < existingMs.length && existingMs[ei] < sampleMs + DEDUP_TOLERANCE_MS) {
                    BlackboxEntry colliding = validExisting.get(ei);
                    if (sampleAction != null && (colliding.getCommandExecuted() == null || colliding.getCommandExecuted().isBlank())) {
                        colliding.setCommandExecuted(sampleAction.name());
                        toSave.add(colliding);
                    }
                    continue;
                }
                if (lastInsertedMs != null && (sampleMs - lastInsertedMs) < DEDUP_TOLERANCE_MS) continue;
                BlackboxEntry mapped = blackboxMapper.toBackfillEntity(incident, sample, sampleAction);
                if (mapped != null) {
                    toSave.add(mapped);
                    lastInsertedMs = sampleMs;
                }
            }
            if (!toSave.isEmpty()) {
                List<BlackboxEntry> savedBatch = blackboxRepo.saveAll(toSave);
                return (savedBatch != null && !savedBatch.isEmpty()) ? savedBatch.getLast() : toSave.getLast();
            }
            return existing.isEmpty() ? null : existing.getLast();
        });
        if (incident.getId() != null && latestSaved != null) {
            BlackboxEntryVm bbVm = blackboxMapper.toVm(latestSaved);
            if (bbVm != null) {
                txSupport.runAfterCommit(() -> messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + incident.getId(), bbVm));
            }
        }
    }

    private List<BlackboxEntryVm> mergeStoredWithBackfill(
            EmergencyIncident incident, List<BlackboxEntryVm> stored, List<TelemetryStreamVm> history,
            ZonedDateTime from, ZonedDateTime to) {
        List<BlackboxEntryVm> sortedStored = stored.stream().filter(vm -> vm != null)
                .sorted(Comparator.comparing(vm -> vm.timestamp() != null ? vm.timestamp().toInstant() : Instant.EPOCH))
                .toList();
        List<TelemetryStreamVm> validSorted = history.stream().filter(s -> isValidSampleInWindow(s, from, to))
                .sorted(Comparator.comparing(s -> s.timestamp().toInstant())).toList();
        List<BlackboxEntryVm> result = new ArrayList<>(sortedStored.size() + validSorted.size());
        int si = 0, ti = 0;
        Long lastBackfillMs = null;
        while (si < sortedStored.size() && ti < validSorted.size()) {
            long storedMs = sortedStored.get(si).timestamp() != null ? sortedStored.get(si).timestamp().toInstant().toEpochMilli() : Long.MIN_VALUE;
            long sampleMs = validSorted.get(ti).timestamp().toInstant().toEpochMilli();
            if (storedMs <= sampleMs) {
                result.add(sortedStored.get(si++));
            } else {
                lastBackfillMs = maybeAppendBackfill(result, incident, validSorted.get(ti++), sampleMs, storedMs, lastBackfillMs);
            }
        }
        while (si < sortedStored.size()) result.add(sortedStored.get(si++));
        while (ti < validSorted.size()) {
            TelemetryStreamVm sample = validSorted.get(ti++);
            lastBackfillMs = maybeAppendBackfill(result, incident, sample, sample.timestamp().toInstant().toEpochMilli(), Long.MAX_VALUE, lastBackfillMs);
        }
        return result;
    }

    private Long maybeAppendBackfill(
            List<BlackboxEntryVm> result, EmergencyIncident incident, TelemetryStreamVm sample,
            long sampleMs, long nextStoredMs, Long lastBackfillMs) {
        boolean prevCollision = !result.isEmpty() && result.getLast().timestamp() != null
                && (sampleMs - result.getLast().timestamp().toInstant().toEpochMilli()) < DEDUP_TOLERANCE_MS;
        boolean nextCollision = nextStoredMs != Long.MAX_VALUE && (nextStoredMs - sampleMs) < DEDUP_TOLERANCE_MS;
        boolean backfillCollision = lastBackfillMs != null && (sampleMs - lastBackfillMs) < DEDUP_TOLERANCE_MS;
        if (!prevCollision && !nextCollision && !backfillCollision) {
            BlackboxEntryVm vm = blackboxMapper.toBackfillVm(incident, sample);
            if (vm != null) {
                result.add(vm);
                return sampleMs;
            }
        }
        return lastBackfillMs;
    }

    private static boolean isValidSampleInWindow(TelemetryStreamVm s, ZonedDateTime from, ZonedDateTime to) {
        return s != null && s.timestamp() != null && s.latitude() != null && s.longitude() != null
                && !s.timestamp().isBefore(from) && !s.timestamp().isAfter(to);
    }

    private static int findClosestSampleIndex(List<TelemetryStreamVm> sorted, long targetMs) {
        int lo = 0, hi = sorted.size() - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted.get(mid).timestamp().toInstant().toEpochMilli() < targetMs) lo = mid + 1;
            else hi = mid;
        }
        if (lo > 0 && Math.abs(sorted.get(lo - 1).timestamp().toInstant().toEpochMilli() - targetMs)
                < Math.abs(sorted.get(lo).timestamp().toInstant().toEpochMilli() - targetMs)) {
            return lo - 1;
        }
        return lo;
    }

    private static String trimOrNull(String value) {
        return value != null && !value.isBlank() ? value.trim() : null;
    }
}
