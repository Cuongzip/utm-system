package com.utm.flight.service;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.generator.BusinessCodeGenerator;
import com.utm.commonlibrary.generator.CodePatternRule;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flight.config.FeasibilityConfig;
import com.utm.flight.kafka.FlightEventPublisher;
import com.utm.flight.mapper.FeasibilityMapper;
import com.utm.flight.mapper.FlightMapper;
import com.utm.flight.model.FeasibilityEvaluation;
import com.utm.flight.model.Flight;
import com.utm.flight.model.FlightWaypoint;
import com.utm.flight.model.GeoJsonLineString;
import com.utm.flight.model.enumeration.FlightAuthorizationStatus;
import com.utm.flight.model.enumeration.FlightStatus;
import com.utm.flight.model.enumeration.OperationalIntentState;
import com.utm.flight.model.enumeration.SailLevel;
import com.utm.flight.model.enumeration.Verdict;
import com.utm.flight.repository.FeasibilityEvaluationRepository;
import com.utm.flight.repository.FlightRepository;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flight.service.client.AirspaceClientService;
import com.utm.flight.service.client.DroneClientService;
import com.utm.flight.service.client.MissionClientService;
import com.utm.flight.viewmodel.client.DroneBriefVm;
import com.utm.flight.viewmodel.client.MissionBriefClientVm;
import com.utm.flight.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flight.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flight.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityEvaluationListVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityEvaluationVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityOverridePostVm;
import com.utm.flight.viewmodel.feasibility.FeasibilityResultVm;
import com.utm.flight.viewmodel.feasibility.MissionProfileVm;
import com.utm.flight.viewmodel.feasibility.StandaloneFeasibilityCheckPostVm;
import com.utm.flight.viewmodel.feasibility.WindUsedVm;
import com.utm.flight.viewmodel.flight.FlightVm;
import com.utm.flight.viewmodel.flight.SoraAssessmentVm;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

@Service
@Slf4j
public class FeasibilityServiceImpl implements FeasibilityService {

    private static final double EARTH_RADIUS_M = 6371000.0;

    private final FlightRepository flightRepository;
    private final FeasibilityEvaluationRepository evaluationRepository;
    private final EnergyModelService energyModelService;
    private final DroneClientService droneClientService;
    private final FeasibilityMapper feasibilityMapper;
    private final FlightMapper flightMapper;
    private final FlightEventPublisher flightEventPublisher;
    private final WeatherFeedReader weatherFeedReader;
    private final MissionClientService missionClientService;
    private final LlmReasoningClient llmReasoningClient;
    private final TransactionTemplate transactionTemplate;
    private final AirspaceClientService airspaceClientService;
    private final LocalTrajectory4DChecker trajectory4DChecker;
    private final SoraAssessmentService soraAssessmentService;
    private final ExecutorService llmEnrichmentExecutor = Executors.newVirtualThreadPerTaskExecutor();

    @PreDestroy
    void shutdownLlmEnrichmentExecutor() {
        llmEnrichmentExecutor.shutdown();
    }

    public FeasibilityServiceImpl(
            FlightRepository flightRepository,
            FeasibilityEvaluationRepository evaluationRepository,
            EnergyModelService energyModelService,
            DroneClientService droneClientService,
            FeasibilityMapper feasibilityMapper,
            FlightMapper flightMapper,
            FlightEventPublisher flightEventPublisher,
            WeatherFeedReader weatherFeedReader,
            MissionClientService missionClientService,
            LlmReasoningClient llmReasoningClient,
            TransactionTemplate transactionTemplate) {
        this(flightRepository, evaluationRepository, energyModelService, droneClientService,
                feasibilityMapper, flightMapper, flightEventPublisher, weatherFeedReader,
                missionClientService, llmReasoningClient, transactionTemplate, null, null, null);
    }

    public FeasibilityServiceImpl(
            FlightRepository flightRepository,
            FeasibilityEvaluationRepository evaluationRepository,
            EnergyModelService energyModelService,
            DroneClientService droneClientService,
            FeasibilityMapper feasibilityMapper,
            FlightMapper flightMapper,
            FlightEventPublisher flightEventPublisher,
            WeatherFeedReader weatherFeedReader,
            MissionClientService missionClientService,
            LlmReasoningClient llmReasoningClient,
            TransactionTemplate transactionTemplate,
            AirspaceClientService airspaceClientService,
            LocalTrajectory4DChecker trajectory4DChecker) {
        this(flightRepository, evaluationRepository, energyModelService, droneClientService,
                feasibilityMapper, flightMapper, flightEventPublisher, weatherFeedReader,
                missionClientService, llmReasoningClient, transactionTemplate,
                airspaceClientService, trajectory4DChecker, null);
    }

