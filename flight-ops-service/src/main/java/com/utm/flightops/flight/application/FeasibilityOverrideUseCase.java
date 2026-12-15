package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityOverridePostVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
@Slf4j
public class FeasibilityOverrideUseCase {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final DroneClientService droneClientService;
    private final FlightStateMachine stateMachine;
    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<AirspaceClientService> airspaceClientProvider;
    private final ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider;
    private final ObjectProvider<SoraAssessmentService> soraServiceProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;

    public FeasibilityOverrideUseCase(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            FlightStateMachine stateMachine,
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<AirspaceClientService> airspaceClientProvider,
            ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider,
            ObjectProvider<SoraAssessmentService> soraServiceProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.flightRepository = flightRepository;
        this.flightMapper = flightMapper;
        this.droneClientService = droneClientService;
        this.stateMachine = stateMachine;
        this.eventPublisherProvider = eventPublisherProvider;
        this.airspaceClientProvider = airspaceClientProvider;
        this.trajectory4DCheckerProvider = trajectory4DCheckerProvider;
        this.soraServiceProvider = soraServiceProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
    }

    public FlightVm overrideFeasibility(String flightId, FeasibilityOverridePostVm request) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
        validateOverridableStatus(flight);

        boolean pendingAuthorization = flight.getAuthorizationStatus() == FlightAuthorizationStatus.PENDING;
        SoraAssessmentService soraService = resolve(soraServiceProvider);
        AirspaceClientService airspaceClient = resolve(airspaceClientProvider);
        LocalTrajectory4DChecker trajectory4DChecker = resolve(trajectory4DCheckerProvider);

