package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.application.port.ConflictStateStore;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.EffectiveAirspaceBreach;
import com.utm.safety.conflict.domain.policy.AirspaceBreachClassifier;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.alert.api.AlertCommandPort;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClient;
import com.utm.safety.conflict.infrastructure.mapper.ConflictDetectionMapper;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

@Component
@Slf4j
public class AirspaceBreachUseCase {

    private static final List<ConflictStatus> ACTIVE_STATUSES = List.of(
            ConflictStatus.DETECTED, ConflictStatus.NOTIFIED, ConflictStatus.ACKNOWLEDGED, ConflictStatus.RESOLVING);

    public record FlightTelemetryPair(FlightBriefVm flight, TelemetryBriefVm telemetry) {
    }

    public record ScanAirspaceOutcome(int newConflictsDetected, int resolvedConflictsCount) {
    }

    private final ConflictRepository conflictRepository;
    private final ConflictSnapshotService conflictSnapshotService;
    private final ConflictDetectionMapper conflictDetectionMapper;
    private final ConflictAirspaceClient airspaceClient;
    private final AlertCommandPort alertPort;
    private final ConflictStateStore stateStore;
    private final ConflictDomainAdapter domainAdapter;
    private final AirspaceBreachClassifier breachClassifier;
    private final ResolutionRuleAdvisor resolutionRuleAdvisor;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;

    public AirspaceBreachUseCase(
            ConflictRepository conflictRepository, ConflictSnapshotService conflictSnapshotService,
            ConflictDetectionMapper conflictDetectionMapper, ConflictAirspaceClient airspaceClient,
            AlertCommandPort alertPort, ConflictStateStore stateStore, ConflictDomainAdapter domainAdapter,
            AirspaceBreachClassifier breachClassifier, ResolutionRuleAdvisor resolutionRuleAdvisor,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.conflictRepository = conflictRepository;
        this.conflictSnapshotService = conflictSnapshotService;
        this.conflictDetectionMapper = conflictDetectionMapper;
        this.airspaceClient = airspaceClient;
        this.alertPort = alertPort;
        this.stateStore = stateStore;
        this.domainAdapter = domainAdapter;
        this.breachClassifier = breachClassifier;
        this.resolutionRuleAdvisor = resolutionRuleAdvisor;
        this.transactionTemplateProvider = transactionTemplateProvider;
    }

    public void evaluateLiveAirspace(TelemetryBriefVm incoming, FlightBriefVm currentFlight) {
        double incomingEffAlt = incoming.effectiveAltitudeM() != null ? incoming.effectiveAltitudeM() : 0.0;
        AirspaceCheckResponseVm airspaceCheck = checkCompliance(incoming.flightId(), incoming);
        EffectiveAirspaceBreach breach = classifyBreach(airspaceCheck, currentFlight, incoming, incoming.flightId());
        if (breach != null) {
            String breachedZoneId = breach.zoneId();
            String createdConflictId = runInTransaction(() -> {
                List<Conflict> existing = conflictRepository
                        .findByPrimaryFlightIdAndStatusIn(incoming.flightId(), ACTIVE_STATUSES)
                        .stream()
                        .filter(c -> c.getSecondaryFlightId() == null)
                        .filter(c -> c.getConflictType() == ConflictType.AIRSPACE_BREACH)
                        .filter(c -> breachedZoneId == null || c.getAirspaceZoneId() == null
                                || breachedZoneId.equals(c.getAirspaceZoneId()))
                        .toList();
                if (!existing.isEmpty()) {
                    return null;
                }
                Conflict single = conflictDetectionMapper.toLiveSingleFlightConflict(
                        incoming.flightId(), ConflictType.AIRSPACE_BREACH, breach.severity(),
                        incoming.latitude(), incoming.longitude(), incomingEffAlt, breach.description());
                single.setAirspaceZoneId(breach.zoneUuidOrNull());
                single.setEncounterGeometry(EncounterGeometry.AIRSPACE_OR_SINGLE);
                single.setPrimaryFlightId(incoming.flightId());
                single.setGiveWayFlightId(incoming.flightId());
                single.setRightOfWayRule("AIRSPACE_COMPLIANCE");
                domainAdapter.attachMessageMetadata(single, breach.messageKey(), breach.messageParams());
                single = conflictRepository.save(single);
                conflictSnapshotService.recordSnapshot(
                        single, incoming.latitude(), incoming.longitude(), incomingEffAlt,
                        null, null, null, 0.0, 0.0, 0, breach.severity());
                return single.getId();
            });
            stateStore.markOpenAirspaceBreach(incoming.flightId());
            if (createdConflictId != null) {
                alertPort.triggerAlert(domainAdapter.buildOperationalAlertPayload(
                        incoming.droneId(), incoming.flightId(), createdConflictId, "AIRSPACE_BREACH",
                        resolutionRuleAdvisor.mapConflictToAlertSeverity(breach.severity()), breach.alertMessage(),
                        incomingEffAlt, breach.thresholdAltitude() != null ? breach.thresholdAltitude() : 120.0,
                        breach.alertMessageKey(), breach.alertMessageParams()));
                log.warn("LIVE CONFLICT DETECTED: Airspace breach for flight {} ({})",
                        incoming.flightId(), breach.description());
            }
        } else if (airspaceCheck != null && stateStore.hasOpenAirspaceBreach(incoming.flightId())) {
            List<String> resolvedIds = runInTransaction(() -> {
                List<Conflict> openBreaches = conflictRepository
                        .findByPrimaryFlightIdAndStatusIn(incoming.flightId(), ACTIVE_STATUSES)
                        .stream()
                        .filter(c -> c.getSecondaryFlightId() == null
                                && c.getConflictType() == ConflictType.AIRSPACE_BREACH)
                        .toList();
                List<String> ids = new ArrayList<>();
                for (Conflict open : openBreaches) {
                    conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
                    conflictRepository.save(open);
                    ids.add(open.getId());
                }
                return ids;
            });
            stateStore.clearOpenAirspaceBreach(incoming.flightId());
            if (resolvedIds != null) {
                for (String resolvedId : resolvedIds) {
                    alertPort.resolveByConflictId(resolvedId, "Flight exited restricted or non-compliant airspace band");
                    log.info("LIVE AIRSPACE BREACH AUTO-RESOLVED: Conflict {} cleared airspace band", resolvedId);
                }
            }
        }
    }

