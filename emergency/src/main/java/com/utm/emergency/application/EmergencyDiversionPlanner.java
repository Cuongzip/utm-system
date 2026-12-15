package com.utm.emergency.application;

import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;
import com.utm.emergency.api.viewmodel.client.AirspaceCheckPointClientVm;
import com.utm.emergency.api.viewmodel.client.DroneBriefVm;
import com.utm.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.emergency.api.viewmodel.client.HubLocationVm;
import com.utm.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.emergency.application.EmergencyExecutionCache.DiversionSelection;
import com.utm.emergency.application.ResponseExecutorService.ValidationResult;
import com.utm.emergency.domain.model.EmergencyDomainModels.DiversionHubCandidate;
import com.utm.emergency.domain.model.EmergencyDomainModels.DiversionRankingResult;
import com.utm.emergency.domain.model.EmergencyDomainModels.DroneEnergyProfile;
import com.utm.emergency.domain.model.EmergencyDomainModels.PhysicsEnergyResult;
import com.utm.emergency.domain.model.EmergencyDomainModels.RankedDiversionCandidate;
import com.utm.emergency.domain.model.EmergencyDomainModels.Waypoint3D;
import com.utm.emergency.domain.model.EmergencyDomainModels.WindVector;
import com.utm.emergency.domain.model.ResponseAction;
import com.utm.emergency.domain.policy.ContingencyActionValidator;
import com.utm.emergency.infrastructure.client.AirspaceClientService;
import com.utm.emergency.infrastructure.client.HubClientService;
import com.utm.emergency.infrastructure.client.TelemetryClientService;
import com.utm.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.starter.math.GeoMath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@Slf4j
public class EmergencyDiversionPlanner {

    private final HubClientService hubClient;
    private final TelemetryClientService telemetryClient;
    private final AirspaceClientService airspaceClient;
    private final ContingencyActionValidator actionValidator;

    public EmergencyDiversionPlanner(
            HubClientService hubClient,
            TelemetryClientService telemetryClient,
            ObjectProvider<AirspaceClientService> airspaceClientProvider,
            ContingencyActionValidator actionValidator) {
        this.hubClient = hubClient;
        this.telemetryClient = telemetryClient;
        this.airspaceClient = airspaceClientProvider != null ? airspaceClientProvider.getIfAvailable() : null;
        this.actionValidator = actionValidator;
    }

