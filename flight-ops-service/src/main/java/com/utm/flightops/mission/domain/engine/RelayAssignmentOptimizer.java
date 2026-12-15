package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionLegDomain;

import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

public class RelayAssignmentOptimizer {

    private static final long MCMF_LEG_COVER_BONUS = 1_000_000L;
    private static final long MCMF_CHAIN_COST = 500L;
    private static final int MCMF_MAX_BRANCH_NODES = 64;

    private final MissionEnergyCalculator energyCalculator;

    public RelayAssignmentOptimizer(MissionEnergyCalculator energyCalculator) {
        this.energyCalculator = energyCalculator;
    }

    private static final class McmfEdge {
        final int to;
        final int rev;
        int cap;
        final long cost;

        McmfEdge(int to, int rev, int cap, long cost) {
            this.to = to;
            this.rev = rev;
            this.cap = cap;
            this.cost = cost;
        }
    }

    private record McmfSolution(long totalCost, int coveredLegs, int[] droneByLeg, List<List<Integer>> chainsByDrone) {
    }

    private record ChainConflict(int droneIdx, int startLeg, int prevLeg, int badLeg) {
    }

    public int[] solveRelayMcmfWithValidation(
            List<MissionLegDomain> legs,
            Map<Integer, String> explicit,
            List<String> droneIds,
            Map<String, DroneEnergyProfile> droneCatalog,
            Map<String, Double> fallbackMaxPayload,
            Set<String> normalizedReqCaps,
            List<Map<Integer, Long>> directScoresByLeg,
            ZonedDateTime[] legDepTimes,
            ZonedDateTime[] legReadyAfter) {
        int legCount = legs.size();
        int droneCount = droneIds.size();
        if (legCount == 0 || droneCount == 0) {
            return null;
        }

        boolean[][] baseChainAllowed = new boolean[legCount][legCount];
        for (int i = 0; i < legCount; i++) {
            String arrHub = legs.get(i).arrivalHubId();
            if (arrHub == null || arrHub.isBlank()) {
                continue;
            }
            for (int j = i + 1; j < legCount; j++) {
                if (arrHub.equals(legs.get(j).departureHubId()) && !legReadyAfter[i].isAfter(legDepTimes[j])) {
                    baseChainAllowed[i][j] = true;
                }
            }
        }

        record BranchState(Set<Long> forbiddenDirect, Set<Long> forbiddenChain, McmfSolution solution) {
        }

        McmfSolution root = runRelayMcmf(legCount, droneCount, directScoresByLeg, baseChainAllowed, Set.of(), Set.of());
        if (root.coveredLegs() < legCount) {
            return null;
        }

        PriorityQueue<BranchState> queue = new PriorityQueue<>(Comparator.comparingLong(b -> b.solution().totalCost()));
        queue.add(new BranchState(Set.of(), Set.of(), root));
        int explored = 0;

        while (!queue.isEmpty() && explored < MCMF_MAX_BRANCH_NODES) {
            BranchState cur = queue.poll();
            explored++;
            ChainConflict conflict = findFirstChainConflict(
                    cur.solution(), legs, explicit, droneIds, droneCatalog, fallbackMaxPayload, normalizedReqCaps);
            if (conflict == null) {
                return cur.solution().droneByLeg();
            }

            long directKey = (((long) conflict.droneIdx()) << 32) | (conflict.startLeg() & 0xffffffffL);
            if (!cur.forbiddenDirect().contains(directKey)) {
                Set<Long> nextDirect = new HashSet<>(cur.forbiddenDirect());
                nextDirect.add(directKey);
                McmfSolution sol = runRelayMcmf(
                        legCount, droneCount, directScoresByLeg, baseChainAllowed, nextDirect, cur.forbiddenChain());
                if (sol.coveredLegs() == legCount) {
                    queue.add(new BranchState(nextDirect, cur.forbiddenChain(), sol));
                }
            }

            if (conflict.prevLeg() >= 0) {
                long chainKey = (((long) conflict.prevLeg()) << 32) | (conflict.badLeg() & 0xffffffffL);
                if (!cur.forbiddenChain().contains(chainKey)) {
                    Set<Long> nextChain = new HashSet<>(cur.forbiddenChain());
                    nextChain.add(chainKey);
                    McmfSolution sol = runRelayMcmf(
                            legCount, droneCount, directScoresByLeg, baseChainAllowed, cur.forbiddenDirect(), nextChain);
                    if (sol.coveredLegs() == legCount) {
                        queue.add(new BranchState(cur.forbiddenDirect(), nextChain, sol));
                    }
                }
            }
        }
        return null;
    }

