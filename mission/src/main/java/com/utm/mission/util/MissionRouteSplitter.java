package com.utm.mission.util;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.mission.model.Mission;
import com.utm.mission.model.Waypoint;
import com.utm.mission.model.enumeration.StopoverType;
import com.utm.mission.model.enumeration.WaypointType;
import com.utm.mission.viewmodel.client.DroneBriefVm;
import com.utm.mission.viewmodel.client.HubBriefVm;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Unified energy-budget multi-leg route planner and flight splitter.
 * Solves global shortest-path A* over the (waypointIdx, currentHub, batteryState) graph
 * to minimize total energy and charging stopovers across both hub-bridging and dense survey missions.
 */
public final class MissionRouteSplitter {

    private static final double HOP_OVERHEAD_WH = 5.0;
    private static final double TAKEOFF_LANDING_OVERHEAD_SEC = 30.0;
    private static final double MIN_BBOX_PAD_METERS = 50_000.0;

    private MissionRouteSplitter() {
    }

    public record RoutePlanResult(
            List<Waypoint> plannedWaypoints,
            int insertedHubCount,
            Map<String, HubBriefVm> enrichedHubMap,
            List<String> notes
    ) {
    }

    public static RoutePlanResult planWaypointsWithHubs(
            Mission mission,
            List<Waypoint> originalWaypoints,
            Map<String, HubBriefVm> existingHubMap,
            List<HubBriefVm> activeHubs,
            DroneBriefVm referenceDrone,
            StopoverType requestedStopoverType,
            double windFactor
    ) {
        Map<String, HubBriefVm> hubMap = new LinkedHashMap<>();
        if (existingHubMap != null) {
            hubMap.putAll(existingHubMap);
        }

        List<HubBriefVm> networkHubs = collectActiveNetworkHubs(activeHubs, existingHubMap);
        for (HubBriefVm hub : networkHubs) {
            hubMap.putIfAbsent(hub.id(), hub);
        }

        if (originalWaypoints == null || originalWaypoints.isEmpty()) {
            return new RoutePlanResult(List.of(), 0, hubMap, List.of());
        }

        StopoverType stopoverType = (requestedStopoverType != null && requestedStopoverType.resetsBattery())
                ? requestedStopoverType
                : StopoverType.RECHARGE;
        double safeWind = Math.max(1.0, windFactor);

        HubBriefVm depHub = hubMap.get(mission.getDepartureHubId());
        HubBriefVm arrHub = hubMap.get(mission.getArrivalHubId());
        if (depHub == null || depHub.latitude() == null || depHub.longitude() == null
                || arrHub == null || arrHub.latitude() == null || arrHub.longitude() == null) {
            return new RoutePlanResult(List.copyOf(originalWaypoints), 0, hubMap, List.of());
        }

        double initialBatteryPct = referenceDrone != null && referenceDrone.currentBatteryPct() != null
                ? Math.max(0.0, Math.min(100.0, referenceDrone.currentBatteryPct()))
                : 100.0;
        double initialUsableWh = MissionLegUtils.usableBatteryWh(referenceDrone, initialBatteryPct);
        double rechargedUsableWh = MissionLegUtils.usableBatteryWh(referenceDrone, 100.0);

        double initialPayloadKg = mission.getPayloadWeightKg() != null
                ? Math.max(0.0, mission.getPayloadWeightKg())
                : 0.0;
        List<Waypoint> workingWaypoints = originalWaypoints.stream()
                .map(MissionRouteSplitter::copyWaypoint)
                .toList();

        Waypoint leadingDepWp = null;
        int startTaskIdx = 0;
        if (!workingWaypoints.isEmpty()) {
            Waypoint first = workingWaypoints.getFirst();
            boolean firstAtDepHub = first.getHubId() != null
                    && first.getHubId().trim().equals(depHub.id())
                    && (first.getStopoverType() == null
                            || first.getStopoverType() == StopoverType.NONE
                            || MissionLegUtils.isHubStopoverWaypoint(first));
            if (firstAtDepHub) {
                leadingDepWp = first;
                startTaskIdx = 1;
            }
        }

        Waypoint trailingArrWp = null;
        int endTaskIdx = workingWaypoints.size();
        if (endTaskIdx > startTaskIdx) {
            Waypoint last = workingWaypoints.get(endTaskIdx - 1);
            boolean lastAtArrHub = last.getHubId() != null
                    && last.getHubId().trim().equals(arrHub.id())
                    && (last.getStopoverType() == null || last.getStopoverType() == StopoverType.NONE);
            if (lastAtArrHub) {
                trailingArrWp = last;
                endTaskIdx--;
            }
        }

        List<Waypoint> tasks = workingWaypoints.subList(startTaskIdx, endTaskIdx);
        int taskCount = tasks.size();

        if (taskCount == 0 && depHub.id().equals(arrHub.id())) {
            List<Waypoint> trivial = new ArrayList<>(2);
            if (leadingDepWp != null) {
                trivial.add(leadingDepWp);
            }
            if (trailingArrWp != null) {
                trivial.add(trailingArrWp);
            }
            assignSequentialNumbers(trivial);
            return new RoutePlanResult(trivial, 0, hubMap, List.of());
        }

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
            Waypoint wp = tasks.get(j);
            boolean manualStop = MissionLegUtils.isHubStopoverWaypoint(wp);
            isManualStop[j] = manualStop;
            if (manualStop) {
                manualStopHubIds[j] = wp.getHubId().trim();
                manualStopResetsBattery[j] = wp.getStopoverType() != null && wp.getStopoverType().resetsBattery();
                double delta = wp.getPayloadDeltaKg() != null ? wp.getPayloadDeltaKg() : 0.0;
                payloadBefore[j + 1] = Math.max(0.0, payloadBefore[j] + delta);
            } else {
                payloadBefore[j + 1] = payloadBefore[j];
            }

            HubBriefVm stopHubMeta = manualStop ? hubMap.get(manualStopHubIds[j]) : null;
            double lat;
            double lon;
            if (wp.getLatitude() != null && wp.getLongitude() != null) {
                lat = wp.getLatitude();
                lon = wp.getLongitude();
            } else if (stopHubMeta != null && stopHubMeta.latitude() != null && stopHubMeta.longitude() != null) {
                lat = stopHubMeta.latitude();
                lon = stopHubMeta.longitude();
            } else {
                lat = prevLat;
                lon = prevLon;
            }
            taskLat[j] = lat;
            taskLon[j] = lon;
            taskHover[j] = MissionLegUtils.extractWaypointHoverSeconds(wp);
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
        double minPayloadKg = minPayloadFrom[0];

        double[] prefDist = new double[Math.max(1, taskCount)];
        for (int j = 1; j < taskCount; j++) {
            prefDist[j] = prefDist[j - 1]
                    + GeoUtils.haversine(taskLat[j - 1], taskLon[j - 1], taskLat[j], taskLon[j]);
        }

        double[] prefHover = new double[taskCount + 1];
        for (int j = 0; j < taskCount; j++) {
            prefHover[j + 1] = prefHover[j] + taskHover[j];
        }

        double maxSingleChargeRangeM = computeMaxSingleChargeRangeMeters(
                rechargedUsableWh, minPayloadKg, referenceDrone, safeWind);
        double padMeters = Math.max(maxSingleChargeRangeM * 2.0, MIN_BBOX_PAD_METERS);
        double midLatRad = Math.toRadians(0.5 * (minLat + maxLat));
        double latPadDeg = padMeters / 111_000.0;
        double lonPadDeg = padMeters / (111_000.0 * Math.max(0.1, Math.cos(midLatRad)));

        Map<String, HubBriefVm> activeNetworkById = new HashMap<>(networkHubs.size() * 2);
        for (HubBriefVm hub : networkHubs) {
            activeNetworkById.put(hub.id(), hub);
        }

        List<HubBriefVm> planningHubs = new ArrayList<>();
        Map<String, Integer> hubIndexById = new LinkedHashMap<>();

        int depIdx = registerPlanningHub(depHub, planningHubs, hubIndexById);
        int arrIdx = registerPlanningHub(arrHub, planningHubs, hubIndexById);

        int[] manualStopHubIdx = new int[taskCount];
        Arrays.fill(manualStopHubIdx, -1);
        for (int j = 0; j < taskCount; j++) {
            if (!isManualStop[j]) {
                continue;
            }
            String stopId = manualStopHubIds[j];
            HubBriefVm existing = hubMap.get(stopId);
            if (existing == null || existing.latitude() == null || existing.longitude() == null) {
                existing = new HubBriefVm(
                        stopId, stopId,
                        tasks.get(j).getName() != null ? tasks.get(j).getName() : stopId,
                        taskLat[j], taskLon[j], null, "active", null);
            }
            manualStopHubIdx[j] = registerPlanningHub(existing, planningHubs, hubIndexById);
        }

        for (HubBriefVm hub : networkHubs) {
            if (hubIndexById.containsKey(hub.id())) {
                continue;
            }
            double lat = hub.latitude();
            double lon = hub.longitude();
            if (lat >= minLat - latPadDeg && lat <= maxLat + latPadDeg
                    && lon >= minLon - lonPadDeg && lon <= maxLon + lonPadDeg) {
                registerPlanningHub(hub, planningHubs, hubIndexById);
            }
        }

        int hubCount = planningHubs.size();
        boolean[] allowAutoStop = new boolean[hubCount];
        double[] hubLat = new double[hubCount];
        double[] hubLon = new double[hubCount];
        for (int h = 0; h < hubCount; h++) {
            HubBriefVm hub = planningHubs.get(h);
            hubLat[h] = hub.latitude();
            hubLon[h] = hub.longitude();
            allowAutoStop[h] = activeNetworkById.containsKey(hub.id()) && hub.isActive();
        }

        double[][] hubDist = new double[hubCount][hubCount];
        for (int a = 0; a < hubCount; a++) {
            for (int b = a + 1; b < hubCount; b++) {
                double d = GeoUtils.haversine(hubLat[a], hubLon[a], hubLat[b], hubLon[b]);
                hubDist[a][b] = d;
                hubDist[b][a] = d;
            }
        }

        int[][] hubAdj = new int[hubCount][];
        int[] scratch = new int[hubCount];
        for (int a = 0; a < hubCount; a++) {
            int deg = 0;
            for (int b = 0; b < hubCount; b++) {
                if (b != a && (allowAutoStop[b] || b == arrIdx) && hubDist[a][b] <= maxSingleChargeRangeM) {
                    scratch[deg++] = b;
                }
            }
            hubAdj[a] = Arrays.copyOf(scratch, deg);
        }

        double[][] hubToWpDist = new double[hubCount][taskCount];
        for (int h = 0; h < hubCount; h++) {
            for (int j = 0; j < taskCount; j++) {
                hubToWpDist[h][j] = GeoUtils.haversine(hubLat[h], hubLon[h], taskLat[j], taskLon[j]);
            }
        }

        int[][] wpReachableHubs = new int[taskCount][];
        for (int j = 0; j < taskCount; j++) {
            int deg = 0;
            for (int h = 0; h < hubCount; h++) {
                if (allowAutoStop[h] && hubToWpDist[h][j] <= maxSingleChargeRangeM) {
                    scratch[deg++] = h;
                }
            }
            wpReachableHubs[j] = Arrays.copyOf(scratch, deg);
        }

        int numBatteryStates = (initialUsableWh + 1e-6 < rechargedUsableWh) ? 2 : 1;
        int startBatteryState = numBatteryStates - 1;
        int totalStates = (taskCount + 1) * hubCount * numBatteryStates;

        double[] gScore = new double[totalStates];
        Arrays.fill(gScore, Double.POSITIVE_INFINITY);
        int[] prevState = new int[totalStates];
        Arrays.fill(prevState, -1);
        boolean[] prevInsertedAutoHub = new boolean[totalStates];
        int[] prevUpgradeTaskIdx = new int[totalStates];
        Arrays.fill(prevUpgradeTaskIdx, -1);
        boolean[] prevWasBridge = new boolean[totalStates];

        double stopPenalty = Math.max(15.0, rechargedUsableWh * 0.25);
        double upgradePenalty = stopPenalty * 0.5;

        int startStateId = encodeState(0, depIdx, startBatteryState, hubCount, numBatteryStates);
        gScore[startStateId] = 0.0;

        record SearchNode(int stateId, double fScore, double gValue) {
        }

        PriorityQueue<SearchNode> open = new PriorityQueue<>(Comparator.comparingDouble(SearchNode::fScore));
        open.add(new SearchNode(
                startStateId,
                computeHeuristic(0, depIdx, taskCount, arrIdx, hubDist, hubToWpDist,
                        prefDist, prefHover, minPayloadFrom, referenceDrone, safeWind),
                0.0));

        int goalStateId = -1;
        while (!open.isEmpty()) {
            SearchNode cur = open.poll();
            int curId = cur.stateId();
            if (cur.gValue() > gScore[curId] + 1e-9) {
                continue;
            }

            int b = curId % numBatteryStates;
            int kh = curId / numBatteryStates;
            int h = kh % hubCount;
            int k = kh / hubCount;

            if (k == taskCount && h == arrIdx) {
                goalStateId = curId;
                break;
            }

            double curG = gScore[curId];
            double budgetWh = (b == 1) ? initialUsableWh : rechargedUsableWh;

            for (int nextH : hubAdj[h]) {
                boolean isFinalArrival = (k == taskCount && nextH == arrIdx);
                if (!isFinalArrival && !allowAutoStop[nextH]) {
                    continue;
                }
                double edgeWh = MissionLegUtils.estimateEnergyWh(
                        hubDist[h][nextH],
                        TAKEOFF_LANDING_OVERHEAD_SEC,
                        payloadBefore[k],
                        referenceDrone,
                        safeWind);
                if (edgeWh <= budgetWh) {
                    double nextG = curG + edgeWh + (isFinalArrival ? 0.0 : stopPenalty);
                    int nextId = encodeState(k, nextH, 0, hubCount, numBatteryStates);
                    if (nextG + 1e-9 < gScore[nextId]) {
                        gScore[nextId] = nextG;
                        prevState[nextId] = curId;
                        prevInsertedAutoHub[nextId] = !isFinalArrival;
                        prevUpgradeTaskIdx[nextId] = -1;
                        prevWasBridge[nextId] = true;
                        double hVal = computeHeuristic(k, nextH, taskCount, arrIdx, hubDist, hubToWpDist,
                                prefDist, prefHover, minPayloadFrom, referenceDrone, safeWind);
                        open.add(new SearchNode(nextId, nextG + hVal, nextG));
                    }
                }
            }

            double accumulatedWh = 0.0;
            int subStartIdx = k;
            int subStartHub = h;
            double subHover = 0.0;
            double subPayload = payloadBefore[k];

            for (int m = k + 1; m <= taskCount; m++) {
                int j = m - 1;
                subHover += taskHover[j];

                if (isManualStop[j]) {
                    int stopHub = manualStopHubIdx[j];
                    double subLegDist;
                    if (subStartIdx == j) {
                        subLegDist = (subStartHub == stopHub) ? 0.0 : hubDist[subStartHub][stopHub];
                    } else {
                        double toPrevCoord = hubToWpDist[subStartHub][subStartIdx]
                                + (prefDist[j - 1] - prefDist[subStartIdx]);
                        double prevToStop = Math.max(
                                hubToWpDist[stopHub][j - 1],
                                GeoUtils.haversine(taskLat[j - 1], taskLon[j - 1], taskLat[j], taskLon[j])
                                        + GeoUtils.haversine(taskLat[j], taskLon[j], hubLat[stopHub], hubLon[stopHub]));
                        subLegDist = toPrevCoord + prevToStop;
                    }
                    double overhead = (subStartIdx == j && subStartHub == stopHub) ? 0.0 : TAKEOFF_LANDING_OVERHEAD_SEC;
                    double subLegWh = MissionLegUtils.estimateEnergyWh(
                            subLegDist, subHover + overhead, subPayload, referenceDrone, safeWind);
                    double totalCycleWh = accumulatedWh + subLegWh;
                    if (totalCycleWh > budgetWh) {
                        break;
                    }

                    if (manualStopResetsBattery[j]) {
                        int nextId = encodeState(m, stopHub, 0, hubCount, numBatteryStates);
                        double nextG = curG + totalCycleWh;
                        if (nextG + 1e-9 < gScore[nextId]) {
                            gScore[nextId] = nextG;
                            prevState[nextId] = curId;
                            prevInsertedAutoHub[nextId] = false;
                            prevUpgradeTaskIdx[nextId] = -1;
                            prevWasBridge[nextId] = false;
                            double hVal = computeHeuristic(m, stopHub, taskCount, arrIdx, hubDist, hubToWpDist,
                                    prefDist, prefHover, minPayloadFrom, referenceDrone, safeWind);
                            open.add(new SearchNode(nextId, nextG + hVal, nextG));
                        }
                        break;
                    }

                    boolean isFinishAtArr = (m == taskCount && stopHub == arrIdx);
                    int upgradeStateId = encodeState(m, stopHub, 0, hubCount, numBatteryStates);
                    double upgradeG = curG + totalCycleWh + (isFinishAtArr ? 0.0 : upgradePenalty);
                    if (upgradeG + 1e-9 < gScore[upgradeStateId]) {
                        gScore[upgradeStateId] = upgradeG;
                        prevState[upgradeStateId] = curId;
                        prevInsertedAutoHub[upgradeStateId] = false;
                        prevUpgradeTaskIdx[upgradeStateId] = isFinishAtArr ? -1 : j;
                        prevWasBridge[upgradeStateId] = false;
                        double hVal = computeHeuristic(m, stopHub, taskCount, arrIdx, hubDist, hubToWpDist,
                                prefDist, prefHover, minPayloadFrom, referenceDrone, safeWind);
                        open.add(new SearchNode(upgradeStateId, upgradeG + hVal, upgradeG));
                    }

                    accumulatedWh = totalCycleWh;
                    subStartIdx = m;
                    subStartHub = stopHub;
                    subHover = 0.0;
                    subPayload = payloadBefore[m];

                    if (m == taskCount && stopHub != arrIdx) {
                        double tailWh = MissionLegUtils.estimateEnergyWh(
                                hubDist[stopHub][arrIdx], TAKEOFF_LANDING_OVERHEAD_SEC, subPayload, referenceDrone, safeWind);
                        if (accumulatedWh + tailWh <= budgetWh) {
                            int arrStateId = encodeState(taskCount, arrIdx, 0, hubCount, numBatteryStates);
                            double arrG = curG + accumulatedWh + tailWh;
                            if (arrG + 1e-9 < gScore[arrStateId]) {
                                gScore[arrStateId] = arrG;
                                prevState[arrStateId] = curId;
                                prevInsertedAutoHub[arrStateId] = false;
                                prevUpgradeTaskIdx[arrStateId] = -1;
                                prevWasBridge[arrStateId] = false;
                                open.add(new SearchNode(arrStateId, arrG, arrG));
                            }
                        }
                    }
                    continue;
                }

                double distToJ = hubToWpDist[subStartHub][subStartIdx] + (prefDist[j] - prefDist[subStartIdx]);
                double minWhToJ = accumulatedWh + MissionLegUtils.estimateEnergyWh(
                        distToJ, subHover + TAKEOFF_LANDING_OVERHEAD_SEC, subPayload, referenceDrone, safeWind);
                if (minWhToJ > budgetWh) {
                    break;
                }

                if (m == taskCount) {
                    double arrLegDist = distToJ + hubToWpDist[arrIdx][j];
                    double arrLegWh = accumulatedWh + MissionLegUtils.estimateEnergyWh(
                            arrLegDist, subHover + TAKEOFF_LANDING_OVERHEAD_SEC, subPayload, referenceDrone, safeWind);
                    if (arrLegWh <= budgetWh) {
                        int arrStateId = encodeState(taskCount, arrIdx, 0, hubCount, numBatteryStates);
                        double arrG = curG + arrLegWh;
                        if (arrG + 1e-9 < gScore[arrStateId]) {
                            gScore[arrStateId] = arrG;
                            prevState[arrStateId] = curId;
                            prevInsertedAutoHub[arrStateId] = false;
                            prevUpgradeTaskIdx[arrStateId] = -1;
                            prevWasBridge[arrStateId] = false;
                            open.add(new SearchNode(arrStateId, arrG, arrG));
                        }
                    }
                }

                for (int nextH : wpReachableHubs[j]) {
                    if (m == taskCount && nextH == arrIdx) {
                        continue;
                    }
                    double legDist = distToJ + hubToWpDist[nextH][j];
                    double legWh = accumulatedWh + MissionLegUtils.estimateEnergyWh(
                            legDist, subHover + TAKEOFF_LANDING_OVERHEAD_SEC, subPayload, referenceDrone, safeWind);
                    if (legWh <= budgetWh) {
                        int nextId = encodeState(m, nextH, 0, hubCount, numBatteryStates);
                        double nextG = curG + legWh + stopPenalty;
                        if (nextG + 1e-9 < gScore[nextId]) {
                            gScore[nextId] = nextG;
                            prevState[nextId] = curId;
                            prevInsertedAutoHub[nextId] = true;
                            prevUpgradeTaskIdx[nextId] = -1;
                            prevWasBridge[nextId] = false;
                            double hVal = computeHeuristic(m, nextH, taskCount, arrIdx, hubDist, hubToWpDist,
                                    prefDist, prefHover, minPayloadFrom, referenceDrone, safeWind);
                            open.add(new SearchNode(nextId, nextG + hVal, nextG));
                        }
                    }
                }
            }
        }

        if (goalStateId == -1) {
            throw new BadRequestException(
                    MessageCode.MISSION_SEGMENT_EXCEEDS_HUB_NETWORK_RANGE,
                    "segment", "No feasible multi-leg route within active hub network range");
        }

        List<Integer> statePath = new ArrayList<>();
        for (int trace = goalStateId; trace != -1; trace = prevState[trace]) {
            statePath.add(trace);
        }
        Collections.reverse(statePath);

        List<Waypoint> output = new ArrayList<>(workingWaypoints.size() + statePath.size());
        List<String> notes = new ArrayList<>();
        int insertedHubCount = 0;

        if (leadingDepWp != null) {
            output.add(leadingDepWp);
        }

        for (int step = 1; step < statePath.size(); step++) {
            int fromId = statePath.get(step - 1);
            int toId = statePath.get(step);
            int fromK = (fromId / numBatteryStates) / hubCount;
            int toKH = toId / numBatteryStates;
            int toH = toKH % hubCount;
            int toK = toKH / hubCount;
            int upgradeIdx = prevUpgradeTaskIdx[toId];
            HubBriefVm targetHub = planningHubs.get(toH);

            for (int idx = fromK; idx < toK; idx++) {
                Waypoint wp = tasks.get(idx);
                if (idx == upgradeIdx) {
                    wp.setStopoverType(stopoverType);
                    wp.setGroundTimeMinutes(stopoverType.getDefaultGroundTimeMinutes());
                    notes.add("Upgraded stopover at hub " + targetHub.name() + " to " + stopoverType.getValue()
                            + " to satisfy cumulative multi-leg battery budget");
                }
                output.add(wp);
            }

            if (prevInsertedAutoHub[toId]) {
                output.add(createAutoHubWaypoint(mission, targetHub, stopoverType));
                hubMap.put(targetHub.id(), targetHub);
                insertedHubCount++;
                if (prevWasBridge[toId]) {
                    notes.add("Bridged long-haul segment via hub " + targetHub.name() + " (" + stopoverType.getValue() + ")");
                } else if (toK < taskCount) {
                    Waypoint nextWp = tasks.get(toK);
                    notes.add("Inserted " + stopoverType.getValue() + " stopover at hub " + targetHub.name()
                            + " before waypoint '" + (nextWp.getName() != null ? nextWp.getName() : "#" + (toK + 1)) + "'");
                } else {
                    notes.add("Inserted " + stopoverType.getValue() + " stopover at hub " + targetHub.name()
                            + " before arrival hub " + arrHub.name());
                }
            }
        }

        if (trailingArrWp != null) {
            output.add(trailingArrWp);
        }

        assignSequentialNumbers(output);
        return new RoutePlanResult(output, insertedHubCount, hubMap, notes);
    }

