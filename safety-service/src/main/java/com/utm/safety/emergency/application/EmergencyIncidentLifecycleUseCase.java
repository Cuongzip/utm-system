package com.utm.safety.emergency.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.safety.emergency.api.viewmodel.incident.IncidentPageVm;
import com.utm.safety.emergency.api.viewmodel.incident.RootCauseVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.OperationMode;
import com.utm.safety.emergency.domain.policy.EmergencyProtocolMatcher;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Component
@Slf4j
public class EmergencyIncidentLifecycleUseCase {

    private final EmergencyIncidentRepository incidentRepo;
    private final EmergencyIncidentMapper incidentMapper;
    private final DecisionEngineService decisionEngine;
    private final AlertCommandPort alertPort;
    private final EmergencyProtocolMatcher protocolMatcher;
    private final EmergencyNotificationBroadcaster broadcaster;
    private final EmergencyTransactionSupport txSupport;

    public EmergencyIncidentLifecycleUseCase(
            EmergencyIncidentRepository incidentRepo,
            EmergencyIncidentMapper incidentMapper,
            DecisionEngineService decisionEngine,
            AlertCommandPort alertPort,
            EmergencyProtocolMatcher protocolMatcher,
            EmergencyNotificationBroadcaster broadcaster,
            EmergencyTransactionSupport txSupport) {
        this.incidentRepo = incidentRepo;
        this.incidentMapper = incidentMapper;
        this.decisionEngine = decisionEngine;
        this.alertPort = alertPort;
        this.protocolMatcher = protocolMatcher;
        this.broadcaster = broadcaster;
        this.txSupport = txSupport;
    }

    public EmergencyIncidentVm createIncident(EmergencyIncidentPostVm postVm, String reportedBy) {
        String droneId = postVm.droneId().trim();
        EmergencyIncident saved = txSupport.runInTransaction(() -> persistOrEscalateIncident(postVm, reportedBy, droneId));
        decisionEngine.processEmergency(saved);
        return incidentMapper.toVm(saved);
    }