    private McmfSolution runRelayMcmf(
            int legCount,
            int droneCount,
            List<Map<Integer, Long>> directScoresByLeg,
            boolean[][] baseChainAllowed,
            Set<Long> forbiddenDirect,
            Set<Long> forbiddenChain) {
        int source = 0;
        int droneOffset = 1;
        int legInOffset = droneOffset + droneCount;
        int legOutOffset = legInOffset + legCount;
        int sink = legOutOffset + legCount;
        int nodeCount = sink + 1;

        List<List<McmfEdge>> graph = new ArrayList<>(nodeCount);
        for (int v = 0; v < nodeCount; v++) {
            graph.add(new ArrayList<>());
        }

        for (int d = 0; d < droneCount; d++) {
            addMcmfEdge(graph, source, droneOffset + d, 1, 0L);
        }
        for (int i = 0; i < legCount; i++) {
            addMcmfEdge(graph, legInOffset + i, legOutOffset + i, 1, -MCMF_LEG_COVER_BONUS);
            addMcmfEdge(graph, legOutOffset + i, sink, 1, 0L);
            for (Map.Entry<Integer, Long> entry : directScoresByLeg.get(i).entrySet()) {
                int d = entry.getKey();
                long directKey = (((long) d) << 32) | (i & 0xffffffffL);
                if (!forbiddenDirect.contains(directKey)) {
                    addMcmfEdge(graph, droneOffset + d, legInOffset + i, 1, -entry.getValue());
                }
            }
        }
        for (int i = 0; i < legCount; i++) {
            for (int j = i + 1; j < legCount; j++) {
                if (baseChainAllowed[i][j]) {
                    long chainKey = (((long) i) << 32) | (j & 0xffffffffL);
                    if (!forbiddenChain.contains(chainKey)) {
                        addMcmfEdge(graph, legOutOffset + i, legInOffset + j, 1, MCMF_CHAIN_COST);
                    }
                }
            }
        }

        long totalCost = 0L;
        long[] dist = new long[nodeCount];
        int[] prevNode = new int[nodeCount];
        int[] prevEdge = new int[nodeCount];
        boolean[] inQueue = new boolean[nodeCount];
        ArrayDeque<Integer> q = new ArrayDeque<>();

        while (true) {
            Arrays.fill(dist, Long.MAX_VALUE / 4);
            Arrays.fill(prevNode, -1);
            Arrays.fill(inQueue, false);
            dist[source] = 0L;
            q.clear();
            q.add(source);
            inQueue[source] = true;

            while (!q.isEmpty()) {
                int u = q.poll();
                inQueue[u] = false;
                List<McmfEdge> edges = graph.get(u);
                for (int ei = 0; ei < edges.size(); ei++) {
                    McmfEdge e = edges.get(ei);
                    if (e.cap > 0 && dist[u] + e.cost < dist[e.to]) {
                        dist[e.to] = dist[u] + e.cost;
                        prevNode[e.to] = u;
                        prevEdge[e.to] = ei;
                        if (!inQueue[e.to]) {
                            q.add(e.to);
                            inQueue[e.to] = true;
                        }
                    }
                }
            }

            if (prevNode[sink] == -1 || dist[sink] >= 0L) {
                break;
            }
            totalCost += dist[sink];
            for (int v = sink; v != source; v = prevNode[v]) {
                int u = prevNode[v];
                McmfEdge fwd = graph.get(u).get(prevEdge[v]);
                fwd.cap -= 1;
                graph.get(v).get(fwd.rev).cap += 1;
            }
        }

        int[] droneByLeg = new int[legCount];
        Arrays.fill(droneByLeg, -1);
        List<List<Integer>> chainsByDrone = new ArrayList<>(droneCount);
        int covered = 0;

        for (int d = 0; d < droneCount; d++) {
            List<Integer> chain = new ArrayList<>();
            chainsByDrone.add(chain);
            int curLeg = -1;
            for (McmfEdge e : graph.get(droneOffset + d)) {
                if (e.to >= legInOffset && e.to < legOutOffset && e.cap == 0) {
                    curLeg = e.to - legInOffset;
                    break;
                }
            }
            while (curLeg >= 0) {
                chain.add(curLeg);
                droneByLeg[curLeg] = d;
                covered++;
                int nextLeg = -1;
                for (McmfEdge e : graph.get(legOutOffset + curLeg)) {
                    if (e.to >= legInOffset && e.to < legOutOffset && e.cap == 0) {
                        nextLeg = e.to - legInOffset;
                        break;
                    }
                }
                curLeg = nextLeg;
            }
        }

        return new McmfSolution(totalCost, covered, droneByLeg, chainsByDrone);
    }

