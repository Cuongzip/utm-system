package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionRouteUnreachableException;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.flightops.mission.domain.model.RoutePlanDomainResult;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

public class HubStopoverPlanner {

    private static final double OVERHEAD_SEC = MissionEnergyCalculator.TAKEOFF_LANDING_OVERHEAD_SEC;

    private final MissionEnergyCalculator energyCalculator;
    private final HubGraphBridge hubGraphBridge;

    public HubStopoverPlanner(MissionEnergyCalculator energyCalculator, HubGraphBridge hubGraphBridge) {
        this.energyCalculator = energyCalculator;
        this.hubGraphBridge = hubGraphBridge;
    }

    public RoutePlanDomainResult planWaypointsWithHubs(
            String departureHubId,
            String arrivalHubId,
            Double missionPayloadWeightKg,
            List<MissionWaypointNode> originalWaypoints,
            Map<String, MissionHubNode> existingHubMap,
            List<MissionHubNode> activeHubs,
            DroneEnergyProfile referenceDrone,
            StopoverType requestedStopoverType,
            double windFactor) {
        Map<String, MissionHubNode> hubMap = new LinkedHashMap<>();
        if (existingHubMap != null) {
            hubMap.putAll(existingHubMap);
        }
        List<MissionHubNode> networkHubs = hubGraphBridge.collectActiveNetworkHubs(activeHubs, existingHubMap);
        for (MissionHubNode hub : networkHubs) {
            hubMap.putIfAbsent(hub.id(), hub);
        }
        if (originalWaypoints == null || originalWaypoints.isEmpty()) {
            return new RoutePlanDomainResult(List.of(), 0, hubMap, List.of());
        }

        StopoverType stopoverType = (requestedStopoverType != null && requestedStopoverType.resetsBattery())
                ? requestedStopoverType
                : StopoverType.RECHARGE;
        double safeWind = Math.max(1.0, windFactor);

        MissionHubNode depHub = hubMap.get(departureHubId);
        MissionHubNode arrHub = hubMap.get(arrivalHubId);
        if (depHub == null || depHub.latitude() == null || depHub.longitude() == null
                || arrHub == null || arrHub.latitude() == null || arrHub.longitude() == null) {
            return new RoutePlanDomainResult(List.copyOf(originalWaypoints), 0, hubMap, List.of());
        }

        double initialBatteryPct = referenceDrone != null && referenceDrone.currentBatteryPct() != null
                ? Math.max(0.0, Math.min(100.0, referenceDrone.currentBatteryPct()))
                : 100.0;
        double initialUsableWh = energyCalculator.usableBatteryWh(referenceDrone, initialBatteryPct);
        double rechargedUsableWh = energyCalculator.usableBatteryWh(referenceDrone, 100.0);
        double initialPayloadKg = missionPayloadWeightKg != null ? Math.max(0.0, missionPayloadWeightKg) : 0.0;

        MissionWaypointNode leadingDepWp = null;
        int startTaskIdx = 0;
        MissionWaypointNode first = originalWaypoints.getFirst();
        if (first != null && first.hubId() != null && first.hubId().trim().equals(depHub.id())
                && (first.stopoverType() == null || first.stopoverType() == StopoverType.NONE || first.isHubStopover())) {
            leadingDepWp = first;
            startTaskIdx = 1;
        }

        MissionWaypointNode trailingArrWp = null;
        int endTaskIdx = originalWaypoints.size();
        if (endTaskIdx > startTaskIdx) {
            MissionWaypointNode last = originalWaypoints.get(endTaskIdx - 1);
            if (last != null && last.hubId() != null && last.hubId().trim().equals(arrHub.id())
                    && (last.stopoverType() == null || last.stopoverType() == StopoverType.NONE)) {
                trailingArrWp = last;
                endTaskIdx--;
            }
        }

        List<MissionWaypointNode> tasks = originalWaypoints.subList(startTaskIdx, endTaskIdx);
        if (tasks.isEmpty() && depHub.id().equals(arrHub.id())) {
            List<MissionWaypointNode> trivial = new ArrayList<>(2);
            if (leadingDepWp != null) {
                trivial.add(leadingDepWp);
            }
            if (trailingArrWp != null) {
                trivial.add(trailingArrWp);
            }
            return new RoutePlanDomainResult(HubPlanningGraph.renumber(trivial), 0, hubMap, List.of());
        }

        HubPlanningGraph.TaskArrays ta = HubPlanningGraph.buildTaskArrays(
                tasks, depHub, arrHub, initialPayloadKg, hubMap, energyCalculator);
        HubPlanningGraph.GraphData graph = HubPlanningGraph.buildGraph(
                ta, depHub, arrHub, networkHubs, hubMap, rechargedUsableWh, referenceDrone, safeWind, energyCalculator);

        return runAStarAndReconstruct(
                ta, graph, tasks, leadingDepWp, trailingArrWp, arrHub,
                initialUsableWh, rechargedUsableWh, referenceDrone, stopoverType, safeWind, hubMap);
    }

