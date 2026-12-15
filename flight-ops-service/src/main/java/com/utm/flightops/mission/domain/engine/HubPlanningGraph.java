package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.flightops.mission.domain.model.RoutePlanDomainResult;
import com.utm.flightops.mission.domain.model.StopoverType;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HubPlanningGraph {

    private static final double MIN_BBOX_PAD_METERS = 50_000.0;

    private HubPlanningGraph() {
    }

    public record TaskArrays(
            int taskCount,
            double[] taskLat,
            double[] taskLon,
            double[] taskHover,
            boolean[] isManualStop,
            boolean[] manualStopResetsBattery,
            String[] manualStopHubIds,
            double[] payloadBefore,
            double[] minPayloadFrom,
            double[] prefDist,
            double[] prefHover,
            double minLat,
            double maxLat,
            double minLon,
            double maxLon) {
    }

    public record GraphData(
            List<MissionHubNode> planningHubs,
            int depIdx,
            int arrIdx,
            int hubCount,
            int[] manualStopHubIdx,
            boolean[] allowAutoStop,
            double[] hubLat,
            double[] hubLon,
            double[][] hubDist,
            int[][] hubAdj,
            double[][] hubToWpDist,
            int[][] wpReachableHubs) {
    }

    public static TaskArrays buildTaskArrays(
            List<MissionWaypointNode> tasks,
            MissionHubNode depHub,
            MissionHubNode arrHub,
            double initialPayloadKg,
            Map<String, MissionHubNode> hubMap,
            MissionEnergyCalculator energyCalculator) {
        int taskCount = tasks.size();
        double[] taskLat = new double[taskCount];
        double[] taskLon = new double[taskCount];
        double[] taskHover = new double[taskCount];
        boolean[] isManualStop = new boolean[taskCount];
        boolean[] manualStopResetsBattery = new boolean[taskCount];
        String[] manualStopHubIds = new String[taskCount];
        double[] payloadBefore = new double[taskCount + 1];
        payloadBefore[0] = initialPayloadKg;

        double minLat = Math.min(depHub.latitude(), arrHub.latitude());
        double maxLat = Math.max(depHub.latitude(), arrHub.latitude());
        double minLon = Math.min(depHub.longitude(), arrHub.longitude());
        double maxLon = Math.max(depHub.longitude(), arrHub.longitude());

        double prevLat = depHub.latitude();
        double prevLon = depHub.longitude();
        for (int j = 0; j < taskCount; j++) {
            MissionWaypointNode wp = tasks.get(j);
            boolean manualStop = wp != null && wp.isHubStopover();
            isManualStop[j] = manualStop;
            if (manualStop) {
                manualStopHubIds[j] = wp.hubId().trim();
                manualStopResetsBattery[j] = wp.stopoverType() != null && wp.stopoverType().resetsBattery();
                double delta = wp.payloadDeltaKg() != null ? wp.payloadDeltaKg() : 0.0;
                payloadBefore[j + 1] = Math.max(0.0, payloadBefore[j] + delta);
            } else {
                payloadBefore[j + 1] = payloadBefore[j];
            }

            MissionHubNode stopMeta = manualStop ? hubMap.get(manualStopHubIds[j]) : null;
            double lat = (wp != null && wp.latitude() != null && wp.longitude() != null)
                    ? wp.latitude()
                    : (stopMeta != null && stopMeta.latitude() != null ? stopMeta.latitude() : prevLat);
            double lon = (wp != null && wp.latitude() != null && wp.longitude() != null)
                    ? wp.longitude()
                    : (stopMeta != null && stopMeta.longitude() != null ? stopMeta.longitude() : prevLon);
            taskLat[j] = lat;
            taskLon[j] = lon;
            taskHover[j] = energyCalculator.extractWaypointHoverSeconds(wp);
            prevLat = lat;
            prevLon = lon;
            minLat = Math.min(minLat, lat);
            maxLat = Math.max(maxLat, lat);
            minLon = Math.min(minLon, lon);
            maxLon = Math.max(maxLon, lon);
        }

        double[] minPayloadFrom = new double[taskCount + 1];
        minPayloadFrom[taskCount] = payloadBefore[taskCount];
        for (int j = taskCount - 1; j >= 0; j--) {
            minPayloadFrom[j] = Math.min(payloadBefore[j], minPayloadFrom[j + 1]);
        }
        double[] prefDist = new double[Math.max(1, taskCount)];
        for (int j = 1; j < taskCount; j++) {
            prefDist[j] = prefDist[j - 1]
                    + GeoMath.haversineMeters(taskLat[j - 1], taskLon[j - 1], taskLat[j], taskLon[j]);
        }
        double[] prefHover = new double[taskCount + 1];
        for (int j = 0; j < taskCount; j++) {
            prefHover[j + 1] = prefHover[j] + taskHover[j];
        }
        return new TaskArrays(taskCount, taskLat, taskLon, taskHover, isManualStop, manualStopResetsBattery,
                manualStopHubIds, payloadBefore, minPayloadFrom, prefDist, prefHover, minLat, maxLat, minLon, maxLon);
    }

    public static GraphData buildGraph(
            TaskArrays ta,
            MissionHubNode depHub,
            MissionHubNode arrHub,
            List<MissionHubNode> networkHubs,
            Map<String, MissionHubNode> hubMap,
            double rechargedUsableWh,
            DroneEnergyProfile referenceDrone,
            double safeWind,
            MissionEnergyCalculator energyCalculator) {
        double maxRangeM = energyCalculator.computeMaxSingleChargeRangeMeters(
                rechargedUsableWh, ta.minPayloadFrom()[0], referenceDrone, safeWind);
        double padMeters = Math.max(maxRangeM * 2.0, MIN_BBOX_PAD_METERS);
        double latPadDeg = padMeters / 111_000.0;
        double lonPadDeg = padMeters
                / (111_000.0 * Math.max(0.1, Math.cos(Math.toRadians(0.5 * (ta.minLat() + ta.maxLat())))));

        Map<String, MissionHubNode> activeById = new HashMap<>(networkHubs.size() * 2);
        for (MissionHubNode hub : networkHubs) {
            activeById.put(hub.id(), hub);
        }

        List<MissionHubNode> planningHubs = new ArrayList<>();
        Map<String, Integer> hubIndexById = new LinkedHashMap<>();
        int depIdx = registerHub(depHub, planningHubs, hubIndexById);
        int arrIdx = registerHub(arrHub, planningHubs, hubIndexById);

        int[] manualStopHubIdx = new int[ta.taskCount()];
        Arrays.fill(manualStopHubIdx, -1);
        for (int j = 0; j < ta.taskCount(); j++) {
            if (!ta.isManualStop()[j]) {
                continue;
            }
            String stopId = ta.manualStopHubIds()[j];
            MissionHubNode existing = hubMap.get(stopId);
            if (existing == null || existing.latitude() == null || existing.longitude() == null) {
                existing = new MissionHubNode(stopId, stopId, stopId, ta.taskLat()[j], ta.taskLon()[j], "active", null);
            }
            manualStopHubIdx[j] = registerHub(existing, planningHubs, hubIndexById);
        }

        for (MissionHubNode hub : networkHubs) {
            if (hubIndexById.containsKey(hub.id())) {
                continue;
            }
            if (hub.latitude() >= ta.minLat() - latPadDeg && hub.latitude() <= ta.maxLat() + latPadDeg
                    && hub.longitude() >= ta.minLon() - lonPadDeg && hub.longitude() <= ta.maxLon() + lonPadDeg) {
                registerHub(hub, planningHubs, hubIndexById);
            }
        }

        int hubCount = planningHubs.size();
        boolean[] allowAutoStop = new boolean[hubCount];
        double[] hubLat = new double[hubCount];
        double[] hubLon = new double[hubCount];
        for (int h = 0; h < hubCount; h++) {
            MissionHubNode hub = planningHubs.get(h);
            hubLat[h] = hub.latitude();
            hubLon[h] = hub.longitude();
            allowAutoStop[h] = activeById.containsKey(hub.id()) && hub.isActive();
        }

        double[][] hubDist = new double[hubCount][hubCount];
        for (int a = 0; a < hubCount; a++) {
            for (int b = a + 1; b < hubCount; b++) {
                double d = GeoMath.haversineMeters(hubLat[a], hubLon[a], hubLat[b], hubLon[b]);
                hubDist[a][b] = d;
                hubDist[b][a] = d;
            }
        }

        int[][] hubAdj = new int[hubCount][];
        int[] scratch = new int[hubCount];
        for (int a = 0; a < hubCount; a++) {
            int deg = 0;
            for (int b = 0; b < hubCount; b++) {
                if (b != a && (allowAutoStop[b] || b == arrIdx) && hubDist[a][b] <= maxRangeM) {
                    scratch[deg++] = b;
                }
            }
            hubAdj[a] = Arrays.copyOf(scratch, deg);
        }

        double[][] hubToWpDist = new double[hubCount][ta.taskCount()];
        for (int h = 0; h < hubCount; h++) {
            for (int j = 0; j < ta.taskCount(); j++) {
                hubToWpDist[h][j] = GeoMath.haversineMeters(hubLat[h], hubLon[h], ta.taskLat()[j], ta.taskLon()[j]);
            }
        }

        int[][] wpReachableHubs = new int[ta.taskCount()][];
        for (int j = 0; j < ta.taskCount(); j++) {
            int deg = 0;
            for (int h = 0; h < hubCount; h++) {
                if (allowAutoStop[h] && hubToWpDist[h][j] <= maxRangeM) {
                    scratch[deg++] = h;
                }
            }
            wpReachableHubs[j] = Arrays.copyOf(scratch, deg);
        }

        return new GraphData(planningHubs, depIdx, arrIdx, hubCount, manualStopHubIdx, allowAutoStop,
                hubLat, hubLon, hubDist, hubAdj, hubToWpDist, wpReachableHubs);
    }

    private static int registerHub(
            MissionHubNode hub, List<MissionHubNode> planningHubs, Map<String, Integer> hubIndexById) {
        Integer existing = hubIndexById.get(hub.id());
        if (existing != null) {
            return existing;
        }
        int idx = planningHubs.size();
        planningHubs.add(hub);
        hubIndexById.put(hub.id(), idx);
        return idx;
    }

    public static RoutePlanDomainResult reconstructPath(
            int goalStateId,
            int[] prevState,
            boolean[] prevInsertedAutoHub,
            int[] prevUpgradeTaskIdx,
            boolean[] prevWasBridge,
            int numBatteryStates,
            GraphData g,
            List<MissionWaypointNode> tasks,
            MissionWaypointNode leadingDepWp,
            MissionWaypointNode trailingArrWp,
            MissionHubNode arrHub,
            StopoverType stopoverType,
            Map<String, MissionHubNode> hubMap) {
        List<Integer> statePath = new ArrayList<>();
        for (int trace = goalStateId; trace != -1; trace = prevState[trace]) {
            statePath.add(trace);
        }
        Collections.reverse(statePath);

        List<MissionWaypointNode> output = new ArrayList<>(tasks.size() + statePath.size() + 2);
        List<String> notes = new ArrayList<>();
        int insertedHubCount = 0;

        if (leadingDepWp != null) {
            output.add(leadingDepWp);
        }

        for (int step = 1; step < statePath.size(); step++) {
            int fromK = (statePath.get(step - 1) / numBatteryStates) / g.hubCount();
            int toId = statePath.get(step);
            int toKH = toId / numBatteryStates;
            int toH = toKH % g.hubCount();
            int toK = toKH / g.hubCount();
            int upgradeIdx = prevUpgradeTaskIdx[toId];
            MissionHubNode targetHub = g.planningHubs().get(toH);

            for (int idx = fromK; idx < toK; idx++) {
                MissionWaypointNode wp = tasks.get(idx);
                if (idx == upgradeIdx) {
                    wp = wp.withUpgradedStopover(stopoverType, stopoverType.getDefaultGroundTimeMinutes());
                    notes.add("Upgraded stopover at hub " + targetHub.name() + " to " + stopoverType.getValue()
                            + " to satisfy cumulative multi-leg battery budget");
                }
                output.add(wp);
            }

            if (prevInsertedAutoHub[toId]) {
                output.add(createAutoHubNode(targetHub, stopoverType));
                hubMap.put(targetHub.id(), targetHub);
                insertedHubCount++;
                if (prevWasBridge[toId]) {
                    notes.add("Bridged long-haul segment via hub " + targetHub.name() + " (" + stopoverType.getValue() + ")");
                } else if (toK < tasks.size()) {
                    MissionWaypointNode nextWp = tasks.get(toK);
                    notes.add("Inserted " + stopoverType.getValue() + " stopover at hub " + targetHub.name()
                            + " before waypoint '" + (nextWp.name() != null ? nextWp.name() : "#" + (toK + 1)) + "'");
                } else {
                    notes.add("Inserted " + stopoverType.getValue() + " stopover at hub " + targetHub.name()
                            + " before arrival hub " + arrHub.name());
                }
            }
        }

        if (trailingArrWp != null) {
            output.add(trailingArrWp);
        }
        return new RoutePlanDomainResult(renumber(output), insertedHubCount, hubMap, notes);
    }

    public static List<MissionWaypointNode> renumber(List<MissionWaypointNode> nodes) {
        List<MissionWaypointNode> numbered = new ArrayList<>(nodes.size());
        int seq = 1;
        for (MissionWaypointNode wp : nodes) {
            numbered.add(wp.withSequence(seq++));
        }
        return numbered;
    }

    private static MissionWaypointNode createAutoHubNode(MissionHubNode hub, StopoverType stopoverType) {
        String label = "Hub Stopover: " + (hub.name() != null ? hub.name() : hub.code());
        return new MissionWaypointNode(
                null, null, label, WaypointType.HUB, hub.latitude(), hub.longitude(), 0.0,
                null, null, null, false, hub.id(), stopoverType,
                stopoverType.getDefaultGroundTimeMinutes(), 0.0, 0, null, null);
    }
}
