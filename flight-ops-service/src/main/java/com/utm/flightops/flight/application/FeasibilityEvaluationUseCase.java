package com.utm.flightops.flight.application;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityEvaluationListVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityEvaluationVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.StandaloneFeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.WindUsedVm;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.api.MissionLookupSpi;
import com.utm.flightops.flight.api.MissionLookupSummary;
import com.utm.flightops.flight.infrastructure.mapper.FeasibilityMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.FeasibilityEvaluation;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FeasibilityEvaluationRepository;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

@Service
@Slf4j
public class FeasibilityEvaluationUseCase {

    private final FlightRepository flightRepository;
    private final FeasibilityEvaluationRepository evaluationRepository;
    private final EnergyModelService energyModelService;
    private final DroneClientService droneClientService;
    private final FeasibilityMapper feasibilityMapper;
    private final ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider;
    private final ObjectProvider<MissionLookupSpi> missionLookupProvider;
    private final ObjectProvider<LlmReasoningClient> llmReasoningClientProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final ExecutorService llmEnrichmentExecutor = Executors.newVirtualThreadPerTaskExecutor();

    public FeasibilityEvaluationUseCase(
            FlightRepository flightRepository,
            FeasibilityEvaluationRepository evaluationRepository,
            EnergyModelService energyModelService,
            DroneClientService droneClientService,
            FeasibilityMapper feasibilityMapper,
            ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider,
            ObjectProvider<MissionLookupSpi> missionLookupProvider,
            ObjectProvider<LlmReasoningClient> llmReasoningClientProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.flightRepository = flightRepository;
        this.evaluationRepository = evaluationRepository;
        this.energyModelService = energyModelService;
        this.droneClientService = droneClientService;
        this.feasibilityMapper = feasibilityMapper;
        this.weatherFeedReaderProvider = weatherFeedReaderProvider;
        this.missionLookupProvider = missionLookupProvider;
        this.llmReasoningClientProvider = llmReasoningClientProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
    }

    @PreDestroy
    void shutdownLlmEnrichmentExecutor() {
        llmEnrichmentExecutor.shutdown();
    }

    private record ResolvedWind(
            Double windSpeedMs, Double windDirectionDeg, Double windGustMs,
            String windSource, WeatherGoNoGoSnapshot snapshot) {
    }

