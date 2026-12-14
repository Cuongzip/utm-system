package com.utm.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flight.api.viewmodel.flight.FlightConformanceVm;
import com.utm.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flight.domain.model.FlightStatus;
import com.utm.flight.infrastructure.client.TelemetryClientService;
import com.utm.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flight.infrastructure.persistence.entity.Flight;
import com.utm.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flight.infrastructure.redis.ConformanceStateStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@Slf4j
public class ConformanceEvaluationUseCase {

    private final FlightRepository flightRepository;
    private final FlightConformanceRepository conformanceRepository;
    private final TelemetryClientService telemetryClientService;
    private final FlightConformanceMapper conformanceMapper;
    private final ConformanceStateStore stateStore;
    private final ConformanceSampleEvaluator sampleEvaluator;
    private final ConformanceNotificationDispatcher notificationDispatcher;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final ConformanceTuningConfig tuning;

    public ConformanceEvaluationUseCase(
            FlightRepository flightRepository,
            FlightConformanceRepository conformanceRepository,
            TelemetryClientService telemetryClientService,
            FlightConformanceMapper conformanceMapper,
            ConformanceStateStore stateStore,
            ConformanceSampleEvaluator sampleEvaluator,
            ConformanceNotificationDispatcher notificationDispatcher,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            @Value("${utm.conformance.telemetry-warning-timeout-sec:10}") long warningTimeoutSec,
            @Value("${utm.conformance.telemetry-contingent-timeout-sec:25}") long contingentTimeoutSec,
            @Value("${utm.conformance.min-safe-altitude-m:25.0}") double minSafeAltitudeM,
            @Value("${utm.conformance.contingency-transition-grace-sec:15}") long contingencyTransitionGraceSec,
            @Value("${utm.conformance.touchdown-confirm-sec:4}") long touchdownConfirmSec) {
        this.flightRepository = flightRepository;
        this.conformanceRepository = conformanceRepository;
        this.telemetryClientService = telemetryClientService;
        this.conformanceMapper = conformanceMapper;
        this.stateStore = stateStore;
        this.sampleEvaluator = sampleEvaluator;
        this.notificationDispatcher = notificationDispatcher;
        this.transactionTemplateProvider = transactionTemplateProvider;
        this.tuning = new ConformanceTuningConfig(
                warningTimeoutSec, contingentTimeoutSec, minSafeAltitudeM,
                Math.max(0L, contingencyTransitionGraceSec), Math.max(0L, touchdownConfirmSec));
    }

    @Transactional(readOnly = true)
    public FlightConformanceVm getConformance(String flightId) {
        FlightConformance conformance = conformanceRepository.findByFlightId(flightId)
                .orElseGet(() -> {
                    Flight flight = flightRepository.findById(flightId)
                            .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                    return conformanceMapper.toEntity(flight);
                });
        return conformanceMapper.toVm(conformance);
    }