        DroneBriefVm resolvedDroneBrief = null;
        SoraAssessmentVm assessedSora = null;
        if (pendingAuthorization) {
            List<String> missingAnnexIv = stateMachine.findMissingAnnexIvFields(
                    flight.getOperationCategory(), flight.getLostC2LinkProcedure(),
                    flight.getIdentificationTechnology(), flight.getCorridorRadiusM(), flight.getAltitudeBufferM());
            if (!missingAnnexIv.isEmpty()) {
                throw new BadRequestException(MessageCode.FLIGHT_ANNEX_IV_INCOMPLETE,
                        "missingFields", String.join(", ", missingAnnexIv));
            }
            if (flight.getSailLevel() == SailLevel.CERTIFIED
                    || (flight.getSoraAssessmentJson() != null
                            && Boolean.TRUE.equals(flight.getSoraAssessmentJson().certifiedCategoryRequired()))) {
                throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                        "finalGrc", flight.getFinalGrc() != null ? String.valueOf(flight.getFinalGrc()) : "8+");
            }
            SecurityContext callerContext = SecurityContextHolder.getContext();
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                CompletableFuture<DroneBriefVm> droneFuture = (soraService != null
                        && droneClientService != null && flight.getDroneId() != null)
                                ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                                        () -> droneClientService.getDroneById(flight.getDroneId()).orElse(null)), executor)
                                : CompletableFuture.completedFuture(null);
                CompletableFuture<Void> airspaceFuture = CompletableFuture.runAsync(
                        FlightApplicationSupport.withSecurityContextRunnable(callerContext,
                                () -> FlightAuthorizationSafetyGuard.validateAirspaceCompliance(airspaceClient, flight)),
                        executor);
                CompletableFuture<Void> conflictFuture = CompletableFuture.runAsync(
                        FlightApplicationSupport.withSecurityContextRunnable(callerContext,
                                () -> FlightAuthorizationSafetyGuard.validateStrategicTrajectoryDeconfliction(trajectory4DChecker, flight)),
                        executor);

                resolvedDroneBrief = FlightApplicationSupport.joinUnchecked(droneFuture);
                if (soraService != null) {
                    assessedSora = soraService.assess(flight, resolvedDroneBrief);
                    if (assessedSora != null && (assessedSora.sailLevel() == SailLevel.CERTIFIED
                            || Boolean.TRUE.equals(assessedSora.certifiedCategoryRequired()))) {
                        throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                                "finalGrc", assessedSora.finalGrc() != null ? String.valueOf(assessedSora.finalGrc()) : "8+");
                    }
                }
                FlightApplicationSupport.joinUnchecked(airspaceFuture);
                FlightApplicationSupport.joinUnchecked(conflictFuture);
            }
        }

        String approver = resolveApprover(request.approvedBy());
        String justification = String.format("Override by %s: %s", approver, request.reason().trim());
        final DroneBriefVm finalDrone = resolvedDroneBrief;
        final SoraAssessmentVm finalSora = assessedSora;
        AtomicBoolean newlyAuthorized = new AtomicBoolean(false);
        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);

        Flight saved;
        if (txTemplate != null) {
            saved = txTemplate.execute(status -> {
                Flight managed = flightRepository.findByIdForUpdate(flightId)
                        .or(() -> flightRepository.findById(flightId))
                        .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                validateOverridableStatus(managed);
                return applyOverrideAndSave(
                        managed, pendingAuthorization, justification, approver, finalDrone, finalSora, soraService, newlyAuthorized);
            });
        } else {
            saved = applyOverrideAndSave(
                    flight, pendingAuthorization, justification, approver, finalDrone, finalSora, soraService, newlyAuthorized);
        }
        log.info("Feasibility override applied to flight {} by {}", flightId, approver);
        return flightMapper.toVm(saved);
    }

    private void validateOverridableStatus(Flight flight) {
        if (!stateMachine.canOverrideFeasibility(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot override feasibility for an active, completed, cancelled, diverted, or emergency landing flight");
        }
    }

    private Flight applyOverrideAndSave(
            Flight target, boolean preValidatedPending, String justification, String approver,
            DroneBriefVm droneBrief, SoraAssessmentVm precomputedSora, SoraAssessmentService soraService,
            AtomicBoolean newlyAuthorized) {
        target.setFeasibilityOverride(justification);
        if (preValidatedPending && target.getAuthorizationStatus() == FlightAuthorizationStatus.PENDING) {
            if (soraService != null) {
                if (precomputedSora != null) soraService.applyAssessment(target, precomputedSora);
                else soraService.applyAssessment(target, droneBrief);
            }
            target.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            target.setStatus(FlightStatus.AUTHORIZED);
            target.setOperationalIntentState(OperationalIntentState.ACCEPTED);
            if (target.getAuthorizationUuid() == null || target.getAuthorizationUuid().isBlank()) {
                target.setAuthorizationUuid(UUID.randomUUID().toString());
            }
            if (target.getActivationDeadline() == null) {
                ZonedDateTime deadline = stateMachine.computeActivationDeadline(
                        target.getScheduledDeparture(), target.getScheduledArrival());
                if (deadline != null) {
                    target.setActivationDeadline(deadline);
                }
            }
            if (target.getAuthorizationNumber() == null || target.getAuthorizationNumber().isBlank()) {
                target.setAuthorizationNumber(BusinessCodeGenerator.generateUnique(
                        new CodePatternRule("AUTH", "yyyyMMdd", 4, "-"),
                        flightRepository::existsByAuthorizationNumber));
            }
            target.setAuthorizedBy(approver);
            target.setAuthorizedAt(ZonedDateTime.now());
            newlyAuthorized.set(true);
        }
        Flight persisted = flightRepository.save(target);
        if (newlyAuthorized.get()) {
            FlightApplicationSupport.publishEvent(resolve(eventPublisherProvider),
                    FlightLifecycleEvent.FLIGHT_AUTHORIZED, persisted, null, null, justification);
        }
        return persisted;
    }

    private static String resolveApprover(String fallbackApprover) {
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception ignored) {
            return fallbackApprover != null && !fallbackApprover.isBlank() ? fallbackApprover.trim() : "SYSTEM";
        }
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