    public ValidationResult validateRth(EmergencyIncident incident, EmergencyExecutionCache cache) {
        if (incident.getFlightId() == null || incident.getFlightId().isBlank()) {
            return new ValidationResult(false, "No flight associated with incident", ResponseAction.LAND);
        }
        double battery = extractBatteryLevel(incident, cache);
        var flightOpt = cache.getFlight(incident.getFlightId());
        if (flightOpt.isEmpty() || flightOpt.get().departureHubId() == null) {
            return new ValidationResult(false, "Departure hub unknown for RTH", ResponseAction.LAND);
        }
        var hubOpt = cache.getHub(flightOpt.get().departureHubId());
        if (hubOpt.isEmpty() || hubOpt.get().latitude() == null || hubOpt.get().longitude() == null) {
            return new ValidationResult(false, "Hub location coordinates unavailable", ResponseAction.LAND);
        }
        hydrateCoordinatesIfMissing(incident, cache);
        if (incident.getLatitude() == null || incident.getLongitude() == null) {
            return new ValidationResult(false, "Current drone position unknown", ResponseAction.LAND);
        }
        FlightSummaryVm flight = flightOpt.get();
        HubLocationVm hub = hubOpt.get();
        if (incident.getGroundRiskBufferM() == null) {
            incident.setGroundRiskBufferM(actionValidator.resolveGroundRiskBufferFloor(flight.groundRiskBufferM(), incident.getAltitude()));
        }
        double altM = incident.getAltitude() != null && incident.getAltitude() > 0.0 ? Math.max(40.0, incident.getAltitude()) : 50.0;
        double currentAltM = incident.getAltitude() != null && incident.getAltitude() > 0.0 ? incident.getAltitude() : altM;
        DroneEnergyProfile profile = toProfile(cache.getDrone(incident.getDroneId()).orElse(null));
        WindVector wind = actionValidator.extractWindVector(incident.getDetectionData());

        double distM = GeoMath.haversineMeters(incident.getLatitude(), incident.getLongitude(), hub.latitude(), hub.longitude());
        double bearingDeg = GeoMath.initialBearingDegrees(incident.getLatitude(), incident.getLongitude(), hub.latitude(), hub.longitude());
        PhysicsEnergyResult directEnergy = actionValidator.evaluatePhysicsEnergy(
                distM, bearingDeg, Math.max(0.0, altM - currentAltM), battery, profile, wind);
        if (!directEnergy.feasible()) {
            incident.setDiversionEnergyMarginPct(directEnergy.marginPct());
            return new ValidationResult(false,
                    "Insufficient battery for RTH (needed " + Math.round(directEnergy.requiredPct()) + "%, have " + Math.round(battery) + "%)",
                    ResponseAction.LAND);
        }
        List<List<Double>> plannedCoords = flight.plannedRoute() != null ? flight.plannedRoute().coordinates() : null;
        List<Waypoint3D> backtrackPts = actionValidator.buildBacktrackPoints(
                plannedCoords, incident.getLatitude(), incident.getLongitude(), altM, hub.latitude(), hub.longitude());
        if (backtrackPts.size() >= 2) {
            Boolean btSafe = checkPathSafe(backtrackPts);
            if (!Boolean.FALSE.equals(btSafe)) {
                PhysicsEnergyResult btEnergy = actionValidator.evaluatePathPhysicsEnergy(backtrackPts, currentAltM, battery, profile, wind);
                if (Boolean.TRUE.equals(btSafe)) incident.setDiversionAirspaceVerified(true);
                incident.setDiversionEnergyMarginPct(btEnergy.marginPct());
                if (!btEnergy.feasible()) {
                    return new ValidationResult(false,
                            "Insufficient battery for backtrack RTH (needed " + Math.round(btEnergy.requiredPct()) + "%, have " + Math.round(battery) + "%)",
                            ResponseAction.LAND);
                }
                attachRthRouteData(incident, "BACKTRACK", backtrackPts);
                return new ValidationResult(true, "RTH feasible via backtrack corridor", ResponseAction.RTH);
            }
        }
        List<Waypoint3D> directPts = actionValidator.buildTwoPhaseDirectPoints(
                incident.getLatitude(), incident.getLongitude(), altM, hub.latitude(), hub.longitude());
        Boolean directSafe = checkPathSafe(directPts);
        if (Boolean.FALSE.equals(directSafe)) {
            incident.setDiversionAirspaceVerified(false);
            return new ValidationResult(false, "RTH path intersects restricted airspace", ResponseAction.DIVERT);
        }
        if (Boolean.TRUE.equals(directSafe)) incident.setDiversionAirspaceVerified(true);
        incident.setDiversionEnergyMarginPct(directEnergy.marginPct());
        attachRthRouteData(incident, "DIRECT", directPts);
        return new ValidationResult(true, "RTH feasible", ResponseAction.RTH);
    }

    public ValidationResult validateDivert(EmergencyIncident incident, EmergencyExecutionCache cache) {
        double battery = extractBatteryLevel(incident, cache);
        hydrateCoordinatesIfMissing(incident, cache);
        if (incident.getLatitude() == null || incident.getLongitude() == null) {
            return new ValidationResult(false, "Position unknown for divert", ResponseAction.LAND);
        }
        List<HubLocationVm> rawHubs = cache.getActiveHubs();
        if (rawHubs == null || rawHubs.isEmpty()) {
            return new ValidationResult(false, "No active safe zones available", ResponseAction.LAND);
        }
        DiversionSelection selected = selectBestDiversion(incident, rawHubs, battery, cache);
        if (selected == null) {
            return new ValidationResult(false, determineDiversionFailureReason(incident, rawHubs, battery, cache), ResponseAction.LAND);
        }
        cache.setSelectedDiversion(selected);
        incident.setDiversionHubId(selected.hub().id());
        incident.setDiversionAirspaceVerified(selected.airspaceVerified());
        incident.setDiversionEnergyMarginPct(selected.energy().marginPct());
        return new ValidationResult(true, "Safe zone diversion feasible", ResponseAction.DIVERT);
    }