    @Autowired
    public FeasibilityServiceImpl(
            FlightRepository flightRepository,
            FeasibilityEvaluationRepository evaluationRepository,
            EnergyModelService energyModelService,
            DroneClientService droneClientService,
            FeasibilityMapper feasibilityMapper,
            FlightMapper flightMapper,
            @Autowired(required = false) FlightEventPublisher flightEventPublisher,
            @Autowired(required = false) WeatherFeedReader weatherFeedReader,
            @Autowired(required = false) MissionClientService missionClientService,
            @Autowired(required = false) LlmReasoningClient llmReasoningClient,
            @Autowired(required = false) TransactionTemplate transactionTemplate,
            @Autowired(required = false) AirspaceClientService airspaceClientService,
            @Autowired(required = false) LocalTrajectory4DChecker trajectory4DChecker,
            @Autowired(required = false) SoraAssessmentService soraAssessmentService) {
        this.flightRepository = flightRepository;
        this.evaluationRepository = evaluationRepository;
        this.energyModelService = energyModelService;
        this.droneClientService = droneClientService;
        this.feasibilityMapper = feasibilityMapper;
        this.flightMapper = flightMapper;
        this.flightEventPublisher = flightEventPublisher;
        this.weatherFeedReader = weatherFeedReader;
        this.missionClientService = missionClientService;
        this.llmReasoningClient = llmReasoningClient;
        this.transactionTemplate = transactionTemplate;
        this.airspaceClientService = airspaceClientService;
        this.trajectory4DChecker = trajectory4DChecker;
        this.soraAssessmentService = soraAssessmentService;
    }

    @Override
    public FeasibilityResultVm checkFeasibility(String flightId, FeasibilityCheckPostVm request) {
        return checkFeasibility(flightId, request, null, false);
    }

