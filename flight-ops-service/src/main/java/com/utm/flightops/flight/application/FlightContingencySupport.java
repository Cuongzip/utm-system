package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.ContingencyEnergyCheck;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import com.utm.starter.math.GeoMath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Component
@Slf4j
public class FlightContingencySupport {

    private final FlightRepository flightRepository;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;
    private final FlightStateMachine stateMachine;
    private final FlightContingencyCalculator contingencyCalculator;
    private final ObjectProvider<AirspaceClientService> airspaceClientProvider;
    private final ObjectProvider<TelemetryClientService> telemetryClientProvider;
    private final ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider;
    private final ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider;
    private final ObjectProvider<EnergyModelService> energyModelServiceProvider;
    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<ConformanceStateStore> conformanceStateStoreProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final long contingencyTransitionGraceSec;

    public FlightContingencySupport(
            FlightRepository flightRepository,
            DroneClientService droneClientService,
            HubClientService hubClientService,
            FlightStateMachine stateMachine,
            FlightContingencyCalculator contingencyCalculator,
            ObjectProvider<AirspaceClientService> airspaceClientProvider,
            ObjectProvider<TelemetryClientService> telemetryClientProvider,
            ObjectProvider<WeatherFeedReader> weatherFeedReaderProvider,
            ObjectProvider<LocalTrajectory4DChecker> trajectory4DCheckerProvider,
            ObjectProvider<EnergyModelService> energyModelServiceProvider,
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<ConformanceStateStore> conformanceStateStoreProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            @Value("${utm.conformance.contingency-transition-grace-sec:15}") long contingencyTransitionGraceSec) {
        this.flightRepository = flightRepository;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
        this.stateMachine = stateMachine;
        this.contingencyCalculator = contingencyCalculator;
        this.airspaceClientProvider = airspaceClientProvider;
        this.telemetryClientProvider = telemetryClientProvider;
        this.weatherFeedReaderProvider = weatherFeedReaderProvider;
        this.trajectory4DCheckerProvider = trajectory4DCheckerProvider;
        this.energyModelServiceProvider = energyModelServiceProvider;
        this.eventPublisherProvider = eventPublisherProvider;
        this.conformanceStateStoreProvider = conformanceStateStoreProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
        this.contingencyTransitionGraceSec = contingencyTransitionGraceSec;
    }

    record AirspaceEval(boolean clear, boolean verified, String blockingZones) {
    }

    record DeconflictionResult(List<List<Double>> corridor, boolean clear, double altitudeOffsetM) {
    }

    record AlternateHubCandidate(
            HubBriefVm hub,
            List<List<Double>> corridor,
            double corridorDistanceM,
            ContingencyEnergyCheck energy,
            boolean airspaceVerified) {
    }

    Optional<TelemetryBriefVm> resolveLiveTelemetry(Flight flight) {
        return FlightContingencyCommandSupport.resolveLiveTelemetry(resolve(telemetryClientProvider), flight);
    }

    Optional<DroneBriefVm> resolveDroneBrief(String droneId) {
        return FlightContingencyCommandSupport.resolveDroneBrief(droneClientService, droneId);
    }

    Optional<HubBriefVm> resolveHubBrief(String hubId) {
        return FlightContingencyCommandSupport.resolveHubBrief(hubClientService, hubId);
    }

    Double resolveHubWindSpeedMs(String hubId) {
        return FlightContingencyCommandSupport.resolveHubWindSpeedMs(resolve(weatherFeedReaderProvider), hubId);
    }

    AirspaceEval evaluateCorridorAirspace(
            List<List<Double>> corridor, double corridorDistanceM, double defaultAlt, ZonedDateTime now, double speedMps) {
        AirspaceClientService airspaceClient = resolve(airspaceClientProvider);
        if (airspaceClient == null || corridor == null || corridor.size() < 2) {
            return new AirspaceEval(true, false, null);
        }
        ZonedDateTime eta = now.plusSeconds(Math.max(60L, (long) Math.ceil(corridorDistanceM / Math.max(1.0, speedMps))));
        AirspacePathCheckResultVm result = airspaceClient.checkPath(corridor, defaultAlt, now, eta);
        if (result == null) {
            return new AirspaceEval(true, false, null);
        }
        String blocking = FlightContingencyCommandSupport.extractBlockingZoneSummary(result);
        return blocking == null ? new AirspaceEval(true, true, null) : new AirspaceEval(false, true, blocking);
    }

