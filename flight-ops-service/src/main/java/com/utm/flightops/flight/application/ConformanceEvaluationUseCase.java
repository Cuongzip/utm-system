package com.utm.flightops.flight.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightConformanceVm;
import com.utm.flightops.flight.application.ConformanceBatchCoordinator.PendingTransition;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.EvaluationOutcome;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.mapper.FlightConformanceMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightConformanceRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateSession;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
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
        return evaluateFlightConformanceAt(flightId, ZonedDateTime.now());
    }

    public FlightConformanceVm evaluateFlightConformanceAt(String flightId, ZonedDateTime now) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
        Optional<TelemetryBriefVm> telemetryOpt = telemetryClientService.getLatestFlightTelemetry(flight.getId());
        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);
        EvaluationOutcome outcome;
        try (ConformanceStateSession session = stateStore.openBatch(List.of(flight.getId()))) {
            try {
                outcome = txTemplate != null
                        ? txTemplate.execute(status -> {
                            Flight managed = flightRepository.findByIdForUpdate(flightId)
                                    .or(() -> flightRepository.findById(flightId))
                                    .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                            return evaluateAndPersist(managed, telemetryOpt, now);
                        })
                        : evaluateAndPersist(flight, telemetryOpt, now);
            } catch (RuntimeException ex) {
                session.discardFlight(flight.getId());
                throw ex;
            }
        }
        if (outcome == null) {
            throw new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId);
        }
        notificationDispatcher.dispatchPostTxNotifications(outcome);
        return conformanceMapper.toVm(outcome.conformance());
    }

    public void checkActiveFlightsConformance() {
        checkActiveFlightsConformanceAt(ZonedDateTime.now());
    }

    public void checkActiveFlightsConformanceAt(ZonedDateTime now) {
        List<Flight> queriedFlights = flightRepository.findByStatusIn(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED));
        List<Flight> activeFlights = queriedFlights != null ? queriedFlights : List.of();
        if (activeFlights.isEmpty()) {
            stateStore.clearAll();
            return;
        }
        Set<String> activeIds = new HashSet<>(activeFlights.size() * 2);
        for (Flight active : activeFlights) {
            if (active != null && active.getId() != null) {
                activeIds.add(active.getId());
            }
        }
        stateStore.retainOnlyActiveFlights(activeIds);
        Map<String, TelemetryBriefVm> activeTelemetry = telemetryClientService.getActiveTelemetryByFlight();
        Map<String, TelemetryBriefVm> batchTelemetry = activeTelemetry != null ? activeTelemetry : Map.of();
        Map<String, Optional<TelemetryBriefVm>> telemetryByFlight = new HashMap<>(activeFlights.size() * 2);
        for (Flight flight : activeFlights) {
            if (flight == null || flight.getId() == null) {
                continue;
            }
            try {
                TelemetryBriefVm cached = batchTelemetry.get(flight.getId());
                telemetryByFlight.put(flight.getId(), cached != null
                        ? Optional.of(cached)
                        : telemetryClientService.getLatestFlightTelemetry(flight.getId()));
            } catch (Exception ex) {
                log.error("Failed to fetch telemetry for flight '{}': {}", flight.getId(), ex.getMessage(), ex);
            }
        }

        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);
        List<EvaluationOutcome> outcomesToNotify = new ArrayList<>();
        try (ConformanceStateSession redisSession = stateStore.openBatch(activeIds)) {
            List<PendingTransition> transitions = txTemplate != null
                    ? txTemplate.execute(status -> ConformanceBatchCoordinator.evaluateSteadyStateBatch(
                            activeFlights, activeIds, telemetryByFlight, redisSession, tuning, now,
                            conformanceRepository, sampleEvaluator))
                    : ConformanceBatchCoordinator.evaluateSteadyStateBatch(
                            activeFlights, activeIds, telemetryByFlight, redisSession, tuning, now,
                            conformanceRepository, sampleEvaluator);
            if (transitions != null) {
                for (PendingTransition pending : transitions) {
                    Flight flight = pending.flight();
                    try {
                        EvaluationOutcome outcome = txTemplate != null
                                ? txTemplate.execute(status -> flightRepository.findByIdForUpdate(flight.getId())
                                        .or(() -> flightRepository.findById(flight.getId()))
                                        .filter(m -> m.getStatus() == FlightStatus.ACTIVE || m.getStatus() == FlightStatus.DIVERTED)
                                        .map(m -> evaluateAndPersist(m, pending.telemetryOpt(), now))
                                        .orElse(null))
                                : evaluateAndPersist(flight, pending.telemetryOpt(), now);
                        if (outcome != null) {
                            outcomesToNotify.add(outcome);
                        }
                    } catch (Exception ex) {
                        redisSession.discardFlight(flight.getId());
                        log.error("Failed to evaluate conformance for flight '{}': {}", flight.getId(), ex.getMessage(), ex);
                    }
                }
            }
        }
        for (EvaluationOutcome outcome : outcomesToNotify) {
            notificationDispatcher.dispatchPostTxNotificationsAsync(outcome);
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
        if (flightId == null || flightId.isBlank()) {
            return;
        }
        List<List<Double>> sanitized = FlightApplicationSupport.sanitizeCorridorCoordinates(corridorCoordinates);
        if (sanitized.size() >= 2) {
            Instant graceUntil = FlightApplicationSupport.resolveContingencyTransitionGraceUntil(
                    tuning.contingencyTransitionGraceSec());
            stateStore.recordContingencyCorridor(flightId.trim(), sanitized, graceUntil);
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

    private EvaluationOutcome evaluateAndPersist(Flight flight, Optional<TelemetryBriefVm> telemetryOpt, ZonedDateTime now) {
        EvaluationOutcome outcome = sampleEvaluator.evaluateAndPersistState(flight, telemetryOpt, tuning, now);
        notificationDispatcher.publishOutboxEventsInTransaction(outcome);
        return outcome;
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
