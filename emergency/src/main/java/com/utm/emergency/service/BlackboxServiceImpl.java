package com.utm.emergency.service;

import com.utm.emergency.mapper.BlackboxEntryMapper;
import com.utm.emergency.model.BlackboxEntry;
import com.utm.emergency.model.EmergencyIncident;
import com.utm.emergency.repository.BlackboxEntryRepository;
import com.utm.emergency.repository.EmergencyIncidentRepository;
import com.utm.emergency.service.client.TelemetryClientService;
import com.utm.emergency.viewmodel.blackbox.BlackboxEntryPostVm;
import com.utm.emergency.viewmodel.blackbox.BlackboxEntryVm;
import com.utm.emergency.viewmodel.client.TelemetryStreamVm;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Service
public class BlackboxServiceImpl implements BlackboxService {

    private static final long DEDUP_TOLERANCE_MS = 500L;

    private final BlackboxEntryRepository blackboxRepo;
    private final BlackboxEntryMapper blackboxMapper;
    private final SimpMessagingTemplate messagingTemplate;
    private final EmergencyIncidentRepository incidentRepo;
    private final TelemetryClientService telemetryClient;

    public BlackboxServiceImpl(
            BlackboxEntryRepository blackboxRepo,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate
    ) {
        this(blackboxRepo, blackboxMapper, messagingTemplate, null, null);
    }

    @Autowired
    public BlackboxServiceImpl(
            BlackboxEntryRepository blackboxRepo,
            BlackboxEntryMapper blackboxMapper,
            SimpMessagingTemplate messagingTemplate,
            @Autowired(required = false) EmergencyIncidentRepository incidentRepo,
            @Autowired(required = false) TelemetryClientService telemetryClient
    ) {
        this.blackboxRepo = blackboxRepo;
        this.blackboxMapper = blackboxMapper;
        this.messagingTemplate = messagingTemplate;
        this.incidentRepo = incidentRepo;
        this.telemetryClient = telemetryClient;
    }

    @Override
    @Transactional
    public BlackboxEntryVm recordEntry(BlackboxEntryPostVm postVm) {
        BlackboxEntry entry = blackboxMapper.toEntity(postVm);
        BlackboxEntry saved = blackboxRepo.save(entry);
        BlackboxEntryVm vm = blackboxMapper.toVm(saved);
        if (saved.getIncidentId() != null && !saved.getIncidentId().isBlank()) {
            messagingTemplate.convertAndSend("/topic/emergency/blackbox/" + saved.getIncidentId(), vm);
        }
        return vm;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlackboxEntryVm> getIncidentBlackbox(String incidentId, ZonedDateTime from, ZonedDateTime to) {
        List<BlackboxEntry> list;
        if (from != null && to != null) {
            list = blackboxRepo.findByIncidentIdAndTimestampBetweenOrderByTimestampAsc(incidentId, from, to);
        } else {
            list = blackboxRepo.findByIncidentIdOrderByTimestampAsc(incidentId);
        }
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
        ZonedDateTime windowStart = anchor.minusMinutes(5);
        ZonedDateTime windowEnd = anchor.plusMinutes(2);

        ZonedDateTime effectiveFrom = (from != null && from.isAfter(windowStart)) ? from : windowStart;
        ZonedDateTime effectiveTo = (to != null && to.isBefore(windowEnd)) ? to : windowEnd;
        if (effectiveFrom.isAfter(effectiveTo)) {
            return merged;
        }

        String flightId = incident.getFlightId() != null && !incident.getFlightId().isBlank()
                ? incident.getFlightId().trim()
                : null;
        String droneId = incident.getDroneId() != null && !incident.getDroneId().isBlank()
                ? incident.getDroneId().trim()
                : null;

        List<TelemetryStreamVm> history = List.of();
        if (flightId != null) {
            history = telemetryClient.getFlightHistory(flightId, effectiveFrom, effectiveTo);
        }
        if ((history == null || history.isEmpty()) && droneId != null) {
            List<TelemetryStreamVm> droneHistory = telemetryClient.getDroneHistory(droneId, effectiveFrom, effectiveTo);
            if (droneHistory != null && !droneHistory.isEmpty()) {
                history = droneHistory.stream()
                        .filter(s -> s != null && (flightId == null
                                || s.flightId() == null
                                || s.flightId().isBlank()
                                || flightId.equals(s.flightId().trim())))
                        .toList();
            }
        }

        if (history == null || history.isEmpty()) {
            return merged;
        }

        List<Long> occupiedEpochs = new ArrayList<>();
        for (BlackboxEntryVm vm : merged) {
            if (vm != null && vm.timestamp() != null) {
                occupiedEpochs.add(vm.timestamp().toInstant().toEpochMilli());
            }
        }

        List<TelemetryStreamVm> validSorted = history.stream()
                .filter(s -> s != null && s.timestamp() != null && s.latitude() != null && s.longitude() != null)
                .filter(s -> !s.timestamp().isBefore(effectiveFrom) && !s.timestamp().isAfter(effectiveTo))
                .sorted(Comparator.comparing(s -> s.timestamp().toInstant()))
                .toList();

        for (TelemetryStreamVm sample : validSorted) {
            long sampleMs = sample.timestamp().toInstant().toEpochMilli();
            boolean duplicate = occupiedEpochs.stream()
                    .anyMatch(existingMs -> Math.abs(existingMs - sampleMs) < DEDUP_TOLERANCE_MS);
            if (duplicate) {
                continue;
            }
            BlackboxEntryVm backfilledVm = blackboxMapper.toBackfillVm(incident, sample);
            if (backfilledVm != null) {
                merged.add(backfilledVm);
                occupiedEpochs.add(sampleMs);
            }
        }

        merged.sort(Comparator.comparing(
                vm -> vm.timestamp() != null ? vm.timestamp().toInstant() : java.time.Instant.EPOCH));
        return merged;
    }

    @Override
    @Transactional(readOnly = true)
    public List<BlackboxEntryVm> getFlightBlackbox(String flightId, ZonedDateTime from, ZonedDateTime to, int limit) {
        int pageLimit = (limit > 0 && limit <= 2000) ? limit : 1000;
        List<BlackboxEntry> list;
        if (from != null && to != null) {
            list = blackboxRepo.findByFlightIdAndTimestampBetweenOrderByTimestampAsc(flightId, from, to, PageRequest.of(0, pageLimit));
        } else {
            list = blackboxRepo.findByFlightIdOrderByTimestampAsc(flightId, PageRequest.of(0, pageLimit));
        }
        return blackboxMapper.toVmList(list);
    }
}