    public Map<String, Object> buildCommandParameters(EmergencyIncident incident, ResponseAction action, EmergencyExecutionCache cache) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (action == ResponseAction.DIVERT && incident.getLatitude() != null && incident.getLongitude() != null) {
            DiversionSelection sel = cache.getSelectedDiversion();
            HubLocationVm targetHub = sel != null && (incident.getDiversionHubId() == null || incident.getDiversionHubId().equals(sel.hub().id()))
                    ? sel.hub() : findActiveHubById(incident.getDiversionHubId(), cache);
            List<Waypoint3D> waypoints = (sel != null && targetHub != null && targetHub.id().equals(sel.hub().id())) ? sel.verifiedWaypoints() : null;
            if (targetHub == null && hubClient != null) {
                sel = selectBestDiversion(incident, cache.getActiveHubs(), extractBatteryLevel(incident, cache), cache);
                if (sel != null) {
                    targetHub = sel.hub();
                    waypoints = sel.verifiedWaypoints();
                    cache.setSelectedDiversion(sel);
                    incident.setDiversionHubId(targetHub.id());
                    incident.setDiversionAirspaceVerified(sel.airspaceVerified());
                    incident.setDiversionEnergyMarginPct(sel.energy().marginPct());
                }
            }
            if (targetHub != null) {
                double alt = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
                params.put("targetHubId", targetHub.id());
                params.put("latitude", targetHub.latitude());
                params.put("longitude", targetHub.longitude());
                params.put("altitude", alt);
                List<Waypoint3D> effectivePts = (waypoints != null && waypoints.size() >= 2) ? waypoints
                        : actionValidator.buildTwoPhaseDirectPoints(incident.getLatitude(), incident.getLongitude(), Math.max(alt, 40.0),
                                targetHub.latitude(), targetHub.longitude());
                params.put("waypoints", serializeWaypoints(effectivePts));
            }
        } else if (action == ResponseAction.RTH && incident.getFlightId() != null && !incident.getFlightId().isBlank()) {
            cache.getFlight(incident.getFlightId()).filter(f -> f.departureHubId() != null)
                    .flatMap(f -> cache.getHub(f.departureHubId()))
                    .filter(h -> h.latitude() != null && h.longitude() != null)
                    .ifPresent(h -> { params.put("targetHubId", h.id()); params.put("latitude", h.latitude()); params.put("longitude", h.longitude()); });
            Map<String, Object> data = incident.getDetectionData();
            if (data != null && data.get("rthMode") instanceof String m && !m.isBlank()
                    && data.get("backtrackWaypoints") instanceof List<?> wps && wps.size() >= 2) {
                params.put("rthMode", m);
                params.put("waypoints", wps);
            }
        } else if (action == ResponseAction.DESCEND) {
            params.put("targetAltitude", actionValidator.computeDescendTargetAltitude(incident.getAltitude()));
        } else if (action == ResponseAction.CLIMB) {
            params.put("targetAltitude", actionValidator.computeClimbTargetAltitude(incident.getAltitude()));
        }
        return params;
    }

    private DiversionSelection selectBestDiversion(
            EmergencyIncident incident, List<HubLocationVm> rawHubs, double batteryPct, EmergencyExecutionCache cache) {
        double altM = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
        double safeTransitAltM = Math.max(altM, 40.0);
        double currentAltM = incident.getAltitude() != null && incident.getAltitude() > 0.0 ? incident.getAltitude() : altM;
        DiversionRankingResult ranking = rankHubs(incident, rawHubs, Math.max(0.0, safeTransitAltM - currentAltM), batteryPct, cache);
        Map<String, HubLocationVm> byId = new LinkedHashMap<>();
        rawHubs.stream().filter(h -> h != null && h.id() != null).forEach(h -> byId.putIfAbsent(h.id(), h));
        for (RankedDiversionCandidate c : ranking.candidates()) {
            List<Waypoint3D> path = actionValidator.buildTwoPhaseDirectPoints(
                    incident.getLatitude(), incident.getLongitude(), safeTransitAltM, c.hub().latitude(), c.hub().longitude());
            Boolean safe = checkPathSafe(path);
            if (Boolean.FALSE.equals(safe)) continue;
            HubLocationVm vm = byId.get(c.hub().id());
            if (vm != null) return new DiversionSelection(vm, c.energy(), Boolean.TRUE.equals(safe), path);
        }
        return null;
    }

    private String determineDiversionFailureReason(
            EmergencyIncident incident, List<HubLocationVm> rawHubs, double batteryPct, EmergencyExecutionCache cache) {
        double altM = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
        double currentAltM = incident.getAltitude() != null && incident.getAltitude() > 0.0 ? incident.getAltitude() : altM;
        DiversionRankingResult ranking = rankHubs(incident, rawHubs, Math.max(0.0, Math.max(altM, 40.0) - currentAltM), batteryPct, cache);
        if (!ranking.hasCapacityEligible()) return "No active safe zone with available capacity";
        if (ranking.candidates().isEmpty()) {
            return ranking.failedBattery() ? "Insufficient battery to divert to reachable hub" : "No safe zone available";
        }
        return "No airspace-clear active safe zone available";
    }

    private DiversionRankingResult rankHubs(
            EmergencyIncident incident, List<HubLocationVm> rawHubs, double climbDeltaM, double batteryPct, EmergencyExecutionCache cache) {
        List<DiversionHubCandidate> candidates = rawHubs.stream()
                .filter(h -> h != null && h.latitude() != null && h.longitude() != null)
                .map(h -> new DiversionHubCandidate(h.id(), h.latitude(), h.longitude(), h.status(),
                        h.maxSimultaneousDrones(), h.occupiedDrones(), h.emiHazardPresent(), h.geometryCompliant()))
                .toList();
        return actionValidator.rankFeasibleDiversionHubs(incident.getLatitude(), incident.getLongitude(), climbDeltaM,
                batteryPct, toProfile(cache.getDrone(incident.getDroneId()).orElse(null)),
                actionValidator.extractWindVector(incident.getDetectionData()), candidates);
    }

    private Boolean checkPathSafe(List<Waypoint3D> pts) {
        if (airspaceClient == null) return null;
        List<AirspaceCheckPointClientVm> vmPts = pts.stream().map(p -> new AirspaceCheckPointClientVm(p.lat(), p.lon(), p.alt())).toList();
        Optional<AirspaceCheckPathResponseVm> res = airspaceClient.checkPath(new AirspaceCheckPathRequestVm(vmPts, 200.0));
        return res != null && res.isPresent() ? res.get().safe() : null;
    }

    private void hydrateCoordinatesIfMissing(EmergencyIncident incident, EmergencyExecutionCache cache) {
        if (incident == null || (incident.getLatitude() != null && incident.getLongitude() != null)
                || telemetryClient == null || incident.getDroneId() == null || incident.getDroneId().isBlank()) return;
        try {
            cache.getLatestTelemetry(incident.getDroneId()).ifPresent(latest -> {
                if (latest.latitude() != null && latest.longitude() != null) {
                    incident.setLatitude(latest.latitude());
                    incident.setLongitude(latest.longitude());
                    if (incident.getAltitude() == null && latest.getEffectiveAltitudeAgl() != null) {
                        incident.setAltitude(latest.getEffectiveAltitudeAgl());
                    }
                }
            });
        } catch (Exception ex) {
            log.debug("Could not hydrate missing incident coordinates for drone {}: {}", incident.getDroneId(), ex.getMessage());
        }
    }

    private double extractBatteryLevel(EmergencyIncident incident, EmergencyExecutionCache cache) {
        Double fromData = actionValidator.extractBatteryFromData(incident != null ? incident.getDetectionData() : null);
        if (fromData != null) return fromData;
        if (telemetryClient != null && incident != null && incident.getDroneId() != null && !incident.getDroneId().isBlank()) {
            try {
                Optional<TelemetryStreamVm> latest = cache.getLatestTelemetry(incident.getDroneId());
                if (latest.isPresent() && latest.get().batteryPercentage() != null) return latest.get().batteryPercentage();
            } catch (Exception ex) {
                log.debug("Could not fetch telemetry battery for drone {}: {}", incident.getDroneId(), ex.getMessage());
            }
        }
        return 50.0;
    }

    private HubLocationVm findActiveHubById(String hubId, EmergencyExecutionCache cache) {
        if (hubClient == null || hubId == null || hubId.isBlank()) return null;
        return cache.getActiveHubs().stream()
                .filter(h -> h != null && hubId.equals(h.id()) && h.latitude() != null && h.longitude() != null)
                .findFirst().orElse(null);
    }

    private static DroneEnergyProfile toProfile(DroneBriefVm d) {
        return d == null ? DroneEnergyProfile.defaults()
                : new DroneEnergyProfile(d.batteryCapacityWh(), d.batteryHealthPct(), d.hoverPowerW(),
                        d.cruisePowerW(), d.cruiseSpeedMs(), d.windToleranceMs());
    }

    private static List<Map<String, Object>> serializeWaypoints(List<Waypoint3D> pts) {
        List<Map<String, Object>> list = new ArrayList<>(pts.size());
        for (Waypoint3D pt : pts) list.add(Map.of("lat", pt.lat(), "lon", pt.lon(), "alt", pt.alt()));
        return list;
    }

    private static void attachRthRouteData(EmergencyIncident incident, String mode, List<Waypoint3D> pts) {
        Map<String, Object> data = incident.getDetectionData() != null ? new LinkedHashMap<>(incident.getDetectionData()) : new LinkedHashMap<>();
        data.put("rthMode", mode);
        data.put("backtrackWaypoints", serializeWaypoints(pts));
        incident.setDetectionData(data);
    }
}