    public ScanAirspaceOutcome evaluateScanAirspaceBatch(
            List<FlightTelemetryPair> flightDataList,
            Map<String, List<Conflict>> openAirspaceByFlight,
            Set<Conflict> handledOpenConflicts) {
        int newConflicts = 0;
        int resolvedConflicts = 0;
        List<AirspaceCheckResponseVm> checks = checkComplianceBatch(flightDataList);
        for (int i = 0; i < flightDataList.size(); i++) {
            FlightTelemetryPair ft = flightDataList.get(i);
            AirspaceCheckResponseVm check = checks.get(i);
            EffectiveAirspaceBreach breach = classifyBreach(check, ft.flight(), ft.telemetry(), ft.flight().flightNumber());
            List<Conflict> openForFlight = openAirspaceByFlight.getOrDefault(ft.flight().id(), Collections.emptyList());
            if (breach != null) {
                String breachedZoneId = breach.zoneId();
                boolean alreadyOpen = openForFlight.stream().anyMatch(
                        c -> breachedZoneId == null || c.getAirspaceZoneId() == null || breachedZoneId.equals(c.getAirspaceZoneId()));
                if (!alreadyOpen) {
                    Conflict savedSingle = runInTransaction(() -> {
                        Conflict single = conflictDetectionMapper.toSingleFlightConflict(
                                ft.flight(), ConflictType.AIRSPACE_BREACH, breach.severity(),
                                ft.telemetry().latitude(), ft.telemetry().longitude(), ft.telemetry().effectiveAltitudeM(),
                                breach.description());
                        single.setAirspaceZoneId(breach.zoneUuidOrNull());
                        single.setEncounterGeometry(EncounterGeometry.AIRSPACE_OR_SINGLE);
                        single.setGiveWayFlightId(ft.flight().id());
                        single.setRightOfWayRule("AIRSPACE_COMPLIANCE");
                        domainAdapter.attachMessageMetadata(single, breach.messageKey(), breach.messageParams());
                        single = conflictRepository.save(single);
                        conflictSnapshotService.recordSnapshot(
                                single, ft.telemetry().latitude(), ft.telemetry().longitude(), ft.telemetry().effectiveAltitudeM(),
                                null, null, null, 0.0, 0.0, 0, breach.severity());
                        return single;
                    });
                    if (savedSingle != null) {
                        openAirspaceByFlight.computeIfAbsent(ft.flight().id(), k -> new ArrayList<>()).add(savedSingle);
                        stateStore.markOpenAirspaceBreach(ft.flight().id());
                        alertPort.triggerAlert(domainAdapter.buildOperationalAlertPayload(
                                ft.flight().droneId(), ft.flight().id(), savedSingle.getId(), "AIRSPACE_BREACH",
                                resolutionRuleAdvisor.mapConflictToAlertSeverity(breach.severity()), breach.alertMessage(),
                                ft.telemetry().effectiveAltitudeM(), breach.thresholdAltitude() != null ? breach.thresholdAltitude() : 120.0,
                                breach.alertMessageKey(), breach.alertMessageParams()));
                    }
                    newConflicts++;
                    log.warn("SINGLE-FLIGHT CONFLICT DETECTED: Flight {} ({}) breached airspace zone: {}",
                            ft.flight().flightNumber(), ft.flight().id(), breach.description());
                }
            } else if (check != null) {
                if (!openForFlight.isEmpty()) {
                    runInTransaction(() -> {
                        for (Conflict open : openForFlight) {
                            conflictDetectionMapper.resolveConflictAuto(open, "SYSTEM_AUTO");
                            conflictRepository.save(open);
                        }
                        return null;
                    });
                    for (Conflict open : openForFlight) {
                        handledOpenConflicts.add(open);
                        resolvedConflicts++;
                        alertPort.resolveByConflictId(open.getId(), "Flight exited restricted or non-compliant airspace band");
                    }
                }
                openAirspaceByFlight.remove(ft.flight().id());
                if (!openForFlight.isEmpty() || stateStore.hasOpenAirspaceBreach(ft.flight().id())) {
                    stateStore.clearOpenAirspaceBreach(ft.flight().id());
                }
            }
        }
        return new ScanAirspaceOutcome(newConflicts, resolvedConflicts);
    }

