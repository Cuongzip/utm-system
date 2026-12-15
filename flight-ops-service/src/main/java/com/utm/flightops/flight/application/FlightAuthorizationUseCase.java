package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightRejectVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.HubPadInterval;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
@Slf4j
public class FlightAuthorizationUseCase {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final FlightStateMachine stateMachine;
    private final ObjectProvider<AirspaceClientService> airspaceClientProvider;
    private final ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider;
    private final ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider;
    private final ObjectProvider<SoraAssessmentService> soraServiceProvider;
    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;

    public FlightAuthorizationUseCase(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            FlightStateMachine stateMachine,
            ObjectProvider<AirspaceClientService> airspaceClientProvider,
            ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider,
            ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider,
            ObjectProvider<SoraAssessmentService> soraServiceProvider,
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.flightRepository = flightRepository;
        this.flightMapper = flightMapper;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
        this.stateMachine = stateMachine;
        this.airspaceClientProvider = airspaceClientProvider;
        this.weatherFeedReaderProvider = weatherFeedReaderProvider;
        this.trajectory4DCheckerProvider = trajectory4DCheckerProvider;
        this.soraServiceProvider = soraServiceProvider;
        this.eventPublisherProvider = eventPublisherProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
    }

    public FlightVm authorizeFlight(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));

        if (!stateMachine.canAuthorize(flight.getStatus(), flight.getAuthorizationStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only planned/scheduled flights with pending authorization can be authorized");
        }
        boolean hasOverride = flight.getFeasibilityOverride() != null && !flight.getFeasibilityOverride().isBlank();
        if (flight.getFeasibilityVerdict() == Verdict.NO_GO && !hasOverride) {
            throw new BadRequestException(MessageCode.FLIGHT_FEASIBILITY_OVERRIDE_REQUIRED,
                    "verdict", flight.getFeasibilityVerdict().getValue());
        }
        List<String> missingAnnexIv = stateMachine.findMissingAnnexIvFields(
                flight.getOperationCategory(), flight.getLostC2LinkProcedure(),
                flight.getIdentificationTechnology(), flight.getCorridorRadiusM(), flight.getAltitudeBufferM());
        if (!missingAnnexIv.isEmpty()) {
            throw new BadRequestException(MessageCode.FLIGHT_ANNEX_IV_INCOMPLETE,
                    "missingFields", String.join(", ", missingAnnexIv));
        }

        AirspaceClientService airspaceClient = resolve(airspaceClientProvider);
        WeatherFeedReader weatherFeedReader = resolve(weatherFeedReaderProvider);
        LocalTrajectory4DChecker trajectory4DChecker = resolve(trajectory4DCheckerProvider);
        SoraAssessmentService soraService = resolve(soraServiceProvider);
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        String depHubId = flight.getDepartureHubId();
        String arrHubId = flight.getArrivalHubId();
        SecurityContext callerContext = SecurityContextHolder.getContext();
        DroneBriefVm droneBrief;
        SoraAssessmentVm latestSora;
        List<String> preemptedIds;
        Map<String, Object> weatherSnap;

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<DroneBriefVm> droneFuture = (droneClientService != null && flight.getDroneId() != null)
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> droneClientService.getDroneById(flight.getDroneId()).orElse(null)), executor)
                    : CompletableFuture.completedFuture(null);
            CompletableFuture<Void> airspaceFuture = CompletableFuture.runAsync(
                    FlightApplicationSupport.withSecurityContextRunnable(callerContext,
                            () -> FlightAuthorizationSafetyGuard.validateAirspaceCompliance(airspaceClient, flight)),
                    executor);
            CompletableFuture<List<String>> conflictFuture = CompletableFuture.supplyAsync(
                    FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> FlightAuthorizationSafetyGuard.validateStrategicTrajectoryDeconfliction(trajectory4DChecker, flight)),
                    executor);
            CompletableFuture<Optional<HubBriefVm>> depHubFuture = (depHubId != null && !depHubId.isBlank() && hubClientService != null)
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> hubClientService.getHubById(depHubId)), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubBriefVm>> arrHubFuture = (arrHubId != null && !arrHubId.isBlank() && hubClientService != null)
                    ? (arrHubId.equals(depHubId) ? depHubFuture : CompletableFuture.supplyAsync(
                            FlightApplicationSupport.withSecurityContext(callerContext, () -> hubClientService.getHubById(arrHubId)), executor))
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<DegradedData<WeatherGoNoGoSnapshot>> weatherFuture = (weatherFeedReader != null && depHubId != null)
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> weatherFeedReader.getWeatherGoNoGo(depHubId)), executor)
                    : CompletableFuture.completedFuture(DegradedData.unavailable("weather-ais-redis"));

            droneBrief = FlightApplicationSupport.joinUnchecked(droneFuture);
            latestSora = soraService != null ? soraService.assess(flight, droneBrief) : flight.getSoraAssessmentJson();
            if ((latestSora != null && (latestSora.sailLevel() == SailLevel.CERTIFIED
                    || Boolean.TRUE.equals(latestSora.certifiedCategoryRequired())))
                    || flight.getSailLevel() == SailLevel.CERTIFIED) {
                Integer finalGrc = latestSora != null ? latestSora.finalGrc() : flight.getFinalGrc();
                throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                        "finalGrc", finalGrc != null ? String.valueOf(finalGrc) : "8+");
            }

            FlightApplicationSupport.joinUnchecked(airspaceFuture);
            preemptedIds = FlightApplicationSupport.joinUnchecked(conflictFuture);
            FlightAuthorizationSafetyGuard.validateHubCapacity(
                    flightRepository, stateMachine, flight, depHubId,
                    FlightApplicationSupport.joinUnchecked(depHubFuture).orElse(null), true);
            FlightAuthorizationSafetyGuard.validateHubCapacity(
                    flightRepository, stateMachine, flight, arrHubId,
                    FlightApplicationSupport.joinUnchecked(arrHubFuture).orElse(null), false);
            DegradedData<WeatherGoNoGoSnapshot> weatherData = FlightApplicationSupport.joinUnchecked(weatherFuture);
            FlightApplicationSupport.logWeatherDegradation("authorizeFlight", depHubId, weatherData);
            weatherSnap = FlightApplicationSupport.toWeatherSnapshot(weatherData);
        }

        if (!hasOverride && !Boolean.TRUE.equals(flight.getSpecialOperation())
                && weatherSnap != null && "NO_GO".equalsIgnoreCase(String.valueOf(weatherSnap.get("verdict")))) {
            throw new BadRequestException(MessageCode.FLIGHT_ACTIVATION_WEATHER_BLOCKED,
                    "hubId", flight.getDepartureHubId(), "verdict", "NO_GO");
        }

        final Map<String, Object> finalWeatherSnap = weatherSnap;
        final List<String> finalPreemptedIds = preemptedIds;
        final SoraAssessmentVm finalSora = latestSora;
        final DroneBriefVm finalDroneBrief = droneBrief;

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canAuthorize(target.getStatus(), target.getAuthorizationStatus())) {
                        throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                                "Only planned/scheduled flights with pending authorization can be authorized");
                    }
                    if (soraService != null) {
                        if (finalSora != null) soraService.applyAssessment(target, finalSora);
                        else soraService.applyAssessment(target, finalDroneBrief);
                    }
                    target.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
                    target.setStatus(FlightStatus.AUTHORIZED);
                    target.setOperationalIntentState(OperationalIntentState.ACCEPTED);
                    if (target.getAuthorizationUuid() == null || target.getAuthorizationUuid().isBlank()) {
                        target.setAuthorizationUuid(UUID.randomUUID().toString());
                    }
                    ZonedDateTime deadline = stateMachine.computeActivationDeadline(
                            target.getScheduledDeparture(), target.getScheduledArrival());
                    if (deadline != null) {
                        target.setActivationDeadline(deadline);
                    }
                    if (target.getAuthorizationNumber() == null || target.getAuthorizationNumber().isBlank()) {
                        target.setAuthorizationNumber(BusinessCodeGenerator.generateUnique(
                                new CodePatternRule("AUTH", "yyyyMMdd", 4, "-"),
                                flightRepository::existsByAuthorizationNumber));
                    }
                    try {
                        target.setAuthorizedBy(AuthenticationUtils.extractUserId());
                    } catch (Exception ignored) {
                        target.setAuthorizedBy("ATC");
                    }
                    target.setAuthorizedAt(ZonedDateTime.now());
                    if (finalWeatherSnap != null) {
                        target.setWeatherConditions(finalWeatherSnap);
                    }
                    if (finalPreemptedIds != null && !finalPreemptedIds.isEmpty()) {
                        String preemptionNote = "Volume4D priority preemption over flight(s): "
                                + String.join(", ", finalPreemptedIds);
                        target.setNotes(target.getNotes() != null && !target.getNotes().isBlank()
                                ? target.getNotes() + "\n" + preemptionNote
                                : preemptionNote);
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishEvent(publisher, FlightLifecycleEvent.FLIGHT_AUTHORIZED, persisted, null, null, null);
                    return persisted;
                });
        log.info("Flight ID: {} authorized by ATC", id);
        return flightMapper.toVm(savedFlight);
    }

    @Transactional
    public FlightVm rejectFlight(String id, FlightRejectVm rejectVm) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canReject(flight.getStatus(), flight.getAuthorizationStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot reject a flight that is active, completed, cancelled, or already rejected");
        }
        flight.setAuthorizationStatus(FlightAuthorizationStatus.REJECTED);
        flight.setStatus(FlightStatus.CANCELLED);
        flight.setOperationalIntentState(OperationalIntentState.ENDED);
        String reason = null;
        if (rejectVm != null && rejectVm.reason() != null && !rejectVm.reason().isBlank()) {
            reason = rejectVm.reason().trim();
            String updatedNotes = (flight.getNotes() != null ? flight.getNotes() + "\n" : "") + "Rejected reason: " + reason;
            flight.setNotes(updatedNotes);
        }
        Flight savedFlight = flightRepository.saveAndFlush(flight);
        FlightApplicationSupport.publishEvent(resolve(eventPublisherProvider),
                FlightLifecycleEvent.FLIGHT_REJECTED, savedFlight, null, null, reason);
        log.warn("Flight ID: {} was rejected by ATC", id);
        return flightMapper.toVm(savedFlight);
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
