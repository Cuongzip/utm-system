package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.AlternativeDroneVm;
import com.utm.flightops.fleet.api.viewmodel.assignment.DroneScoreVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.DroneScoreBreakdown;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.IneligibilityReason;
import com.utm.flightops.fleet.domain.model.MissionScoringRequest;
import com.utm.flightops.fleet.domain.model.ScoredDroneCandidate;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class ScoringEngineService {

    static final double RESERVE_FRACTION = UnifiedDroneScoringEngine.RESERVE_FRACTION;
    static final double UNKNOWN_LIVE_SOC_PCT = UnifiedDroneScoringEngine.UNKNOWN_LIVE_SOC_PCT;

    private final UnifiedDroneScoringEngine engine;

    public ScoringEngineService(UnifiedDroneScoringEngine engine) {
        this.engine = engine;
    }

    public static ScoringEngineService createDefault() {
        return new ScoringEngineService(new UnifiedDroneScoringEngine());
    }

    public record MissionRequirements(
            String departureHubId,
            Double departureLatitude,
            Double departureLongitude,
            Double estimatedDistanceM,
            Integer estimatedDurationSec,
            Double requiredPayloadKg,
            List<String> requiredCapabilities) {
    }

    public record ScoredDrone(
            DroneClientVm drone,
            DroneScoreVm scores,
            double finalScore,
            boolean eligible,
            String ineligibilityReason,
            LocalizedMessageVm ineligibilityMessage) {

        public ScoredDrone(
                DroneClientVm drone, DroneScoreVm scores, double finalScore,
                boolean eligible, String ineligibilityReason) {
            this(drone, scores, finalScore, eligible, ineligibilityReason, null);
        }
    }

    public List<ScoredDrone> scoreDrones(
            List<DroneClientVm> drones, MissionRequirements requirements, ScoringWeightsVm weights,
            Map<String, HubClientVm> hubMap, Map<String, Double> batteryOverrides, double fleetAverageFlightHours) {
        return scoreDrones(drones, requirements, weights, hubMap, batteryOverrides, fleetAverageFlightHours, Set.of());
    }

    public List<ScoredDrone> scoreDrones(
            List<DroneClientVm> drones, MissionRequirements requirements, ScoringWeightsVm weights,
            Map<String, HubClientVm> hubMap, Map<String, Double> batteryOverrides,
            double fleetAverageFlightHours, Set<String> reservedDroneIds) {
        Map<String, DroneClientVm> byId = new HashMap<>();
        List<DroneCandidateProfile> profiles = drones.stream()
                .peek(d -> byId.put(d.id(), d))
                .map(ScoringEngineService::toDroneProfile)
                .toList();
        List<ScoredDroneCandidate> scored = engine.scoreCandidates(
                profiles, toRequest(requirements), toWeights(weights), toHubProfiles(hubMap),
                batteryOverrides, fleetAverageFlightHours, reservedDroneIds);
        return scored.stream().map(sc -> toScoredDrone(sc, byId.get(sc.drone().id()))).toList();
    }

    public ScoredDrone scoreDrone(
            DroneClientVm drone, MissionRequirements requirements, ScoringWeightsVm weights,
            Map<String, HubClientVm> hubMap, Double liveBatteryPct, double fleetAverageFlightHours) {
        ScoredDroneCandidate sc = engine.scoreCandidate(
                toDroneProfile(drone), toRequest(requirements), toWeights(weights),
                toHubProfiles(hubMap), liveBatteryPct, fleetAverageFlightHours);
        return toScoredDrone(sc, drone);
    }

    public Map<String, Double> computeHubDistances(MissionRequirements req, Map<String, HubClientVm> hubMap) {
        return engine.computeHubDistances(toRequest(req), toHubProfiles(hubMap));
    }

    public Set<String> normalizeCapabilities(List<String> capabilities) {
        return engine.normalizeCapabilities(capabilities);
    }

    public LocalizedMessageVm checkStaticIneligibility(
            DroneClientVm drone, MissionRequirements req, Map<String, Double> hubDistances,
            Set<String> normalizedRequiredCaps, Set<String> reservedDroneIds) {
        IneligibilityReason reason = engine.checkStaticIneligibility(
                toDroneProfile(drone), toRequest(req), hubDistances, normalizedRequiredCaps, reservedDroneIds);
        return toLocalizedMessage(reason);
    }

    public double estimateFerryBatteryPct(DroneClientVm drone, double ferryDistM) {
        return engine.estimateFerryBatteryPct(toDroneProfile(drone), ferryDistM);
    }

    public List<AlternativeDroneVm> formatAlternatives(List<ScoredDrone> scored, int topN) {
        return scored.stream()
                .limit(Math.max(0, topN))
                .map(sd -> new AlternativeDroneVm(
                        sd.drone().id(), sd.drone().registrationNumber(), sd.finalScore(),
                        sd.scores(), sd.ineligibilityReason(), sd.ineligibilityMessage()))
                .toList();
    }

    public static DroneCandidateProfile toDroneProfile(DroneClientVm d) {
        return new DroneCandidateProfile(
                d.id(), d.registrationNumber(), d.status(), d.currentHubId(), d.homeHubId(),
                d.maxPayloadKg(), d.maxRangeM(), d.batteryHealthPct(), d.totalFlightHours(),
                d.capabilities(), d.nextMaintenance());
    }

    public static HubProfile toHubProfile(HubClientVm h) {
        return new HubProfile(h.id(), h.name(), h.status(), h.latitude(), h.longitude(), h.maxDroneCapacity());
    }

    public static ScoringWeights toWeights(ScoringWeightsVm w) {
        return w == null ? ScoringWeights.balancedDefault()
                : new ScoringWeights(w.proximity(), w.battery(), w.capability(), w.utilization(), w.maintenance());
    }

    private static MissionScoringRequest toRequest(MissionRequirements r) {
        return r == null ? null : new MissionScoringRequest(
                r.departureHubId(), r.departureLatitude(), r.departureLongitude(),
                r.estimatedDistanceM(), r.estimatedDurationSec(), r.requiredPayloadKg(), r.requiredCapabilities());
    }

    private static Map<String, HubProfile> toHubProfiles(Map<String, HubClientVm> hubMap) {
        if (hubMap == null || hubMap.isEmpty()) return Map.of();
        Map<String, HubProfile> result = new HashMap<>(hubMap.size());
        hubMap.forEach((k, v) -> {
            if (v != null) result.put(k, toHubProfile(v));
        });
        return result;
    }

    private static ScoredDrone toScoredDrone(ScoredDroneCandidate sc, DroneClientVm original) {
        DroneScoreBreakdown b = sc.scores();
        DroneScoreVm scoreVm = new DroneScoreVm(
                b.proximity(), b.battery(), b.capability(), b.utilization(), b.maintenance());
        LocalizedMessageVm msg = toLocalizedMessage(sc.ineligibilityReason());
        return new ScoredDrone(
                original, scoreVm, sc.finalScore(), sc.eligible(),
                msg != null ? msg.defaultMessage() : null, msg);
    }

    private static LocalizedMessageVm toLocalizedMessage(IneligibilityReason r) {
        if (r == null) return null;
        return r.params() == null || r.params().isEmpty()
                ? new LocalizedMessageVm(r.code(), r.defaultMessage())
                : new LocalizedMessageVm(r.code(), r.params(), r.defaultMessage());
    }
}
