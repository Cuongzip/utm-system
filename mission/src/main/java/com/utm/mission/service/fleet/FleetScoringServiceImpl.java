package com.utm.mission.service.fleet;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.mission.model.Mission;
import com.utm.mission.model.Waypoint;
import com.utm.mission.repository.MissionRepository;
import com.utm.mission.repository.WaypointRepository;
import com.utm.mission.service.client.DroneClientService;
import com.utm.mission.service.client.HubClientService;
import com.utm.mission.util.MissionLegUtils;
import com.utm.mission.viewmodel.client.DroneBriefVm;
import com.utm.mission.viewmodel.client.HubBriefVm;
import com.utm.mission.viewmodel.fleet.ScoredDroneCandidateVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Slf4j
public class FleetScoringServiceImpl implements FleetScoringService {

    private final MissionRepository missionRepository;
    private final WaypointRepository waypointRepository;
    private final DroneClientService droneClientService;
    private final HubClientService hubClientService;

    @Autowired
    public FleetScoringServiceImpl(
            MissionRepository missionRepository,
            WaypointRepository waypointRepository,
            DroneClientService droneClientService,
            @Autowired(required = false) HubClientService hubClientService
    ) {
        this.missionRepository = missionRepository;
        this.waypointRepository = waypointRepository;
        this.droneClientService = droneClientService;
        this.hubClientService = hubClientService;
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreCandidateDrones(String missionId) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));

        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        Map<String, HubBriefVm> hubMap = fetchRelevantHubs(mission, waypoints);
        List<MissionLegUtils.PlannedLegSpec> legs = MissionLegUtils.decomposeIntoLegs(mission, waypoints, hubMap);
        return scoreDronesForMission(mission, legs);
    }

    private record NormalizedCapability(String rawLabel, String lowerKey) {
    }

    private List<ScoredDroneCandidateVm> scoreDronesForMission(Mission mission, List<MissionLegUtils.PlannedLegSpec> legs) {
        List<DroneBriefVm> availableDrones = droneClientService.getAvailableDronesAtHub(mission.getDepartureHubId());
        if (availableDrones.isEmpty()) {
            log.info("No available drones returned from Drone service at hub ID: {}", mission.getDepartureHubId());
            return List.of();
        }

        double maxLegPayload = resolveMaxLegPayload(mission, legs);
        List<NormalizedCapability> reqCaps = normalizeCapabilities(mission.getRequiredCapabilities());
        double poolAvgHours = computePoolAverageHours(availableDrones);

        List<ScoredDroneCandidateVm> candidates = new ArrayList<>(availableDrones.size());
        for (DroneBriefVm drone : availableDrones) {
            candidates.add(evaluateMissionDrone(
                    drone, mission.getDepartureHubId(), maxLegPayload, legs, reqCaps, poolAvgHours));
        }

        candidates.sort(Comparator.comparing(ScoredDroneCandidateVm::finalScore).reversed());
        return candidates;
    }

    @Override
    public ScoredDroneCandidateVm getBestCandidate(String missionId) {
        Mission mission = missionRepository.findById(missionId)
                .orElseThrow(() -> new NotFoundException(MessageCode.MISSION_NOT_FOUND, "id", missionId));
        List<Waypoint> waypoints = waypointRepository.findByMissionIdOrderBySequenceAsc(missionId);
        Map<String, HubBriefVm> hubMap = fetchRelevantHubs(mission, waypoints);
        List<MissionLegUtils.PlannedLegSpec> legs = MissionLegUtils.decomposeIntoLegs(mission, waypoints, hubMap);
        return getBestCandidate(mission, legs);
    }

    @Override
    public ScoredDroneCandidateVm getBestCandidate(Mission mission, List<MissionLegUtils.PlannedLegSpec> legs) {
        List<DroneBriefVm> availableDrones = droneClientService.getAvailableDronesAtHub(mission.getDepartureHubId());
        if (availableDrones.isEmpty()) {
            throw new BadRequestException(
                    MessageCode.DRONE_NOT_AVAILABLE,
                    "No eligible drone found meeting payload, capability, and battery requirements for mission ID: " + mission.getId());
        }
        double maxLegPayload = resolveMaxLegPayload(mission, legs);
        List<NormalizedCapability> reqCaps = normalizeCapabilities(mission.getRequiredCapabilities());
        double poolAvgHours = computePoolAverageHours(availableDrones);

        ScoredDroneCandidateVm best = null;
        for (DroneBriefVm drone : availableDrones) {
            ScoredDroneCandidateVm candidate = evaluateMissionDrone(
                    drone, mission.getDepartureHubId(), maxLegPayload, legs, reqCaps, poolAvgHours);
            if (candidate.eligible() && (best == null || candidate.finalScore() > best.finalScore())) {
                best = candidate;
            }
        }
        if (best == null) {
            throw new BadRequestException(
                    MessageCode.DRONE_NOT_AVAILABLE,
                    "No eligible drone found meeting payload, capability, and battery requirements for mission ID: " + mission.getId());
        }
        return best;
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(MissionLegUtils.PlannedLegSpec leg) {
        return scoreCandidateDronesForLeg(leg, null);
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreCandidateDronesForLeg(
            MissionLegUtils.PlannedLegSpec leg,
            List<String> requiredCapabilities) {
        if (leg == null || leg.departureHubId() == null) {
            return List.of();
        }
        List<DroneBriefVm> availableDrones = droneClientService.getAvailableDronesAtHub(leg.departureHubId());
        return scoreDronesForLeg(leg, availableDrones, requiredCapabilities);
    }

    @Override
    public List<ScoredDroneCandidateVm> scoreDronesForLeg(
            MissionLegUtils.PlannedLegSpec leg,
            List<DroneBriefVm> candidateDrones,
            List<String> requiredCapabilities) {
        if (leg == null || candidateDrones == null || candidateDrones.isEmpty()) {
            return List.of();
        }
        List<NormalizedCapability> reqCaps = normalizeCapabilities(requiredCapabilities);
        double poolAvgHours = computePoolAverageHours(candidateDrones);

        List<ScoredDroneCandidateVm> candidates = new ArrayList<>(candidateDrones.size());
        for (DroneBriefVm drone : candidateDrones) {
            if (drone != null) {
                candidates.add(evaluateSingleLegDrone(drone, leg, reqCaps, poolAvgHours));
            }
        }
        candidates.sort(Comparator.comparing(ScoredDroneCandidateVm::finalScore).reversed());
        return candidates;
    }

    @Override
    public ScoredDroneCandidateVm getBestCandidateForLeg(MissionLegUtils.PlannedLegSpec leg) {
        if (leg == null || leg.departureHubId() == null) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE, "No eligible drone found for leg");
        }
        List<DroneBriefVm> availableDrones = droneClientService.getAvailableDronesAtHub(leg.departureHubId());
        if (availableDrones.isEmpty()) {
            throw new BadRequestException(
                    MessageCode.DRONE_NOT_AVAILABLE,
                    "No eligible drone found at hub " + leg.departureHubId() + " for leg " + (leg.legIndex() + 1));
        }
        double poolAvgHours = computePoolAverageHours(availableDrones);
        ScoredDroneCandidateVm best = null;
        for (DroneBriefVm drone : availableDrones) {
            ScoredDroneCandidateVm candidate = evaluateSingleLegDrone(drone, leg, List.of(), poolAvgHours);
            if (candidate.eligible() && (best == null || candidate.finalScore() > best.finalScore())) {
                best = candidate;
            }
        }
        if (best == null) {
            throw new BadRequestException(
                    MessageCode.DRONE_NOT_AVAILABLE,
                    "No eligible drone found at hub " + leg.departureHubId() + " for leg " + (leg.legIndex() + 1));
        }
        return best;
    }

    private double resolveMaxLegPayload(Mission mission, List<MissionLegUtils.PlannedLegSpec> legs) {
        return legs.stream()
                .mapToDouble(MissionLegUtils.PlannedLegSpec::payloadWeightKg)
                .max()
                .orElse(mission.getPayloadWeightKg() != null ? mission.getPayloadWeightKg() : 0.0);
    }

    private List<NormalizedCapability> normalizeCapabilities(List<String> requiredCapabilities) {
        if (requiredCapabilities == null || requiredCapabilities.isEmpty()) {
            return List.of();
        }
        List<NormalizedCapability> normalized = new ArrayList<>(requiredCapabilities.size());
        Set<String> seen = new HashSet<>();
        for (String cap : requiredCapabilities) {
            if (cap != null && !cap.isBlank()) {
                String trimmed = cap.trim();
                String lower = trimmed.toLowerCase(Locale.ROOT);
                if (seen.add(lower)) {
                    normalized.add(new NormalizedCapability(trimmed, lower));
                }
            }
        }
        return normalized;
    }

    private double computePoolAverageHours(List<DroneBriefVm> drones) {
        if (drones == null || drones.isEmpty()) {
            return 0.0;
        }
        double sum = 0.0;
        int count = 0;
        for (DroneBriefVm drone : drones) {
            if (drone != null) {
                sum += drone.totalFlightHours() != null ? Math.max(0.0, drone.totalFlightHours()) : 0.0;
                count++;
            }
        }
        return count > 0 ? (sum / count) : 0.0;
    }

    private ScoredDroneCandidateVm evaluateMissionDrone(
            DroneBriefVm drone,
            String requiredHubId,
            double requiredPayloadKg,
            List<MissionLegUtils.PlannedLegSpec> legs,
            List<NormalizedCapability> normalizedReqCaps,
            double poolAvgHours) {
        ScoredDroneCandidateVm rejected = rejectIfPayloadOrCapabilityIneligible(
                drone, requiredPayloadKg, normalizedReqCaps);
        if (rejected != null) {
            return rejected;
        }
        List<MissionLegUtils.BatteryCycleSegment> segments = MissionLegUtils.calculateCumulativeBatterySegments(legs, drone, 1.0);
        return evaluateAndScoreDroneForSegments(drone, requiredHubId, requiredPayloadKg, segments, poolAvgHours);
    }

    private ScoredDroneCandidateVm evaluateSingleLegDrone(
            DroneBriefVm drone,
            MissionLegUtils.PlannedLegSpec leg,
            List<NormalizedCapability> normalizedReqCaps,
            double poolAvgHours) {
        ScoredDroneCandidateVm rejected = rejectIfPayloadOrCapabilityIneligible(
                drone, leg.payloadWeightKg(), normalizedReqCaps);
        if (rejected != null) {
            return rejected;
        }
        double legEnergyWh = MissionLegUtils.estimateEnergyWh(
                leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone);
        MissionLegUtils.BatteryCycleSegment singleSegment = new MissionLegUtils.BatteryCycleSegment(
                0, leg.legIndex(), leg.legIndex(), true, legEnergyWh, List.of(leg.legIndex()));
        return evaluateAndScoreDroneForSegments(
                drone, leg.departureHubId(), leg.payloadWeightKg(), List.of(singleSegment), poolAvgHours);
    }

    private ScoredDroneCandidateVm rejectIfPayloadOrCapabilityIneligible(
            DroneBriefVm drone,
            double requiredPayloadKg,
            List<NormalizedCapability> normalizedReqCaps) {
        double maxPayload = drone.maxPayload() != null ? drone.maxPayload() : MissionLegUtils.DEFAULT_MAX_PAYLOAD_KG;
        double batteryCapacity = drone.batteryCapacityWh() != null ? drone.batteryCapacityWh() : MissionLegUtils.DEFAULT_BATTERY_CAPACITY_WH;

        if (maxPayload < requiredPayloadKg) {
            String reason = String.format(Locale.ROOT,
                    "Insufficient payload capacity (%.1f kg < %.1f kg required)",
                    maxPayload, requiredPayloadKg);
            LocalizedMessageVm message = new LocalizedMessageVm(
                    "MISSION_INELIGIBLE_PAYLOAD",
                    Map.of(
                            "maxPayloadKg", fmt1(maxPayload),
                            "requiredPayloadKg", fmt1(requiredPayloadKg)),
                    reason);
            return new ScoredDroneCandidateVm(
                    drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                    maxPayload, batteryCapacity, 0.0, 0.0, false, reason, 0.0, message);
        }

        if (!normalizedReqCaps.isEmpty()) {
            Set<String> droneCaps = drone.capabilities() != null
                    ? drone.capabilities().stream()
                            .filter(c -> c != null && !c.isBlank())
                            .map(c -> c.trim().toLowerCase(Locale.ROOT))
                            .collect(Collectors.toSet())
                    : Set.of();
            List<String> missingCaps = new ArrayList<>();
            for (NormalizedCapability req : normalizedReqCaps) {
                if (!droneCaps.contains(req.lowerKey())) {
                    missingCaps.add(req.rawLabel());
                }
            }
            if (!missingCaps.isEmpty()) {
                String joinedCaps = String.join(", ", missingCaps);
                String reason = "Missing required capabilities: " + joinedCaps;
                LocalizedMessageVm message = new LocalizedMessageVm(
                        "MISSION_INELIGIBLE_CAPABILITIES",
                        Map.of("capabilities", joinedCaps),
                        reason);
                return new ScoredDroneCandidateVm(
                        drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                        maxPayload, batteryCapacity, 0.0, 0.0, false, reason, 0.0, message);
            }
        }
        return null;
    }

    private Map<String, HubBriefVm> fetchRelevantHubs(Mission mission, List<Waypoint> waypoints) {
        if (hubClientService == null) {
            return Map.of();
        }
        Set<String> hubIds = new HashSet<>();
        if (mission.getDepartureHubId() != null) {
            hubIds.add(mission.getDepartureHubId());
        }
        if (mission.getArrivalHubId() != null) {
            hubIds.add(mission.getArrivalHubId());
        }
        for (Waypoint wp : waypoints) {
            if (wp.getHubId() != null && !wp.getHubId().isBlank()) {
                hubIds.add(wp.getHubId().trim());
            }
        }
        return hubClientService.getHubsByIds(hubIds);
    }

    private ScoredDroneCandidateVm evaluateAndScoreDroneForSegments(
            DroneBriefVm drone,
            String requiredHubId,
            double requiredPayloadKg,
            List<MissionLegUtils.BatteryCycleSegment> segments,
            double poolAvgHours
    ) {
        double maxPayload = drone.maxPayload() != null ? drone.maxPayload() : MissionLegUtils.DEFAULT_MAX_PAYLOAD_KG;
        double batteryCapacity = drone.batteryCapacityWh() != null ? drone.batteryCapacityWh() : MissionLegUtils.DEFAULT_BATTERY_CAPACITY_WH;
        double currentBatteryPct = drone.currentBatteryPct() != null ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct())) : 100.0;
        double batteryHealthPct = drone.batteryHealthPct() != null ? Math.max(10.0, Math.min(100.0, drone.batteryHealthPct())) : 100.0;

        double initialUsableWh = MissionLegUtils.usableBatteryWh(drone, currentBatteryPct);
        double rechargedUsableWh = MissionLegUtils.usableBatteryWh(drone, 100.0);

        boolean eligible = true;
        String ineligibilityReason = null;
        LocalizedMessageVm ineligibilityMessage = null;

        double maxSegmentEnergyWh = 0.0;
        double worstMarginPct = 100.0;

        for (MissionLegUtils.BatteryCycleSegment segment : segments) {
            double segmentUsableWh = segment.usesInitialBattery() ? initialUsableWh : rechargedUsableWh;
            double segEnergy = segment.cumulativeEnergyWh();
            if (segEnergy > maxSegmentEnergyWh) {
                maxSegmentEnergyWh = segEnergy;
            }
            if (eligible && segmentUsableWh < segEnergy) {
                eligible = false;
                int segNum = segment.segmentIndex() + 1;
                int startLeg = segment.startLegIndex() + 1;
                int endLeg = segment.endLegIndex() + 1;
                ineligibilityReason = String.format(Locale.ROOT,
                        "Insufficient battery range on battery segment %d (legs %d-%d: cumulative %.1f Wh > usable %.1f Wh with 20%% reserve)",
                        segNum,
                        startLeg,
                        endLeg,
                        segEnergy,
                        segmentUsableWh);
                ineligibilityMessage = new LocalizedMessageVm(
                        "MISSION_INELIGIBLE_BATTERY",
                        Map.of(
                                "segment", segNum,
                                "startLeg", startLeg,
                                "endLeg", endLeg,
                                "cumulativeWh", fmt1(segEnergy),
                                "usableWh", fmt1(segmentUsableWh)),
                        ineligibilityReason);
            }
            double segMargin = segmentUsableWh > 0
                    ? Math.max(0.0, Math.min(100.0, ((segmentUsableWh - segEnergy) / segmentUsableWh) * 100.0))
                    : 0.0;
            if (segMargin < worstMarginPct) {
                worstMarginPct = segMargin;
            }
        }

        if (segments.isEmpty()) {
            worstMarginPct = initialUsableWh > 0 ? 100.0 : 0.0;
        }
        double batteryMarginPct = Math.round(worstMarginPct * 10.0) / 10.0;

        double finalScore = 0.0;
        if (eligible) {
            double batteryMarginScore = batteryMarginPct;

            double proximityScore;
            if (requiredHubId != null && requiredHubId.equals(drone.currentHubId())) {
                proximityScore = 100.0;
            } else if (requiredHubId != null && requiredHubId.equals(drone.homeHubId())) {
                proximityScore = 85.0;
            } else {
                proximityScore = 60.0;
            }

            double payloadCapabilityScore;
            if (requiredPayloadKg <= 0.001) {
                payloadCapabilityScore = 90.0;
            } else {
                double utilizationRatio = requiredPayloadKg / maxPayload;
                payloadCapabilityScore = Math.max(50.0, 100.0 - Math.abs(utilizationRatio - 0.70) * 50.0);
            }

            double totalHours = drone.totalFlightHours() != null ? Math.max(0.0, drone.totalFlightHours()) : 0.0;
            double utilizationBalanceScore;
            if (poolAvgHours <= 1e-6) {
                utilizationBalanceScore = 100.0;
            } else {
                double scale = Math.max(20.0, poolAvgHours);
                utilizationBalanceScore = Math.max(40.0, Math.min(100.0, 80.0 - ((totalHours - poolAvgHours) / scale) * 40.0));
            }

            double maintenanceHealthScore = batteryHealthPct;

            finalScore = (0.30 * batteryMarginScore)
                    + (0.25 * proximityScore)
                    + (0.20 * payloadCapabilityScore)
                    + (0.15 * utilizationBalanceScore)
                    + (0.10 * maintenanceHealthScore);
            finalScore = Math.round(finalScore * 10.0) / 10.0;
        }

        return new ScoredDroneCandidateVm(
                drone.id(),
                drone.registrationNumber(),
                drone.manufacturer(),
                drone.model(),
                maxPayload,
                batteryCapacity,
                maxSegmentEnergyWh,
                batteryMarginPct,
                eligible,
                ineligibilityReason,
                finalScore,
                ineligibilityMessage
        );
    }

    private static String fmt1(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