    public static List<HubBriefVm> findHubChainDijkstra(
            String startHubId,
            double startLat,
            double startLon,
            String targetHubId,
            double targetLat,
            double targetLon,
            double requiredReserveAfterTargetWh,
            double payloadKg,
            double usableWh,
            DroneBriefVm drone,
            double windFactor,
            List<HubBriefVm> networkHubs
    ) {
        if (networkHubs == null || networkHubs.isEmpty() || usableWh <= 0.0) {
            return List.of();
        }

        double safeWind = Math.max(1.0, windFactor);
        double maxRangeM = computeMaxSingleChargeRangeMeters(usableWh, payloadKg, drone, safeWind);
        double padMeters = Math.max(maxRangeM * 2.0, MIN_BBOX_PAD_METERS);
        double minLat = Math.min(startLat, targetLat);
        double maxLat = Math.max(startLat, targetLat);
        double minLon = Math.min(startLon, targetLon);
        double maxLon = Math.max(startLon, targetLon);
        double latPad = padMeters / 111_000.0;
        double lonPad = padMeters / (111_000.0 * Math.max(0.1, Math.cos(Math.toRadians(0.5 * (minLat + maxLat)))));

        List<HubBriefVm> candidates = new ArrayList<>();
        for (HubBriefVm hub : networkHubs) {
            if (hub == null || hub.id() == null || hub.latitude() == null || hub.longitude() == null || !hub.isActive()) {
                continue;
            }
            if (hub.id().equals(startHubId) || hub.id().equals(targetHubId)) {
                continue;
            }
            double lat = hub.latitude();
            double lon = hub.longitude();
            if (lat < minLat - latPad || lat > maxLat + latPad || lon < minLon - lonPad || lon > maxLon + lonPad) {
                continue;
            }
            candidates.add(hub);
        }

        int n = candidates.size();
        int targetIdx = n + 1;
        double[] dist = new double[n + 2];
        int[] prev = new int[n + 2];
        Arrays.fill(dist, Double.POSITIVE_INFINITY);
        Arrays.fill(prev, -1);
        dist[0] = 0.0;

        record QueueNode(int idx, double fCost, double gCost) {
        }

        PriorityQueue<QueueNode> pq = new PriorityQueue<>(Comparator.comparingDouble(QueueNode::fCost));
        pq.add(new QueueNode(0, 0.0, 0.0));

        while (!pq.isEmpty()) {
            QueueNode cur = pq.poll();
            if (cur.gCost() > dist[cur.idx()] + 1e-9) {
                continue;
            }
            if (cur.idx() == targetIdx) {
                break;
            }

            double curLat = cur.idx() == 0 ? startLat : candidates.get(cur.idx() - 1).latitude();
            double curLon = cur.idx() == 0 ? startLon : candidates.get(cur.idx() - 1).longitude();

            if (cur.idx() > 0) {
                double targetDistM = GeoUtils.haversine(curLat, curLon, targetLat, targetLon);
                if (targetDistM <= maxRangeM) {
                    double edgeWh = MissionLegUtils.estimateEnergyWh(
                            targetDistM, TAKEOFF_LANDING_OVERHEAD_SEC, payloadKg, drone, safeWind);
                    if (edgeWh + requiredReserveAfterTargetWh <= usableWh) {
                        double nextCost = cur.gCost() + edgeWh;
                        if (nextCost + 1e-9 < dist[targetIdx]) {
                            dist[targetIdx] = nextCost;
                            prev[targetIdx] = cur.idx();
                            pq.add(new QueueNode(targetIdx, nextCost, nextCost));
                        }
                    }
                }
            }

            for (int j = 0; j < n; j++) {
                int nextIdx = j + 1;
                if (nextIdx == cur.idx()) {
                    continue;
                }
                HubBriefVm nextHub = candidates.get(j);
                double hopDistM = GeoUtils.haversine(curLat, curLon, nextHub.latitude(), nextHub.longitude());
                if (hopDistM > maxRangeM) {
                    continue;
                }
                double edgeWh = MissionLegUtils.estimateEnergyWh(
                        hopDistM, TAKEOFF_LANDING_OVERHEAD_SEC, payloadKg, drone, safeWind);
                if (edgeWh <= usableWh) {
                    double nextCost = cur.gCost() + edgeWh + HOP_OVERHEAD_WH;
                    if (nextCost + 1e-9 < dist[nextIdx]) {
                        dist[nextIdx] = nextCost;
                        prev[nextIdx] = cur.idx();
                        double remDistM = GeoUtils.haversine(nextHub.latitude(), nextHub.longitude(), targetLat, targetLon);
                        double hVal = estimateAdmissibleMinEnergyWh(remDistM, 0.0, payloadKg, drone, safeWind);
                        pq.add(new QueueNode(nextIdx, nextCost + hVal, nextCost));
                    }
                }
            }
        }

        if (prev[targetIdx] == -1) {
            return List.of();
        }

        List<HubBriefVm> ordered = new ArrayList<>();
        for (int trace = prev[targetIdx]; trace > 0; trace = prev[trace]) {
            ordered.add(candidates.get(trace - 1));
        }
        Collections.reverse(ordered);
        return ordered;
    }