    @Transactional(readOnly = true)
    public IncidentPageVm searchIncidents(String status, EmergencySeverity severity, EmergencyType type, String droneId,
            ZonedDateTime from, ZonedDateTime to, int limit, int offset) {
        int pageLimit = limit > 0 ? limit : 50;
        int pageNumber = offset >= 0 ? offset / pageLimit : 0;
        Specification<EmergencyIncident> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                List<IncidentStatus> statuses = Arrays.stream(status.split(",")).map(String::trim)
                        .filter(s -> !s.isBlank()).map(IncidentStatus::fromValue).filter(Objects::nonNull).toList();
                if (!statuses.isEmpty()) predicates.add(root.get("status").in(statuses));
            }
            if (severity != null) predicates.add(cb.equal(root.get("severity"), severity));
            if (type != null) predicates.add(cb.equal(root.get("emergencyType"), type));
            if (droneId != null && !droneId.isBlank()) predicates.add(cb.equal(root.get("droneId"), droneId));
            if (from != null) predicates.add(cb.greaterThanOrEqualTo(root.get("detectedAt"), from));
            if (to != null) predicates.add(cb.lessThanOrEqualTo(root.get("detectedAt"), to));
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        Page<EmergencyIncident> page = incidentRepo.findAll(spec,
                PageRequest.of(pageNumber, pageLimit, Sort.by(Sort.Direction.DESC, "detectedAt")));
        return new IncidentPageVm(incidentMapper.toVmList(page.getContent()), page.getTotalElements(), pageLimit, offset);
    }

    @Transactional(readOnly = true)
    public List<EmergencyIncidentVm> getActiveIncidents() {
        return incidentMapper.toVmList(incidentRepo.findByStatusInOrderByDetectedAtDesc(EmergencyIncidentServiceImpl.OPEN_STATUSES));
    }

    @Transactional(readOnly = true)
    public EmergencyIncidentVm getIncidentById(String id) {
        EmergencyIncident incident = incidentRepo.findById(id)
                .or(() -> incidentRepo.findByIncidentNumber(id))
                .orElseThrow(() -> new NotFoundException(MessageCode.EMERGENCY_INCIDENT_NOT_FOUND, "id", id));
        return incidentMapper.toVm(incident);
    }

    @Transactional
    public EmergencyIncidentVm resolveIncident(String id, String resolvedBy, String resolutionNotes) {
        EmergencyIncident incident = incidentRepo.findById(id)
                .or(() -> incidentRepo.findByIncidentNumber(id))
                .orElseThrow(() -> new NotFoundException(MessageCode.EMERGENCY_INCIDENT_NOT_FOUND, "id", id));
        if (incident.getStatus() == IncidentStatus.RESOLVED || incident.getStatus() == IncidentStatus.REJECTED) {
            throw new BadRequestException(MessageCode.EMERGENCY_INCIDENT_ALREADY_RESOLVED, "id", incident.getId());
        }
        decisionEngine.cancelPendingConfirmation(incident.getId());
        String actor = (resolvedBy != null && !resolvedBy.isBlank()) ? resolvedBy.trim() : "operator";
        String notes = (resolutionNotes != null && !resolutionNotes.isBlank()) ? resolutionNotes.trim() : "Manually resolved by operator";

        incident.setStatus(IncidentStatus.RESOLVED);
        incident.setResolvedAt(ZonedDateTime.now());
        incident.setResolvedBy(actor);
        incident.setResolutionNotes(notes);
        txSupport.appendTimeline(incident, "incident_resolved", Map.of("resolvedBy", actor, "notes", notes));
        EmergencyIncident saved = incidentRepo.save(incident);
        EmergencyIncidentVm vm = incidentMapper.toVm(saved);
        txSupport.runAfterCommit(() -> {
            broadcaster.publishResolvedEvent(saved);
            broadcaster.broadcastIncidentVm(vm, saved.getDroneId(), saved.getFlightId());
            if (alertPort != null) alertPort.resolveByIncidentId(saved.getId(), notes);
        });
        return vm;
    }

    @Transactional
    public int resolveIncidentsByConflict(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) return 0;
        String targetConflictId = conflictId.trim();
        String notes = (resolutionNotes != null && !resolutionNotes.isBlank())
                ? resolutionNotes.trim() : "Clear of conflict: safe separation restored";
        List<EmergencyIncident> openIncidents = incidentRepo.findByStatusInOrderByDetectedAtDesc(EmergencyIncidentServiceImpl.OPEN_STATUSES);
        List<EmergencyIncident> toResolve = new ArrayList<>();
        ZonedDateTime now = ZonedDateTime.now();
        Map<String, Object> timelineData = Map.of("resolvedBy", "conflict-acas", "conflictId", targetConflictId, "notes", notes);
        for (EmergencyIncident incident : openIncidents) {
            Map<String, Object> data = incident.getDetectionData();
            if (data == null || !targetConflictId.equals(String.valueOf(data.get("conflictId")).trim())) continue;
            decisionEngine.cancelPendingConfirmation(incident.getId());
            incident.setStatus(IncidentStatus.RESOLVED);
            incident.setResolvedAt(now);
            incident.setResolvedBy("conflict-acas");
            incident.setResolutionNotes(notes);
            txSupport.appendTimeline(incident, "incident_resolved", timelineData);
            toResolve.add(incident);
        }
        if (toResolve.isEmpty()) return 0;
        List<EmergencyIncident> savedList = incidentRepo.saveAll(toResolve);
        List<EmergencyIncident> resolved = (savedList != null && !savedList.isEmpty()) ? savedList : toResolve;
        List<EmergencyIncidentVm> resolvedVms = resolved.stream().map(incidentMapper::toVm).toList();
        txSupport.runAfterCommit(() -> {
            for (int i = 0; i < resolved.size(); i++) {
                EmergencyIncident saved = resolved.get(i);
                broadcaster.publishResolvedEvent(saved);
                broadcaster.broadcastIncidentVm(resolvedVms.get(i), saved.getDroneId(), saved.getFlightId());
                if (alertPort != null && saved.getId() != null) alertPort.resolveByIncidentId(saved.getId(), notes);
            }
        });
        return resolved.size();
    }

    @Transactional
    public EmergencyIncidentVm updateRootCause(String id, RootCauseVm rootCauseVm) {
        EmergencyIncident incident = incidentRepo.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.EMERGENCY_INCIDENT_NOT_FOUND, "id", id));
        incidentMapper.updateEntityFromRootCauseVm(incident, rootCauseVm);
        EmergencyIncident saved = incidentRepo.save(incident);
        EmergencyIncidentVm vm = incidentMapper.toVm(saved);
        txSupport.runAfterCommit(() -> broadcaster.broadcastIncidentVm(vm, saved.getDroneId(), saved.getFlightId()));
        return vm;
    }

    private EmergencyIncident persistOrEscalateIncident(EmergencyIncidentPostVm postVm, String reportedBy, String droneId) {
        var existingOpen = incidentRepo.findFirstByDroneIdAndEmergencyTypeAndStatusInOrderByDetectedAtDesc(
                droneId, postVm.emergencyType(), EmergencyIncidentServiceImpl.OPEN_STATUSES);
        if (existingOpen.isPresent()) {
            EmergencyIncident existing = existingOpen.get();
            EmergencySeverity prev = existing.getSeverity();
            if (postVm.severity() != null && prev != null && postVm.severity().ordinal() > prev.ordinal()) {
                decisionEngine.cancelPendingConfirmation(existing.getId());
                existing.setSeverity(postVm.severity());
                if (postVm.message() != null && !postVm.message().isBlank()) existing.setMessage(postVm.message());
                EmergencyIncident mappedIncoming = incidentMapper.toEntity(postVm);
                Map<String, Object> mergedData = existing.getDetectionData() != null
                        ? new LinkedHashMap<>(existing.getDetectionData()) : new LinkedHashMap<>();
                if (mappedIncoming.getDetectionData() != null) mergedData.putAll(mappedIncoming.getDetectionData());
                existing.setDetectionData(mergedData);
                if (postVm.latitude() != null) existing.setLatitude(postVm.latitude());
                if (postVm.longitude() != null) existing.setLongitude(postVm.longitude());
                if (postVm.altitude() != null) existing.setAltitude(postVm.altitude());
                txSupport.appendTimeline(existing, "severity_escalated", Map.of(
                        "previousSeverity", prev.getValue(), "newSeverity", postVm.severity().getValue(),
                        "reportedBy", reportedBy != null && !reportedBy.isBlank() ? reportedBy : "system"));
                return incidentRepo.save(existing);
            }
            throw new DuplicatedException(MessageCode.EMERGENCY_INCIDENT_ALREADY_ACTIVE,
                    "droneId", droneId, "emergencyType", postVm.emergencyType().getValue(), "incidentId", existing.getId());
        }

        String incidentNumber;
        if (postVm.incidentNumber() == null || postVm.incidentNumber().trim().isBlank()) {
            incidentNumber = BusinessCodeGenerator.generateUnique(
                    CodePatternRule.EMERGENCY_INCIDENT, incidentRepo::existsByIncidentNumber);
        } else {
            incidentNumber = postVm.incidentNumber().trim().toUpperCase();
            if (incidentRepo.existsByIncidentNumber(incidentNumber)) {
                throw new DuplicatedException(MessageCode.INCIDENT_NUMBER_ALREADY_EXISTED, "incidentNumber", incidentNumber);
            }
        }
        EmergencyIncident entity = incidentMapper.toEntity(postVm);
        entity.setDroneId(droneId);
        if (entity.getFlightId() != null && entity.getFlightId().isBlank()) entity.setFlightId(null);
        entity.setIncidentNumber(incidentNumber);
        boolean delegated = protocolMatcher.isDelegatedFromConflict(entity.getDetectionData());
        entity.setStatus((!delegated && decisionEngine.getMode() == OperationMode.SUPERVISED)
                ? IncidentStatus.PENDING_CONFIRMATION : IncidentStatus.ACTIVE);
        entity.setCreatedBy(reportedBy != null && !reportedBy.isBlank() ? reportedBy : "system");
        return incidentRepo.save(entity);
    }
}
