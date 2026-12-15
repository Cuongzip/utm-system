package com.utm.conflict.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.conflict.api.viewmodel.client.AlertTriggerPostVm;
import com.utm.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.conflict.api.viewmodel.conflict.ConflictVm;
import com.utm.conflict.domain.model.ConflictSeverity;
import com.utm.conflict.domain.model.ConflictStatus;
import com.utm.conflict.domain.model.ConflictType;
import com.utm.conflict.domain.model.ResolutionStrategy;
import com.utm.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.conflict.infrastructure.client.ConflictAlertClient;
import com.utm.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.conflict.infrastructure.mapper.ConflictMapper;
import com.utm.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.conflict.infrastructure.persistence.repository.ConflictRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Service
@Slf4j
public class ConflictLifecycleUseCase {

    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED, ConflictStatus.NOTIFIED, ConflictStatus.ACKNOWLEDGED, ConflictStatus.RESOLVING);

    private final ConflictRepository conflictRepository;
    private final ConflictMapper conflictMapper;
    private final ConflictFlightClient flightClient;
    private final ConflictAlertClient alertClient;
    private final ResolutionRuleAdvisor resolutionRuleAdvisor;
    private final ObjectProvider<ConflictDetectionService> conflictDetectionServiceProvider;

    public ConflictLifecycleUseCase(
            ConflictRepository conflictRepository,
            ConflictMapper conflictMapper,
            ConflictFlightClient flightClient,
            ConflictAlertClient alertClient,
            ResolutionRuleAdvisor resolutionRuleAdvisor,
            ObjectProvider<ConflictDetectionService> conflictDetectionServiceProvider) {
        this.conflictRepository = conflictRepository;
        this.conflictMapper = conflictMapper;
        this.flightClient = flightClient;
        this.alertClient = alertClient;
        this.resolutionRuleAdvisor = resolutionRuleAdvisor;
        this.conflictDetectionServiceProvider = conflictDetectionServiceProvider;
    }

    @Transactional(readOnly = true)
    public List<ConflictVm> getAllConflicts(String status, String severity, String flightId) {
        ConflictStatus statusEnum = null;
        if (status != null && !status.isBlank()) {
            statusEnum = ConflictStatus.fromValue(status.trim());
            if (statusEnum == null) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Unsupported conflict status filter: " + status);
            }
        }
        ConflictSeverity severityEnum = null;
        if (severity != null && !severity.isBlank()) {
            severityEnum = ConflictSeverity.fromValue(severity.trim());
            if (severityEnum == null) {
                throw new BadRequestException(MessageCode.INVALID_ALERT_SEVERITY,
                        "Unsupported conflict severity filter: " + severity);
            }
        }
        String cleanFlightId = (flightId != null && !flightId.isBlank()) ? flightId.trim() : null;
        if (statusEnum == null && severityEnum == null && cleanFlightId == null) {
            return conflictMapper.toVmList(conflictRepository.findAllByOrderByDetectedAtDesc());
        }
        final ConflictStatus resolvedStatus = statusEnum;
        final ConflictSeverity resolvedSeverity = severityEnum;
        Specification<Conflict> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (resolvedStatus != null) predicates.add(cb.equal(root.get("status"), resolvedStatus));
            if (resolvedSeverity != null) predicates.add(cb.equal(root.get("severity"), resolvedSeverity));
            if (cleanFlightId != null) {
                predicates.add(cb.or(
                        cb.equal(root.get("primaryFlightId"), cleanFlightId),
                        cb.equal(root.get("secondaryFlightId"), cleanFlightId)));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return conflictMapper.toVmList(conflictRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "detectedAt")));
    }

    @Transactional(readOnly = true)
    public List<ConflictVm> getActiveConflicts() {
        return conflictMapper.toVmList(conflictRepository.findActivePrioritized(ACTIVE_STATUSES));
    }

    @Transactional(readOnly = true)
    public ConflictVm getConflictById(String id) {
        Conflict conflict = conflictRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", id));
        return conflictMapper.toVm(conflict);
    }

    @Transactional
    public ConflictVm createConflict(ConflictPostVm postVm, String createdBy) {
        ConflictType typeEnum = ConflictType.fromValue(postVm.conflictType());
        if (typeEnum == null) typeEnum = ConflictType.GEOFENCE_VIOLATION;

        String secondaryFlightId = (postVm.secondaryFlightId() != null && !postVm.secondaryFlightId().isBlank())
                ? postVm.secondaryFlightId().trim() : null;
        String airspaceZoneId = (postVm.airspaceZoneId() != null && !postVm.airspaceZoneId().isBlank())
                ? postVm.airspaceZoneId().trim() : null;

        ConflictType finalType = typeEnum;
        Optional<Conflict> matched;
        if (secondaryFlightId != null) {
            if (secondaryFlightId.equals(postVm.primaryFlightId().trim())) {
                throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                        "Primary and secondary flight IDs must be distinct");
            }
            matched = conflictRepository.findActiveBetweenFlights(
                    postVm.primaryFlightId().trim(), secondaryFlightId, ACTIVE_STATUSES).stream().findFirst();
        } else {
            matched = conflictRepository.findByPrimaryFlightIdAndStatusIn(postVm.primaryFlightId(), ACTIVE_STATUSES)
                    .stream()
                    .filter(c -> c.getSecondaryFlightId() == null)
                    .filter(c -> c.getConflictType() == finalType)
                    .filter(c -> airspaceZoneId == null || Objects.equals(airspaceZoneId, c.getAirspaceZoneId()))
                    .findFirst();
        }

        if (matched.isPresent()) {
            Conflict existing = matched.get();
            ConflictSeverity previousSeverity = existing.getSeverity();
            conflictMapper.updateEntityFromPostVm(existing, postVm);
            if (postVm.hubId() != null && !postVm.hubId().isBlank() && existing.getHubId() == null) {
                existing.setHubId(postVm.hubId().trim());
            }
            if (airspaceZoneId != null && existing.getAirspaceZoneId() == null) {
                existing.setAirspaceZoneId(airspaceZoneId);
            }
            Conflict saved = conflictRepository.save(existing);
            notifyDetector(saved);
            log.info("Updated existing active conflict {} ({}) for flight {}",
                    saved.getId(), saved.getConflictType(), saved.getPrimaryFlightId());
            if (previousSeverity != saved.getSeverity() || extractExplicitAlertType(postVm) != null) {
                runAfterCommit(() -> publishConflictAlert(saved, postVm));
            }
            return conflictMapper.toVm(saved);
        }

        Conflict entity = conflictMapper.toEntity(postVm,
                createdBy != null && !createdBy.isBlank() ? createdBy : "system");
        Conflict saved = conflictRepository.save(entity);
        notifyDetector(saved);
        log.warn("Created new conflict {} [{}-{}] for flight {}",
                saved.getId(), saved.getConflictType(), saved.getSeverity(), saved.getPrimaryFlightId());
        runAfterCommit(() -> publishConflictAlert(saved, postVm));
        return conflictMapper.toVm(saved);
    }

    @Transactional
    public ConflictVm acknowledgeConflict(String id, String acknowledgedBy) {
        Conflict conflict = conflictRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", id));
        if (conflict.getStatus() == ConflictStatus.DETECTED || conflict.getStatus() == ConflictStatus.NOTIFIED) {
            conflict.setStatus(ConflictStatus.ACKNOWLEDGED);
            log.info("Conflict {} acknowledged by {}", id, acknowledgedBy != null ? acknowledgedBy : "operator");
        }
        return conflictMapper.toVm(conflictRepository.save(conflict));
    }

    @Transactional
    public int resolveConformanceConflictsByFlight(String flightId, String reason) {
        if (flightId == null || flightId.isBlank()) return 0;
        List<Conflict> active = conflictRepository.findByPrimaryFlightIdAndStatusIn(flightId.trim(), ACTIVE_STATUSES)
                .stream()
                .filter(c -> c.getSecondaryFlightId() == null)
                .filter(c -> c.getConflictType() == ConflictType.GEOFENCE_VIOLATION
                        || c.getConflictType() == ConflictType.EQUIPMENT_FAILURE)
                .toList();
        if (active.isEmpty()) return 0;

        ZonedDateTime now = ZonedDateTime.now();
        for (Conflict conflict : active) {
            conflictMapper.markResolved(conflict, ResolutionStrategy.AUTO_CLEARED, conflict.getResolutionActions(),
                    "SYSTEM_AUTO", now);
        }
        List<Conflict> savedConflicts = conflictRepository.saveAll(active);
        List<String> resolvedIds = (savedConflicts != null ? savedConflicts : active).stream()
                .map(Conflict::getId).filter(Objects::nonNull).toList();
        String effectiveReason = (reason != null && !reason.isBlank())
                ? reason.trim() : "Flight returned to 4D corridor conformance";
        runAfterCommit(() -> {
            if (alertClient != null) {
                for (String resolvedId : resolvedIds) {
                    alertClient.autoResolveByConflict(resolvedId, effectiveReason);
                }
            }
        });
        log.info("Auto-resolved {} conformance conflict(s) for flight '{}'", active.size(), flightId);
        return active.size();
    }

    private void notifyDetector(Conflict saved) {
        ConflictDetectionService detector = conflictDetectionServiceProvider != null
                ? conflictDetectionServiceProvider.getIfAvailable() : null;
        if (detector == null || saved == null) return;
        boolean airspaceBreach = saved.getSecondaryFlightId() == null && saved.getConflictType() == ConflictType.AIRSPACE_BREACH;
        runAfterCommit(() -> detector.trackActiveConflict(saved.getPrimaryFlightId(), saved.getSecondaryFlightId(), airspaceBreach));
    }

    private void publishConflictAlert(Conflict conflict, ConflictPostVm postVm) {
        if (conflict == null || conflict.getId() == null || alertClient == null) return;
        String droneId = (postVm != null && postVm.data() != null && postVm.data().get("droneId") instanceof String d && !d.isBlank())
                ? d.trim() : null;
        if (droneId == null && flightClient != null && conflict.getPrimaryFlightId() != null && !conflict.getPrimaryFlightId().isBlank()) {
            FlightBriefVm flight = flightClient.getFlightById(conflict.getPrimaryFlightId());
            if (flight != null && flight.droneId() != null && !flight.droneId().isBlank()) {
                droneId = flight.droneId().trim();
            }
        }
        String alertType = extractExplicitAlertType(postVm);
        if (alertType == null) {
            alertType = resolutionRuleAdvisor.mapConflictToAlertType(conflict.getConflictType(), conflict.getSeverity());
        }
        String alertSeverity = resolutionRuleAdvisor.mapConflictToAlertSeverity(conflict.getSeverity());
        String message = (conflict.getDescription() != null && !conflict.getDescription().isBlank())
                ? conflict.getDescription()
                : String.format("Operational conflict [%s] detected for flight %s",
                        conflict.getConflictType() != null ? conflict.getConflictType().getValue() : "conflict",
                        conflict.getPrimaryFlightId());
        Map<String, Object> details = new LinkedHashMap<>();
        if (conflict.getConflictType() != null) details.put("conflictType", conflict.getConflictType().getValue());
        if (conflict.getLocationLat() != null) details.put("latitude", conflict.getLocationLat());
        if (conflict.getLocationLon() != null) details.put("longitude", conflict.getLocationLon());
        if (conflict.getAltitude() != null) details.put("altitude", conflict.getAltitude());
        if (conflict.getSeparationDistance() != null) details.put("separationDistance", conflict.getSeparationDistance());
        alertClient.triggerAlert(new AlertTriggerPostVm(alertType, alertSeverity, conflict.getPrimaryFlightId(),
                droneId, conflict.getHubId(), conflict.getId(), null, message, details.isEmpty() ? null : details));
    }

    private static String extractExplicitAlertType(ConflictPostVm postVm) {
        if (postVm == null || postVm.data() == null) return null;
        Object raw = postVm.data().get("alertType");
        return raw instanceof String str && !str.isBlank() ? str.trim() : null;
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