    private record SearchNode(int stateId, double fScore, double gValue) {
    }

    private static final class SearchTables {
        final double[] gScore;
        final int[] prevState;
        final boolean[] prevInsertedAutoHub;
        final int[] prevUpgradeTaskIdx;
        final boolean[] prevWasBridge;
        final PriorityQueue<SearchNode> open;

        SearchTables(int totalStates) {
            this.gScore = new double[totalStates];
            this.prevState = new int[totalStates];
            this.prevInsertedAutoHub = new boolean[totalStates];
            this.prevUpgradeTaskIdx = new int[totalStates];
            this.prevWasBridge = new boolean[totalStates];
            this.open = new PriorityQueue<>(Comparator.comparingDouble(SearchNode::fScore));
            Arrays.fill(this.gScore, Double.POSITIVE_INFINITY);
            Arrays.fill(this.prevState, -1);
            Arrays.fill(this.prevUpgradeTaskIdx, -1);
        }

        void relax(int curId, int nextId, double nextG, double hVal,
                boolean autoHub, int upgradeIdx, boolean wasBridge) {
            if (nextG + 1e-9 < gScore[nextId]) {
                gScore[nextId] = nextG;
                prevState[nextId] = curId;
                prevInsertedAutoHub[nextId] = autoHub;
                prevUpgradeTaskIdx[nextId] = upgradeIdx;
                prevWasBridge[nextId] = wasBridge;
                open.add(new SearchNode(nextId, nextG + hVal, nextG));
            }
        }
    }