    public FeasibilityResultVm checkFeasibility(
            String flightId,
            FeasibilityCheckPostVm request,
            DroneBriefVm preloadedDrone,
            boolean asyncLlmEnrichment) {
        Flight flight = flightRepository.findById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));

        DroneEnergySpecVm droneSpec = preloadedDrone != null
                ? FlightRouteAndTelemetrySupport.toDroneEnergySpec(preloadedDrone)
                : resolveDroneSpec(flight.getDroneId());
        if (flight.getExpectedInitialBatteryPct() != null
                && (flight.getStatus() == FlightStatus.PLANNED || flight.getStatus() == FlightStatus.SCHEDULED)) {
            droneSpec = new DroneEnergySpecVm(
                    droneSpec.batteryCapacityWh(), droneSpec.hoverPowerW(), droneSpec.cruisePowerW(),
                    droneSpec.cruiseSpeedMs(), droneSpec.batteryHealthPct(), droneSpec.windToleranceMs(),
                    droneSpec.maxPayloadKg(), droneSpec.maxFlightTimeMin(), flight.getExpectedInitialBatteryPct());
        }

        double distanceM = (request != null && request.distanceM() != null && request.distanceM() > 0)
                ? request.distanceM()
                : FeasibilitySupport.calculateRouteDistance(flight.getPlannedRoute());
        double hoverTimeS = FeasibilitySupport.resolveFlightHoverTime(request, flight);
        double payloadKg = (request != null && request.payloadKg() != null && request.payloadKg() >= 0)
                ? request.payloadKg()
                : (flight.getPayloadWeightKg() != null && flight.getPayloadWeightKg() >= 0 ? flight.getPayloadWeightKg() : 0.0);

        Double overrideWind = (request != null && request.weatherOverride() != null)
                ? request.weatherOverride().windSpeedMs()
                : null;
        boolean hasWindOverride = overrideWind != null;
        ResolvedWind wind = resolveWind("feasibility evaluation", flight.getDepartureHubId(), overrideWind);

        List<List<Double>> routeCoords = flight.getPlannedRoute() != null ? flight.getPlannedRoute().coordinates() : null;
        MissionProfileVm profile = new MissionProfileVm(distanceM, hoverTimeS, payloadKg, routeCoords);
        EnvConditionsVm env = new EnvConditionsVm(wind.windSpeedMs(), wind.windDirectionDeg(), wind.windGustMs());

        LlmReasoningClient llmClient = resolve(llmReasoningClientProvider);
        EnergyCalculationResultVm deterministic = energyModelService.calculateEnergy(droneSpec, profile, env);
        EnergyCalculationResultVm calculated = asyncLlmEnrichment
                ? deterministic
                : FeasibilitySupport.enrichExplanationWithLlm(
                        llmClient, deterministic, flight.getDroneId(), profile, wind.windSpeedMs(), wind.windSource());
        EnergyCalculationResultVm result = FeasibilitySupport.applyWeatherNoGoIfNeeded(
                calculated, wind.snapshot(), hasWindOverride);

        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);
        String savedEvalId;
        if (txTemplate != null) {
            savedEvalId = txTemplate.execute(status -> {
                Flight managed = flightRepository.findById(flightId).orElse(flight);
                FeasibilityEvaluation evaluation = feasibilityMapper.toEntity(managed, result, wind.windSpeedMs());
                FeasibilityEvaluation persisted = evaluationRepository.save(evaluation);
                managed.setFeasibilityVerdict(result.verdict());
                flightRepository.save(managed);
                return persisted != null ? persisted.getId() : (evaluation != null ? evaluation.getId() : null);
            });
        } else {
            FeasibilityEvaluation evaluation = feasibilityMapper.toEntity(flight, result, wind.windSpeedMs());
            FeasibilityEvaluation persisted = evaluationRepository.save(evaluation);
            flight.setFeasibilityVerdict(result.verdict());
            flightRepository.save(flight);
            savedEvalId = persisted != null ? persisted.getId() : (evaluation != null ? evaluation.getId() : null);
        }
        if (asyncLlmEnrichment && savedEvalId != null && llmClient != null && llmClient.isEnabled()) {
            dispatchAsyncLlmEnrichment(llmClient, txTemplate, savedEvalId, deterministic, flight.getDroneId(),
                    profile, wind, hasWindOverride);
        }

        WindUsedVm windUsed = new WindUsedVm(wind.windSpeedMs() != null ? wind.windSpeedMs() : 0.0, wind.windSource());
        return feasibilityMapper.toResultVm(flight, result, windUsed);
    }

    public FeasibilityResultVm checkStandaloneFeasibility(StandaloneFeasibilityCheckPostVm request) {
        String droneId = request.droneId().trim();
        DroneEnergySpecVm droneSpec = resolveDroneSpec(droneId);
        MissionLookupSpi missionLookup = resolve(missionLookupProvider);
        Optional<MissionLookupSummary> missionOpt = (request.missionId() != null && !request.missionId().isBlank() && missionLookup != null)
                ? missionLookup.getMissionById(request.missionId().trim())
                : Optional.empty();

        double distanceM = FeasibilitySupport.resolveStandaloneDistance(request, missionOpt.orElse(null));
        double hoverTimeS = FeasibilitySupport.resolveStandaloneHoverTime(request, missionOpt.orElse(null));
        double payloadKg = FeasibilitySupport.resolveStandalonePayload(request, missionOpt.orElse(null));
        String hubId = request.departureHubId() != null && !request.departureHubId().isBlank()
                ? request.departureHubId().trim()
                : missionOpt.map(MissionLookupSummary::departureHubId).orElse(null);

        boolean hasWindOverride = request.windSpeedMs() != null;
        ResolvedWind wind = resolveWind("standalone feasibility check", hubId, request.windSpeedMs());
        List<List<Double>> missionCoords = FeasibilitySupport.extractMissionRouteCoordinates(missionOpt.orElse(null));
        MissionProfileVm profile = new MissionProfileVm(distanceM, hoverTimeS, payloadKg, missionCoords);
        EnvConditionsVm env = new EnvConditionsVm(wind.windSpeedMs(), wind.windDirectionDeg(), wind.windGustMs());

        EnergyCalculationResultVm calculated = FeasibilitySupport.enrichExplanationWithLlm(
                resolve(llmReasoningClientProvider),
                energyModelService.calculateEnergy(droneSpec, profile, env),
                droneId, profile, wind.windSpeedMs(), wind.windSource());
        EnergyCalculationResultVm result = FeasibilitySupport.applyWeatherNoGoIfNeeded(
                calculated, wind.snapshot(), hasWindOverride);

        TransactionTemplate txTemplate = resolve(transactionTemplateProvider);
        if (txTemplate != null) {
            txTemplate.executeWithoutResult(status -> evaluationRepository.save(
                    feasibilityMapper.toEntity(null, droneId, result, wind.windSpeedMs())));
        } else {
            evaluationRepository.save(feasibilityMapper.toEntity(null, droneId, result, wind.windSpeedMs()));
        }
        WindUsedVm windUsed = new WindUsedVm(wind.windSpeedMs() != null ? wind.windSpeedMs() : 0.0, wind.windSource());
        return feasibilityMapper.toResultVm(null, droneId, result, windUsed);
    }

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
            List<FeasibilityEvaluation> all = evaluationRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            return FeasibilityEvaluationListVm.of(feasibilityMapper.toEvaluationVmList(all), all.size());
        }
        PageRequest pageRequest = PageRequest.of(Math.max(0, offset) / limit, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<FeasibilityEvaluation> page = evaluationRepository.findAll(spec, pageRequest);
        List<FeasibilityEvaluationVm> vms = feasibilityMapper.toEvaluationVmList(page.getContent());
        return FeasibilityEvaluationListVm.of(vms, page.getTotalElements());
    }

    private DroneEnergySpecVm resolveDroneSpec(String droneId) {
        return droneClientService.getDroneEnergySpec(droneId)
                .orElseGet(FlightRouteAndTelemetrySupport::defaultDroneEnergySpec);
    }

    private ResolvedWind resolveWind(String op, String hubId, Double overrideWindMs) {
        if (overrideWindMs != null) {
            return new ResolvedWind(Math.max(0.0, overrideWindMs), null, null, "override", null);
        }
        WeatherFeedReader reader = resolve(weatherFeedReaderProvider);
        if (reader == null || hubId == null) {
            return new ResolvedWind(null, null, null, "default", null);
        }
        DegradedData<WeatherGoNoGoSnapshot> weatherData = reader.getWeatherGoNoGo(hubId);
        FlightApplicationSupport.logWeatherDegradation(op, hubId, weatherData);
        if (weatherData == null || !weatherData.isAvailable()) {
            return new ResolvedWind(null, null, null, "default", null);
        }
        WeatherGoNoGoSnapshot snap = weatherData.data();
        Double windSpeed = snap.windSpeedMs() != null ? Math.max(0.0, snap.windSpeedMs()) : null;
        String source = windSpeed != null ? (snap.windSource() != null ? snap.windSource() : "metar") : "default";
        Double dir = snap.windDirectionDeg() != null ? snap.windDirectionDeg().doubleValue() : null;
        Double gust = (snap.windGustMs() != null && snap.windGustMs() > 0) ? snap.windGustMs() : null;
        return new ResolvedWind(windSpeed, dir, gust, source, snap);
    }

    private void dispatchAsyncLlmEnrichment(
            LlmReasoningClient llmClient, TransactionTemplate txTemplate, String evaluationId,
            EnergyCalculationResultVm deterministic, String droneId, MissionProfileVm profile,
            ResolvedWind wind, boolean hasWindOverride) {
        SecurityContext callerContext = SecurityContextHolder.getContext();
        Locale callerLocale = LocaleUtils.currentLocale();
        Supplier<Void> wrapped = LocaleUtils.withLocale(callerLocale,
                FlightApplicationSupport.withSecurityContext(callerContext, () -> {
                    try {
                        EnergyCalculationResultVm enriched = FeasibilitySupport.enrichExplanationWithLlm(
                                llmClient, deterministic, droneId, profile, wind.windSpeedMs(), wind.windSource());
                        if (enriched == null || !"llm".equals(enriched.explanationSource())) {
                            return null;
                        }
                        EnergyCalculationResultVm finalResult = FeasibilitySupport.applyWeatherNoGoIfNeeded(
                                enriched, wind.snapshot(), hasWindOverride);
                        Runnable update = () -> evaluationRepository.findById(evaluationId).ifPresent(eval -> {
                            eval.setExplanation(finalResult.explanation());
                            eval.setExplanationSource("llm");
                            evaluationRepository.save(eval);
                        });
                        if (txTemplate != null) txTemplate.executeWithoutResult(s -> update.run());
                        else update.run();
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

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
