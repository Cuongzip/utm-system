package com.utm.intelligence.service.foresight;

import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.CostBreakdown;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.EvaluationInput;
import com.utm.intelligence.service.foresight.MultiObjectiveCostEvaluator.WeightProfile;
import com.utm.intelligence.viewmodel.client.AirspaceZoneClientVm;
import com.utm.intelligence.viewmodel.client.GeoJsonPolygonClientVm;
import com.utm.intelligence.viewmodel.foresight.LatLonVm;
import com.utm.intelligence.viewmodel.client.MetarReportClientVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: 4D Foresight Core Algorithms")
class ForesightAlgorithmsTest {

    @Test
    @DisplayName("DynamicUncertaintyModel - returns baseline at t=0 and expands with horizon and wind up to caps")
    void dynamicUncertaintyModel_windAndHorizon_expandsAndCapsCorrectly() {
        DynamicUncertaintyModel model = DynamicUncertaintyModel.defaultModel();

        assertThat(model.horizontalThresholdM(0, 0.0)).isEqualTo(150.0);
        assertThat(model.horizontalThresholdM(0, 20.0)).isEqualTo(150.0);
        assertThat(model.verticalThresholdM(0)).isEqualTo(30.0);

        double calmAt100s = model.horizontalThresholdM(100, 0.0);
        double windyAt100s = model.horizontalThresholdM(100, 15.0);
        assertThat(calmAt100s).isEqualTo(170.0);
        assertThat(windyAt100s).isEqualTo(230.0);
        assertThat(windyAt100s).isGreaterThan(calmAt100s);

        assertThat(model.horizontalThresholdM(600, 25.0)).isEqualTo(250.0);
        assertThat(model.verticalThresholdM(200)).isEqualTo(36.0);
        assertThat(model.verticalThresholdM(600)).isEqualTo(40.0);

        DynamicUncertaintyModel disabled = new DynamicUncertaintyModel(
                false, 150.0, 30.0, 0.20, 0.04, 100.0, 0.03, 10.0);
        assertThat(disabled.horizontalThresholdM(500, 20.0)).isEqualTo(150.0);
        assertThat(disabled.verticalThresholdM(500)).isEqualTo(30.0);
    }

    @Test
    @DisplayName("DynamicUncertaintyModel - selects nearest METAR station and applies gust factor")
    void dynamicUncertaintyModel_multipleMetarStations_picksNearestStation() {
        DynamicUncertaintyModel model = DynamicUncertaintyModel.defaultModel();
        MetarReportClientVm farNorth = new MetarReportClientVm("VVNB", 21.221, 105.807, 2.0, 3.0);
        MetarReportClientVm nearHcmc = new MetarReportClientVm("VVTS", 10.818, 106.652, 8.0, 20.0);

        double effWind = model.effectiveWindSpeedMs(10.7769, 106.7009, List.of(farNorth, nearHcmc));
        assertThat(effWind).isEqualTo(14.0);
        assertThat(model.effectiveWindSpeedMs(10.7769, 106.7009, List.of())).isEqualTo(0.0);
    }

    @Test
    @DisplayName("MultiObjectiveCostEvaluator - adapts ranking between LOW_BATTERY and TIME_CRITICAL profiles")
    void multiObjectiveCostEvaluator_adaptiveProfiles_rankEnergyVsDelayProperly() {
        MultiObjectiveCostEvaluator evaluator = new MultiObjectiveCostEvaluator();

        assertThat(evaluator.resolveProfile("delivery", 30.0)).isEqualTo(WeightProfile.LOW_BATTERY);
        assertThat(evaluator.resolveProfile("surveillance", 85.0)).isEqualTo(WeightProfile.TIME_CRITICAL);
        assertThat(evaluator.resolveProfile("delivery", 85.0)).isEqualTo(WeightProfile.BALANCED);

        EvaluationInput shortHold = new EvaluationInput(
                "hold", true, 0, 350.0, 180.0, 0.0, 35.0, 45, 0.0, 0.0, 15.0, true);
        EvaluationInput longDetour = new EvaluationInput(
                "lateral", true, 0, 400.0, 180.0, 0.0, 35.0, 0, 0.0, 1.4, 15.0, true);

        CostBreakdown lowBatHold = evaluator.evaluate(shortHold, WeightProfile.LOW_BATTERY);
        CostBreakdown lowBatDetour = evaluator.evaluate(longDetour, WeightProfile.LOW_BATTERY);
        assertThat(lowBatHold.estimatedDeltaWh()).isLessThan(lowBatDetour.estimatedDeltaWh());
        assertThat(lowBatHold.totalCost()).isLessThan(lowBatDetour.totalCost());

        EvaluationInput longHold = new EvaluationInput(
                "hold", true, 0, 350.0, 180.0, 0.0, 35.0, 120, 0.0, 0.0, 15.0, true);
        EvaluationInput quickLateral = new EvaluationInput(
                "lateral", true, 0, 400.0, 180.0, 0.0, 35.0, 0, 0.0, 0.4, 15.0, true);

        CostBreakdown urgentHold = evaluator.evaluate(longHold, WeightProfile.TIME_CRITICAL);
        CostBreakdown urgentLateral = evaluator.evaluate(quickLateral, WeightProfile.TIME_CRITICAL);
        assertThat(urgentLateral.estimatedDelaySec()).isLessThan(urgentHold.estimatedDelaySec());
        assertThat(urgentLateral.totalCost()).isLessThan(urgentHold.totalCost());
    }

