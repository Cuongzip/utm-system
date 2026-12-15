package com.utm.flightops.fleet.domain.engine;

import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.HubProfile;
import com.utm.flightops.fleet.domain.model.RebalancingModels.DonorHubSupply;
import com.utm.flightops.fleet.domain.model.RebalancingModels.NeedyHubDemand;
import com.utm.flightops.fleet.domain.model.RebalancingModels.PlannedRebalanceTransfer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

public final class RebalancingOptimizer {

    private final UnifiedDroneScoringEngine scoringEngine;

    public RebalancingOptimizer(UnifiedDroneScoringEngine scoringEngine) {
        this.scoringEngine = scoringEngine;
    }

    public record CandidateDonorDrone(int donorIndex, DroneCandidateProfile drone, double maxUsableRangeM) {
    }

    public double[][] buildDistanceMatrix(List<DonorHubSupply> donorSupplies, List<NeedyHubDemand> needyDemands) {
        int numDonors = donorSupplies.size();
        int numNeedy = needyDemands.size();
        double[][] distMatrix = new double[numDonors][numNeedy];
        for (int i = 0; i < numDonors; i++) {
            HubProfile donorHub = donorSupplies.get(i).hub();
            for (int j = 0; j < numNeedy; j++) {
                HubProfile needyHub = needyDemands.get(j).hub();
                if (donorHub.id().equals(needyHub.id())) {
                    distMatrix[i][j] = Double.POSITIVE_INFINITY;
                } else if (donorHub.latitude() != null && donorHub.longitude() != null
                        && needyHub.latitude() != null && needyHub.longitude() != null) {
                    distMatrix[i][j] = scoringEngine.haversineMeters(
                            donorHub.latitude(), donorHub.longitude(), needyHub.latitude(), needyHub.longitude());
                } else {
                    distMatrix[i][j] = 0.0;
                }
            }
        }
        return distMatrix;
    }

    public double computeUsableRangeMeters(DroneCandidateProfile drone) {
        double maxRange = drone.maxRangeM() != null && drone.maxRangeM() > 0 ? drone.maxRangeM() : 50000.0;
        return maxRange * (1.0 - UnifiedDroneScoringEngine.RESERVE_FRACTION);
    }

    public boolean isWithinQuietHours(Integer quietStartHour, Integer quietEndHour, int currentHour) {
        if (quietStartHour == null || quietEndHour == null) {
            return true;
        }
        if (quietStartHour < quietEndHour) {
            return currentHour >= quietStartHour && currentHour < quietEndHour;
        }
        return currentHour >= quietStartHour || currentHour < quietEndHour;
    }

    public List<PlannedRebalanceTransfer> solveOptimalTransfers(
            List<DonorHubSupply> donorSupplies,
            List<NeedyHubDemand> needyDemands,
            List<CandidateDonorDrone> candidateDrones,
            double[][] distMatrix,
            Map<String, Double> effectiveBatteries,
            double minBatteryForReposition,
            int remainingSlots) {
        if (donorSupplies.isEmpty() || needyDemands.isEmpty() || candidateDrones.isEmpty() || remainingSlots <= 0) {
            return List.of();
        }
        int numDonors = donorSupplies.size();
        int numCandidates = candidateDrones.size();
        int numNeedy = needyDemands.size();
        int source = 0;
        int donorOffset = 1;
        int droneOffset = donorOffset + numDonors;
        int needyOffset = droneOffset + numCandidates;
        int sink = needyOffset + numNeedy;

        MinCostMaxFlow mcmf = new MinCostMaxFlow(sink + 1);
        for (int i = 0; i < numDonors; i++) {
            mcmf.addEdge(source, donorOffset + i, donorSupplies.get(i).surplus(), 0L);
        }

        List<AssignedFlowArc> candidateArcs = new ArrayList<>();
        for (int dIdx = 0; dIdx < numCandidates; dIdx++) {
            CandidateDonorDrone cand = candidateDrones.get(dIdx);
            DroneCandidateProfile drone = cand.drone();
            double effectiveBattery = (drone.id() != null && effectiveBatteries != null)
                    ? effectiveBatteries.getOrDefault(drone.id(), UnifiedDroneScoringEngine.UNKNOWN_LIVE_SOC_PCT)
                    : UnifiedDroneScoringEngine.UNKNOWN_LIVE_SOC_PCT;
            long wearCost = Math.max(0L, Math.round(
                    (drone.totalFlightHours() != null ? drone.totalFlightHours() : 0.0) * 10.0));
            boolean hasFeasibleEdge = false;
            int droneNode = droneOffset + dIdx;

            for (int j = 0; j < numNeedy; j++) {
                double distM = distMatrix[cand.donorIndex()][j];
                if (distM > cand.maxUsableRangeM()) {
                    continue;
                }
                double requiredBattery = Math.max(
                        minBatteryForReposition, scoringEngine.estimateFerryBatteryPct(drone, distM));
                if (effectiveBattery < requiredBattery) {
                    continue;
                }
                hasFeasibleEdge = true;
                long distCost = Math.max(0L, Math.round(distM));
                MinCostMaxFlow.Edge arc = mcmf.addEdge(droneNode, needyOffset + j, 1, distCost);
                candidateArcs.add(new AssignedFlowArc(cand.donorIndex(), j, drone.id(), distM, arc));
            }
            if (hasFeasibleEdge) {
                mcmf.addEdge(donorOffset + cand.donorIndex(), droneNode, 1, wearCost);
            }
        }

        // Non-negative sink slot costs keep Johnson potentials initialized at 0 while
        // strictly prioritizing 0-drone starved hubs over 1-drone and 2+-drone hubs.
        for (int j = 0; j < numNeedy; j++) {
            NeedyHubDemand needy = needyDemands.get(j);
            for (int slot = 0; slot < needy.netDeficit(); slot++) {
                int countBefore = needy.effectiveAvailable() + slot;
                long slotCost = countBefore == 0 ? 0L : (countBefore == 1 ? 900_000_000L : 1_000_000_000L);
                mcmf.addEdge(needyOffset + j, sink, 1, slotCost);
            }
        }

        mcmf.sendFlow(source, sink, remainingSlots);

        List<PlannedRebalanceTransfer> transfers = new ArrayList<>();
        for (AssignedFlowArc flowArc : candidateArcs) {
            if (flowArc.edge().flow <= 0) {
                continue;
            }
            DonorHubSupply donor = donorSupplies.get(flowArc.donorIndex());
            NeedyHubDemand needy = needyDemands.get(flowArc.needyIndex());
            int priority = (needy.availableDrones() == 0 ? 100 : (needy.availableDrones() == 1 ? 50 : 25))
                    + (donor.availableDrones() > 5 ? 10 : 0);
            transfers.add(new PlannedRebalanceTransfer(
                    flowArc.donorIndex(), flowArc.needyIndex(), flowArc.droneId(),
                    flowArc.distanceMeters(), priority));
        }

        transfers.sort(Comparator
                .comparingInt(PlannedRebalanceTransfer::priority).reversed()
                .thenComparingDouble(PlannedRebalanceTransfer::distanceMeters));
        return transfers;
    }