    DeconflictionResult deconflictCorridorVertically(
            Flight flight, List<List<Double>> baseCorridor, double corridorDistanceM,
            double baseCruiseAlt, DroneBriefVm drone, ZonedDateTime now, double speedMps) {
        LocalTrajectory4DChecker checker = resolve(trajectory4DCheckerProvider);
        if (checker == null || baseCorridor == null || baseCorridor.size() < 2) {
            return new DeconflictionResult(baseCorridor, true, 0.0);
        }
        ZonedDateTime eta = now.plusSeconds(Math.max(60L, (long) Math.ceil(corridorDistanceM / Math.max(1.0, speedMps))));
        Optional<TrajectoryDeconflictionResult> baseCheck = checker.checkCorridor4D(flight, baseCorridor, now, eta, speedMps);
        if (baseCheck.isEmpty() || baseCheck.get().clear()) {
            return new DeconflictionResult(baseCorridor, true, 0.0);
        }
        double maxAllowedAlt = drone != null && drone.maxAltitude() != null && drone.maxAltitude() > 40.0
                ? drone.maxAltitude() : 400.0;
        for (double offset : new double[] { 20.0, -20.0 }) {
            double targetAlt = baseCruiseAlt + offset;
            if (targetAlt < 40.0 || targetAlt > maxAllowedAlt) {
                continue;
            }
            List<List<Double>> shifted = contingencyCalculator.shiftCorridorCruiseAltitude(
                    baseCorridor, offset, 40.0, maxAllowedAlt);
            if (!evaluateCorridorAirspace(shifted, corridorDistanceM + Math.abs(offset), targetAlt, now, speedMps).clear()) {
                continue;
            }
            Optional<TrajectoryDeconflictionResult> shiftedCheck = checker.checkCorridor4D(flight, shifted, now, eta, speedMps);
            if (shiftedCheck.isEmpty() || shiftedCheck.get().clear()) {
                return new DeconflictionResult(shifted, true, offset);
            }
        }
        return new DeconflictionResult(baseCorridor, false, 0.0);
    }

    Optional<AlternateHubCandidate> findSafeAlternateHub(
            Flight flight, String excludeHubId, double curLat, double curLon, double safeAlt,
            DroneBriefVm drone, TelemetryBriefVm telemetry, ZonedDateTime now, double speedMps) {
        if (hubClientService == null) {
            return Optional.empty();
        }
        List<HubBriefVm> activeHubs = hubClientService.getActiveHubs();
        if (activeHubs == null || activeHubs.isEmpty()) {
            return Optional.empty();
        }
        Double liveBattery = FlightContingencyCommandSupport.resolveLiveBatteryPct(drone, telemetry);
        double payloadKg = flight != null && flight.getPayloadWeightKg() != null ? flight.getPayloadWeightKg() : 0.0;
        double optimisticMaxReachM = contingencyCalculator.estimateOptimisticMaxReachMeters(
                FlightRouteAndTelemetrySupport.toDroneEnergyProfile(drone), payloadKg, liveBattery);
        if (optimisticMaxReachM <= 0.0) {
            return Optional.empty();
        }
        record ScoredHub(HubBriefVm hub, double straightDistM) {
        }
        List<ScoredHub> candidates = new ArrayList<>();
        for (HubBriefVm h : activeHubs) {
            if (h == null || !FlightRouteAndTelemetrySupport.hasValidCoordinates(h)
                    || h.id() == null || h.id().equals(excludeHubId)
                    || (h.status() != null && !"active".equalsIgnoreCase(h.status()))) {
                continue;
            }
            double straightDistM = GeoMath.haversineMeters(curLat, curLon, h.location().lat(), h.location().lng());
            if (straightDistM <= optimisticMaxReachM) {
                candidates.add(new ScoredHub(h, straightDistM));
            }
        }
        candidates.sort(Comparator
                .comparingInt((ScoredHub s) -> Boolean.TRUE.equals(s.hub().emiHazardPresent()) ? 1 : 0)
                .thenComparingInt(s -> Boolean.FALSE.equals(s.hub().geometryCompliant()) ? 1 : 0)
                .thenComparingDouble(ScoredHub::straightDistM));

        for (ScoredHub scored : candidates) {
            HubBriefVm hub = scored.hub();
            if (hub.maxSimultaneousDrones() != null
                    && flightRepository.countByArrivalHubIdAndStatusIn(
                            hub.id(), FlightStateMachine.CAPACITY_CONFLICT_STATUSES) >= hub.maxSimultaneousDrones()) {
                continue;
            }
            List<List<Double>> corridor = contingencyCalculator.buildTwoPhaseContingencyCorridor(
                    curLat, curLon, safeAlt, hub.location().lat(), hub.location().lng());
            double distM = contingencyCalculator.calculateCorridorDistanceMeters(corridor);
            AirspaceEval airspaceEval = evaluateCorridorAirspace(corridor, distM, safeAlt, now, speedMps);
            if (!airspaceEval.clear()) {
                continue;
            }
            ContingencyEnergyCheck energy = evaluateContingencyEnergy(
                    flight, drone, telemetry, distM, resolveHubWindSpeedMs(hub.id()));
            if (energy.feasible()) {
                return Optional.of(new AlternateHubCandidate(hub, corridor, distM, energy, airspaceEval.verified()));
            }
        }
        return Optional.empty();
    }