    @Test
    @DisplayName("MultiObjectiveCostEvaluator - penalizes Domino secondary conflicts heavily")
    void multiObjectiveCostEvaluator_dominoSecondaryConflict_receivesHardPenalty() {
        MultiObjectiveCostEvaluator evaluator = new MultiObjectiveCostEvaluator();

        EvaluationInput dominoAltitude = new EvaluationInput(
                "altitude", true, 1, 100.0, 180.0, 50.0, 35.0, 0, -50.0, 0.0, 15.0, true);
        EvaluationInput cleanLateral = new EvaluationInput(
                "lateral", true, 0, 350.0, 180.0, 0.0, 35.0, 0, 0.0, 0.4, 15.0, true);

        CostBreakdown altCost = evaluator.evaluate(dominoAltitude, WeightProfile.BALANCED);
        CostBreakdown latCost = evaluator.evaluate(cleanLateral, WeightProfile.BALANCED);

        assertThat(altCost.riskCost()).isGreaterThanOrEqualTo(13.0);
        assertThat(latCost.totalCost()).isLessThan(altCost.totalCost());
    }

    @Test
    @DisplayName("MultiObjectiveCostEvaluator - ranks gentle en-route speed adjustment ahead of altitude/hold under BALANCED early detection")
    void multiObjectiveCostEvaluator_balancedEarlyDetection_prefersSpeedAdjustmentOverAltitudeOrHold() {
        MultiObjectiveCostEvaluator evaluator = new MultiObjectiveCostEvaluator();

        EvaluationInput speedOpt = new EvaluationInput(
                "speed", true, 0, 350.0, 180.0, 0.0, 30.0, 32, 0.0, 0.0, 16.0, true, 13.0);
        EvaluationInput altOpt = new EvaluationInput(
                "altitude", true, 0, 14.0, 180.0, 50.0, 30.0, 0, -50.0, 0.0, 16.0, true, 0.0);
        EvaluationInput holdOpt = new EvaluationInput(
                "hold", true, 0, 400.0, 180.0, 0.0, 30.0, 45, 0.0, 0.0, 16.0, true, 0.0);

        CostBreakdown speedCost = evaluator.evaluate(speedOpt, WeightProfile.BALANCED);
        CostBreakdown altCost = evaluator.evaluate(altOpt, WeightProfile.BALANCED);
        CostBreakdown holdCost = evaluator.evaluate(holdOpt, WeightProfile.BALANCED);

        assertThat(speedCost.totalCost()).isLessThan(altCost.totalCost());
        assertThat(altCost.totalCost()).isLessThan(holdCost.totalCost());
    }

    @Test
    @DisplayName("LocalAStarPathfinder - routes smoothly around active blocking NFZ within 100ms")
    void localAStarPathfinder_blockingNfz_returnsSafeDetourWaypoints() {
        LocalAStarPathfinder pathfinder = new LocalAStarPathfinder(true, 75.0, 60.0);

        AirspaceZoneClientVm blockingNfz = new AirspaceZoneClientVm(
                "zone-nfz-1",
                "NFZ-TEST-01",
                "Downtown Restricted Box",
                "no_fly_zone",
                0.0,
                150.0,
                "active",
                new GeoJsonPolygonClientVm("Polygon", List.of(List.of(
                        List.of(106.7080, 10.7685),
                        List.of(106.7120, 10.7685),
                        List.of(106.7120, 10.7715),
                        List.of(106.7080, 10.7715),
                        List.of(106.7080, 10.7685)))));

        long startNs = System.nanoTime();
        LocalAStarPathfinder.PathResult result = pathfinder.findBypassPath(
                10.7700, 106.7000,
                10.7700, 106.7200,
                80.0,
                new LatLonVm(10.7700, 106.7060),
                250.0,
                List.of(blockingNfz));
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        assertThat(elapsedMs).isLessThan(100L);
        assertThat(result.found()).isTrue();
        assertThat(result.usedAStar()).isTrue();
        assertThat(result.waypoints()).hasSizeBetween(1, 3);
        assertThat(result.addedPathKm()).isGreaterThan(0.0);

        List<LatLonVm> polyline = new java.util.ArrayList<>();
        polyline.add(new LatLonVm(10.7700, 106.7000));
        polyline.addAll(result.waypoints());
        polyline.add(new LatLonVm(10.7700, 106.7200));

        for (int i = 0; i < polyline.size() - 1; i++) {
            LatLonVm a = polyline.get(i);
            LatLonVm b = polyline.get(i + 1);
            for (int step = 0; step <= 20; step++) {
                double t = step / 20.0;
                double lat = a.lat() + t * (b.lat() - a.lat());
                double lon = a.lon() + t * (b.lon() - a.lon());
                boolean insideNfz = lat >= 10.7685 && lat <= 10.7715 && lon >= 106.7080 && lon <= 106.7120;
                assertThat(insideNfz)
                        .as("Detour segment sample (%.6f, %.6f) must remain outside NFZ", lat, lon)
                        .isFalse();
            }
        }
    }