    private ChainConflict findFirstChainConflict(
            McmfSolution solution,
            List<MissionLegDomain> legs,
            Map<Integer, String> explicit,
            List<String> droneIds,
            Map<String, DroneEnergyProfile> droneCatalog,
            Map<String, Double> fallbackMaxPayload,
            Set<String> normalizedReqCaps) {
        for (int d = 0; d < solution.chainsByDrone().size(); d++) {
            List<Integer> chain = solution.chainsByDrone().get(d);
            if (chain.isEmpty()) {
                continue;
            }
            String droneId = droneIds.get(d);
            DroneEnergyProfile drone = droneCatalog.get(droneId);
            Double maxPayload = drone != null && drone.maxPayloadKg() != null
                    ? drone.maxPayloadKg() : fallbackMaxPayload.get(droneId);
            double effectiveCapWh = drone != null ? Math.max(1.0, energyCalculator.effectiveBatteryCapacityWh(drone)) : 0.0;
            double socPct = drone != null && drone.currentBatteryPct() != null
                    ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct())) : 100.0;
            boolean capsChecked = false;
            boolean capsOk = true;

            int startLeg = chain.getFirst();
            int prevLeg = -1;
            for (int legPos : chain) {
                MissionLegDomain leg = legs.get(legPos);
                String pinned = explicit.get(leg.legIndex());
                if (pinned != null && !pinned.equals(droneId)) {
                    return new ChainConflict(d, startLeg, prevLeg, legPos);
                }
                if (prevLeg >= 0) {
                    if (maxPayload != null && maxPayload < leg.payloadWeightKg()) {
                        return new ChainConflict(d, startLeg, prevLeg, legPos);
                    }
                    if (drone != null && !normalizedReqCaps.isEmpty()) {
                        if (!capsChecked) {
                            Set<String> droneCaps = normalizeCapabilitySet(drone.capabilities());
                            capsOk = droneCaps.containsAll(normalizedReqCaps);
                            capsChecked = true;
                        }
                        if (!capsOk) {
                            return new ChainConflict(d, startLeg, prevLeg, legPos);
                        }
                    }
                }
                if (drone != null) {
                    double legWh = energyCalculator.estimateEnergyWh(
                            leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone, 1.0);
                    double usableWh = energyCalculator.usableBatteryWh(drone, socPct);
                    if (prevLeg >= 0 && usableWh < legWh) {
                        return new ChainConflict(d, startLeg, prevLeg, legPos);
                    }
                    if (leg.stopoverType() != null && leg.stopoverType().resetsBattery()) {
                        socPct = 100.0;
                    } else {
                        socPct = Math.max(0.0, socPct - (legWh / effectiveCapWh) * 100.0);
                    }
                }
                prevLeg = legPos;
            }
        }
        return null;
    }

    public static Set<String> normalizeCapabilitySet(List<String> caps) {
        if (caps == null || caps.isEmpty()) {
            return Set.of();
        }
        Set<String> normalized = new HashSet<>();
        for (String cap : caps) {
            if (cap != null && !cap.isBlank()) {
                normalized.add(cap.trim().toLowerCase(Locale.ROOT));
            }
        }
        return normalized;
    }

    private static void addMcmfEdge(List<List<McmfEdge>> graph, int u, int v, int cap, long cost) {
        McmfEdge fwd = new McmfEdge(v, graph.get(v).size(), cap, cost);
        McmfEdge bwd = new McmfEdge(u, graph.get(u).size(), 0, -cost);
        graph.get(u).add(fwd);
        graph.get(v).add(bwd);
    }
}