    ContingencyEnergyCheck evaluateContingencyEnergy(
            Flight flight, DroneBriefVm drone, TelemetryBriefVm telemetry, double corridorDistanceM, Double windSpeedMs) {
        return FlightContingencyCommandSupport.evaluateContingencyEnergy(
                contingencyCalculator, resolve(energyModelServiceProvider),
                flight, drone, telemetry, corridorDistanceM, windSpeedMs);
    }

    Flight persistContingencyCorridor(
            String id, Flight fallbackFlight, String newArrivalHubId, List<List<Double>> corridor,
            String noteLine, String eventHubId, String eventReason) {
        FlightEventPublisher publisher = resolve(eventPublisherProvider);
        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, fallbackFlight, target -> {
                    if (!stateMachine.canDivert(target.getStatus())) {
                        throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                                "Only active or diverted flights can enter contingency mode");
                    }
                    if (newArrivalHubId != null && !newArrivalHubId.isBlank()) {
                        target.setArrivalHubId(newArrivalHubId);
                    }
                    if (corridor != null && corridor.size() >= 2) {
                        target.setContingencyRoute(GeoJsonLineString.of(corridor));
                    }
                    target.setStatus(FlightStatus.DIVERTED);
                    target.setConformanceStatus(ConformanceStatus.CONFORMANT);
                    target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
                    if (noteLine != null && !noteLine.isBlank()) {
                        target.setNotes((target.getNotes() != null ? target.getNotes() + "\n" : "") + noteLine.trim());
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishEvent(
                            publisher, FlightLifecycleEvent.FLIGHT_DIVERTED, persisted, eventHubId, null, eventReason);
                    FlightApplicationSupport.publishConformanceResolved(
                            publisher, persisted, "Flight executing validated contingency corridor");
                    return persisted;
                });
        ConformanceStateStore store = resolve(conformanceStateStoreProvider);
        if (store != null) {
            store.clearCommandedAltitudeOverride(id);
            List<List<Double>> sanitized = FlightApplicationSupport.sanitizeCorridorCoordinates(corridor);
            if (sanitized.size() >= 2) {
                store.recordContingencyCorridor(id, sanitized,
                        FlightApplicationSupport.resolveContingencyTransitionGraceUntil(contingencyTransitionGraceSec));
            }
        }
        return savedFlight;
    }

    boolean dispatchContingencyCommand(Flight flight, String commandType, String payloadJson) {
        if (droneClientService == null || flight == null || flight.getDroneId() == null || flight.getDroneId().isBlank()) {
            return false;
        }
        return droneClientService.dispatchDroneCommand(flight.getDroneId().trim(), commandType, flight.getId(), payloadJson);
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
