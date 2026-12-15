package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.BatteryCycleSegmentDomain;
import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionLegDomain;
import com.utm.flightops.mission.domain.model.MissionRouteUnreachableException;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.flightops.mission.domain.model.RoutePlanDomainResult;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Pure Domain Tests: HubStopoverPlanner (Multi-Hub Bridging & Survey Hub Diversion)")
class HubStopoverPlannerTest {

    private final MissionEnergyCalculator energyCalculator = new MissionEnergyCalculator();
    private final MultiLegRouteSplitter routeSplitter = new MultiLegRouteSplitter(energyCalculator);
    private final HubStopoverPlanner planner = new HubStopoverPlanner(energyCalculator, new HubGraphBridge(energyCalculator));

    @Test
    @DisplayName("planWaypointsWithHubs bridges 85km long-haul route across 3 active Hubs into 4 sequential legs")
    void planWaypointsWithHubs_longHaul85Km_bridgesAcrossThreeHubsIntoFourLegs() {
        MissionHubNode dep = hub("hub-start", "H-START", "Start Vertiport", 10.0000, 106.7000);
        MissionHubNode h1 = hub("hub-1", "H-1", "Relay Hub 1", 10.2000, 106.7000);
        MissionHubNode h2 = hub("hub-2", "H-2", "Relay Hub 2", 10.4000, 106.7000);
        MissionHubNode h3 = hub("hub-3", "H-3", "Relay Hub 3", 10.6000, 106.7000);
        MissionHubNode arr = hub("hub-end", "H-END", "Destination Vertiport", 10.7700, 106.7000);

        DroneEnergyProfile drone = drone("d-med", dep.id(), 240.0, 100.0, 5.0, 300.0, 240.0, 12.0);
        List<MissionWaypointNode> raw = List.of(
                coord("wp-1", 1, "Climb Point", 10.0100, 106.7000, 80.0, 0),
                coord("wp-2", 2, "Approach Point", 10.7600, 106.7000, 80.0, 0));

        RoutePlanDomainResult result = planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 2.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, h1, h2, h3, arr), drone, StopoverType.RECHARGE, 1.0);

        assertThat(result.insertedHubCount()).isEqualTo(3);
        List<MissionWaypointNode> insertedHubs = result.plannedWaypoints().stream()
                .filter(wp -> wp.waypointType() == WaypointType.HUB)
                .toList();
        assertThat(insertedHubs).extracting(MissionWaypointNode::hubId).containsExactly("hub-1", "hub-2", "hub-3");
        assertThat(insertedHubs).allSatisfy(wp -> {
            assertThat(wp.altitude()).isEqualTo(0.0);
            assertThat(wp.stopoverType()).isEqualTo(StopoverType.RECHARGE);
            assertThat(wp.groundTimeMinutes()).isEqualTo(30);
        });

        List<MissionLegDomain> legs = routeSplitter.decomposeIntoLegs(
                dep.id(), arr.id(), 2.0, result.plannedWaypoints(), result.enrichedHubMap());
        assertThat(legs).hasSize(4);
        assertThat(legs.get(0).departureHubId()).isEqualTo("hub-start");
        assertThat(legs.get(0).arrivalHubId()).isEqualTo("hub-1");
        assertThat(legs.get(3).departureHubId()).isEqualTo("hub-3");
        assertThat(legs.get(3).arrivalHubId()).isEqualTo("hub-end");
    }

    @Test
    @DisplayName("planWaypointsWithHubs splits 40-waypoint dense survey by diverting to nearest Hub instead of mid-air split")
    void planWaypointsWithHubs_denseSurvey40Waypoints_divertsToNearestHubAndResumes() {
        MissionHubNode baseHub = hub("hub-base", "H-BASE", "Survey Base Hub", 10.7500, 106.7000);
        MissionHubNode fieldHub = hub("hub-field", "H-FIELD", "Field Recharge Hub", 10.7700, 106.7200);
        DroneEnergyProfile surveyDrone = drone("d-survey", baseHub.id(), 180.0, 100.0, 3.0, 260.0, 220.0, 10.0);

        List<MissionWaypointNode> grid = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            double lat = 10.7550 + (i % 4) * 0.0060;
            double lon = 106.7050 + (i / 4) * 0.0040;
            grid.add(coord("wp-" + (i + 1), i + 1, "Survey Grid " + (i + 1), lat, lon, 60.0, 10));
        }

        RoutePlanDomainResult result = planner.planWaypointsWithHubs(
                baseHub.id(), baseHub.id(), 1.0, grid, Map.of(baseHub.id(), baseHub),
                List.of(baseHub, fieldHub), surveyDrone, StopoverType.BATTERY_SWAP, 1.0);

        assertThat(result.insertedHubCount()).isGreaterThanOrEqualTo(1);
        List<MissionLegDomain> legs = routeSplitter.decomposeIntoLegs(
                baseHub.id(), baseHub.id(), 1.0, result.plannedWaypoints(), result.enrichedHubMap());
        assertThat(legs.size()).isGreaterThanOrEqualTo(2);

        double usableWh = energyCalculator.usableBatteryWh(surveyDrone, 100.0);
        for (MissionLegDomain leg : legs) {
            assertThat(leg.departureHubId()).isNotBlank();
            assertThat(leg.arrivalHubId()).isNotBlank();
            double legEnergy = energyCalculator.estimateEnergyWh(
                    leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), surveyDrone, 1.0);
            assertThat(legEnergy).isLessThanOrEqualTo(usableWh);
        }

        long preservedCoordinates = result.plannedWaypoints().stream()
                .filter(wp -> wp.waypointType() == WaypointType.COORDINATE).count();
        assertThat(preservedCoordinates).isEqualTo(40);
    }

    @Test
    @DisplayName("planWaypointsWithHubs throws MissionRouteUnreachableException when active hubs cannot bridge gap")
    void planWaypointsWithHubs_disconnectedHubNetwork_throwsUnreachableException() {
        MissionHubNode dep = hub("hub-a", "H-A", "Hub A", 10.0000, 106.0000);
        MissionHubNode arr = hub("hub-z", "H-Z", "Hub Z", 12.5000, 108.5000);
        List<MissionWaypointNode> raw = List.of(
                coord("wp-1", 1, "WP 1", 10.0100, 106.0100, 50.0, 0),
                coord("wp-2", 2, "WP 2", 12.4900, 108.4900, 50.0, 0));

        assertThatThrownBy(() -> planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 2.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, arr), null, StopoverType.RECHARGE, 1.0))
                .isInstanceOf(MissionRouteUnreachableException.class);
    }

    @Test
    @DisplayName("buildAnchoredCoordinates creates vertical climb and vertical descent AGL anchors at hub pads")
    void buildAnchoredCoordinates_producesVerticalClimbAndDescent() {
        MissionHubNode dep = hub("hub-a", "H-A", "Hub A", 10.7700, 106.7000);
        MissionHubNode arr = hub("hub-b", "H-B", "Hub B", 10.8000, 106.7300);
        List<MissionWaypointNode> wps = List.of(
                coord("wp-1", 1, "WP1", 10.7800, 106.7100, 90.0, 0),
                coord("wp-2", 2, "WP2", 10.7900, 106.7200, 60.0, 0));

        List<double[]> anchored = routeSplitter.buildAnchoredCoordinates(wps, dep, arr);

        assertThat(anchored).hasSize(6);
        assertThat(anchored.get(0)).containsExactly(10.7700, 106.7000, 0.0);
        assertThat(anchored.get(1)).containsExactly(10.7700, 106.7000, 90.0);
        assertThat(anchored.get(2)).containsExactly(10.7800, 106.7100, 90.0);
        assertThat(anchored.get(3)).containsExactly(10.7900, 106.7200, 60.0);
        assertThat(anchored.get(4)).containsExactly(10.8000, 106.7300, 60.0);
        assertThat(anchored.get(5)).containsExactly(10.8000, 106.7300, 0.0);
    }

    @Test
    @DisplayName("calculateCumulativeBatterySegments sums uncharged PAYLOAD_DROPOFF legs and resets after RECHARGE")
    void calculateCumulativeBatterySegments_sumsPayloadDropoffAndResetsAfterRecharge() {
        List<MissionWaypointNode> wps = List.of(
                coord("wp-1", 1, "WP1", 10.7700, 106.7000, 60.0, 0),
                hubWp("wp-2", 2, "Hub B", "hub-b", 10.7900, 106.7200, StopoverType.PAYLOAD_DROPOFF, 5, -1.0),
                hubWp("wp-3", 3, "Hub C", "hub-c", 10.8100, 106.7400, StopoverType.RECHARGE, 30, 0.0),
                coord("wp-4", 4, "WP4", 10.8300, 106.7600, 60.0, 0));

        Map<String, MissionHubNode> hubs = Map.of(
                "hub-a", hub("hub-a", "A", "A", 10.7650, 106.6950),
                "hub-b", hub("hub-b", "B", "B", 10.7900, 106.7200),
                "hub-c", hub("hub-c", "C", "C", 10.8100, 106.7400),
                "hub-d", hub("hub-d", "D", "D", 10.8350, 106.7650));

        List<MissionLegDomain> legs = routeSplitter.decomposeIntoLegs("hub-a", "hub-d", 2.0, wps, hubs);
        List<BatteryCycleSegmentDomain> segments = routeSplitter.calculateCumulativeBatterySegments(legs, null, 1.0);
        Map<Integer, Double> expectedSoC = routeSplitter.computeExpectedInitialBatteryPcts(legs, null, 1.0);

        assertThat(segments).hasSize(2);
        assertThat(segments.get(0).legIndices()).containsExactly(0, 1);
        assertThat(segments.get(0).usesInitialBattery()).isTrue();
        assertThat(segments.get(1).legIndices()).containsExactly(2);
        assertThat(segments.get(1).usesInitialBattery()).isFalse();
        assertThat(expectedSoC.get(0)).isEqualTo(100.0);
        assertThat(expectedSoC.get(1)).isLessThan(100.0);
        assertThat(expectedSoC.get(2)).isEqualTo(100.0);
    }

    @Test
    @DisplayName("Direct Hub-to-Hub long-haul mission bridges via Dijkstra keeping terminal HUB endpoints")
    void planWaypointsWithHubs_directTerminalHubsLongHaul_bridgesIntermediateHubsBetweenTerminals() {
        MissionHubNode h0 = hub("hub-0", "H0", "Origin", 10.7000, 106.7000);
        MissionHubNode h1 = hub("hub-1", "H1", "Relay 1", 10.8800, 106.7000);
        MissionHubNode h2 = hub("hub-2", "H2", "Relay 2", 11.0600, 106.7000);
        MissionHubNode h3 = hub("hub-3", "H3", "Dest", 11.2400, 106.7000);

        List<MissionWaypointNode> terminalOnly = List.of(
                hubWp("wp-dep", 1, "Departure: Origin", "hub-0", h0.latitude(), h0.longitude(), StopoverType.NONE, 0, 0.0),
                hubWp("wp-arr", 2, "Arrival: Dest", "hub-3", h3.latitude(), h3.longitude(), StopoverType.NONE, 0, 0.0));
        DroneEnergyProfile drone = drone("d-med", h0.id(), 240.0, 100.0, 5.0, 300.0, 240.0, 12.0);

        RoutePlanDomainResult res = planner.planWaypointsWithHubs(
                "hub-0", "hub-3", 1.0, terminalOnly, Map.of("hub-0", h0, "hub-3", h3),
                List.of(h0, h1, h2, h3), drone, StopoverType.RECHARGE, 1.0);

        assertThat(res.insertedHubCount()).isEqualTo(2);
        assertThat(res.plannedWaypoints()).hasSize(4);
        assertThat(res.plannedWaypoints().getFirst().hubId()).isEqualTo("hub-0");
        assertThat(res.plannedWaypoints().getFirst().stopoverType()).isEqualTo(StopoverType.NONE);
        assertThat(res.plannedWaypoints().get(1).hubId()).isEqualTo("hub-1");
        assertThat(res.plannedWaypoints().get(1).stopoverType()).isEqualTo(StopoverType.RECHARGE);
        assertThat(res.plannedWaypoints().get(2).hubId()).isEqualTo("hub-2");
        assertThat(res.plannedWaypoints().get(2).stopoverType()).isEqualTo(StopoverType.RECHARGE);
        assertThat(res.plannedWaypoints().getLast().hubId()).isEqualTo("hub-3");
        assertThat(res.plannedWaypoints().getLast().stopoverType()).isEqualTo(StopoverType.NONE);
        assertThat(routeSplitter.decomposeIntoLegs("hub-0", "hub-3", 1.0, res.plannedWaypoints(), res.enrichedHubMap()))
                .hasSize(3);
    }

    @Test
    @DisplayName("planWaypointsWithHubs diverts to closer hub before hover-heavy waypoint without ping-ponging")
    void planWaypointsWithHubs_hoverHeavyWaypoint_divertsToCloserHubWithoutPingPong() {
        MissionHubNode dep = hub("hub-dep", "H-DEP", "Origin", 10.0000, 106.7000);
        MissionHubNode field = hub("hub-field", "H-FLD", "Field Hub", 10.1200, 106.7000);
        MissionHubNode arr = hub("hub-arr", "H-ARR", "Destination", 10.1800, 106.7000);
        DroneEnergyProfile drone = drone("d-hover", dep.id(), 200.0, 100.0, 5.0, 300.0, 240.0, 12.0);
        List<MissionWaypointNode> raw = List.of(
                coord("wp-hover", 1, "Tower Inspection", 10.1250, 106.7000, 60.0, 1000));

        RoutePlanDomainResult result = planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 0.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, field, arr), drone, StopoverType.RECHARGE, 1.0);

        assertThat(result.insertedHubCount()).isEqualTo(1);
        assertThat(result.plannedWaypoints()).hasSize(2);
        assertThat(result.plannedWaypoints().getFirst().hubId()).isEqualTo("hub-field");
        assertThat(result.plannedWaypoints().getLast().id()).isEqualTo("wp-hover");

        List<MissionLegDomain> legs = routeSplitter.decomposeIntoLegs(
                dep.id(), arr.id(), 0.0, result.plannedWaypoints(), result.enrichedHubMap());
        double usableWh = energyCalculator.usableBatteryWh(drone, 100.0);
        assertThat(legs).hasSize(2);
        assertThat(legs).allSatisfy(leg -> assertThat(
                energyCalculator.estimateEnergyWh(leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone, 1.0))
                .isLessThanOrEqualTo(usableWh));
    }

    @Test
    @DisplayName("planWaypointsWithHubs throws MissionRouteUnreachableException when hover duration alone exceeds usable battery")
    void planWaypointsWithHubs_unflyableHoverDuration_throwsUnreachableException() {
        MissionHubNode dep = hub("hub-dep", "H-DEP", "Origin", 10.0000, 106.7000);
        MissionHubNode field = hub("hub-field", "H-FLD", "Field Hub", 10.0200, 106.7000);
        MissionHubNode arr = hub("hub-arr", "H-ARR", "Destination", 10.0400, 106.7000);
        DroneEnergyProfile drone = drone("d-hover", dep.id(), 200.0, 100.0, 5.0, 300.0, 240.0, 12.0);
        List<MissionWaypointNode> raw = List.of(
                coord("wp-imp", 1, "Impossible Hover", 10.0200, 106.7000, 60.0, 2400));

        assertThatThrownBy(() -> planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 0.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, field, arr), drone, StopoverType.RECHARGE, 1.0))
                .isInstanceOf(MissionRouteUnreachableException.class);
    }

    @Test
    @DisplayName("planWaypointsWithHubs bypasses closer dead-end hub and routes through reachable bridge hub")
    void planWaypointsWithHubs_deadEndNearestHub_bypassesDeadEndViaBridgeHub() {
        MissionHubNode dep = hub("hub-dep", "H-DEP", "Origin", 10.0000, 106.7000);
        MissionHubNode deadEnd = hub("hub-deadend", "H-DEAD", "Isolated West Hub", 10.0700, 106.6150);
        MissionHubNode bridge = hub("hub-bridge", "H-BRG", "East Bridge Hub", 10.0700, 106.7900);
        MissionHubNode arr = hub("hub-arr", "H-ARR", "Destination", 10.1700, 106.8300);
        DroneEnergyProfile drone = drone("d-short", dep.id(), 150.0, 100.0, 5.0, 300.0, 240.0, 12.0);
        List<MissionWaypointNode> raw = List.of(
                coord("wp-1", 1, "Mid Point", 10.0700, 106.7000, 60.0, 0),
                coord("wp-2", 2, "East Point", 10.1400, 106.8200, 60.0, 0));

        RoutePlanDomainResult result = planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 0.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, deadEnd, bridge, arr), drone, StopoverType.RECHARGE, 1.0);

        List<String> insertedIds = result.plannedWaypoints().stream()
                .filter(wp -> wp.waypointType() == WaypointType.HUB).map(MissionWaypointNode::hubId).toList();
        assertThat(insertedIds).containsExactly("hub-bridge");
        assertThat(insertedIds).doesNotContain("hub-deadend");
    }

    @Test
    @DisplayName("planWaypointsWithHubs respects partial initial battery on Leg 0 and full 100 percent budget after recharge")
    void planWaypointsWithHubs_partialInitialBattery50Pct_insertsLeg0RechargeThenUsesFullBattery() {
        MissionHubNode dep = hub("hub-dep", "H-DEP", "Origin", 10.0000, 106.7000);
        MissionHubNode mid = hub("hub-mid", "H-MID", "Mid Hub", 10.0800, 106.7000);
        MissionHubNode arr = hub("hub-arr", "H-ARR", "Destination", 10.2200, 106.7000);
        List<MissionWaypointNode> raw = List.of(
                coord("wp-1", 1, "South Point", 10.0400, 106.7000, 60.0, 0),
                coord("wp-2", 2, "North Point", 10.1800, 106.7000, 60.0, 0));

        DroneEnergyProfile fullDrone = drone("d-full", dep.id(), 240.0, 100.0, 5.0, 300.0, 240.0, 12.0);
        DroneEnergyProfile halfDrone = drone("d-half", dep.id(), 240.0, 50.0, 5.0, 300.0, 240.0, 12.0);

        RoutePlanDomainResult fullRes = planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 0.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, mid, arr), fullDrone, StopoverType.RECHARGE, 1.0);
        RoutePlanDomainResult halfRes = planner.planWaypointsWithHubs(
                dep.id(), arr.id(), 0.0, raw, Map.of(dep.id(), dep, arr.id(), arr),
                List.of(dep, mid, arr), halfDrone, StopoverType.RECHARGE, 1.0);

        assertThat(fullRes.insertedHubCount()).isZero();
        assertThat(halfRes.insertedHubCount()).isEqualTo(1);
        assertThat(halfRes.plannedWaypoints().stream()
                .filter(wp -> wp.waypointType() == WaypointType.HUB)
                .map(MissionWaypointNode::hubId)).containsExactly("hub-mid");
    }

    private static MissionHubNode hub(String id, String code, String name, double lat, double lon) {
        return new MissionHubNode(id, code, name, lat, lon, "active", 6);
    }

    private static MissionWaypointNode coord(
            String id, int seq, String name, double lat, double lon, double alt, int hoverSec) {
        return new MissionWaypointNode(
                id, seq, name, WaypointType.COORDINATE, lat, lon, alt,
                null, null, null, false, null, StopoverType.NONE, null, 0.0, hoverSec, null, null);
    }

    private static MissionWaypointNode hubWp(
            String id, int seq, String name, String hubId, double lat, double lon,
            StopoverType stopover, int groundMin, double payloadDelta) {
        return new MissionWaypointNode(
                id, seq, name, WaypointType.HUB, lat, lon, 0.0,
                null, null, null, false, hubId, stopover, groundMin, payloadDelta, 0, null, null);
    }

    private static DroneEnergyProfile drone(
            String id, String hubId, double capWh, double pct, double maxPayload,
            double hoverW, double cruiseW, double cruiseMs) {
        return new DroneEnergyProfile(
                id, "VN-" + id, "DJI", "FlyCart", "available", hubId, hubId,
                capWh, pct, maxPayload, hoverW, cruiseW, cruiseMs, 100.0, 12.0, 30, 26000.0, 5.0, 10, 0.0, List.of());
    }
}
