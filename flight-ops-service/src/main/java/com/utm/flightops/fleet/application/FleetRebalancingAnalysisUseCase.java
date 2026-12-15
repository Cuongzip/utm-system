package com.utm.flightops.fleet.application;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.fleet.api.viewmodel.client.DroneClientVm;
import com.utm.flightops.fleet.api.viewmodel.client.HubClientVm;
import com.utm.flightops.fleet.api.viewmodel.config.FleetThresholdsVm;
import com.utm.flightops.fleet.api.viewmodel.overview.HubFleetStatusVm;
import com.utm.flightops.fleet.api.viewmodel.rebalancing.RebalancingRecommendationVm;
import com.utm.flightops.fleet.domain.engine.RebalancingOptimizer;
import com.utm.flightops.fleet.domain.engine.RebalancingOptimizer.CandidateDonorDrone;
import com.utm.flightops.fleet.domain.engine.UnifiedDroneScoringEngine;
import com.utm.flightops.fleet.domain.model.DroneCandidateProfile;
import com.utm.flightops.fleet.domain.model.RebalancingModels.DonorHubSupply;
import com.utm.flightops.fleet.domain.model.RebalancingModels.NeedyHubDemand;
import com.utm.flightops.fleet.domain.model.RebalancingModels.PlannedRebalanceTransfer;
import com.utm.flightops.fleet.domain.model.RebalancingStatus;
import com.utm.flightops.fleet.domain.model.RebalancingTrigger;
import com.utm.flightops.fleet.infrastructure.client.FleetInteropClientService;
import com.utm.flightops.fleet.infrastructure.concurrency.FleetAsyncExecutor;
import com.utm.flightops.fleet.infrastructure.persistence.entity.FleetConfiguration;
import com.utm.flightops.fleet.infrastructure.persistence.entity.RebalancingTask;
import com.utm.flightops.fleet.infrastructure.persistence.repository.RebalancingTaskRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@Service
public class FleetRebalancingAnalysisUseCase {

    private final RebalancingTaskRepository rebalancingRepository;
    private final FleetInteropClientService interopClient;
    private final FleetAsyncExecutor asyncExecutor;
    private final FleetOverviewUseCase overviewUseCase;
    private final FleetConfigUseCase configUseCase;
    private final UnifiedDroneScoringEngine scoringEngine;
    private final RebalancingOptimizer optimizer;
    private final TransactionTemplate transactionTemplate;

    public FleetRebalancingAnalysisUseCase(
            RebalancingTaskRepository rebalancingRepository,
            FleetInteropClientService interopClient,
            FleetAsyncExecutor asyncExecutor,
            FleetOverviewUseCase overviewUseCase,
            FleetConfigUseCase configUseCase,
            UnifiedDroneScoringEngine scoringEngine,
            RebalancingOptimizer optimizer,
            ObjectProvider<TransactionTemplate> transactionTemplateProvider) {
        this.rebalancingRepository = rebalancingRepository;
        this.interopClient = interopClient;
        this.asyncExecutor = asyncExecutor;
        this.overviewUseCase = overviewUseCase;
        this.configUseCase = configUseCase;
        this.scoringEngine = scoringEngine;
        this.optimizer = optimizer;
        this.transactionTemplate = transactionTemplateProvider != null
                ? transactionTemplateProvider.getIfAvailable()
                : null;
    }

