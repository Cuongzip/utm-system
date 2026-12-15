package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

public class HubGraphBridge {

    private static final double HOP_OVERHEAD_WH = 5.0;
    private static final double MIN_BBOX_PAD_METERS = 50_000.0;

    private final MissionEnergyCalculator energyCalculator;

    public HubGraphBridge(MissionEnergyCalculator energyCalculator) {
        this.energyCalculator = energyCalculator;
    }

    public List<MissionHubNode> findHubChainDijkstra(
            String startHubId,
            double startLat,
            double startLon,
            String targetHubId,
            double targetLat,
            double targetLon,
            double requiredReserveAfterTargetWh,
            double payloadKg,
            double usableWh,
            DroneEnergyProfile drone,
            double windFactor,
            List<MissionHubNode> networkHubs) {
        if (networkHubs == null || networkHubs.isEmpty() || usableWh <= 0.0) {
            return List.of();
        }

        double safeWind = Math.max(1.0, windFactor);
        double maxRangeM = energyCalculator.computeMaxSingleChargeRangeMeters(usableWh, payloadKg, drone, safeWind);
        double padMeters = Math.max(maxRangeM * 2.0, MIN_BBOX_PAD_METERS);
        double minLat = Math.min(startLat, targetLat);
        double maxLat = Math.max(startLat, targetLat);
        double minLon = Math.min(startLon, targetLon);
        double maxLon = Math.max(startLon, targetLon);
        double latPad = padMeters / 111_000.0;
        double lonPad = padMeters / (111_000.0 * Math.max(0.1, Math.cos(Math.toRadians(0.5 * (minLat + maxLat)))));

        List<MissionHubNode> candidates = new ArrayList<>();
        for (MissionHubNode hub : networkHubs) {
            if (hub == null || hub.id() == null || hub.latitude() == null || hub.longitude() == null
                    || !hub.isActive()) {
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
                double targetDistM = GeoMath.haversineMeters(curLat, curLon, targetLat, targetLon);
                if (targetDistM <= maxRangeM) {
                    double edgeWh = energyCalculator.estimateEnergyWh(
                            targetDistM, MissionEnergyCalculator.TAKEOFF_LANDING_OVERHEAD_SEC, payloadKg, drone, safeWind);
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
                MissionHubNode nextHub = candidates.get(j);
                double hopDistM = GeoMath.haversineMeters(curLat, curLon, nextHub.latitude(), nextHub.longitude());
                if (hopDistM > maxRangeM) {
                    continue;
                }
                double edgeWh = energyCalculator.estimateEnergyWh(
                        hopDistM, MissionEnergyCalculator.TAKEOFF_LANDING_OVERHEAD_SEC, payloadKg, drone, safeWind);
                if (edgeWh <= usableWh) {
                    double nextCost = cur.gCost() + edgeWh + HOP_OVERHEAD_WH;
                    if (nextCost + 1e-9 < dist[nextIdx]) {
                        dist[nextIdx] = nextCost;
                        prev[nextIdx] = cur.idx();
                        double remDistM = GeoMath.haversineMeters(
                                nextHub.latitude(), nextHub.longitude(), targetLat, targetLon);
                        double hVal = energyCalculator.estimateAdmissibleMinEnergyWh(
                                remDistM, 0.0, payloadKg, drone, safeWind);
                        pq.add(new QueueNode(nextIdx, nextCost + hVal, nextCost));
                    }
                }
            }
        }

        if (prev[targetIdx] == -1) {
            return List.of();
        }

        List<MissionHubNode> ordered = new ArrayList<>();
        for (int trace = prev[targetIdx]; trace > 0; trace = prev[trace]) {
            ordered.add(candidates.get(trace - 1));
        }
        Collections.reverse(ordered);
        return ordered;
    }

    public List<MissionHubNode> findRecommendedChargingHubs(
            MissionHubNode depHub,
            MissionHubNode arrHub,
            double payloadKg,
            double usableWh,
            List<MissionHubNode> activeHubs) {
        if (depHub == null || arrHub == null || depHub.latitude() == null || depHub.longitude() == null
                || arrHub.latitude() == null || arrHub.longitude() == null || activeHubs == null
                || activeHubs.isEmpty()) {
            return List.of();
        }

        record CandidateHub(MissionHubNode hub, double totalDetourMeters) {
        }

        List<CandidateHub> candidates = new ArrayList<>();
        for (MissionHubNode mid : activeHubs) {
            if (mid == null || mid.id() == null || mid.latitude() == null || mid.longitude() == null
                    || !mid.isActive()) {
                continue;
            }
            if (mid.id().equals(depHub.id()) || mid.id().equals(arrHub.id())) {
                continue;
            }
            double dist1 = GeoMath.haversineMeters(depHub.latitude(), depHub.longitude(), mid.latitude(), mid.longitude());
            double dist2 = GeoMath.haversineMeters(mid.latitude(), mid.longitude(), arrHub.latitude(), arrHub.longitude());
            double wh1 = energyCalculator.estimateEnergyWh(dist1, 30.0, payloadKg, null);
            double wh2 = energyCalculator.estimateEnergyWh(dist2, 30.0, payloadKg, null);
            if (wh1 <= usableWh && wh2 <= usableWh) {
                candidates.add(new CandidateHub(mid, dist1 + dist2));
            }
        }

        return candidates.stream()
                .sorted(Comparator.comparingDouble(CandidateHub::totalDetourMeters))
                .limit(3)
                .map(CandidateHub::hub)
                .toList();
    }

    public List<MissionHubNode> collectActiveNetworkHubs(
            List<MissionHubNode> activeHubs,
            Map<String, MissionHubNode> existingHubMap) {
        Map<String, MissionHubNode> merged = new LinkedHashMap<>();
        if (activeHubs != null) {
            for (MissionHubNode hub : activeHubs) {
                if (hub != null && hub.id() != null && hub.latitude() != null && hub.longitude() != null
                        && hub.isActive()) {
                    merged.put(hub.id(), hub);
                }
            }
        }
        if (existingHubMap != null) {
            for (MissionHubNode hub : existingHubMap.values()) {
                if (hub != null && hub.id() != null && hub.latitude() != null && hub.longitude() != null
                        && hub.isActive()) {
                    merged.putIfAbsent(hub.id(), hub);
                }
            }
        }
        return new ArrayList<>(merged.values());
    }

    public double computeHeuristic(
            int k,
            int h,
            int taskCount,
            int arrIdx,
            double[][] hubDist,
            double[][] hubToWpDist,
            double[] prefDist,
            double[] prefHover,
            double[] minPayloadFrom,
            DroneEnergyProfile drone,
            double safeWind) {
        if (k == taskCount) {
            if (h == arrIdx) {
                return 0.0;
            }
            return energyCalculator.estimateAdmissibleMinEnergyWh(
                    hubDist[h][arrIdx], 0.0, minPayloadFrom[taskCount], drone, safeWind);
        }
        double minRemDist = hubToWpDist[h][k]
                + (prefDist[taskCount - 1] - prefDist[k])
                + hubToWpDist[arrIdx][taskCount - 1];
        double minRemHover = prefHover[taskCount] - prefHover[k];
        return energyCalculator.estimateAdmissibleMinEnergyWh(
                minRemDist, minRemHover, minPayloadFrom[k], drone, safeWind);
    }
}