    private record AssignedFlowArc(
            int donorIndex, int needyIndex, String droneId, double distanceMeters, MinCostMaxFlow.Edge edge) {
    }

    private static final class MinCostMaxFlow {
        private static final long INF = Long.MAX_VALUE / 4;

        private static final class Edge {
            final int to;
            final int rev;
            final int capacity;
            final long cost;
            int flow;

            Edge(int to, int rev, int capacity, long cost) {
                this.to = to;
                this.rev = rev;
                this.capacity = capacity;
                this.cost = cost;
            }

            int residual() {
                return capacity - flow;
            }
        }

        private final List<List<Edge>> graph;

        MinCostMaxFlow(int nodeCount) {
            this.graph = new ArrayList<>(nodeCount);
            for (int i = 0; i < nodeCount; i++) {
                this.graph.add(new ArrayList<>());
            }
        }

        Edge addEdge(int from, int to, int capacity, long cost) {
            Edge forward = new Edge(to, graph.get(to).size(), capacity, cost);
            Edge backward = new Edge(from, graph.get(from).size(), 0, -cost);
            graph.get(from).add(forward);
            graph.get(to).add(backward);
            return forward;
        }

        int sendFlow(int source, int sink, int maxFlow) {
            int n = graph.size();
            long[] potential = new long[n];
            long[] dist = new long[n];
            int[] parentNode = new int[n];
            int[] parentEdge = new int[n];
            int totalFlow = 0;

            while (totalFlow < maxFlow) {
                Arrays.fill(dist, INF);
                Arrays.fill(parentNode, -1);
                dist[source] = 0L;
                PriorityQueue<long[]> pq = new PriorityQueue<>(Comparator.comparingLong(a -> a[0]));
                pq.add(new long[]{0L, source});

                while (!pq.isEmpty()) {
                    long[] cur = pq.poll();
                    long d = cur[0];
                    int u = (int) cur[1];
                    if (d != dist[u]) continue;
                    List<Edge> edges = graph.get(u);
                    for (int i = 0; i < edges.size(); i++) {
                        Edge e = edges.get(i);
                        if (e.residual() <= 0) continue;
                        long nd = d + e.cost + potential[u] - potential[e.to];
                        if (nd < dist[e.to]) {
                            dist[e.to] = nd;
                            parentNode[e.to] = u;
                            parentEdge[e.to] = i;
                            pq.add(new long[]{nd, e.to});
                        }
                    }
                }
                if (dist[sink] == INF) break;
                for (int v = 0; v < n; v++) {
                    if (dist[v] < INF) potential[v] += dist[v];
                }
                int add = maxFlow - totalFlow;
                for (int v = sink; v != source; v = parentNode[v]) {
                    Edge e = graph.get(parentNode[v]).get(parentEdge[v]);
                    add = Math.min(add, e.residual());
                }
                for (int v = sink; v != source; v = parentNode[v]) {
                    int u = parentNode[v];
                    Edge e = graph.get(u).get(parentEdge[v]);
                    e.flow += add;
                    graph.get(v).get(e.rev).flow -= add;
                }
                totalFlow += add;
            }
            return totalFlow;
        }
    }
}