    public List<RebalancingRecommendationVm> analyzeRebalancingNeeds() {
        FleetThresholdsVm thresholds = executeInTransaction(() -> {
            FleetConfiguration config = configUseCase.ensureActiveConfig();
            return config.getThresholds() != null ? config.getThresholds() : FleetThresholdsVm.balancedDefault();
        });
        if (thresholds.quietHoursOnly()
                && !optimizer.isWithinQuietHours(thresholds.quietHoursStart(), thresholds.quietHoursEnd(), LocalTime.now().getHour())) {
            return List.of();
        }
        long activeRepositions = rebalancingRepository.countByStatus(RebalancingStatus.IN_PROGRESS);
        int remainingSlots = (int) Math.max(0L, thresholds.maxConcurrentRepositions() - activeRepositions);
        if (remainingSlots <= 0) return List.of();

        Set<String> reservedDroneIds = new HashSet<>();
        Map<String, Integer> inboundByHub = new HashMap<>();
        for (RebalancingTask task : loadOpenTasks()) {
            if (task.getDroneId() != null && !task.getDroneId().isBlank()) reservedDroneIds.add(task.getDroneId());
            if (task.getTargetHubId() != null && !task.getTargetHubId().isBlank()) inboundByHub.merge(task.getTargetHubId(), 1, Integer::sum);
        }
        Set<String> cooldownHubIds = loadCooldownHubIds(thresholds);

        CompletableFuture<List<DroneClientVm>> allDronesFuture = asyncExecutor.supplyAsync(() -> interopClient.getAllDrones(null));
        CompletableFuture<List<HubClientVm>> allHubsFuture = asyncExecutor.supplyAsync(interopClient::getAllHubs);
        CompletableFuture<Map<String, Double>> activeBatteriesFuture = asyncExecutor.supplyAsync(interopClient::getActiveBatteryLevelsByDrone);
        List<DroneClientVm> allDrones = asyncExecutor.joinUnchecked(allDronesFuture);
        List<HubClientVm> allHubs = asyncExecutor.joinUnchecked(allHubsFuture);
        Map<String, List<DroneClientVm>> dronesByHub = overviewUseCase.groupDronesByHub(allDrones);
        Map<String, DroneClientVm> droneVmById = new HashMap<>();
        allDrones.forEach(d -> droneVmById.put(d.id(), d));

        List<NeedyHubDemand> needyDemands = new ArrayList<>();
        List<HubFleetStatusVm> needyStatuses = new ArrayList<>();
        List<DonorHubSupply> donorSupplies = new ArrayList<>();
        List<HubFleetStatusVm> donorStatuses = new ArrayList<>();
        classifyHubs(allHubs, dronesByHub, cooldownHubIds, inboundByHub, reservedDroneIds, thresholds,
                needyDemands, needyStatuses, donorSupplies, donorStatuses);
        if (needyDemands.isEmpty() || donorSupplies.isEmpty()) return List.of();

        double[][] distMatrix = optimizer.buildDistanceMatrix(donorSupplies, needyDemands);
        List<List<CandidateDonorDrone>> candidatesByDonor = new ArrayList<>();
        List<String> wave1Ids = collectWave1Candidates(donorSupplies, needyDemands.size(), distMatrix, remainingSlots, candidatesByDonor);
        if (candidatesByDonor.stream().mapToInt(List::size).sum() == 0) return List.of();

        Map<String, Double> activeBatteries = asyncExecutor.joinUnchecked(activeBatteriesFuture);
        Map<String, Optional<Double>> batteryCache = new HashMap<>();
        asyncExecutor.prefetchBatteryLevels(wave1Ids, activeBatteries, batteryCache);

        List<CandidateDonorDrone> allCandidates = collectAllCandidatesWithWave2(
                donorSupplies, needyDemands, candidatesByDonor, distMatrix, remainingSlots, thresholds, activeBatteries, batteryCache);
        Map<String, Double> effectiveBatteries = buildEffectiveBatteryMap(allCandidates, activeBatteries, batteryCache);

        List<PlannedRebalanceTransfer> transfers = optimizer.solveOptimalTransfers(
                donorSupplies, needyDemands, allCandidates, distMatrix, effectiveBatteries,
                thresholds.minBatteryForReposition(), remainingSlots);

        return transfers.stream().map(t -> toRecommendationVm(
                donorStatuses.get(t.donorIndex()), needyStatuses.get(t.needyIndex()),
                droneVmById.get(t.droneId()), t.priority(), thresholds.minDronesPerHub())).toList();
    }

