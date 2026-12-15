package com.utm.flightops.fleet.domain.engine;

import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.MissionScoringRequest;
import com.utm.flightops.fleet.domain.model.ScoredDroneCandidate;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import com.utm.starter.math.GeoMath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Pure Domain Tests: UnifiedDroneScoringEngine")
class UnifiedDroneScoringEngineTest {

    private final UnifiedDroneScoringEngine engine = new UnifiedDroneScoringEngine();

    @Test
    @DisplayName("scoreCandidates ranks departure-hub drone above remote drone and rejects reserved drone")
    void scoreCandidates_ranksByProximityAndExcludesReserved() {
        HubProfile hubA = new HubProfile("hub-a", "Central", "ACTIVE", 10.77, 106.70, 10);
        HubProfile hubB = new HubProfile("hub-b", "North", "ACTIVE", 10.85, 106.77, 10);
        DroneCandidateProfile local = new DroneCandidateProfile(
                "d1", "VN-01", "available", "hub-a", "hub-a", 5.0, 30000.0, 96.0, 20.0,
                List.of("payload_release"), ZonedDateTime.now().plusDays(40));
        DroneCandidateProfile remote = new DroneCandidateProfile(
                "d2", "VN-02", "available", "hub-b", "hub-b", 5.0, 30000.0, 96.0, 20.0,
                List.of("payload_release"), ZonedDateTime.now().plusDays(40));
        DroneCandidateProfile reserved = new DroneCandidateProfile(
                "d3", "VN-03", "available", "hub-a", "hub-a", 5.0, 30000.0, 99.0, 5.0,
                List.of("payload_release"), ZonedDateTime.now().plusDays(40));

        MissionScoringRequest req = new MissionScoringRequest(
                "hub-a", 10.77, 106.70, 6000.0, 500, 2.0, List.of("payload_release"));
        List<ScoredDroneCandidate> ranked = engine.scoreCandidates(
                List.of(remote, reserved, local), req, ScoringWeights.balancedDefault(),
                Map.of("hub-a", hubA, "hub-b", hubB), Map.of("d1", 92.0, "d2", 92.0, "d3", 98.0),
                100.0, Set.of("d3"));

        assertThat(ranked).hasSize(3);
        assertThat(ranked.get(0).drone().id()).isEqualTo("d1");
        assertThat(ranked.get(0).eligible()).isTrue();
        assertThat(ranked.get(1).drone().id()).isEqualTo("d2");
        assertThat(ranked.get(1).eligible()).isTrue();
        assertThat(ranked.get(2).drone().id()).isEqualTo("d3");
        assertThat(ranked.get(2).eligible()).isFalse();
        assertThat(ranked.get(2).ineligibilityReason().code()).isEqualTo("FLEET_INELIGIBLE_REBALANCING");
    }

    @Test
    @DisplayName("haversineMeters matches shared GeoMath and validateWeights enforces unit sum")
    void haversineAndWeightsValidation_enforceDomainInvariants() {
        assertThat(engine.haversineMeters(10.77, 106.70, 10.85, 106.77))
                .isCloseTo(GeoMath.haversineMeters(10.77, 106.70, 10.85, 106.77), within(1e-9));
        assertThat(engine.validateWeights(ScoringWeights.balancedDefault())).isNull();
        assertThat(engine.validateWeights(new ScoringWeights(0.5, 0.5, 0.5, 0.0, 0.0))).isNotNull();
        assertThat(engine.validateWeights(new ScoringWeights(-0.1, 0.4, 0.3, 0.2, 0.2))).isNotNull();
    }
}
