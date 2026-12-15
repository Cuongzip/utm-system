package com.utm.safety.emergency.application;

import com.utm.safety.emergency.api.viewmodel.stats.EmergencyStatsVm;
import com.utm.safety.emergency.api.viewmodel.stats.EmergencyTrendVm;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class EmergencyIncidentAnalyticsUseCase {

    private final EmergencyIncidentRepository incidentRepo;

    public EmergencyIncidentAnalyticsUseCase(EmergencyIncidentRepository incidentRepo) {
        this.incidentRepo = incidentRepo;
    }

    @Transactional(readOnly = true)
    public EmergencyStatsVm getStats(ZonedDateTime from, ZonedDateTime to) {
        ZonedDateTime start = from != null ? from : ZonedDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        ZonedDateTime end = to != null ? to : ZonedDateTime.now();

        var statusCounts = incidentRepo.countByStatusGrouped(start, end).stream()
                .map(row -> new EmergencyStatsVm.StatusCountVm(
                        row[0] instanceof IncidentStatus s ? s.getValue() : String.valueOf(row[0]),
                        (Long) row[1]))
                .toList();
        var typeCounts = incidentRepo.countByTypeGrouped(start, end).stream()
                .map(row -> new EmergencyStatsVm.TypeCountVm(
                        row[0] instanceof EmergencyType t ? t.getValue() : String.valueOf(row[0]),
                        (Long) row[1]))
                .toList();
        var severityCounts = incidentRepo.countBySeverityGrouped(start, end).stream()
                .map(row -> new EmergencyStatsVm.SeverityCountVm(
                        row[0] instanceof EmergencySeverity sv ? sv.getValue() : String.valueOf(row[0]),
                        (Long) row[1]))
                .toList();
        var droneCounts = incidentRepo.countByDroneGrouped(start, end).stream()
                .map(row -> new EmergencyStatsVm.DroneCountVm(String.valueOf(row[0]), (Long) row[1]))
                .limit(10)
                .toList();
        var resolutionCounts = incidentRepo.countByResolutionGrouped(start, end).stream()
                .map(row -> new EmergencyStatsVm.ResolutionStatVm((Boolean) row[0], (Long) row[1]))
                .toList();
        Double rawAvgResponse = incidentRepo.calculateAvgResponseTimeSeconds(start, end);
        double avgResponseTimeSeconds = rawAvgResponse != null ? Math.round(rawAvgResponse * 100.0) / 100.0 : 0.0;
        return new EmergencyStatsVm(
                statusCounts, typeCounts, severityCounts, droneCounts, avgResponseTimeSeconds, resolutionCounts);
    }

    @Transactional(readOnly = true)
    public List<EmergencyTrendVm> getTrends(ZonedDateTime from, ZonedDateTime to, String interval) {
        ZonedDateTime start = from != null ? from : ZonedDateTime.now().minusDays(30);
        ZonedDateTime end = to != null ? to : ZonedDateTime.now();
        Specification<EmergencyIncident> spec = (root, query, cb) -> cb.between(root.get("detectedAt"), start, end);
        List<EmergencyIncident> incidents = incidentRepo.findAll(spec, Sort.by(Sort.Direction.ASC, "detectedAt"));

        DateTimeFormatter formatter = "month".equalsIgnoreCase(interval)
                ? DateTimeFormatter.ofPattern("yyyy-MM")
                : "week".equalsIgnoreCase(interval)
                        ? DateTimeFormatter.ofPattern("yyyy-'W'w")
                        : DateTimeFormatter.ofPattern("yyyy-MM-dd");

        Map<String, List<EmergencyIncident>> grouped = new LinkedHashMap<>();
        for (var inc : incidents) {
            grouped.computeIfAbsent(inc.getDetectedAt().format(formatter), k -> new ArrayList<>()).add(inc);
        }
        return grouped.entrySet().stream()
                .map(entry -> {
                    long warnings = entry.getValue().stream().filter(i -> i.getSeverity() == EmergencySeverity.WARNING).count();
                    long critical = entry.getValue().stream().filter(i -> i.getSeverity() == EmergencySeverity.CRITICAL).count();
                    long emergencies = entry.getValue().stream().filter(i -> i.getSeverity() == EmergencySeverity.EMERGENCY).count();
                    return new EmergencyTrendVm(entry.getKey(), entry.getValue().size(), warnings, critical, emergencies);
                })
                .toList();
    }
}
