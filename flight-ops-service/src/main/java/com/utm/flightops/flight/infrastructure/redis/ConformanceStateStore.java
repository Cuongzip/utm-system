package com.utm.flightops.flight.infrastructure.redis;

import com.utm.flightops.flight.domain.model.ConformanceStateModels.AltitudeOverrideState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.BreachHysteresisState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.CompiledRoute;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ConformanceFlightState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.ExcursionWindowState;
import com.utm.flightops.flight.domain.model.ConformanceStateModels.RouteFingerprint;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;

public interface ConformanceStateStore {

    ConformanceFlightState getState(String flightId);

    boolean markEmergencyReported(String flightId, String emergencyType);

    void clearReportedEmergencies(String flightId);

    int getLastReachedWaypointIndex(String flightId);

    void putLastReachedWaypointIndex(String flightId, int index);

    Double getLastKnownBatteryPct(String flightId);

    void putLastKnownBatteryPct(String flightId, double batteryPct);

    AltitudeOverrideState getAltitudeOverride(String flightId);

    void recordCommandedAltitudeOverride(String flightId, double clampedAltitudeM);

    void clearCommandedAltitudeOverride(String flightId);

    void releaseCommandedAltitudeOverrideWithGrace(String flightId, Instant expiresAt);

    List<List<Double>> getContingencyCorridor(String flightId);

    void cacheContingencyCorridor(String flightId, List<List<Double>> corridor);

    void recordContingencyCorridor(String flightId, List<List<Double>> corridor, Instant graceUntil);

    void clearContingencyCorridor(String flightId);

    Instant getContingencyTransitionGraceUntil(String flightId);

    void clearContingencyTransitionGrace(String flightId);

    Integer getLastMatchedSegmentIndex(String flightId);

    void putLastMatchedSegmentIndex(String flightId, Integer segmentIndex);

    BreachHysteresisState getBreachHysteresis(String flightId);

    void putBreachHysteresis(String flightId, BreachHysteresisState state);

    ExcursionWindowState getExcursionWindow(String flightId);

    void recordExcursion(String flightId, Instant now);

    void putExcursionWindow(String flightId, ExcursionWindowState window);

    boolean isAirborneObserved(String flightId);

    void markAirborne(String flightId);

    Instant recordOrGetExternalTouchdownSince(String flightId, Instant now);

    void clearExternalTouchdownSince(String flightId);

    void clearTouchdownState(String flightId);

    boolean tryAcquireLandingLock(String flightId);

    void releaseLandingLock(String flightId);

    CompiledRoute getCompiledRoute(String flightId, RouteFingerprint fingerprint);

    void putCompiledRoute(String flightId, CompiledRoute compiledRoute);

    default ConformanceStateSession openBatch(Collection<String> flightIds) {
        return ConformanceStateSession.NOOP;
    }

    void retainOnlyActiveFlights(Set<String> activeFlightIds);

    void clearAll();
}
