package com.utm.safety.alert.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.safety.alert.api.viewmodel.alert.AlertListVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertVm;
import com.utm.safety.alert.domain.model.AlertSeverity;
import com.utm.safety.alert.domain.model.AlertStatus;
import com.utm.safety.alert.domain.model.AlertType;
import com.utm.safety.alert.infrastructure.mapper.AlertMapper;
import com.utm.safety.alert.infrastructure.persistence.entity.Alert;
import com.utm.safety.alert.infrastructure.persistence.repository.AlertRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class AlertQueryUseCase {

    private final AlertRepository alertRepository;
    private final AlertMapper alertMapper;

    public AlertQueryUseCase(AlertRepository alertRepository, AlertMapper alertMapper) {
        this.alertRepository = alertRepository;
        this.alertMapper = alertMapper;
    }

    @Transactional(readOnly = true)
    public AlertVm getAlertById(String id) {
        Alert alert = alertRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.ALERT_NOT_FOUND, "id", id));
        return alertMapper.toVm(alert);
    }

    @Transactional(readOnly = true)
    public AlertListVm getAlerts(
            String droneId,
            String flightId,
            String severity,
            String status,
            Boolean acknowledged,
            Boolean resolved,
            String alertType,
            int pageNo,
            int pageSize) {
        int safePage = Math.max(0, pageNo);
        int safeSize = (pageSize <= 0) ? 20 : Math.min(100, pageSize);
        PageRequest pageRequest = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdOn"));

        Specification<Alert> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (droneId != null && !droneId.isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            if (flightId != null && !flightId.isBlank()) {
                predicates.add(cb.equal(root.get("flightId"), flightId.trim()));
            }
            if (severity != null && !severity.isBlank()) {
                predicates.add(cb.equal(root.get("severity"), AlertSeverity.fromValue(severity)));
            }
            if (status != null && !status.isBlank()) {
                predicates.add(cb.equal(root.get("status"), AlertStatus.fromValue(status)));
            } else {
                if (resolved != null) {
                    predicates.add(resolved
                            ? cb.equal(root.get("status"), AlertStatus.RESOLVED)
                            : cb.notEqual(root.get("status"), AlertStatus.RESOLVED));
                }
                if (acknowledged != null) {
                    predicates.add(acknowledged
                            ? root.get("status").in(AlertStatus.ACKNOWLEDGED, AlertStatus.RESOLVED)
                            : cb.equal(root.get("status"), AlertStatus.ACTIVE));
                }
            }
            if (alertType != null && !alertType.isBlank()) {
                predicates.add(cb.equal(root.get("alertType"), AlertType.fromValue(alertType)));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        Page<Alert> page = alertRepository.findAll(spec, pageRequest);
        List<AlertVm> content = alertMapper.toVmList(page.getContent());
        return new AlertListVm(
                content,
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isLast());
    }

    @Transactional(readOnly = true)
    public List<AlertVm> getActiveAlerts() {
        return alertMapper.toVmList(alertRepository.findByStatusNotOrderByCreatedOnDesc(AlertStatus.RESOLVED));
    }
}
