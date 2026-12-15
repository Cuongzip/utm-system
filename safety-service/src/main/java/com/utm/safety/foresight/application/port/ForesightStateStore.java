package com.utm.safety.foresight.application.port;

import com.utm.safety.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.AutoResolutionRecord;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.CachedAiIntent;

import java.util.List;
import java.util.Map;

public interface ForesightStateStore {

    Long getDemoStartedAtMs();

    void setDemoStartedAtMs(Long startedAtMs);

    List<String> getActiveDemoFlightIds();

    void addActiveDemoFlightId(String flightId);

    void clearActiveDemoFlightIds();

    Map<String, String> getActiveDemoDroneHubs();

    void putActiveDemoDroneHub(String droneId, String hubId);

    void clearActiveDemoDroneHubs();

    default void clearLocalDemoCache() {
    }

    ActiveManeuverOverride getManeuverOverride(String objectId);

    Map<String, ActiveManeuverOverride> getAllManeuverOverrides();

    void putManeuverOverride(String objectId, ActiveManeuverOverride override);

    void removeManeuverOverride(String objectId);

    boolean removeManeuverOverride(String objectId, ActiveManeuverOverride expected);

    boolean replaceManeuverOverride(
            String objectId, ActiveManeuverOverride expected, ActiveManeuverOverride replacement);

    void evictExpiredManeuverOverrides(long nowMs);

    void clearManeuverOverrides();

    int incrementArmedClearPollCount(String objectId);

    void removeArmedClearPollCount(String objectId);

    void clearArmedClearPollCounts();

    boolean isConflictInCooldown(String conflictId, long nowMs, long cooldownMs);

    void markConflictCooldown(String conflictId, long nowMs);

    void evictExpiredCooldowns(long nowMs, long cooldownMs);

    void clearCooldowns();

    CachedAiIntent getCachedAiIntent(String conflictId);

    void putCachedAiIntent(String conflictId, CachedAiIntent intent);

    void removeCachedAiIntent(String conflictId);

    boolean removeCachedAiIntent(String conflictId, CachedAiIntent expected);

    void evictExpiredAiIntents(long nowMs, long ttlMs);

    void clearCachedAiIntents();

    AutoResolutionRecord getLastAutoResolution();

    void setLastAutoResolution(AutoResolutionRecord record);

    boolean compareAndSetLastAutoResolution(AutoResolutionRecord expected, AutoResolutionRecord updated);
}