    private void classifyHubs(
            List<HubClientVm> allHubs, Map<String, List<DroneClientVm>> dronesByHub, Set<String> cooldownHubIds,
            Map<String, Integer> inboundByHub, Set<String> reservedDroneIds, FleetThresholdsVm thresholds,
            List<NeedyHubDemand> needyDemands, List<HubFleetStatusVm> needyStatuses,
            List<DonorHubSupply> donorSupplies, List<HubFleetStatusVm> donorStatuses) {
        for (HubClientVm hub : allHubs) {
            if (!FleetOverviewUseCase.isActiveHub(hub) || hub.id() == null || cooldownHubIds.contains(hub.id())) continue;
            List<DroneClientVm> hubDrones = dronesByHub.getOrDefault(hub.id(), List.of());
            HubFleetStatusVm hs = overviewUseCase.buildHubFleetStatus(hub, hubDrones);
            int inbound = inboundByHub.getOrDefault(hub.id(), 0);
            int effectiveAvail = hs.availableDrones() + inbound;
            int maxCap = hub.maxDroneCapacity() != null && hub.maxDroneCapacity() > 0 ? hub.maxDroneCapacity() : Integer.MAX_VALUE;
            int netDeficit = Math.min(Math.max(0, thresholds.minDronesPerHub() - effectiveAvail),
                    Math.max(0, maxCap - (hs.totalDrones() + inbound)));
            if (netDeficit > 0) {
                needyDemands.add(new NeedyHubDemand(ScoringEngineService.toHubProfile(hub), hs.availableDrones(), effectiveAvail, netDeficit));
                needyStatuses.add(hs);
            }
            List<DroneCandidateProfile> unreserved = hubDrones.stream()
                    .filter(d -> d.status() != null && "available".equalsIgnoreCase(d.status().trim()) && !reservedDroneIds.contains(d.id()))
                    .sorted(Comparator.comparingDouble((DroneClientVm d) -> d.totalFlightHours() != null ? d.totalFlightHours() : 0.0)
                            .thenComparing(d -> d.id() != null ? d.id() : ""))
                    .map(ScoringEngineService::toDroneProfile)
                    .toList();
            int surplus = unreserved.size() - thresholds.minDonorReserve();
            if (surplus > 0) {
                donorSupplies.add(new DonorHubSupply(ScoringEngineService.toHubProfile(hub), hs.availableDrones(), unreserved, surplus));
                donorStatuses.add(hs);
            }
        }
    }

    private List<String> collectWave1Candidates(
            List<DonorHubSupply> donorSupplies, int numNeedy, double[][] distMatrix, int remainingSlots,
            List<List<CandidateDonorDrone>> candidatesByDonor) {
        List<String> wave1Ids = new ArrayList<>();
        for (int i = 0; i < donorSupplies.size(); i++) {
            DonorHubSupply donor = donorSupplies.get(i);
            int donorCap = Math.min(donor.surplus(), remainingSlots);
            List<CandidateDonorDrone> list = new ArrayList<>();
            for (DroneCandidateProfile drone : donor.unreservedAvailable()) {
                double maxUsable = optimizer.computeUsableRangeMeters(drone);
                boolean reachable = false;
                for (int j = 0; j < numNeedy; j++) {
                    if (distMatrix[i][j] <= maxUsable) { reachable = true; break; }
                }
                if (reachable) {
                    list.add(new CandidateDonorDrone(i, drone, maxUsable));
                    if (list.size() <= donorCap && drone.id() != null) wave1Ids.add(drone.id());
                }
            }
            candidatesByDonor.add(list);
        }
        return wave1Ids;
    }

    private List<CandidateDonorDrone> collectAllCandidatesWithWave2(
            List<DonorHubSupply> donorSupplies, List<NeedyHubDemand> needyDemands,
            List<List<CandidateDonorDrone>> candidatesByDonor, double[][] distMatrix, int remainingSlots,
            FleetThresholdsVm thresholds, Map<String, Double> activeBatteries, Map<String, Optional<Double>> cache) {
        List<CandidateDonorDrone> result = new ArrayList<>();
        List<CandidateDonorDrone> wave2 = new ArrayList<>();
        List<String> wave2Ids = new ArrayList<>();
        int numNeedy = needyDemands.size();
        for (int i = 0; i < donorSupplies.size(); i++) {
            List<CandidateDonorDrone> list = candidatesByDonor.get(i);
            int donorCap = Math.min(donorSupplies.get(i).surplus(), remainingSlots);
            int wave1Count = Math.min(donorCap, list.size());
            int[] readyPerNeedy = new int[numNeedy];
            for (int k = 0; k < wave1Count; k++) {
                CandidateDonorDrone cand = list.get(k);
                result.add(cand);
                double batt = resolveBattery(cand.drone().id(), activeBatteries, cache);
                for (int j = 0; j < numNeedy; j++) {
                    double distM = distMatrix[i][j];
                    if (distM <= cand.maxUsableRangeM()
                            && batt >= Math.max(thresholds.minBatteryForReposition(), scoringEngine.estimateFerryBatteryPct(cand.drone(), distM))) {
                        readyPerNeedy[j]++;
                    }
                }
            }
            for (int k = wave1Count; k < list.size(); k++) {
                CandidateDonorDrone cand = list.get(k);
                for (int j = 0; j < numNeedy; j++) {
                    if (distMatrix[i][j] <= cand.maxUsableRangeM() && readyPerNeedy[j] < Math.min(donorCap, needyDemands.get(j).netDeficit())) {
                        wave2.add(cand);
                        if (cand.drone().id() != null) wave2Ids.add(cand.drone().id());
                        break;
                    }
                }
            }
        }
        if (!wave2Ids.isEmpty()) asyncExecutor.prefetchBatteryLevels(wave2Ids, activeBatteries, cache);
        result.addAll(wave2);
        return result;
    }

