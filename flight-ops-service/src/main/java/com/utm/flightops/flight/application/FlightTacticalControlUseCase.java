package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.kafka.event.FlightLifecycleEvent;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightWaypointVm;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.FlightStateMachine;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.kafka.FlightEventPublisher;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@Slf4j
public class FlightTacticalControlUseCase {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;
    private final HubClientService hubClientService;
    private final FlightStateMachine stateMachine;
    private final HubRouteAnchoringEngine anchoringEngine;
    private final FlightContingencyCalculator contingencyCalculator;
    private final ObjectProvider<TelemetryClientService> telemetryClientProvider;
    private final ObjectProvider<FlightEventPublisher> eventPublisherProvider;
    private final ObjectProvider<ConformanceStateStore> conformanceStateStoreProvider;
    private final ObjectProvider<TransactionTemplate> transactionTemplateProvider;
    private final long contingencyTransitionGraceSec;

    public FlightTacticalControlUseCase(
            FlightRepository flightRepository,
            FlightMapper flightMapper,
            HubClientService hubClientService,
            FlightStateMachine stateMachine,
            HubRouteAnchoringEngine anchoringEngine,
            FlightContingencyCalculator contingencyCalculator,
            ObjectProvider<TelemetryClientService> telemetryClientProvider,
            ObjectProvider<FlightEventPublisher> eventPublisherProvider,
            ObjectProvider<ConformanceStateStore> conformanceStateStoreProvider,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider,
            @Value("${utm.conformance.contingency-transition-grace-sec:15}") long contingencyTransitionGraceSec) {
        this.flightRepository = flightRepository;
        this.flightMapper = flightMapper;
        this.hubClientService = hubClientService;
        this.stateMachine = stateMachine;
        this.anchoringEngine = anchoringEngine;
        this.contingencyCalculator = contingencyCalculator;
        this.telemetryClientProvider = telemetryClientProvider;
        this.eventPublisherProvider = eventPublisherProvider;
        this.conformanceStateStoreProvider = conformanceStateStoreProvider;
        this.transactionTemplateProvider = transactionTemplateProvider;
        this.contingencyTransitionGraceSec = contingencyTransitionGraceSec;
    }