    private RoutePlanDomainResult runAStarAndReconstruct(
            HubPlanningGraph.TaskArrays ta,
            HubPlanningGraph.GraphData g,
            List<MissionWaypointNode> tasks,
            MissionWaypointNode leadingDepWp,
            MissionWaypointNode trailingArrWp,
            MissionHubNode arrHub,
            double initialUsableWh,
            double rechargedUsableWh,
            DroneEnergyProfile drone,
            StopoverType stopoverType,
            double safeWind,
            Map<String, MissionHubNode> hubMap) {
        int taskCount = ta.taskCount();
        int hubCount = g.hubCount();
        int numBatteryStates = (initialUsableWh + 1e-6 < rechargedUsableWh) ? 2 : 1;
        SearchTables st = new SearchTables((taskCount + 1) * hubCount * numBatteryStates);

        double stopPenalty = Math.max(15.0, rechargedUsableWh * 0.25);
        double upgradePenalty = stopPenalty * 0.5;
        int startStateId = encodeState(0, g.depIdx(), numBatteryStates - 1, hubCount, numBatteryStates);
        st.gScore[startStateId] = 0.0;
        st.open.add(new SearchNode(startStateId, heuristic(0, g.depIdx(), ta, g, drone, safeWind), 0.0));

        int goalStateId = -1;
        while (!st.open.isEmpty()) {
            SearchNode cur = st.open.poll();
            int curId = cur.stateId();
            if (cur.gValue() > st.gScore[curId] + 1e-9) {
                continue;
            }
            int b = curId % numBatteryStates;
            int kh = curId / numBatteryStates;
            int h = kh % hubCount;
            int k = kh / hubCount;
            if (k == taskCount && h == g.arrIdx()) {
                goalStateId = curId;
                break;
            }

            double curG = st.gScore[curId];
            double budgetWh = (b == 1) ? initialUsableWh : rechargedUsableWh;

            for (int nextH : g.hubAdj()[h]) {
                boolean isFinalArrival = (k == taskCount && nextH == g.arrIdx());
                if (!isFinalArrival && !g.allowAutoStop()[nextH]) {
                    continue;
                }
                double edgeWh = energyCalculator.estimateEnergyWh(
                        g.hubDist()[h][nextH], OVERHEAD_SEC, ta.payloadBefore()[k], drone, safeWind);
                if (edgeWh <= budgetWh) {
                    int nextId = encodeState(k, nextH, 0, hubCount, numBatteryStates);
                    st.relax(curId, nextId, curG + edgeWh + (isFinalArrival ? 0.0 : stopPenalty),
                            heuristic(k, nextH, ta, g, drone, safeWind), !isFinalArrival, -1, true);
                }
            }

            expandTaskLegs(curId, k, h, curG, budgetWh, stopPenalty, upgradePenalty,
                    hubCount, numBatteryStates, ta, g, drone, safeWind, st);
        }

        if (goalStateId == -1) {
            throw new MissionRouteUnreachableException("No feasible multi-leg route within active hub network range");
        }

        return HubPlanningGraph.reconstructPath(
                goalStateId, st.prevState, st.prevInsertedAutoHub, st.prevUpgradeTaskIdx, st.prevWasBridge,
                numBatteryStates, g, tasks, leadingDepWp, trailingArrWp, arrHub, stopoverType, hubMap);
    }

