package com.utm.safety.alert.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.safety.alert.api.viewmodel.alert.AlertAcknowledgePostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertResolvePostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertVm;
import com.utm.safety.alert.domain.model.AlertSeverity;
import com.utm.safety.alert.domain.model.AlertStatus;
import com.utm.safety.alert.domain.model.AlertType;
import com.utm.safety.alert.infrastructure.mapper.AlertMapper;
import com.utm.safety.alert.infrastructure.persistence.entity.Alert;
import com.utm.safety.alert.infrastructure.persistence.repository.AlertRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class AlertLifecycleUseCase {

    private static final List<AlertStatus> OPEN_STATUSES = List.of(AlertStatus.ACTIVE, AlertStatus.ACKNOWLEDGED);

    private final AlertRepository alertRepository;
    private final AlertMapper alertMapper;
    private final AlertNotificationBroadcaster broadcaster;

    public AlertLifecycleUseCase(
            AlertRepository alertRepository,
            AlertMapper alertMapper,
            AlertNotificationBroadcaster broadcaster) {
        this.alertRepository = alertRepository;
        this.alertMapper = alertMapper;
        this.broadcaster = broadcaster;
    }

    @Transactional
    public AlertVm createAlert(AlertPostVm postVm) {
        AlertSeverity severity = postVm.severity() != null && !postVm.severity().isBlank()
                ? AlertSeverity.fromValue(postVm.severity())
                : AlertSeverity.HIGH;
        AlertType alertType = AlertType.fromValue(postVm.alertType());
        String cleanFlightId = trimBlankToNull(postVm.flightId());
        String cleanDroneId = trimBlankToNull(postVm.droneId());
        String cleanConflictId = trimBlankToNull(postVm.conflictId());
        String cleanIncidentId = trimBlankToNull(postVm.incidentId());

        Optional<Alert> existingOpen = findExistingOpenAlert(
                alertType, cleanFlightId, cleanDroneId, cleanConflictId, cleanIncidentId);
        if (existingOpen.isPresent()) {
            Alert existing = existingOpen.get();
            existing.setMessage(postVm.message());
            if (alertType != null && alertType != AlertType.OTHER) {
                existing.setAlertType(alertType);
            }
            if (severity != null && (existing.getSeverity() == null
                    || severity.ordinal() > existing.getSeverity().ordinal())) {
                existing.setSeverity(severity);
            }
            if (postVm.detailsJson() != null) {
                existing.setDetailsJson(postVm.detailsJson());
            }
            Alert updated = alertRepository.save(existing);
            AlertVm vm = alertMapper.toVm(updated);
            broadcaster.broadcastAlert(vm);
            return vm;
        }

        Alert alert = alertMapper.toEntity(postVm);
        alert.setAlertType(alertType);
        alert.setSeverity(severity);
        alert.setStatus(AlertStatus.ACTIVE);

        String creator = getCurrentUserSafely(null);
        if (alert.getCreatedBy() == null || alert.getCreatedBy().isBlank()) {
            alert.setCreatedBy(creator);
        }

        Alert savedAlert = alertRepository.save(alert);
        log.warn("Created operational alert [{}] for flight '{}', drone '{}', severity '{}': {}",
                savedAlert.getAlertType(), savedAlert.getFlightId(), savedAlert.getDroneId(),
                savedAlert.getSeverity(), savedAlert.getMessage());

        AlertVm vm = alertMapper.toVm(savedAlert);
        broadcaster.broadcastAlert(vm);
        return vm;
    }

    @Transactional
    public AlertVm acknowledgeAlert(String id, AlertAcknowledgePostVm acknowledgeVm) {
        Alert alert = alertRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.ALERT_NOT_FOUND, "id", id));

        if (alert.getStatus() == AlertStatus.RESOLVED) {
            throw new BadRequestException(MessageCode.ALERT_ALREADY_RESOLVED, "id", id);
        }

        alert.setAcknowledgedAt(ZonedDateTime.now());
        String operator = (acknowledgeVm != null && acknowledgeVm.acknowledgedBy() != null
                && !acknowledgeVm.acknowledgedBy().isBlank())
                        ? acknowledgeVm.acknowledgedBy().trim()
                        : getCurrentUserSafely(null);
        alert.setAcknowledgedBy(operator);

        if (alert.getStatus() == AlertStatus.ACTIVE) {
            alert.setStatus(AlertStatus.ACKNOWLEDGED);
        }

        if (acknowledgeVm != null && acknowledgeVm.note() != null && !acknowledgeVm.note().isBlank()) {
            String existingNotes = alert.getResolutionNotes() != null ? alert.getResolutionNotes() + "\n" : "";
            alert.setResolutionNotes(existingNotes + "[Ack Note by " + operator + "]: " + acknowledgeVm.note().trim());
        }

        Alert updated = alertRepository.save(alert);
        log.info("Alert '{}' acknowledged by operator '{}'", id, operator);
        AlertVm vm = alertMapper.toVm(updated);
        broadcaster.broadcastAlert(vm);
        return vm;
    }

    @Transactional
    public AlertVm resolveAlert(String id, AlertResolvePostVm resolveVm) {
        Alert alert = alertRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.ALERT_NOT_FOUND, "id", id));

        if (alert.getStatus() == AlertStatus.RESOLVED) {
            throw new BadRequestException(MessageCode.ALERT_ALREADY_RESOLVED, "id", id);
        }

        ZonedDateTime now = ZonedDateTime.now();
        alert.setResolvedAt(now);
        alert.setStatus(AlertStatus.RESOLVED);

        String operator = (resolveVm != null && resolveVm.resolvedBy() != null && !resolveVm.resolvedBy().isBlank())
                ? resolveVm.resolvedBy().trim()
                : getCurrentUserSafely(null);
        alert.setResolvedBy(operator);
        if (alert.getAcknowledgedAt() == null) {
            alert.setAcknowledgedAt(now);
            alert.setAcknowledgedBy(operator);
        }

        if (resolveVm != null && resolveVm.resolutionNotes() != null && !resolveVm.resolutionNotes().isBlank()) {
            String existingNotes = alert.getResolutionNotes() != null ? alert.getResolutionNotes() + "\n" : "";
            alert.setResolutionNotes(
                    existingNotes + "[Resolution by " + operator + "]: " + resolveVm.resolutionNotes().trim());
        }

        Alert updated = alertRepository.save(alert);
        log.info("Alert '{}' marked as RESOLVED by operator '{}'", id, operator);
        AlertVm vm = alertMapper.toVm(updated);
        broadcaster.broadcastAlert(vm);
        return vm;
    }

    @Transactional
    public int resolveByConflictId(String conflictId, String resolutionNotes) {
        if (conflictId == null || conflictId.isBlank()) {
            return 0;
        }
        List<Alert> openAlerts = alertRepository.findByConflictIdAndStatusIn(conflictId.trim(), OPEN_STATUSES);
        return bulkAutoResolve(openAlerts, resolutionNotes != null ? resolutionNotes : "Linked conflict resolved");
    }

    @Transactional
    public int resolveByIncidentId(String incidentId, String resolutionNotes) {
        if (incidentId == null || incidentId.isBlank()) {
            return 0;
        }
        List<Alert> openAlerts = alertRepository.findByIncidentIdAndStatusIn(incidentId.trim(), OPEN_STATUSES);
        return bulkAutoResolve(openAlerts,
                resolutionNotes != null ? resolutionNotes : "Linked emergency incident resolved");
    }

    private Optional<Alert> findExistingOpenAlert(
            AlertType alertType,
            String flightId,
            String droneId,
            String conflictId,
            String incidentId) {
        if (conflictId != null) {
            List<Alert> byConflict = alertRepository.findByConflictIdAndStatusIn(conflictId, OPEN_STATUSES);
            if (!byConflict.isEmpty()) {
                return Optional.of(byConflict.getFirst());
            }
        }
        if (incidentId != null) {
            List<Alert> byIncident = alertRepository.findByIncidentIdAndStatusIn(incidentId, OPEN_STATUSES);
            if (!byIncident.isEmpty()) {
                return Optional.of(byIncident.getFirst());
            }
        }
        if (flightId != null || droneId != null) {
            return alertRepository.findFirstByAlertTypeAndFlightIdAndDroneIdAndStatusInOrderByCreatedOnDesc(
                    alertType, flightId, droneId, OPEN_STATUSES);
        }
        return Optional.empty();
    }

    private int bulkAutoResolve(List<Alert> openAlerts, String notes) {
        if (openAlerts == null || openAlerts.isEmpty()) {
            return 0;
        }
        String actor = getCurrentUserSafely("SYSTEM_AUTO");
        ZonedDateTime now = ZonedDateTime.now();
        for (Alert alert : openAlerts) {
            alert.setStatus(AlertStatus.RESOLVED);
            alert.setResolvedAt(now);
            alert.setResolvedBy(actor);
            if (alert.getAcknowledgedAt() == null) {
                alert.setAcknowledgedAt(now);
                alert.setAcknowledgedBy(actor);
            }
            String existingNotes = alert.getResolutionNotes() != null ? alert.getResolutionNotes() + "\n" : "";
            alert.setResolutionNotes(existingNotes + "[Auto-Resolved]: " + notes);
        }
        List<Alert> savedAlerts = alertRepository.saveAll(openAlerts);
        broadcaster.broadcastAlerts(alertMapper.toVmList(savedAlerts));
        return openAlerts.size();
    }

    private static String trimBlankToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }

    private static String getCurrentUserSafely(String explicitUser) {
        if (explicitUser != null && !explicitUser.isBlank()) {
            return explicitUser.trim();
        }
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception ex) {
            var auth = AuthenticationUtils.getAuthentication();
            if (auth != null && auth.getName() != null && !auth.getName().isBlank()) {
                return auth.getName();
            }
        }
        return "SYSTEM";
    }
}