    public FlightVm divertFlight(String id, String targetHubId, String reason) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canDivert(flight.getStatus())) {
            throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                    "Only active or diverted flights can be diverted");
        }
        String trimmedHubId = (targetHubId != null && !targetHubId.isBlank()) ? targetHubId.trim() : null;
        TelemetryClientService telemetryClient = resolve(telemetryClientProvider);
        Optional<TelemetryBriefVm> latestTel = telemetryClient != null
                ? telemetryClient.getLatestFlightTelemetry(id) : Optional.empty();
        Optional<HubBriefVm> divertHubOpt = FlightContingencyCommandSupport.resolveHubBrief(hubClientService, trimmedHubId);
        List<List<Double>> contingencyCorridor = new ArrayList<>();
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canDivert(target.getStatus())) {
                        throw new BadRequestException(MessageCode.INVALID_FLIGHT_STATE,
                                "Only active or diverted flights can be diverted");
                    }
                    if (trimmedHubId != null) {
                        target.setArrivalHubId(trimmedHubId);
                        divertHubOpt.filter(FlightRouteAndTelemetrySupport::hasValidCoordinates).ifPresent(divertHub -> {
                            List<List<Double>> corridor = FlightTacticalCorridorHelper.buildDivertCorridor(
                                    contingencyCalculator, target, latestTel, divertHub);
                            if (corridor.size() >= 2) {
                                contingencyCorridor.clear();
                                contingencyCorridor.addAll(corridor);
                                target.setContingencyRoute(GeoJsonLineString.of(contingencyCorridor));
                            }
                        });
                    }
                    target.setStatus(FlightStatus.DIVERTED);
                    target.setConformanceStatus(ConformanceStatus.CONFORMANT);
                    target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
                    if (reason != null && !reason.isBlank()) {
                        target.setNotes((target.getNotes() != null ? target.getNotes() + "\n" : "")
                                + "Diverted: " + reason.trim());
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishEvent(
                            publisher, FlightLifecycleEvent.FLIGHT_DIVERTED, persisted, persisted.getArrivalHubId(), null, reason);
                    FlightApplicationSupport.publishConformanceResolved(
                            publisher, persisted, "Flight diverted along updated corridor");
                    return persisted;
                });
        recordCorridorInStore(id, contingencyCorridor);
        return flightMapper.toVm(savedFlight);
    }

    public FlightVm returnToHome(String id, String reason, List<List<Double>> explicitCorridor) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canDivert(flight.getStatus())) {
            return flightMapper.toVm(flight);
        }
        TelemetryClientService telemetryClient = resolve(telemetryClientProvider);
        Optional<TelemetryBriefVm> latestTel = telemetryClient != null
                ? telemetryClient.getLatestFlightTelemetry(id) : Optional.empty();
        Optional<HubBriefVm> depHubOpt = FlightContingencyCommandSupport.resolveHubBrief(
                hubClientService, flight.getDepartureHubId());
        List<List<Double>> rthCorridor = new ArrayList<>();
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canDivert(target.getStatus())) {
                        return target;
                    }
                    rthCorridor.clear();
                    rthCorridor.addAll(FlightTacticalCorridorHelper.resolveRthCorridor(
                            anchoringEngine, contingencyCalculator, target, explicitCorridor, latestTel, depHubOpt));
                    if (rthCorridor.size() >= 2) {
                        target.setContingencyRoute(GeoJsonLineString.of(rthCorridor));
                    }
                    target.setStatus(FlightStatus.DIVERTED);
                    target.setConformanceStatus(ConformanceStatus.CONFORMANT);
                    target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
                    if (reason != null && !reason.isBlank()) {
                        target.setNotes((target.getNotes() != null ? target.getNotes() + "\n" : "")
                                + "RTH initiated: " + reason.trim());
                    }
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishEvent(publisher, FlightLifecycleEvent.FLIGHT_DIVERTED,
                            persisted, persisted.getDepartureHubId(), null,
                            reason != null ? reason : "Return-to-home command initiated");
                    FlightApplicationSupport.publishConformanceResolved(
                            publisher, persisted, "Flight executing authorized RTH corridor to departure hub");
                    return persisted;
                });
        recordCorridorInStore(id, rthCorridor);
        return flightMapper.toVm(savedFlight);
    }

    public FlightVm resumePlannedRoute(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (flight.getStatus() != FlightStatus.DIVERTED) {
            return flightMapper.toVm(flight);
        }
        Optional<HubBriefVm> depHubOpt = FlightContingencyCommandSupport.resolveHubBrief(hubClientService, flight.getDepartureHubId());
        Optional<HubBriefVm> arrHubOpt = FlightContingencyCommandSupport.resolveHubBrief(hubClientService, flight.getArrivalHubId());
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (target.getStatus() != FlightStatus.DIVERTED) {
                        return target;
                    }
                    if (FlightRouteAndTelemetrySupport.parseRouteCoordinates(target.getPlannedRoute()).size() < 2) {
                        List<FlightWaypointVm> wps = target.getWaypoints() != null && flightMapper != null
                                ? flightMapper.toWaypointVms(target.getWaypoints()) : List.of();
                        List<List<Double>> rebuilt = anchoringEngine.anchorWaypointsWithHubs(
                                FlightRouteAndTelemetrySupport.toWaypointCoords(wps != null ? wps : List.of()),
                                FlightRouteAndTelemetrySupport.toHubAnchor(depHubOpt.orElse(null)),
                                FlightRouteAndTelemetrySupport.toHubAnchor(arrHubOpt.orElse(null)),
                                target.getCruisingAltitudeM());
                        if (rebuilt.size() >= 2) {
                            target.setPlannedRoute(GeoJsonLineString.of(rebuilt));
                        }
                    }
                    target.setStatus(FlightStatus.ACTIVE);
                    target.setConformanceStatus(ConformanceStatus.CONFORMANT);
                    target.setOperationalIntentState(OperationalIntentState.ACTIVATED);
                    target.setContingencyRoute(null);
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishConformanceResolved(publisher, persisted, "Flight resumed planned corridor");
                    return persisted;
                });
        ConformanceStateStore store = resolve(conformanceStateStoreProvider);
        if (store != null) {
            store.clearContingencyCorridor(id);
        }
        return flightMapper.toVm(savedFlight);
    }

    public FlightVm updateActiveCruisingAltitude(String id, double targetAltitudeM) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canDivert(flight.getStatus())) {
            return flightMapper.toVm(flight);
        }
        double clampedAlt = Math.max(10.0, Math.min(500.0, targetAltitudeM));
        FlightEventPublisher publisher = resolve(eventPublisherProvider);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canDivert(target.getStatus())) {
                        return target;
                    }
                    target.setCruisingAltitudeM(clampedAlt);
                    List<List<Double>> updatedCoords = anchoringEngine.updateRouteCruisingAltitude(
                            FlightRouteAndTelemetrySupport.parseRouteCoordinates(target.getPlannedRoute()), clampedAlt);
                    if (updatedCoords.size() >= 2) {
                        target.setPlannedRoute(GeoJsonLineString.of(updatedCoords));
                    }
                    target.setConformanceStatus(ConformanceStatus.CONFORMANT);
                    Flight persisted = flightRepository.saveAndFlush(target);
                    FlightApplicationSupport.publishConformanceResolved(
                            publisher, persisted, "Cruising altitude updated via C2 SET_ALTITUDE");
                    return persisted;
                });
        return flightMapper.toVm(savedFlight);
    }

    public FlightVm tacticalGoto(String id, double targetLat, double targetLon, Double targetAltM) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        if (!stateMachine.canDivert(flight.getStatus())) {
            return flightMapper.toVm(flight);
        }
        TelemetryClientService telemetryClient = resolve(telemetryClientProvider);
        Optional<TelemetryBriefVm> latestTel = telemetryClient != null
                ? telemetryClient.getLatestFlightTelemetry(id) : Optional.empty();
        List<List<Double>> gotoCorridor = new ArrayList<>(2);

        Flight savedFlight = FlightApplicationSupport.runFlightMutation(
                resolve(transactionTemplateProvider), flightRepository, id, flight, target -> {
                    if (!stateMachine.canDivert(target.getStatus())) {
                        return target;
                    }
                    double cruiseAlt = target.getCruisingAltitudeM() != null && target.getCruisingAltitudeM() > 0
                            ? target.getCruisingAltitudeM() : HubRouteAnchoringEngine.DEFAULT_CRUISING_ALT_AGL;
                    double gotoAlt = targetAltM != null && targetAltM > 0 ? targetAltM : cruiseAlt;
                    double curAlt = latestTel.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a > 0.0).orElse(gotoAlt);
                    Double curLat = latestTel.map(TelemetryBriefVm::latitude).orElse(null);
                    Double curLon = latestTel.map(TelemetryBriefVm::longitude).orElse(null);
                    gotoCorridor.clear();
                    if (curLat != null && curLon != null) {
                        gotoCorridor.add(List.of(curLon, curLat, curAlt));
                        gotoCorridor.add(List.of(targetLon, targetLat, gotoAlt));
                        target.setContingencyRoute(GeoJsonLineString.of(gotoCorridor));
                    }
                    target.setStatus(FlightStatus.DIVERTED);
                    target.setConformanceStatus(ConformanceStatus.CONFORMANT);
                    target.setOperationalIntentState(OperationalIntentState.CONTINGENT);
                    return flightRepository.saveAndFlush(target);
                });
        recordCorridorInStore(id, gotoCorridor);
        return flightMapper.toVm(savedFlight);
    }

    private void recordCorridorInStore(String id, List<List<Double>> corridor) {
        ConformanceStateStore store = resolve(conformanceStateStoreProvider);
        List<List<Double>> sanitized = FlightApplicationSupport.sanitizeCorridorCoordinates(corridor);
        if (store != null && sanitized.size() >= 2) {
            store.recordContingencyCorridor(id, sanitized,
                    FlightApplicationSupport.resolveContingencyTransitionGraceUntil(contingencyTransitionGraceSec));
        }
    }

    private static <T> T resolve(ObjectProvider<T> provider) {
        return provider != null ? provider.getIfAvailable() : null;
    }
}