    private static int encodeState(int k, int h, int b, int hubCount, int numBatteryStates) {
        return ((k * hubCount + h) * numBatteryStates) + b;
    }

    private static int registerPlanningHub(
            HubBriefVm hub,
            List<HubBriefVm> planningHubs,
            Map<String, Integer> hubIndexById
    ) {
        Integer existing = hubIndexById.get(hub.id());
        if (existing != null) {
            return existing;
        }
        int idx = planningHubs.size();
        planningHubs.add(hub);
        hubIndexById.put(hub.id(), idx);
        return idx;
    }

    private static double computeHeuristic(
            int k,
            int h,
            int taskCount,
            int arrIdx,
            double[][] hubDist,
            double[][] hubToWpDist,
            double[] prefDist,
            double[] prefHover,
            double[] minPayloadFrom,
            DroneBriefVm drone,
            double safeWind
    ) {
        if (k == taskCount) {
            if (h == arrIdx) {
                return 0.0;
            }
            return estimateAdmissibleMinEnergyWh(hubDist[h][arrIdx], 0.0, minPayloadFrom[taskCount], drone, safeWind);
        }
        double minRemDist = hubToWpDist[h][k]
                + (prefDist[taskCount - 1] - prefDist[k])
                + hubToWpDist[arrIdx][taskCount - 1];
        double minRemHover = prefHover[taskCount] - prefHover[k];
        return estimateAdmissibleMinEnergyWh(minRemDist, minRemHover, minPayloadFrom[k], drone, safeWind);
    }

