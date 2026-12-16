package com.utm.safety.conflict.application.port;

import com.utm.safety.conflict.api.viewmodel.client.AirspaceCheckResponseVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.PairPersistencePolicy.PersistenceWindowSnapshot;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

public interface ConflictStateStore {

    record ActivePairPartners(Set<String> activePartnerFlightIds, Set<String> nonAcasPartnerFlightIds) {
    }

    void cacheLatestTelemetry(String flightId, TelemetryBriefVm telemetry, SeparationThresholds thresholds);

    default void cacheLatestTelemetryBatch(Map<String, TelemetryBriefVm> entries, SeparationThresholds thresholds) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        entries.forEach((flightId, telemetry) -> cacheLatestTelemetry(flightId, telemetry, thresholds));
    }

    TelemetryBriefVm getCachedTelemetry(String flightId);

    void retainActiveTelemetryEntries(Set<String> activeFlightIds);

    void clearTelemetryAndSpatialState();

    int cachedTelemetrySize();

    boolean hasCachedTelemetry(String flightId);

    Set<String> collectSpatialCandidates(
            double lat, double lon, String selfFlightId,
            Set<String> activePartnerFlightIds, List<FlightBriefVm> activeFlights,
            SeparationThresholds thresholds);

    void registerResolutionGraceWindow(String pairKey, long durationSeconds);

    boolean isInResolutionGraceWindow(String pairKey);

    PersistenceWindowSnapshot getPairPersistence(String pairKey);

    default Set<String> trackedPairPersistenceKeys() {
        return Set.of();
    }

    PersistenceWindowSnapshot updatePairPersistence(
            String pairKey,
            Function<PersistenceWindowSnapshot, PersistenceWindowSnapshot> updater);

    void markPairLastConflict(String pairKey, Instant at);

    Instant getPairLastConflict(String pairKey);

    void markOpenAirspaceBreach(String flightId);

    void clearOpenAirspaceBreach(String flightId);

    boolean hasOpenAirspaceBreach(String flightId);

    void retainOpenAirspaceBreaches(Set<String> activeFlightIds);

    void markActivePairFlight(String flightId);

    void clearActivePairFlight(String flightId);

    boolean hasActivePairFlight(String flightId);

    void retainActivePairFlights(Set<String> activeFlightIds);

    default ActivePairPartners getCachedActivePairPartners(String flightId) {
        return null;
    }

    default void cacheActivePairPartners(String flightId, ActivePairPartners partners) {
    }

    default void invalidateActivePairPartners(String flightId) {
    }

    boolean isPairConflictCacheInitialized();

    void markPairConflictCacheInitialized();

    AirspaceCheckResponseVm getCachedSafeAirspaceCheck(String flightId, double lat, double lon, double alt);

    void cacheAirspaceCheck(String flightId, double lat, double lon, double alt, AirspaceCheckResponseVm response);

    boolean shouldRecordSnapshot(String conflictId, ConflictSeverity severity, boolean forceRecord);

    void clearSnapshotThrottle(String conflictId);

    void pruneStaleState(Set<String> activeFlightIds, SeparationThresholds thresholds);
}
