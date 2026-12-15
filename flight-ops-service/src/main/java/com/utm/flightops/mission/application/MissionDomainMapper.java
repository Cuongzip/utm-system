package com.utm.flightops.mission.application;

import com.utm.flightops.fleet.api.DroneScoringCandidateInput;
import com.utm.flightops.fleet.api.LegEnergySpecInput;
import com.utm.flightops.fleet.api.ScoredCandidateOutput;
import com.utm.flightops.mission.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.mission.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.mission.api.viewmodel.fleet.ScoredDroneCandidateVm;
import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionHubNode;
import com.utm.flightops.mission.domain.model.MissionLegDomain;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.flightops.mission.domain.model.WaypointType;
import com.utm.flightops.mission.infrastructure.persistence.entity.Mission;
import com.utm.flightops.mission.infrastructure.persistence.entity.Waypoint;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class MissionDomainMapper {

    private MissionDomainMapper() {
    }

    static MissionWaypointNode toWaypointNode(Waypoint wp) {
        if (wp == null) {
            return null;
        }
        WaypointType wpType = wp.getWaypointType() != null ? wp.getWaypointType()
                : (wp.getHubId() != null && !wp.getHubId().isBlank() ? WaypointType.HUB : WaypointType.COORDINATE);
        return new MissionWaypointNode(
                wp.getId(), wp.getSequence(), wp.getName(), wpType,
                wp.getLatitude(), wp.getLongitude(), wp.getAltitude(),
                wp.getSpeedToWaypoint(), wp.getHeadingAtWaypoint(), wp.getTurnRadius(),
                wp.getWaitForConfirmation(), wp.getHubId(), wp.getStopoverType(),
                wp.getGroundTimeMinutes(), wp.getPayloadDeltaKg(), wp.getHoverDurationSec(),
                wp.getActions() != null ? new HashMap<>(wp.getActions()) : null,
                wp.getConditions() != null ? new HashMap<>(wp.getConditions()) : null);
    }

    static List<MissionWaypointNode> toWaypointNodes(List<Waypoint> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return List.of();
        }
        List<MissionWaypointNode> nodes = new ArrayList<>(waypoints.size());
        for (Waypoint wp : waypoints) {
            nodes.add(toWaypointNode(wp));
        }
        return nodes;
    }

    static Waypoint toWaypointEntity(Mission mission, MissionWaypointNode node) {
        Waypoint wp = new Waypoint();
        wp.setId(node.id());
        wp.setMission(mission);
        wp.setSequence(node.sequence());
        wp.setName(node.name());
        wp.setWaypointType(node.waypointType());
        wp.setLatitude(node.latitude());
        wp.setLongitude(node.longitude());
        wp.setAltitude(node.altitude());
        wp.setSpeedToWaypoint(node.speedToWaypoint());
        wp.setHeadingAtWaypoint(node.headingAtWaypoint());
        wp.setTurnRadius(node.turnRadius());
        wp.setWaitForConfirmation(node.waitForConfirmation());
        wp.setHubId(node.hubId());
        wp.setStopoverType(node.stopoverType());
        wp.setGroundTimeMinutes(node.groundTimeMinutes());
        wp.setPayloadDeltaKg(node.payloadDeltaKg());
        wp.setHoverDurationSec(node.hoverDurationSec());
        wp.setActions(node.actions() != null ? new HashMap<>(node.actions()) : null);
        wp.setConditions(node.conditions() != null ? new HashMap<>(node.conditions()) : null);
        return wp;
    }

    static MissionHubNode toHubNode(HubBriefVm hub) {
        if (hub == null) {
            return null;
        }
        return new MissionHubNode(
                hub.id(), hub.code(), hub.name(), hub.latitude(), hub.longitude(),
                hub.status(), hub.maxSimultaneousDrones());
    }

    static HubBriefVm toHubVm(MissionHubNode node, Map<String, HubBriefVm> originals) {
        if (node == null) {
            return null;
        }
        HubBriefVm existing = originals != null ? originals.get(node.id()) : null;
        if (existing != null) {
            return existing;
        }
        return new HubBriefVm(
                node.id(), node.code(), node.name(), node.latitude(), node.longitude(),
                null, node.status(), node.maxConcurrentFlights());
    }

    static Map<String, MissionHubNode> toHubNodeMap(Map<String, HubBriefVm> hubMap) {
        if (hubMap == null || hubMap.isEmpty()) {
            return Map.of();
        }
        Map<String, MissionHubNode> result = new LinkedHashMap<>(hubMap.size());
        for (Map.Entry<String, HubBriefVm> e : hubMap.entrySet()) {
            if (e.getValue() != null) {
                result.put(e.getKey(), toHubNode(e.getValue()));
            }
        }
        return result;
    }

    static List<MissionHubNode> toHubNodes(List<HubBriefVm> hubs) {
        if (hubs == null || hubs.isEmpty()) {
            return List.of();
        }
        List<MissionHubNode> result = new ArrayList<>(hubs.size());
        for (HubBriefVm hub : hubs) {
            if (hub != null) {
                result.add(toHubNode(hub));
            }
        }
        return result;
    }

    static DroneEnergyProfile toDroneProfile(DroneBriefVm drone) {
        if (drone == null) {
            return null;
        }
        return new DroneEnergyProfile(
                drone.id(), drone.registrationNumber(), drone.manufacturer(), drone.model(),
                drone.status(), drone.homeHubId(), drone.currentHubId(),
                drone.batteryCapacityWh(), drone.currentBatteryPct(), drone.maxPayload(),
                drone.hoverPowerW(), drone.cruisePowerW(), drone.cruiseSpeedMs(),
                drone.batteryHealthPct(), drone.windToleranceMs(), drone.maxFlightTimeMin(),
                drone.maxRangeM(), null, null,
                drone.totalFlightHours(), drone.capabilities());
    }

    static List<DroneEnergyProfile> toDroneProfiles(List<DroneBriefVm> drones) {
        if (drones == null || drones.isEmpty()) {
            return List.of();
        }
        List<DroneEnergyProfile> profiles = new ArrayList<>(drones.size());
        for (DroneBriefVm d : drones) {
            if (d != null) {
                profiles.add(toDroneProfile(d));
            }
        }
        return profiles;
    }

    static MissionLegDomain toLegDomain(PlannedLegSpec spec) {
        return new MissionLegDomain(
                spec.legIndex(), spec.departureHubId(), spec.arrivalHubId(),
                spec.stopoverType(), spec.groundTimeMinutes(), spec.payloadWeightKg(),
                spec.distanceMeters(), spec.totalHoverSeconds(), spec.estimatedEnergyWh(),
                toWaypointNodes(spec.waypoints()));
    }

    static List<MissionLegDomain> toLegDomains(List<PlannedLegSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return List.of();
        }
        List<MissionLegDomain> result = new ArrayList<>(specs.size());
        for (PlannedLegSpec spec : specs) {
            result.add(toLegDomain(spec));
        }
        return result;
    }

    static PlannedLegSpec toPlannedLegSpec(Mission mission, MissionLegDomain leg, List<Waypoint> originalWaypoints) {
        Map<String, Waypoint> byId = new HashMap<>();
        if (originalWaypoints != null) {
            for (Waypoint wp : originalWaypoints) {
                if (wp != null && wp.getId() != null) {
                    byId.put(wp.getId(), wp);
                }
            }
        }
        List<Waypoint> wps = new ArrayList<>(leg.waypoints().size());
        for (MissionWaypointNode node : leg.waypoints()) {
            Waypoint existing = node.id() != null ? byId.get(node.id()) : null;
            wps.add(existing != null ? existing : toWaypointEntity(mission, node));
        }
        return new PlannedLegSpec(
                leg.legIndex(), leg.departureHubId(), leg.arrivalHubId(),
                leg.stopoverType(), leg.groundTimeMinutes(), leg.payloadWeightKg(),
                leg.distanceMeters(), leg.totalHoverSeconds(), leg.estimatedEnergyWh(),
                List.copyOf(wps));
    }

    static List<DroneScoringCandidateInput> toScoringCandidates(List<DroneBriefVm> drones) {
        if (drones == null || drones.isEmpty()) {
            return List.of();
        }
        List<DroneScoringCandidateInput> inputs = new ArrayList<>(drones.size());
        for (DroneBriefVm d : drones) {
            if (d != null) {
                inputs.add(new DroneScoringCandidateInput(
                        d.id(), d.registrationNumber(), d.manufacturer(), d.model(),
                        d.status(), d.homeHubId(), d.currentHubId(),
                        d.batteryCapacityWh(), d.currentBatteryPct(), d.maxPayload(),
                        d.hoverPowerW(), d.cruisePowerW(), d.cruiseSpeedMs(),
                        d.batteryHealthPct(), d.totalFlightHours(), d.capabilities()));
            }
        }
        return inputs;
    }

    static LegEnergySpecInput toLegEnergySpec(PlannedLegSpec spec) {
        return new LegEnergySpecInput(
                spec.legIndex(), spec.departureHubId(), spec.arrivalHubId(),
                spec.distanceMeters(), spec.totalHoverSeconds(), spec.payloadWeightKg(),
                spec.stopoverType() != null && spec.stopoverType().resetsBattery());
    }

    static List<LegEnergySpecInput> toLegEnergySpecs(List<PlannedLegSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return List.of();
        }
        List<LegEnergySpecInput> result = new ArrayList<>(specs.size());
        for (PlannedLegSpec spec : specs) {
            result.add(toLegEnergySpec(spec));
        }
        return result;
    }

    static ScoredDroneCandidateVm toCandidateVm(ScoredCandidateOutput score) {
        LocalizedMessageVm msg = score.ineligibilityCode() != null
                ? new LocalizedMessageVm(score.ineligibilityCode(), score.ineligibilityParams(), score.ineligibilityReason())
                : null;
        return new ScoredDroneCandidateVm(
                score.droneId(), score.registrationNumber(), score.manufacturer(), score.model(),
                score.maxPayloadKg(), score.batteryCapacityWh(),
                score.estimatedEnergyWh(), score.estimatedRemainingBatteryPct(),
                score.eligible(), score.ineligibilityReason(), score.finalScore(), msg);
    }

    static List<ScoredDroneCandidateVm> toCandidateVms(List<ScoredCandidateOutput> scores) {
        List<ScoredDroneCandidateVm> vms = new ArrayList<>(scores.size());
        for (ScoredCandidateOutput s : scores) {
            vms.add(toCandidateVm(s));
        }
        return vms;
    }
}