    private static double computeMaxSingleChargeRangeMeters(
            double usableWh,
            double payloadKg,
            DroneBriefVm drone,
            double windFactor
    ) {
        if (usableWh <= 0.0) {
            return 0.0;
        }
        double cruisePowerW = drone != null && drone.cruisePowerW() != null && drone.cruisePowerW() > 0
                ? drone.cruisePowerW() : MissionLegUtils.DEFAULT_CRUISE_POWER_W;
        double hoverPowerW = drone != null && drone.hoverPowerW() != null && drone.hoverPowerW() > 0
                ? drone.hoverPowerW() : MissionLegUtils.DEFAULT_HOVER_POWER_W;
        double cruiseSpeedMs = drone != null && drone.cruiseSpeedMs() != null && drone.cruiseSpeedMs() > 0
                ? drone.cruiseSpeedMs() : MissionLegUtils.DEFAULT_CRUISE_SPEED_MS;
        double maxPayloadKg = drone != null && drone.maxPayload() != null && drone.maxPayload() > 0
                ? drone.maxPayload() : MissionLegUtils.DEFAULT_MAX_PAYLOAD_KG;

        double safePayload = Math.max(0.0, payloadKg);
        double safeWind = Math.max(1.0, windFactor);
        double payloadFactor = 1.0 + MissionLegUtils.K_PAYLOAD * (safePayload / maxPayloadKg);
        double climbMul = 1.0 + MissionLegUtils.CLIMB_SURCHARGE;
        double overheadWh = hoverPowerW * (TAKEOFF_LANDING_OVERHEAD_SEC / 3600.0)
                * payloadFactor * Math.sqrt(safeWind) * climbMul;
        double availCruiseWh = Math.max(0.0, usableWh - overheadWh + 0.1);
        double whPerMeter = (cruisePowerW / (cruiseSpeedMs * 3600.0)) * payloadFactor * safeWind * climbMul;
        return whPerMeter > 0.0 ? (availCruiseWh / whPerMeter) * 1.02 + 100.0 : 0.0;
    }