    @Override
    public FeasibilityResultVm checkFeasibility(
            String flightId,
            FeasibilityCheckPostVm request,
            DroneBriefVm preloadedDrone,
            boolean asyncLlmEnrichment) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));

        DroneEnergySpecVm droneSpec = preloadedDrone != null
                ? toDroneEnergySpec(preloadedDrone)
                : resolveDroneSpec(flight.getDroneId());
        if (flight.getExpectedInitialBatteryPct() != null
                && (flight.getStatus() == FlightStatus.PLANNED || flight.getStatus() == FlightStatus.SCHEDULED)) {
            droneSpec = new DroneEnergySpecVm(
                    droneSpec.batteryCapacityWh(),
                    droneSpec.hoverPowerW(),
                    droneSpec.cruisePowerW(),
                    droneSpec.cruiseSpeedMs(),
                    droneSpec.batteryHealthPct(),
                    droneSpec.windToleranceMs(),
                    droneSpec.maxPayloadKg(),
                    droneSpec.maxFlightTimeMin(),
                    flight.getExpectedInitialBatteryPct());
        }

        double distanceM = 0.0;
        if (request != null && request.distanceM() != null && request.distanceM() > 0) {
            distanceM = request.distanceM();
        } else {
            distanceM = calculateRouteDistance(flight.getPlannedRoute());
        }

        double hoverTimeS = resolveFlightHoverTime(request, flight);

        double payloadKg = (request != null && request.payloadKg() != null && request.payloadKg() >= 0)
                ? request.payloadKg()
                : (flight.getPayloadWeightKg() != null && flight.getPayloadWeightKg() >= 0
                        ? flight.getPayloadWeightKg()
                        : 0.0);

        Double windSpeedMs = null;
        Double windDirectionDeg = null;
        Double windGustMs = null;
        String windSource = "default";
        WeatherGoNoGoSnapshot weatherSnapshot = null;
        if (request != null && request.weatherOverride() != null && request.weatherOverride().windSpeedMs() != null) {
            windSpeedMs = Math.max(0.0, request.weatherOverride().windSpeedMs());
            windSource = "override";
        } else if (weatherFeedReader != null && flight.getDepartureHubId() != null) {
            DegradedData<WeatherGoNoGoSnapshot> weatherData = weatherFeedReader.getWeatherGoNoGo(flight.getDepartureHubId());
            if (weatherData != null && weatherData.isDegraded()) {
                log.warn("Degraded weather feed during feasibility evaluation for hub {}: status={}, sources={}",
                        flight.getDepartureHubId(), weatherData.status(), weatherData.degradedSources());
            }
            if (weatherData != null && weatherData.isAvailable()) {
                weatherSnapshot = weatherData.data();
                if (weatherSnapshot.windSpeedMs() != null) {
                    windSpeedMs = Math.max(0.0, weatherSnapshot.windSpeedMs());
                    windSource = weatherSnapshot.windSource() != null ? weatherSnapshot.windSource() : "metar";
                }
                if (weatherSnapshot.windDirectionDeg() != null) {
                    windDirectionDeg = weatherSnapshot.windDirectionDeg().doubleValue();
                }
                if (weatherSnapshot.windGustMs() != null && weatherSnapshot.windGustMs() > 0) {
                    windGustMs = weatherSnapshot.windGustMs();
                }
            }
        }

        List<List<Double>> routeCoords = flight.getPlannedRoute() != null ? flight.getPlannedRoute().coordinates() : null;
        MissionProfileVm missionProfile = new MissionProfileVm(distanceM, hoverTimeS, payloadKg, routeCoords);
        EnvConditionsVm envConditions = new EnvConditionsVm(windSpeedMs, windDirectionDeg, windGustMs);

        EnergyCalculationResultVm deterministic = energyModelService.calculateEnergy(droneSpec, missionProfile, envConditions);
        EnergyCalculationResultVm calculated = asyncLlmEnrichment
                ? deterministic
                : enrichExplanationWithLlm(deterministic, flight.getDroneId(), missionProfile, windSpeedMs, windSource);
        boolean hasWindOverride = request != null && request.weatherOverride() != null
                && request.weatherOverride().windSpeedMs() != null;
        EnergyCalculationResultVm result = applyWeatherNoGoIfNeeded(calculated, weatherSnapshot, hasWindOverride);

        final Double finalWindSpeedMs = windSpeedMs;
        String savedEvalId;
        if (transactionTemplate != null) {
            savedEvalId = transactionTemplate.execute(status -> {
                Flight managed = flightRepository.findById(flightId).orElse(flight);
                FeasibilityEvaluation evaluation = feasibilityMapper.toEntity(managed, result, finalWindSpeedMs);
                FeasibilityEvaluation persisted = evaluationRepository.save(evaluation);
                managed.setFeasibilityVerdict(result.verdict());
                flightRepository.save(managed);
                return persisted != null ? persisted.getId() : (evaluation != null ? evaluation.getId() : null);
            });
        } else {
            FeasibilityEvaluation evaluation = feasibilityMapper.toEntity(flight, result, finalWindSpeedMs);
            FeasibilityEvaluation persisted = evaluationRepository.save(evaluation);
            flight.setFeasibilityVerdict(result.verdict());
            flightRepository.save(flight);
            savedEvalId = persisted != null ? persisted.getId() : (evaluation != null ? evaluation.getId() : null);
        }
        if (asyncLlmEnrichment && savedEvalId != null && llmReasoningClient != null && llmReasoningClient.isEnabled()) {
            dispatchAsyncLlmEnrichment(savedEvalId, deterministic, flight.getDroneId(), missionProfile,
                    finalWindSpeedMs, windSource, weatherSnapshot, hasWindOverride);
        }

        WindUsedVm windUsed = new WindUsedVm(windSpeedMs != null ? windSpeedMs : 0.0, windSource);
        return feasibilityMapper.toResultVm(flight, result, windUsed);
    }

    @Override
    public FeasibilityResultVm checkStandaloneFeasibility(StandaloneFeasibilityCheckPostVm request) {
        String droneId = request.droneId().trim();
        DroneEnergySpecVm droneSpec = resolveDroneSpec(droneId);

        Optional<MissionBriefClientVm> missionOpt = Optional.empty();
        if (request.missionId() != null && !request.missionId().isBlank() && missionClientService != null) {
            missionOpt = missionClientService.getMissionById(request.missionId().trim());
        }

        double distanceM = resolveStandaloneDistance(request, missionOpt.orElse(null));
        double hoverTimeS = resolveStandaloneHoverTime(request, missionOpt.orElse(null));
        double payloadKg = resolveStandalonePayload(request, missionOpt.orElse(null));
        String hubId = request.departureHubId() != null && !request.departureHubId().isBlank()
                ? request.departureHubId().trim()
                : missionOpt.map(MissionBriefClientVm::departureHubId).orElse(null);

        Double windSpeedMs = null;
        Double windDirectionDeg = null;
        Double windGustMs = null;
        String windSource = "default";
        WeatherGoNoGoSnapshot weatherSnapshot = null;
        boolean hasWindOverride = request.windSpeedMs() != null;
        if (hasWindOverride) {
            windSpeedMs = Math.max(0.0, request.windSpeedMs());
            windSource = "override";
        } else if (weatherFeedReader != null && hubId != null) {
            DegradedData<WeatherGoNoGoSnapshot> weatherData = weatherFeedReader.getWeatherGoNoGo(hubId);
            if (weatherData != null && weatherData.isDegraded()) {
                log.warn("Degraded weather feed during standalone feasibility check for hub {}: status={}, sources={}",
                        hubId, weatherData.status(), weatherData.degradedSources());
            }
            if (weatherData != null && weatherData.isAvailable()) {
                weatherSnapshot = weatherData.data();
                if (weatherSnapshot.windSpeedMs() != null) {
                    windSpeedMs = Math.max(0.0, weatherSnapshot.windSpeedMs());
                    windSource = weatherSnapshot.windSource() != null ? weatherSnapshot.windSource() : "metar";
                }
                if (weatherSnapshot.windDirectionDeg() != null) {
                    windDirectionDeg = weatherSnapshot.windDirectionDeg().doubleValue();
                }
                if (weatherSnapshot.windGustMs() != null && weatherSnapshot.windGustMs() > 0) {
                    windGustMs = weatherSnapshot.windGustMs();
                }
            }
        }

        List<List<Double>> missionRouteCoords = extractMissionRouteCoordinates(missionOpt.orElse(null));
        MissionProfileVm missionProfile = new MissionProfileVm(distanceM, hoverTimeS, payloadKg, missionRouteCoords);
        EnvConditionsVm envConditions = new EnvConditionsVm(windSpeedMs, windDirectionDeg, windGustMs);

        EnergyCalculationResultVm calculated = enrichExplanationWithLlm(
                energyModelService.calculateEnergy(droneSpec, missionProfile, envConditions),
                droneId, missionProfile, windSpeedMs, windSource);
        EnergyCalculationResultVm result = applyWeatherNoGoIfNeeded(calculated, weatherSnapshot, hasWindOverride);

        final Double finalWindSpeedMs = windSpeedMs;
        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(status -> {
                FeasibilityEvaluation evaluation = feasibilityMapper.toEntity(null, droneId, result, finalWindSpeedMs);
                evaluationRepository.save(evaluation);
            });
        } else {
            FeasibilityEvaluation evaluation = feasibilityMapper.toEntity(null, droneId, result, finalWindSpeedMs);
            evaluationRepository.save(evaluation);
        }

        WindUsedVm windUsed = new WindUsedVm(windSpeedMs != null ? windSpeedMs : 0.0, windSource);
        return feasibilityMapper.toResultVm(null, droneId, result, windUsed);
    }

    private DroneEnergySpecVm resolveDroneSpec(String droneId) {
        return droneClientService.getDroneEnergySpec(droneId)
                .orElseGet(() -> new DroneEnergySpecVm(
                        500.0,
                        FeasibilityConfig.DEFAULT_HOVER_POWER_W,
                        FeasibilityConfig.DEFAULT_CRUISE_POWER_W,
                        FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS,
                        FeasibilityConfig.DEFAULT_BATTERY_HEALTH_PCT,
                        FeasibilityConfig.DEFAULT_WIND_TOLERANCE_MS,
                        FeasibilityConfig.DEFAULT_MAX_PAYLOAD_KG,
                        FeasibilityConfig.DEFAULT_MAX_FLIGHT_TIME_MIN));
    }

    private double resolveStandaloneDistance(StandaloneFeasibilityCheckPostVm request, MissionBriefClientVm mission) {
        if (request.distanceM() != null && request.distanceM() > 0) {
            return request.distanceM();
        }
        if (mission != null) {
            if (mission.estimatedDistance() != null && mission.estimatedDistance() > 0) {
                return mission.estimatedDistance();
            }
            if (mission.waypoints() != null && mission.waypoints().size() >= 2) {
                List<MissionBriefClientVm.MissionWaypointItemVm> sorted = mission.waypoints().stream()
                        .filter(wp -> wp.latitude() != null && wp.longitude() != null)
                        .sorted(Comparator.comparingInt(wp -> wp.sequence() != null ? wp.sequence() : 0))
                        .toList();
                double total = 0.0;
                for (int i = 0; i < sorted.size() - 1; i++) {
                    total += haversineMeters(
                            sorted.get(i).latitude(), sorted.get(i).longitude(),
                            sorted.get(i + 1).latitude(), sorted.get(i + 1).longitude());
                }
                return total;
            }
        }
        return 1000.0;
    }

    private double resolveFlightHoverTime(FeasibilityCheckPostVm request, Flight flight) {
        if (request != null && request.hoverTimeS() != null && request.hoverTimeS() >= 0) {
            return request.hoverTimeS();
        }
        if (flight != null && flight.getWaypoints() != null && !flight.getWaypoints().isEmpty()) {
            double totalHover = 0.0;
            for (FlightWaypoint wp : flight.getWaypoints()) {
                if (wp == null) {
                    continue;
                }
                if (wp.hoverDurationSec() != null && wp.hoverDurationSec() > 0) {
                    totalHover += wp.hoverDurationSec();
                } else if (wp.actions() != null) {
                    Object raw = wp.actions().get("durationS");
                    if (raw == null) {
                        raw = wp.actions().get("hoverDurationSec");
                    }
                    if (raw instanceof Number n && n.doubleValue() > 0) {
                        totalHover += n.doubleValue();
                    }
                }
            }
            if (totalHover > 0.0) {
                return totalHover;
            }
        }
        return FeasibilityConfig.DEFAULT_HOVER_TIME_S;
    }

    private List<List<Double>> extractMissionRouteCoordinates(MissionBriefClientVm mission) {
        if (mission == null || mission.waypoints() == null || mission.waypoints().size() < 2) {
            return null;
        }
        List<List<Double>> coords = mission.waypoints().stream()
                .filter(wp -> wp.latitude() != null && wp.longitude() != null)
                .sorted(Comparator.comparingInt(wp -> wp.sequence() != null ? wp.sequence() : 0))
                .map(wp -> wp.altitude() != null
                        ? List.of(wp.longitude(), wp.latitude(), wp.altitude())
                        : List.of(wp.longitude(), wp.latitude()))
                .toList();
        return coords.size() >= 2 ? coords : null;
    }

    private double resolveStandaloneHoverTime(StandaloneFeasibilityCheckPostVm request, MissionBriefClientVm mission) {
        if (request.hoverTimeS() != null && request.hoverTimeS() >= 0) {
            return request.hoverTimeS();
        }
        if (mission != null && mission.waypoints() != null && !mission.waypoints().isEmpty()) {
            int sumHover = mission.waypoints().stream()
                    .mapToInt(wp -> wp.hoverDurationSec() != null ? Math.max(0, wp.hoverDurationSec()) : 0)
                    .sum();
            if (sumHover > 0) {
                return sumHover;
            }
        }
        return FeasibilityConfig.DEFAULT_HOVER_TIME_S;
    }

    private double resolveStandalonePayload(StandaloneFeasibilityCheckPostVm request, MissionBriefClientVm mission) {
        if (request.payloadKg() != null && request.payloadKg() >= 0) {
            return request.payloadKg();
        }
        if (mission != null && mission.payloadWeightKg() != null && mission.payloadWeightKg() >= 0) {
            return mission.payloadWeightKg();
        }
        return 0.0;
    }

    private EnergyCalculationResultVm enrichExplanationWithLlm(
            EnergyCalculationResultVm deterministic,
            String droneId,
            MissionProfileVm profile,
            Double windSpeedMs,
            String windSource) {
        if (deterministic == null || llmReasoningClient == null || !llmReasoningClient.isEnabled()) {
            return deterministic;
        }
        boolean vi = LocaleUtils.isVietnamese();
        String systemPrompt = "You are a UTM pre-flight safety analyst. Explain the deterministic energy feasibility outcome concisely in 2 sentences without altering numbers or verdict."
                + (vi ? " Reply in concise, professional civil-aviation Vietnamese (Tiếng Việt)." : "");
        String userPrompt = String.format(
                "Drone=%s, Distance=%.0fm, Hover=%.0fs, Payload=%.2fkg, Wind=%.1fm/s (%s), Usable=%.1fWh, Required=%.1fWh, Margin=%.1f%%, Verdict=%s.",
                droneId, profile.distanceM(), profile.hoverTimeS(), profile.payloadKg(),
                windSpeedMs != null ? windSpeedMs : 0.0, windSource,
                deterministic.usableWh(), deterministic.requiredWh(),
                deterministic.marginPct(), deterministic.verdict());
        return llmReasoningClient.generateText(systemPrompt, userPrompt, 180)
                .map(llmText -> new EnergyCalculationResultVm(
                        deterministic.verdict(),
                        deterministic.marginPct(),
                        deterministic.usableWh(),
                        deterministic.requiredWh(),
                        deterministic.cruiseWh(),
                        deterministic.hoverWh(),
                        deterministic.climbWh(),
                        deterministic.payloadFactor(),
                        deterministic.windFactor(),
                        deterministic.confidence(),
                        deterministic.windExceeded(),
                        deterministic.solutions(),
                        llmText,
                        "llm"))
                .orElse(deterministic);
    }

    @Override
    public FlightVm overrideFeasibility(String flightId, FeasibilityOverridePostVm request) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
        validateOverridableStatus(flight);

        boolean pendingAuthorization = flight.getAuthorizationStatus() == FlightAuthorizationStatus.PENDING;
        DroneBriefVm resolvedDroneBrief = null;
        SoraAssessmentVm assessedSora = null;
        if (pendingAuthorization) {
            validateMandatoryAnnexIvFields(flight);
            if (flight.getSailLevel() == SailLevel.CERTIFIED
                    || (flight.getSoraAssessmentJson() != null
                            && Boolean.TRUE.equals(flight.getSoraAssessmentJson().certifiedCategoryRequired()))) {
                throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                        "finalGrc", flight.getFinalGrc() != null ? String.valueOf(flight.getFinalGrc()) : "8+");
            }
            SecurityContext callerContext = SecurityContextHolder.getContext();
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                CompletableFuture<DroneBriefVm> droneFuture = (soraAssessmentService != null
                        && droneClientService != null && flight.getDroneId() != null)
                                ? CompletableFuture.supplyAsync(
                                        withSecurityContext(callerContext,
                                                () -> droneClientService.getDroneById(flight.getDroneId()).orElse(null)),
                                        executor)
                                : CompletableFuture.completedFuture(null);
                CompletableFuture<Void> airspaceFuture = CompletableFuture.runAsync(
                        withSecurityContextRunnable(callerContext,
                                () -> FlightAuthorizationSafetyGuard.validateAirspaceCompliance(airspaceClientService, flight)),
                        executor);
                CompletableFuture<Void> conflictFuture = CompletableFuture.runAsync(
                        withSecurityContextRunnable(callerContext,
                                () -> FlightAuthorizationSafetyGuard.validateStrategicTrajectoryDeconfliction(trajectory4DChecker, flight)),
                        executor);

                resolvedDroneBrief = joinUnchecked(droneFuture);
                if (soraAssessmentService != null) {
                    assessedSora = soraAssessmentService.assess(flight, resolvedDroneBrief);
                    if (assessedSora != null && (assessedSora.sailLevel() == SailLevel.CERTIFIED
                            || Boolean.TRUE.equals(assessedSora.certifiedCategoryRequired()))) {
                        throw new BadRequestException(MessageCode.FLIGHT_SORA_CERTIFIED_REQUIRED,
                                "finalGrc", assessedSora.finalGrc() != null ? String.valueOf(assessedSora.finalGrc()) : "8+");
                    }
                }
                joinUnchecked(airspaceFuture);
                joinUnchecked(conflictFuture);
            }
        }

        String approver = resolveApprover(request.approvedBy());
        String justification = String.format("Override by %s: %s", approver, request.reason().trim());
        final DroneBriefVm finalDroneBrief = resolvedDroneBrief;
        final SoraAssessmentVm finalAssessedSora = assessedSora;
        AtomicBoolean newlyAuthorized = new AtomicBoolean(false);

        Flight saved;
        if (transactionTemplate != null) {
            saved = transactionTemplate.execute(status -> {
                Flight managed = flightRepository.findByIdForUpdate(flightId)
                        .or(() -> flightRepository.findById(flightId))
                        .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));
                validateOverridableStatus(managed);
                return applyOverrideAndSave(managed, pendingAuthorization, justification, approver, finalDroneBrief, finalAssessedSora, newlyAuthorized);
            });
        } else {
            saved = applyOverrideAndSave(flight, pendingAuthorization, justification, approver, finalDroneBrief, finalAssessedSora, newlyAuthorized);
        }
        log.info("Feasibility override applied to flight {} by {}", flightId, approver);
        return flightMapper.toVm(saved);
    }

    private String resolveApprover(String fallbackApprover) {
        try {
            return AuthenticationUtils.extractUserId();
        } catch (Exception ignored) {
        return fallbackApprover != null && !fallbackApprover.isBlank()
                ? fallbackApprover.trim()
                : "SYSTEM";
        }
    }

    private EnergyCalculationResultVm applyWeatherNoGoIfNeeded(
            EnergyCalculationResultVm calculated,
            WeatherGoNoGoSnapshot weather,
            boolean hasWindOverride) {
        if (calculated == null || hasWindOverride || weather == null
                || !"NO_GO".equalsIgnoreCase(weather.verdict())) {
            return calculated;
        }
        String weatherReasons = weather.reasons() != null && !weather.reasons().isEmpty()
                ? String.join("; ", weather.reasons())
                : "Adverse aviation weather conditions at departure hub";
        String combinedExplanation = calculated.explanation() != null && !calculated.explanation().isBlank()
                ? calculated.explanation() + " Weather NO_GO: " + weatherReasons
                : "Weather NO_GO: " + weatherReasons;
        List<LocalizedMessageVm> updatedMessages = new ArrayList<>(calculated.explanationMessages());
        updatedMessages.add(new LocalizedMessageVm(
                "FEASIBILITY_WEATHER_NOGO",
                Map.of("reasons", weatherReasons),
                "Weather NO_GO: " + weatherReasons));
        return new EnergyCalculationResultVm(
                Verdict.NO_GO,
                calculated.marginPct(),
                calculated.usableWh(),
                calculated.requiredWh(),
                calculated.cruiseWh(),
                calculated.hoverWh(),
                calculated.climbWh(),
                calculated.payloadFactor(),
                calculated.windFactor(),
                calculated.confidence(),
                calculated.windExceeded(),
                calculated.solutions(),
                combinedExplanation,
                calculated.explanationSource(),
                updatedMessages);
    }

    private void validateMandatoryAnnexIvFields(Flight flight) {
        List<String> missing = new ArrayList<>();
        if (flight.getOperationCategory() == null) {
            missing.add("operationCategory");
        }
        if (flight.getLostC2LinkProcedure() == null) {
            missing.add("lostC2LinkProcedure");
        }
        if (flight.getIdentificationTechnology() == null) {
            missing.add("identificationTechnology");
        }
        if (flight.getCorridorRadiusM() == null || flight.getCorridorRadiusM() < 1.0) {
            missing.add("corridorRadiusM");
        }
        if (flight.getAltitudeBufferM() == null || flight.getAltitudeBufferM() < 1.0) {
            missing.add("altitudeBufferM");
        }
        if (!missing.isEmpty()) {
            throw new BadRequestException(MessageCode.FLIGHT_ANNEX_IV_INCOMPLETE,
                    "missingFields", String.join(", ", missing));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public FeasibilityEvaluationListVm getHistory(String flightId, String droneId, int limit, int offset) {
        Specification<FeasibilityEvaluation> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (flightId != null && !flightId.isBlank()) {
                predicates.add(cb.equal(root.get("flight").get("id"), flightId.trim()));
            }
            if (droneId != null && !droneId.isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        if (limit <= 0) {
            List<FeasibilityEvaluation> all = evaluationRepository.findAll(spec,
                    Sort.by(Sort.Direction.DESC, "createdOn"));
            List<FeasibilityEvaluationVm> vms = feasibilityMapper.toEvaluationVmList(all);
            return FeasibilityEvaluationListVm.of(vms, all.size());
        }

        int pageIndex = Math.max(0, offset) / limit;
        PageRequest pageRequest = PageRequest.of(pageIndex, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<FeasibilityEvaluation> page = evaluationRepository.findAll(spec, pageRequest);

        List<FeasibilityEvaluationVm> vms = feasibilityMapper.toEvaluationVmList(page.getContent());
        return FeasibilityEvaluationListVm.of(vms, page.getTotalElements());
    }

    private double calculateRouteDistance(GeoJsonLineString route) {
        if (route == null || route.coordinates() == null || route.coordinates().size() < 2) {
            return 0.0;
        }

        List<List<Double>> coords = route.coordinates();
        double totalDistance = 0.0;
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> p1 = coords.get(i);
            List<Double> p2 = coords.get(i + 1);
            if (p1 != null && p1.size() >= 2 && p2 != null && p2.size() >= 2
                    && p1.get(0) != null && p1.get(1) != null && p2.get(0) != null && p2.get(1) != null) {
                totalDistance += haversineMeters(p1.get(1), p1.get(0), p2.get(1), p2.get(0));
            }
        }
        return totalDistance;
    }

    private double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        double c = 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
        return EARTH_RADIUS_M * c;
    }

    private static DroneEnergySpecVm toDroneEnergySpec(DroneBriefVm drone) {
        return new DroneEnergySpecVm(
                drone.batteryCapacityWh(),
                drone.hoverPowerW(),
                drone.cruisePowerW(),
                drone.cruiseSpeedMs(),
                drone.batteryHealthPct(),
                drone.windToleranceMs(),
                drone.maxPayload(),
                drone.maxFlightTimeMin(),
                drone.currentBatteryPct());
    }

    private void dispatchAsyncLlmEnrichment(
            String evaluationId,
            EnergyCalculationResultVm deterministic,
            String droneId,
            MissionProfileVm missionProfile,
            Double windSpeedMs,
            String windSource,
            WeatherGoNoGoSnapshot weatherSnapshot,
            boolean hasWindOverride) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        Locale callerLocale = LocaleUtils.currentLocale();
        Supplier<Void> wrapped = LocaleUtils.withLocale(callerLocale, withSecurityContext(callerContext, () -> {
            try {
                EnergyCalculationResultVm enriched = enrichExplanationWithLlm(
                        deterministic, droneId, missionProfile, windSpeedMs, windSource);
                if (enriched == null || !"llm".equals(enriched.explanationSource())) {
                    return null;
                }
                EnergyCalculationResultVm finalResult = applyWeatherNoGoIfNeeded(enriched, weatherSnapshot, hasWindOverride);
                Runnable update = () -> evaluationRepository.findById(evaluationId).ifPresent(eval -> {
                    eval.setExplanation(finalResult.explanation());
                    eval.setExplanationSource("llm");
                    evaluationRepository.save(eval);
                });
                if (transactionTemplate != null) {
                    transactionTemplate.executeWithoutResult(status -> update.run());
                } else {
                    update.run();
                }
            } catch (Exception ex) {
                log.warn("Async LLM feasibility explanation enrichment failed for evaluation {}: {}",
                        evaluationId, ex.getMessage());
            }
            return null;
        }));
        try {
            llmEnrichmentExecutor.execute(wrapped::get);
        } catch (Exception ex) {
            log.debug("Skipped async LLM feasibility enrichment for evaluation {}: {}", evaluationId, ex.getMessage());
        }
    }

    private static void validateOverridableStatus(Flight flight) {
        if (flight.getStatus() == FlightStatus.ACTIVE || flight.getStatus() == FlightStatus.COMPLETED
                || flight.getStatus() == FlightStatus.CANCELLED || flight.getStatus() == FlightStatus.EMERGENCY_LANDING
                || flight.getStatus() == FlightStatus.DIVERTED) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Cannot override feasibility for an active, completed, cancelled, diverted, or emergency landing flight");
        }
    }

    private Flight applyOverrideAndSave(
            Flight target,
            boolean preValidatedPending,
            String justification,
            String approver,
            DroneBriefVm droneBrief,
            SoraAssessmentVm precomputedSora,
            AtomicBoolean newlyAuthorized) {
        target.setFeasibilityOverride(justification);
        if (preValidatedPending && target.getAuthorizationStatus() == FlightAuthorizationStatus.PENDING) {
            if (soraAssessmentService != null) {
                if (precomputedSora != null) {
                    soraAssessmentService.applyAssessment(target, precomputedSora);
                } else {
                    soraAssessmentService.applyAssessment(target, droneBrief);
                }
            }
            target.setAuthorizationStatus(FlightAuthorizationStatus.APPROVED);
            target.setStatus(FlightStatus.AUTHORIZED);
            target.setOperationalIntentState(OperationalIntentState.ACCEPTED);
            if (target.getAuthorizationUuid() == null || target.getAuthorizationUuid().isBlank()) {
                target.setAuthorizationUuid(UUID.randomUUID().toString());
            }
            if (target.getActivationDeadline() == null && target.getScheduledDeparture() != null) {
                ZonedDateTime baseDeadline = target.getScheduledDeparture().plusMinutes(15L);
                ZonedDateTime cappedDeadline = (target.getScheduledArrival() != null
                        && baseDeadline.isAfter(target.getScheduledArrival()))
                                ? target.getScheduledArrival()
                                : baseDeadline;
                target.setActivationDeadline(cappedDeadline);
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
        if (newlyAuthorized.get() && flightEventPublisher != null) {
            flightEventPublisher.publish(FlightLifecycleEvent.FLIGHT_AUTHORIZED, persisted, null, null, justification);
        }
        return persisted;
    }

    private static <T> Supplier<T> withSecurityContext(SecurityContext context, Supplier<T> delegate) {
        return () -> {
            SecurityContext previous = SecurityContextHolder.getContext();
            try {
                if (context != null) SecurityContextHolder.setContext(context);
                else SecurityContextHolder.clearContext();
                return delegate.get();
            } finally {
                if (previous == null || previous.getAuthentication() == null) SecurityContextHolder.clearContext();
                else SecurityContextHolder.setContext(previous);
            }
        };
    }

    private static Runnable withSecurityContextRunnable(SecurityContext context, Runnable delegate) {
        return () -> withSecurityContext(context, () -> { delegate.run(); return null; }).get();
    }

    private static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) throw re;
            throw ex;
        }
    }
}