    private void expandTaskLegs(
            int curId, int k, int h, double curG, double budgetWh, double stopPenalty, double upgradePenalty,
            int hubCount, int numBatteryStates, HubPlanningGraph.TaskArrays ta, HubPlanningGraph.GraphData g,
            DroneEnergyProfile drone, double safeWind, SearchTables st) {
        int taskCount = ta.taskCount();
        double accumulatedWh = 0.0;
        int subStartIdx = k;
        int subStartHub = h;
        double subHover = 0.0;
        double subPayload = ta.payloadBefore()[k];

        for (int m = k + 1; m <= taskCount; m++) {
            int j = m - 1;
            subHover += ta.taskHover()[j];

            if (ta.isManualStop()[j]) {
                int stopHub = g.manualStopHubIdx()[j];
                double subLegDist = computeManualStopSubLegDist(subStartIdx, subStartHub, j, stopHub, ta, g);
                double overhead = (subStartIdx == j && subStartHub == stopHub) ? 0.0 : OVERHEAD_SEC;
                double totalCycleWh = accumulatedWh + energyCalculator.estimateEnergyWh(
                        subLegDist, subHover + overhead, subPayload, drone, safeWind);
                if (totalCycleWh > budgetWh) {
                    break;
                }
                int nextId = encodeState(m, stopHub, 0, hubCount, numBatteryStates);
                double nextHVal = heuristic(m, stopHub, ta, g, drone, safeWind);
                if (ta.manualStopResetsBattery()[j]) {
                    st.relax(curId, nextId, curG + totalCycleWh, nextHVal, false, -1, false);
                    break;
                }
                boolean isFinishAtArr = (m == taskCount && stopHub == g.arrIdx());
                st.relax(curId, nextId, curG + totalCycleWh + (isFinishAtArr ? 0.0 : upgradePenalty),
                        nextHVal, false, isFinishAtArr ? -1 : j, false);
                accumulatedWh = totalCycleWh;
                subStartIdx = m;
                subStartHub = stopHub;
                subHover = 0.0;
                subPayload = ta.payloadBefore()[m];
                if (m == taskCount && stopHub != g.arrIdx()) {
                    double tailWh = energyCalculator.estimateEnergyWh(
                            g.hubDist()[stopHub][g.arrIdx()], OVERHEAD_SEC, subPayload, drone, safeWind);
                    if (accumulatedWh + tailWh <= budgetWh) {
                        st.relax(curId, encodeState(taskCount, g.arrIdx(), 0, hubCount, numBatteryStates),
                                curG + accumulatedWh + tailWh, 0.0, false, -1, false);
                    }
                }
                continue;
            }

            double distToJ = g.hubToWpDist()[subStartHub][subStartIdx]
                    + (ta.prefDist()[j] - ta.prefDist()[subStartIdx]);
            if (accumulatedWh + energyCalculator.estimateEnergyWh(
                    distToJ, subHover + OVERHEAD_SEC, subPayload, drone, safeWind) > budgetWh) {
                break;
            }

            if (m == taskCount) {
                double arrLegWh = accumulatedWh + energyCalculator.estimateEnergyWh(
                        distToJ + g.hubToWpDist()[g.arrIdx()][j], subHover + OVERHEAD_SEC, subPayload, drone, safeWind);
                if (arrLegWh <= budgetWh) {
                    st.relax(curId, encodeState(taskCount, g.arrIdx(), 0, hubCount, numBatteryStates),
                            curG + arrLegWh, 0.0, false, -1, false);
                }
            }

            for (int nextH : g.wpReachableHubs()[j]) {
                if (m == taskCount && nextH == g.arrIdx()) {
                    continue;
                }
                double legWh = accumulatedWh + energyCalculator.estimateEnergyWh(
                        distToJ + g.hubToWpDist()[nextH][j], subHover + OVERHEAD_SEC, subPayload, drone, safeWind);
                if (legWh <= budgetWh) {
                    st.relax(curId, encodeState(m, nextH, 0, hubCount, numBatteryStates),
                            curG + legWh + stopPenalty, heuristic(m, nextH, ta, g, drone, safeWind),
                            true, -1, false);
                }
            }
        }
    }

    private double computeManualStopSubLegDist(
            int subStartIdx, int subStartHub, int j, int stopHub,
            HubPlanningGraph.TaskArrays ta, HubPlanningGraph.GraphData g) {
        if (subStartIdx == j) {
            return (subStartHub == stopHub) ? 0.0 : g.hubDist()[subStartHub][stopHub];
        }
        double toPrevCoord = g.hubToWpDist()[subStartHub][subStartIdx]
                + (ta.prefDist()[j - 1] - ta.prefDist()[subStartIdx]);
        double prevToStop = Math.max(
                g.hubToWpDist()[stopHub][j - 1],
                GeoMath.haversineMeters(ta.taskLat()[j - 1], ta.taskLon()[j - 1], ta.taskLat()[j], ta.taskLon()[j])
                        + GeoMath.haversineMeters(ta.taskLat()[j], ta.taskLon()[j],
                                g.hubLat()[stopHub], g.hubLon()[stopHub]));
        return toPrevCoord + prevToStop;
    }

    private double heuristic(
            int k, int h, HubPlanningGraph.TaskArrays ta, HubPlanningGraph.GraphData g,
            DroneEnergyProfile drone, double safeWind) {
        return hubGraphBridge.computeHeuristic(k, h, ta.taskCount(), g.arrIdx(), g.hubDist(), g.hubToWpDist(),
                ta.prefDist(), ta.prefHover(), ta.minPayloadFrom(), drone, safeWind);
    }

    private static int encodeState(int k, int h, int b, int hubCount, int numBatteryStates) {
        return ((k * hubCount + h) * numBatteryStates) + b;
    }
}