    private static double estimateAdmissibleMinEnergyWh(
            double distanceMeters,
            double hoverSeconds,
            double minPayloadKg,
            DroneBriefVm drone,
            double windFactor
    ) {
        double cruisePowerW = drone != null && drone.cruisePowerW() != null && drone.cruisePowerW() > 0
                ? drone.cruisePowerW() : MissionLegUtils.DEFAULT_CRUISE_POWER_W;
        double hoverPowerW = drone != null && drone.hoverPowerW() != null && drone.hoverPowerW() > 0
                ? drone.hoverPowerW() : MissionLegUtils.DEFAULT_HOVER_POWER_W;
        double cruiseSpeedMs = drone != null && drone.cruiseSpeedMs() != null && drone.cruiseSpeedMs() > 0
                ? drone.cruiseSpeedMs() : MissionLegUtils.DEFAULT_CRUISE_SPEED_MS;
        double maxPayloadKg = drone != null && drone.maxPayload() != null && drone.maxPayload() > 0
                ? drone.maxPayload() : MissionLegUtils.DEFAULT_MAX_PAYLOAD_KG;

        double payloadFactor = 1.0 + MissionLegUtils.K_PAYLOAD * (Math.max(0.0, minPayloadKg) / maxPayloadKg);
        double safeWind = Math.max(1.0, windFactor);
        double cruiseWh = cruisePowerW * ((Math.max(0.0, distanceMeters) / cruiseSpeedMs) / 3600.0)
                * payloadFactor * safeWind;
        double hoverWh = hoverPowerW * (Math.max(0.0, hoverSeconds) / 3600.0)
                * payloadFactor * Math.sqrt(safeWind);
        double raw = (cruiseWh + hoverWh) * (1.0 + MissionLegUtils.CLIMB_SURCHARGE);
        return Math.max(0.0, raw - 0.1);
    }