    @Test
    @DisplayName("LocalAStarPathfinder - ignores inactive or lower-altitude zones cleanly")
    void localAStarPathfinder_inactiveOrOutOfBandZones_skipsDetour() {
        LocalAStarPathfinder pathfinder = new LocalAStarPathfinder(true, 75.0, 60.0);
        GeoJsonPolygonClientVm polygon = new GeoJsonPolygonClientVm("Polygon", List.of(List.of(
                List.of(106.7080, 10.7685),
                List.of(106.7120, 10.7685),
                List.of(106.7120, 10.7715),
                List.of(106.7080, 10.7715),
                List.of(106.7080, 10.7685))));

        AirspaceZoneClientVm lowCeilingZone = new AirspaceZoneClientVm(
                "zone-low", "NFZ-LOW", "Low Ceiling Zone", "no_fly_zone",
                0.0, 40.0, "active", polygon);
        AirspaceZoneClientVm inactiveZone = new AirspaceZoneClientVm(
                "zone-inactive", "NFZ-OFF", "Inactive Zone", "no_fly_zone",
                0.0, 200.0, "inactive", polygon);

        LocalAStarPathfinder.PathResult res = pathfinder.findBypassPath(
                10.7700, 106.7000,
                10.7700, 106.7200,
                100.0,
                null,
                0.0,
                List.of(lowCeilingZone, inactiveZone));

        assertThat(res.found()).isFalse();
        assertThat(res.usedAStar()).isFalse();
        assertThat(res.waypoints()).isEmpty();
    }

    @Test
    @DisplayName("LocalAStarPathfinder - preserves mandatory corner waypoints across staggered NFZs without clipping")
    void localAStarPathfinder_staggeredMultiNfz_neverClipsNfzWhenCappingWaypoints() {
        LocalAStarPathfinder pathfinder = new LocalAStarPathfinder(true, 60.0, 40.0);

        AirspaceZoneClientVm nfzSouthWall = new AirspaceZoneClientVm(
                "zone-wall-1", "NFZ-W1", "South Chicane Wall", "no_fly_zone",
                0.0, 150.0, "active",
                new GeoJsonPolygonClientVm("Polygon", List.of(List.of(
                        List.of(106.7055, 10.7640),
                        List.of(106.7080, 10.7640),
                        List.of(106.7080, 10.7720),
                        List.of(106.7055, 10.7720),
                        List.of(106.7055, 10.7640)))));
        AirspaceZoneClientVm nfzNorthWall = new AirspaceZoneClientVm(
                "zone-wall-2", "NFZ-W2", "North Chicane Wall", "no_fly_zone",
                0.0, 150.0, "active",
                new GeoJsonPolygonClientVm("Polygon", List.of(List.of(
                        List.of(106.7120, 10.7680),
                        List.of(106.7145, 10.7680),
                        List.of(106.7145, 10.7760),
                        List.of(106.7120, 10.7760),
                        List.of(106.7120, 10.7680)))));

        LocalAStarPathfinder.PathResult result = pathfinder.findBypassPath(
                10.7700, 106.7000,
                10.7700, 106.7200,
                80.0,
                null,
                0.0,
                List.of(nfzSouthWall, nfzNorthWall));

        assertThat(result.found()).isTrue();
        assertThat(result.usedAStar()).isTrue();
        assertThat(result.waypoints()).isNotEmpty();

        List<LatLonVm> polyline = new java.util.ArrayList<>();
        polyline.add(new LatLonVm(10.7700, 106.7000));
        polyline.addAll(result.waypoints());
        polyline.add(new LatLonVm(10.7700, 106.7200));

        for (int i = 0; i < polyline.size() - 1; i++) {
            LatLonVm a = polyline.get(i);
            LatLonVm b = polyline.get(i + 1);
            for (int step = 0; step <= 40; step++) {
                double t = step / 40.0;
                double lat = a.lat() + t * (b.lat() - a.lat());
                double lon = a.lon() + t * (b.lon() - a.lon());
                boolean inWall1 = lat >= 10.7640 && lat <= 10.7720 && lon >= 106.7055 && lon <= 106.7080;
                boolean inWall2 = lat >= 10.7680 && lat <= 10.7760 && lon >= 106.7120 && lon <= 106.7145;
                assertThat(inWall1 || inWall2)
                        .as("Segment %d sample (%.6f, %.6f) must never clip either chicane NFZ", i, lat, lon)
                        .isFalse();
            }
        }
    }