    private AirspaceCheckResponseVm checkCompliance(String flightId, TelemetryBriefVm telemetry) {
        if (telemetry == null || telemetry.latitude() == null || telemetry.longitude() == null) {
            return null;
        }
        Double effAlt = telemetry.effectiveAltitudeM();
        if (flightId != null && !flightId.isBlank() && effAlt != null) {
            AirspaceCheckResponseVm cached = stateStore.getCachedSafeAirspaceCheck(
                    flightId, telemetry.latitude(), telemetry.longitude(), effAlt);
            if (cached != null) {
                return cached;
            }
        }
        AirspaceCheckResponseVm response = airspaceClient.checkPoint(telemetry.latitude(), telemetry.longitude(), effAlt);
        if (flightId != null && !flightId.isBlank() && response != null && effAlt != null) {
            stateStore.cacheAirspaceCheck(flightId, telemetry.latitude(), telemetry.longitude(), effAlt, response);
        }
        return response;
    }

    private List<AirspaceCheckResponseVm> checkComplianceBatch(List<FlightTelemetryPair> flightDataList) {
        if (flightDataList == null || flightDataList.isEmpty()) return List.of();
        int size = flightDataList.size();
        if (size == 1) {
            FlightTelemetryPair only = flightDataList.getFirst();
            return Collections.singletonList(checkCompliance(only.flight().id(), only.telemetry()));
        }
        AirspaceCheckResponseVm[] results = new AirspaceCheckResponseVm[size];
        List<Integer> missingIndices = new ArrayList<>();
        List<AirspaceCheckPostVm> missingRequests = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            FlightTelemetryPair ft = flightDataList.get(i);
            TelemetryBriefVm tel = ft.telemetry();
            if (tel == null || tel.latitude() == null || tel.longitude() == null) continue;
            Double effAlt = tel.effectiveAltitudeM();
            String flightId = ft.flight().id();
            if (flightId != null && !flightId.isBlank() && effAlt != null) {
                AirspaceCheckResponseVm cached = stateStore.getCachedSafeAirspaceCheck(flightId, tel.latitude(), tel.longitude(), effAlt);
                if (cached != null) {
                    results[i] = cached;
                    continue;
                }
            }
            missingIndices.add(i);
            missingRequests.add(new AirspaceCheckPostVm(tel.latitude(), tel.longitude(), effAlt));
        }
        if (missingRequests.isEmpty()) return Arrays.asList(results);
        List<AirspaceCheckResponseVm> fetched = missingRequests.size() == 1
                ? Collections.singletonList(airspaceClient.checkPoint(
                        missingRequests.getFirst().lat(), missingRequests.getFirst().lon(), missingRequests.getFirst().alt()))
                : airspaceClient.checkPointsBatch(missingRequests);
        int returned = fetched != null ? Math.min(fetched.size(), missingIndices.size()) : 0;
        for (int k = 0; k < returned; k++) {
            AirspaceCheckResponseVm response = fetched.get(k);
            int idx = missingIndices.get(k);
            results[idx] = response;
            FlightTelemetryPair ft = flightDataList.get(idx);
            String flightId = ft.flight().id();
            Double effAlt = ft.telemetry().effectiveAltitudeM();
            if (flightId != null && !flightId.isBlank() && response != null && effAlt != null) {
                stateStore.cacheAirspaceCheck(flightId, ft.telemetry().latitude(), ft.telemetry().longitude(), effAlt, response);
            }
        }
        return Arrays.asList(results);
    }

    private EffectiveAirspaceBreach classifyBreach(
            AirspaceCheckResponseVm check, FlightBriefVm flight, TelemetryBriefVm telemetry, String fallbackLabel) {
        if (check == null) {
            return null;
        }
        return breachClassifier.extractEffectiveAirspaceViolation(
                check.safe(), check.violations(),
                domainAdapter.toFlightCandidate(flight),
                domainAdapter.toTelemetrySample(telemetry),
                fallbackLabel);
    }

    private <T> T runInTransaction(Supplier<T> supplier) {
        TransactionTemplate tt = transactionTemplateProvider != null ? transactionTemplateProvider.getIfAvailable() : null;
        return tt != null ? tt.execute(status -> supplier.get()) : supplier.get();
    }
}