    private static void assignSequentialNumbers(List<Waypoint> waypoints) {
        int seq = 1;
        for (Waypoint wp : waypoints) {
            wp.setSequence(seq++);
        }
    }

    private static List<HubBriefVm> collectActiveNetworkHubs(
            List<HubBriefVm> activeHubs,
            Map<String, HubBriefVm> existingHubMap
    ) {
        Map<String, HubBriefVm> merged = new LinkedHashMap<>();
        if (activeHubs != null) {
            for (HubBriefVm hub : activeHubs) {
                if (hub != null && hub.id() != null && hub.latitude() != null && hub.longitude() != null && hub.isActive()) {
                    merged.put(hub.id(), hub);
                }
            }
        }
        if (existingHubMap != null) {
            for (HubBriefVm hub : existingHubMap.values()) {
                if (hub != null && hub.id() != null && hub.latitude() != null && hub.longitude() != null && hub.isActive()) {
                    merged.putIfAbsent(hub.id(), hub);
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    private static Waypoint createAutoHubWaypoint(Mission mission, HubBriefVm hub, StopoverType stopoverType) {
        Waypoint wp = new Waypoint();
        wp.setMission(mission);
        wp.setWaypointType(WaypointType.HUB);
        wp.setHubId(hub.id());
        wp.setName("Hub Stopover: " + (hub.name() != null ? hub.name() : hub.code()));
        wp.setLatitude(hub.latitude());
        wp.setLongitude(hub.longitude());
        wp.setAltitude(0.0);
        wp.setStopoverType(stopoverType);
        wp.setGroundTimeMinutes(stopoverType.getDefaultGroundTimeMinutes());
        wp.setPayloadDeltaKg(0.0);
        wp.setHoverDurationSec(0);
        wp.setWaitForConfirmation(false);
        return wp;
    }

    private static Waypoint copyWaypoint(Waypoint src) {
        Waypoint copy = new Waypoint();
        copy.setId(src.getId());
        copy.setMission(src.getMission());
        copy.setSequence(src.getSequence());
        copy.setName(src.getName());
        copy.setWaypointType(src.getWaypointType() != null ? src.getWaypointType()
                : (src.getHubId() != null && !src.getHubId().isBlank() ? WaypointType.HUB : WaypointType.COORDINATE));
        copy.setLatitude(src.getLatitude());
        copy.setLongitude(src.getLongitude());
        copy.setAltitude(src.getAltitude());
        copy.setSpeedToWaypoint(src.getSpeedToWaypoint());
        copy.setHeadingAtWaypoint(src.getHeadingAtWaypoint());
        copy.setTurnRadius(src.getTurnRadius());
        copy.setWaitForConfirmation(src.getWaitForConfirmation());
        copy.setHubId(src.getHubId());
        copy.setStopoverType(src.getStopoverType());
        copy.setGroundTimeMinutes(src.getGroundTimeMinutes());
        copy.setPayloadDeltaKg(src.getPayloadDeltaKg());
        copy.setHoverDurationSec(src.getHoverDurationSec());
        copy.setActions(src.getActions() != null ? new HashMap<>(src.getActions()) : null);
        copy.setConditions(src.getConditions() != null ? new HashMap<>(src.getConditions()) : null);
        return copy;
    }
}
