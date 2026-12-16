package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.application.ConformanceOutcomeModels.ExternalLandingCompletion;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator.OverrideVerticalResult;
import com.utm.flightops.flight.domain.engine.ConformanceEnvelopeEvaluator.WaypointMatchResult;
import com.utm.flightops.flight.domain.engine.RouteGeometryCompiler;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceTuningConfig;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CrossTrackResult;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ReachedWaypointInfo;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.RouteFingerprint;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.redis.ConformanceStateStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class ConformanceTrackingHelper {

    private final ConformanceStateStore stateStore;
    private final RouteGeometryCompiler routeCompiler;
    private final ConformanceEnvelopeEvaluator envelopeEvaluator;

    CrossTrackResult evaluateCrossTrack(
            String flightId,
            double pLat,
            double pLon,
            double pAlt,
            List<List<Double>> coordinates,
            Double cruisingAltitude,
            double corridorRadiusM,
            double altitudeBufferM) {
        if (coordinates == null || coordinates.isEmpty()) {
            return new CrossTrackResult(0.0, 0.0, pAlt, -1, 0.0);
        }
        CompiledRoute compiled = getOrCompileRoute(flightId, coordinates, cruisingAltitude);
        if (compiled == null) {
            return new CrossTrackResult(0.0, 0.0, pAlt, -1, 0.0);
        }
        Integer cursor = flightId != null ? stateStore.getLastMatchedSegmentIndex(flightId) : null;
        CrossTrackResult result = routeCompiler.evaluateCrossTrackError(
                compiled, cursor, pLat, pLon, pAlt, corridorRadiusM, altitudeBufferM);
        if (flightId != null && result.matchedSegmentIndex() >= 0 && compiled.segments().length > 0) {
            stateStore.putLastMatchedSegmentIndex(flightId, result.matchedSegmentIndex());
        }
        return result;
    }

    private CompiledRoute getOrCompileRoute(
            String flightId, List<List<Double>> coordinates, Double cruisingAltitude) {
        RouteFingerprint fp = routeCompiler.fingerprintRoute(coordinates, cruisingAltitude);
        if (flightId != null) {
            CompiledRoute cached = stateStore.getCompiledRoute(flightId, fp);
            if (cached != null) {
                return cached;
            }
        }
        CompiledRoute compiled = routeCompiler.compileRoute(coordinates, cruisingAltitude);
        if (compiled != null && flightId != null) {
            stateStore.putCompiledRoute(flightId, compiled);
        }
        return compiled;
    }

    double computeEffectiveVerticalErrorM(
            Flight flight,
            Double currentAlt,
            boolean takeoffOrLandingPhase,
            double minSafeAltitudeM,
            CrossTrackResult result,
            double altitudeBufferM,
            Instant now) {
        String flightId = flight != null ? flight.getId() : null;
        if (flightId == null || currentAlt == null) {
            return result.verticalErrorM();
        }
        AltitudeOverrideState override = stateStore.getAltitudeOverride(flightId);
        OverrideVerticalResult eval = envelopeEvaluator.computeEffectiveVerticalErrorM(
                currentAlt, takeoffOrLandingPhase, minSafeAltitudeM, flight.getMaxAltitudeM(),
                altitudeBufferM, result, override, now);
        if (eval.clearOverride()) {
            stateStore.clearCommandedAltitudeOverride(flightId);
        }
        return eval.effectiveVerticalErrorM();
    }

    ReachedWaypointInfo detectReachedWaypoint(
            Flight flight, double lat, double lon, List<List<Double>> routeCoordinates) {
        String flightId = flight != null ? flight.getId() : null;
        if (flightId == null) {
            return null;
        }
        int lastReached = stateStore.getLastReachedWaypointIndex(flightId);
        WaypointMatchResult match = envelopeEvaluator.detectReachedWaypoint(
                flight.getWaypoints(), routeCoordinates, lastReached, lat, lon);
        if (match.updatedLastReachedIndex() != null) {
            stateStore.putLastReachedWaypointIndex(flightId, match.updatedLastReachedIndex());
        }
        return match.reachedInfo();
    }

    List<List<Double>> resolveActiveContingencyCorridor(Flight flight) {
        if (flight == null || flight.getStatus() != FlightStatus.DIVERTED || flight.getId() == null) {
            return null;
        }
        List<List<Double>> active = stateStore.getContingencyCorridor(flight.getId());
        if (active == null || active.size() < 2) {
            List<List<Double>> persisted = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getContingencyRoute());
            if (persisted.size() >= 2) {
                stateStore.cacheContingencyCorridor(flight.getId(), persisted);
                active = persisted;
            }
        }
        return active;
    }

    boolean isInContingencyTransitionGrace(String flightId, Instant now) {
        if (flightId == null) {
            return false;
        }
        Instant graceUntil = stateStore.getContingencyTransitionGraceUntil(flightId);
        if (graceUntil == null) {
            return false;
        }
        if (now.isBefore(graceUntil)) {
            return true;
        }
        stateStore.clearContingencyTransitionGrace(flightId);
        return false;
    }

    ExternalLandingCompletion evaluateExternalTouchdownCompletion(
            Flight flight,
            TelemetryBriefVm telemetry,
            String normalizedOpStatus,
            String modeUpper,
            Double effectiveAlt,
            List<List<Double>> plannedCoords,
            List<List<Double>> contingencyCoords,
            ZonedDateTime now,
            ConformanceTuningConfig tuning) {
        if (flight == null || flight.getId() == null || telemetry == null || !telemetry.isExternalSource()) {
            return null;
        }
        if (flight.getStatus() != FlightStatus.ACTIVE && flight.getStatus() != FlightStatus.DIVERTED) {
            return null;
        }
        String flightId = flight.getId();
        boolean isAirborneNow = (effectiveAlt != null && effectiveAlt >= ConformanceEnvelopeEvaluator.AIRBORNE_LIFTOFF_ALT_M)
                || "AIRBORNE".equals(normalizedOpStatus);
        if (isAirborneNow) {
            stateStore.markAirborne(flightId);
            return null;
        }
        if (!envelopeEvaluator.isExternalTouchdownSample(
                normalizedOpStatus, modeUpper, effectiveAlt, telemetry.speed(), telemetry.verticalSpeed())) {
            stateStore.clearExternalTouchdownSince(flightId);
            return null;
        }
        boolean previouslyAirborne = stateStore.isAirborneObserved(flightId)
                || envelopeEvaluator.isPostRestartLandedFlight(
                        flight.getStatus(), flight.getActualDeparture(),
                        telemetry.latitude(), telemetry.longitude(), plannedCoords, now);
        if (!previouslyAirborne) {
            return null;
        }
        Instant nowInstant = now.toInstant();
        Instant firstTouchdown = stateStore.recordOrGetExternalTouchdownSince(flightId, nowInstant);
        long landedSec = Math.max(0L, Duration.between(firstTouchdown, nowInstant).getSeconds());
        if (landedSec < tuning.touchdownConfirmSec()) {
            return null;
        }
        return new ExternalLandingCompletion(
                flightId, flight.getStatus(), flight.getDepartureHubId(), flight.getArrivalHubId(),
                telemetry.latitude(), telemetry.longitude(), plannedCoords, contingencyCoords);
    }
}