    @Test
    @DisplayName("LocalAStarPathfinder - handles interior polygon holes and reuses SearchWorkspace with SERA right-turn bias")
    void localAStarPathfinder_interiorHoleAndWorkspaceReuse_appliesRightTurnBias() {
        LocalAStarPathfinder pathfinder = new LocalAStarPathfinder(true, 75.0, 50.0);

        AirspaceZoneClientVm hollowRingZone = new AirspaceZoneClientVm(
                "zone-ring-hole", "NFZ-RING", "Outer Perimeter Ring With Navigable Hole", "no_fly_zone",
                0.0, 150.0, "active",
                new GeoJsonPolygonClientVm("Polygon", List.of(
                        List.of(
                                List.of(106.6900, 10.7600),
                                List.of(106.7300, 10.7600),
                                List.of(106.7300, 10.7800),
                                List.of(106.6900, 10.7800),
                                List.of(106.6900, 10.7600)),
                        List.of(
                                List.of(106.6980, 10.7650),
                                List.of(106.7220, 10.7650),
                                List.of(106.7220, 10.7750),
                                List.of(106.6980, 10.7750),
                                List.of(106.6980, 10.7650)))));

        LocalAStarPathfinder.SearchWorkspace workspace = pathfinder.prepareWorkspace(
                10.7700, 106.7020,
                10.7700, 106.7180,
                80.0,
                new LatLonVm(10.7700, 106.7100),
                List.of(hollowRingZone));
        assertThat(workspace).isNotNull();

        LocalAStarPathfinder.PathResult pass200 = pathfinder.findBypassPath(workspace, 200.0, true);
        LocalAStarPathfinder.PathResult pass300 = pathfinder.findBypassPath(workspace, 300.0, true);

        assertThat(pass200.found()).isTrue();
        assertThat(pass300.found()).isTrue();
        assertThat(pass200.waypoints()).isNotEmpty();
        assertThat(pass300.waypoints()).isNotEmpty();
        assertThat(pass200.waypoints()).allSatisfy(wp -> assertThat(wp.lat()).isLessThan(10.7700));
    }

    @Test
    @DisplayName("LocalAStarPathfinder - preserves wide CPA clearance under harsh-wind repulsion and isolates reused workspace")
    void localAStarPathfinder_harshWindLargeRepulsionRadius_preservesWideSmoothClearance() {
        LocalAStarPathfinder pathfinder = new LocalAStarPathfinder(true, 75.0, 60.0);

        AirspaceZoneClientVm nearbyNfz = new AirspaceZoneClientVm(
                "zone-side-1", "NFZ-SIDE-1", "North Corridor Boundary", "no_fly_zone",
                0.0, 150.0, "active",
                new GeoJsonPolygonClientVm("Polygon", List.of(List.of(
                        List.of(106.7060, 10.7745),
                        List.of(106.7140, 10.7745),
                        List.of(106.7140, 10.7780),
                        List.of(106.7060, 10.7780),
                        List.of(106.7060, 10.7745)))));

        LatLonVm cpa = new LatLonVm(10.7700, 106.7100);
        LocalAStarPathfinder.SearchWorkspace ws = pathfinder.prepareWorkspace(
                10.7700, 106.7000,
                10.7700, 106.7200,
                80.0,
                cpa,
                List.of(nearbyNfz));
        assertThat(ws).isNotNull();

        LocalAStarPathfinder.PathResult firstRun500 = pathfinder.findBypassPath(ws, 500.0, true);
        LocalAStarPathfinder.PathResult secondRun300 = pathfinder.findBypassPath(ws, 300.0, true);
        LocalAStarPathfinder.PathResult repeatRun500 = pathfinder.findBypassPath(ws, 500.0, true);

        assertThat(firstRun500.found()).isTrue();
        assertThat(secondRun300.found()).isTrue();
        assertThat(repeatRun500.waypoints()).isEqualTo(firstRun500.waypoints());

        double maxLatOffsetM = firstRun500.waypoints().stream()
                .mapToDouble(wp -> Math.abs(wp.lat() - cpa.lat()) * 111_195.0)
                .max()
                .orElse(0.0);
        assertThat(maxLatOffsetM).isGreaterThan(260.0);
    }
}
