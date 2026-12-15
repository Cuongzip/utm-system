package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionLegDomain;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: MultiLegRouteSplitter & HubGraphBridge")
class MultiLegRouteSplitterTest {

    private final MissionEnergyCalculator energyCalculator = new MissionEnergyCalculator();
    private final MultiLegRouteSplitter routeSplitter = new MultiLegRouteSplitter(energyCalculator);
    private final HubGraphBridge hubGraphBridge = new HubGraphBridge(energyCalculator);

    @Test
    @DisplayName("decomposeIntoLegs splits mission at RECHARGE and PAYLOAD_DROPOFF stopovers with payload delta tracking")
    void decomposeIntoLegs_twoStopovers_producesThreeLegsWithUpdatedPayloads() {
        MissionWaypointNode wp1 = node(1, 10.7700, 106.7000, 60.0, null, StopoverType.NONE, null, 0.0);
        MissionWaypointNode wp2 = node(2, 10.7900, 106.7200, 60.0, "hub-b", StopoverType.RECHARGE, 25, 0.0);
        MissionWaypointNode wp3 = node(3, 10.8100, 106.7400, 60.0, "hub-c", StopoverType.PAYLOAD_DROPOFF, 10, -1.5);
        MissionWaypointNode wp4 = node(4, 10.8300, 106.7600, 50.0, null, StopoverType.NONE, null, 0.0);

        Map<String, MissionHubNode> hubs = Map.of(
                "hub-a", new MissionHubNode("hub-a", "HUB-A", "Hub Alpha", 10.7650, 106.6950, "active", 8),
                "hub-b", new MissionHubNode("hub-b", "HUB-B", "Hub Bravo", 10.7900, 106.7200, "active", 8),
                "hub-c", new MissionHubNode("hub-c", "HUB-C", "Hub Charlie", 10.8100, 106.7400, "active", 8),
                "hub-d", new MissionHubNode("hub-d", "HUB-D", "Hub Delta", 10.8350, 106.7650, "active", 8));

        List<MissionLegDomain> legs = routeSplitter.decomposeIntoLegs(
                "hub-a", "hub-d", 3.0, List.of(wp1, wp2, wp3, wp4), hubs);

        assertThat(legs).hasSize(3);
        assertThat(legs.get(0).legIndex()).isZero();
        assertThat(legs.get(0).departureHubId()).isEqualTo("hub-a");
        assertThat(legs.get(0).arrivalHubId()).isEqualTo("hub-b");
        assertThat(legs.get(0).stopoverType()).isEqualTo(StopoverType.RECHARGE);
        assertThat(legs.get(0).groundTimeMinutes()).isEqualTo(25);
        assertThat(legs.get(0).payloadWeightKg()).isEqualTo(3.0);
        assertThat(legs.get(0).distanceMeters()).isGreaterThan(3000.0);

        assertThat(legs.get(1).legIndex()).isEqualTo(1);
        assertThat(legs.get(1).departureHubId()).isEqualTo("hub-b");
        assertThat(legs.get(1).arrivalHubId()).isEqualTo("hub-c");
        assertThat(legs.get(1).stopoverType()).isEqualTo(StopoverType.PAYLOAD_DROPOFF);
        assertThat(legs.get(1).groundTimeMinutes()).isEqualTo(10);
        assertThat(legs.get(1).payloadWeightKg()).isEqualTo(3.0);

        assertThat(legs.get(2).legIndex()).isEqualTo(2);
        assertThat(legs.get(2).departureHubId()).isEqualTo("hub-c");
        assertThat(legs.get(2).arrivalHubId()).isEqualTo("hub-d");
        assertThat(legs.get(2).stopoverType()).isEqualTo(StopoverType.NONE);
        assertThat(legs.get(2).payloadWeightKg()).isEqualTo(1.5);
    }

    @Test
    @DisplayName("findRecommendedChargingHubs suggests reachable midpoint hub ordered by total detour distance")
    void findRecommendedChargingHubs_returnsClosestReachableMidpoint() {
        MissionHubNode dep = new MissionHubNode("hub-a", "A", "Start", 10.7000, 106.7000, "active", 8);
        MissionHubNode arr = new MissionHubNode("hub-z", "Z", "End", 10.9000, 106.7000, "active", 8);
        MissionHubNode midDirect = new MissionHubNode("hub-mid-1", "M1", "Mid Direct", 10.8000, 106.7010, "active", 8);
        MissionHubNode midDetour = new MissionHubNode("hub-mid-2", "M2", "Mid Detour", 10.8000, 106.7600, "active", 8);
        MissionHubNode tooFar = new MissionHubNode("hub-far", "FAR", "Far Hub", 12.0000, 108.0000, "active", 8);

        List<MissionHubNode> recommended = hubGraphBridge.findRecommendedChargingHubs(
                dep, arr, 2.0, 120.0, List.of(dep, arr, midDetour, tooFar, midDirect));

        assertThat(recommended).extracting(MissionHubNode::id).containsExactly("hub-mid-1", "hub-mid-2");
    }

    private static MissionWaypointNode node(
            int seq, double lat, double lon, double alt, String hubId,
            StopoverType stopover, Integer groundMin, double payloadDelta) {
        WaypointType type = hubId != null ? WaypointType.HUB : WaypointType.COORDINATE;
        return new MissionWaypointNode(
                "wp-" + seq, seq, "WP-" + seq, type, lat, lon, alt,
                null, null, null, false, hubId, stopover, groundMin, payloadDelta, 0, null, null);
    }
}