    private Map<String, Double> buildEffectiveBatteryMap(
            List<CandidateDonorDrone> candidates, Map<String, Double> activeBatteries, Map<String, Optional<Double>> cache) {
        Map<String, Double> map = new HashMap<>();
        for (CandidateDonorDrone c : candidates) {
            if (c.drone().id() != null) map.put(c.drone().id(), resolveBattery(c.drone().id(), activeBatteries, cache));
        }
        return map;
    }

    private double resolveBattery(String droneId, Map<String, Double> active, Map<String, Optional<Double>> cache) {
        if (droneId == null) return UnifiedDroneScoringEngine.UNKNOWN_LIVE_SOC_PCT;
        Double batch = active != null ? active.get(droneId) : null;
        if (batch != null) return batch;
        return cache.getOrDefault(droneId, Optional.empty()).orElse(UnifiedDroneScoringEngine.UNKNOWN_LIVE_SOC_PCT);
    }

    private Set<String> loadCooldownHubIds(FleetThresholdsVm thresholds) {
        Set<String> ids = new HashSet<>();
        if (thresholds.rebalanceCooldownMinutes() <= 0) return ids;
        List<RebalancingTask> recent = rebalancingRepository.findByStatusAndCompletedAtAfter(
                RebalancingStatus.COMPLETED, ZonedDateTime.now().minusMinutes(thresholds.rebalanceCooldownMinutes()));
        if (recent != null) {
            for (RebalancingTask t : recent) {
                if (t.getSourceHubId() != null) ids.add(t.getSourceHubId());
                if (t.getTargetHubId() != null) ids.add(t.getTargetHubId());
            }
        }
        return ids;
    }

    private List<RebalancingTask> loadOpenTasks() {
        List<RebalancingTask> tasks = new ArrayList<>();
        List<RebalancingTask> pending = rebalancingRepository.findByStatusOrderByPriorityDescCreatedOnAsc(RebalancingStatus.PENDING);
        if (pending != null) tasks.addAll(pending);
        List<RebalancingTask> active = rebalancingRepository.findByStatusInOrderByPriorityDescCreatedOnAsc(
                List.of(RebalancingStatus.APPROVED, RebalancingStatus.IN_PROGRESS));
        if (active != null) tasks.addAll(active);
        return tasks;
    }

    private RebalancingRecommendationVm toRecommendationVm(
            HubFleetStatusVm donor, HubFleetStatusVm needy, DroneClientVm drone, int priority, int minDrones) {
        String reason = String.format("Hub %s has %d available drones (minimum: %d)",
                needy.hubName(), needy.availableDrones(), minDrones);
        LocalizedMessageVm msg = new LocalizedMessageVm(
                "FLEET_REBALANCE_LOW_DRONES",
                Map.of("hubName", needy.hubName() != null ? needy.hubName() : "",
                        "availableDrones", needy.availableDrones(), "minDrones", minDrones),
                reason);
        return new RebalancingRecommendationVm(
                donor, needy, drone, RebalancingTrigger.THRESHOLD_BREACH.getValue(), priority, reason, msg);
    }

    private <T> T executeInTransaction(Supplier<T> work) {
        return transactionTemplate != null ? transactionTemplate.execute(s -> work.get()) : work.get();
    }
}