    public FlightConformanceVm evaluateFlightConformance(String flightId) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
        Optional<TelemetryBriefVm> telemetryOpt = telemetryClientService.getLatestFlightTelemetry(flight.getId());
        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);
        EvaluationOutcome outcome = txTemplate != null
                ? txTemplate.execute(status -> {
                    Flight managed = flightRepository.findByIdForUpdate(flightId)
                            .or(() -> flightRepository.findById(flightId))
                            .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                    return evaluateAndPersist(managed, telemetryOpt);
                })
                : evaluateAndPersist(flight, telemetryOpt);
        if (outcome == null) {
            throw new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId);
        }
        notificationDispatcher.dispatchPostTxNotifications(outcome);
        return conformanceMapper.toVm(outcome.conformance());
    }

    public void checkActiveFlightsConformance() {
        List<Flight> queriedFlights = flightRepository.findByStatusIn(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED));
        List<Flight> activeFlights = queriedFlights != null ? queriedFlights : List.of();
        if (activeFlights.isEmpty()) {
            stateStore.clearAll();
            return;
        }
        Set<String> activeIds = new HashSet<>();
        for (Flight active : activeFlights) {
            if (active.getId() != null) {
                activeIds.add(active.getId());
            }
        }
        stateStore.retainOnlyActiveFlights(activeIds);
        Map<String, TelemetryBriefVm> activeTelemetry = telemetryClientService.getActiveTelemetryByFlight();
        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);
        for (Flight flight : activeFlights) {
            try {
                Optional<TelemetryBriefVm> telemetryOpt = Optional.ofNullable(activeTelemetry.get(flight.getId()))
                        .or(() -> telemetryClientService.getLatestFlightTelemetry(flight.getId()));
                EvaluationOutcome outcome = txTemplate != null
                        ? txTemplate.execute(status -> flightRepository.findByIdForUpdate(flight.getId())
                                .or(() -> flightRepository.findById(flight.getId()))
                                .filter(m -> m.getStatus() == FlightStatus.ACTIVE || m.getStatus() == FlightStatus.DIVERTED)
                                .map(m -> evaluateAndPersist(m, telemetryOpt))
                                .orElse(null))
                        : evaluateAndPersist(flight, telemetryOpt);
                if (outcome != null) {
                    notificationDispatcher.dispatchPostTxNotificationsAsync(outcome);
                }
            } catch (Exception ex) {
                log.error("Failed to evaluate conformance for flight '{}': {}", flight.getId(), ex.getMessage(), ex);
            }
        }
    }

    public void recordCommandedAltitudeOverride(String flightId, Double targetAltitudeM) {
        if (flightId != null && !flightId.isBlank() && targetAltitudeM != null) {
            stateStore.recordCommandedAltitudeOverride(flightId.trim(), Math.max(10.0, Math.min(500.0, targetAltitudeM)));
        }
    }

    public void clearCommandedAltitudeOverride(String flightId) {
        if (flightId != null && !flightId.isBlank()) {
            stateStore.clearCommandedAltitudeOverride(flightId.trim());
        }
    }

    public void releaseCommandedAltitudeOverrideWithGrace(String flightId, long graceSeconds) {
        if (flightId != null && !flightId.isBlank()) {
            long clampedSec = Math.max(5L, Math.min(120L, graceSeconds));
            stateStore.releaseCommandedAltitudeOverrideWithGrace(flightId.trim(), Instant.now().plusSeconds(clampedSec));
        }
    }

    public void recordContingencyCorridor(String flightId, List<List<Double>> corridorCoordinates) {
        if (flightId == null || flightId.isBlank() || corridorCoordinates == null || corridorCoordinates.size() < 2) {
            return;
        }
        List<List<Double>> sanitized = new ArrayList<>(corridorCoordinates.size());
        for (List<Double> pt : corridorCoordinates) {
            if (pt != null && pt.size() >= 2 && pt.get(0) != null && pt.get(1) != null) {
                sanitized.add(pt.size() >= 3 && pt.get(2) != null
                        ? List.of(pt.get(0), pt.get(1), pt.get(2))
                        : List.of(pt.get(0), pt.get(1)));
            }
        }
        if (sanitized.size() >= 2) {
            Instant graceUntil = tuning.contingencyTransitionGraceSec() > 0L
                    ? Instant.now().plusSeconds(tuning.contingencyTransitionGraceSec()) : null;
            stateStore.recordContingencyCorridor(flightId.trim(), List.copyOf(sanitized), graceUntil);
        }
    }

    public void clearContingencyCorridor(String flightId) {
        if (flightId != null && !flightId.isBlank()) {
            stateStore.clearContingencyCorridor(flightId.trim());
        }
    }

    Integer getLastMatchedSegmentIndex(String flightId) {
        return flightId != null ? stateStore.getLastMatchedSegmentIndex(flightId) : null;
    }

    private EvaluationOutcome evaluateAndPersist(Flight flight, Optional<TelemetryBriefVm> telemetryOpt) {
        EvaluationOutcome outcome = sampleEvaluator.evaluateAndPersistState(flight, telemetryOpt, tuning);
        notificationDispatcher.publishOutboxEventsInTransaction(outcome);
        return outcome;
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
