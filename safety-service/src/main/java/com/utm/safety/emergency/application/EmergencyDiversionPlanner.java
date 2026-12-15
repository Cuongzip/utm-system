package com.utm.safety.emergency.application;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathRequestVm;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPointClientVm;
import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.api.viewmodel.client.HubLocationVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.application.EmergencyExecutionCache.DiversionSelection;
import com.utm.safety.emergency.application.ResponseExecutorService.ValidationResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DiversionHubCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DiversionRankingResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.DroneEnergyProfile;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.PhysicsEnergyResult;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.RankedDiversionCandidate;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.Waypoint3D;
import com.utm.safety.emergency.domain.model.EmergencyDomainModels.WindVector;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.policy.ContingencyActionValidator;
import com.utm.safety.emergency.infrastructure.client.AirspaceClientService;
import com.utm.safety.emergency.infrastructure.client.HubClientService;
import com.utm.safety.emergency.infrastructure.client.TelemetryClientService;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.starter.math.GeoMath;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@Slf4j
public class EmergencyDiversionPlanner {

    private enum PathAirspaceStatus { CLEAR, BLOCKED, DEGRADED, NOT_CONFIGURED }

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
        cache.hydrateCoordinatesIfMissing(incident);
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
        DroneEnergyProfile profile = EmergencyExecutionCache.toEnergyProfile(cache.getDrone(incident.getDroneId()).orElse(null));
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
            PathAirspaceStatus btStatus = checkPathStatus(backtrackPts);
            if (btStatus == PathAirspaceStatus.DEGRADED) {
                incident.setDiversionAirspaceVerified(false);
                return new ValidationResult(false, "Airspace service degraded; cannot verify safe RTH corridor", ResponseAction.LAND);
            }
            if (btStatus != PathAirspaceStatus.BLOCKED) {
                PhysicsEnergyResult btEnergy = actionValidator.evaluatePathPhysicsEnergy(backtrackPts, currentAltM, battery, profile, wind);
                if (btStatus == PathAirspaceStatus.CLEAR) incident.setDiversionAirspaceVerified(true);
                incident.setDiversionEnergyMarginPct(btEnergy.marginPct());
                if (!btEnergy.feasible()) {
                    return new ValidationResult(false,
                            "Insufficient battery for backtrack RTH (needed " + Math.round(btEnergy.requiredPct()) + "%, have " + Math.round(battery) + "%)",
                            ResponseAction.LAND);
                }
                EmergencyExecutionCache.attachRthRouteData(incident, "BACKTRACK", backtrackPts);
                return new ValidationResult(true, "RTH feasible via backtrack corridor", ResponseAction.RTH);
            }
        }
        List<Waypoint3D> directPts = actionValidator.buildTwoPhaseDirectPoints(
                incident.getLatitude(), incident.getLongitude(), altM, hub.latitude(), hub.longitude());
        PathAirspaceStatus directStatus = checkPathStatus(directPts);
        if (directStatus == PathAirspaceStatus.BLOCKED) {
            incident.setDiversionAirspaceVerified(false);
            return new ValidationResult(false, "RTH path intersects restricted airspace", ResponseAction.DIVERT);
        }
        if (directStatus == PathAirspaceStatus.DEGRADED) {
            incident.setDiversionAirspaceVerified(false);
            return new ValidationResult(false, "Airspace service degraded; cannot verify safe RTH corridor", ResponseAction.LAND);
        }
        if (directStatus == PathAirspaceStatus.CLEAR) incident.setDiversionAirspaceVerified(true);
        incident.setDiversionEnergyMarginPct(directEnergy.marginPct());
        EmergencyExecutionCache.attachRthRouteData(incident, "DIRECT", directPts);
        return new ValidationResult(true, "RTH feasible", ResponseAction.RTH);
    }

    public ValidationResult validateDivert(EmergencyIncident incident, EmergencyExecutionCache cache) {
        double battery = extractBatteryLevel(incident, cache);
        cache.hydrateCoordinatesIfMissing(incident);
        if (incident.getLatitude() == null || incident.getLongitude() == null) {
            return new ValidationResult(false, "Position unknown for divert", ResponseAction.LAND);
        }
        List<HubLocationVm> rawHubs = cache.getActiveHubs();
        if (rawHubs == null || rawHubs.isEmpty()) {
            return new ValidationResult(false, "No active safe zones available", ResponseAction.LAND);
        }
        boolean[] airspaceDegraded = {false};
        DiversionSelection selected = selectBestDiversion(incident, rawHubs, battery, cache, airspaceDegraded);
        if (selected == null) {
            String reason = airspaceDegraded[0]
                    ? "Airspace service degraded; cannot verify safe diversion corridor"
                    : determineDiversionFailureReason(incident, rawHubs, battery, cache);
            return new ValidationResult(false, reason, ResponseAction.LAND);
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
                    ? sel.hub() : cache.findActiveHubById(incident.getDiversionHubId());
            List<Waypoint3D> waypoints = (sel != null && targetHub != null && targetHub.id().equals(sel.hub().id())) ? sel.verifiedWaypoints() : null;
            if (targetHub == null && hubClient != null) {
                sel = selectBestDiversion(incident, cache.getActiveHubs(), extractBatteryLevel(incident, cache), cache, new boolean[1]);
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
                params.put("waypoints", EmergencyExecutionCache.serializeWaypoints(effectivePts));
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
            EmergencyIncident incident, List<HubLocationVm> rawHubs, double batteryPct,
            EmergencyExecutionCache cache, boolean[] airspaceDegraded) {
        double altM = incident.getAltitude() != null ? Math.max(30.0, incident.getAltitude()) : 50.0;
        double safeTransitAltM = Math.max(altM, 40.0);
        double currentAltM = incident.getAltitude() != null && incident.getAltitude() > 0.0 ? incident.getAltitude() : altM;
        DiversionRankingResult ranking = rankHubs(incident, rawHubs, Math.max(0.0, safeTransitAltM - currentAltM), batteryPct, cache);
        Map<String, HubLocationVm> byId = new LinkedHashMap<>();
        rawHubs.stream().filter(h -> h != null && h.id() != null).forEach(h -> byId.putIfAbsent(h.id(), h));
        for (RankedDiversionCandidate c : ranking.candidates()) {
            List<Waypoint3D> path = actionValidator.buildTwoPhaseDirectPoints(
                    incident.getLatitude(), incident.getLongitude(), safeTransitAltM, c.hub().latitude(), c.hub().longitude());
            PathAirspaceStatus status = checkPathStatus(path);
            if (status == PathAirspaceStatus.BLOCKED) continue;
            if (status == PathAirspaceStatus.DEGRADED) {
                incident.setDiversionAirspaceVerified(false);
                if (airspaceDegraded != null && airspaceDegraded.length > 0) airspaceDegraded[0] = true;
                return null;
            }
            HubLocationVm vm = byId.get(c.hub().id());
            if (vm != null) return new DiversionSelection(vm, c.energy(), status == PathAirspaceStatus.CLEAR, path);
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
                batteryPct, EmergencyExecutionCache.toEnergyProfile(cache.getDrone(incident.getDroneId()).orElse(null)),
                actionValidator.extractWindVector(incident.getDetectionData()), candidates);
    }

    private PathAirspaceStatus checkPathStatus(List<Waypoint3D> pts) {
        if (airspaceClient == null) return PathAirspaceStatus.NOT_CONFIGURED;
        List<AirspaceCheckPointClientVm> vmPts = pts.stream().map(p -> new AirspaceCheckPointClientVm(p.lat(), p.lon(), p.alt())).toList();
        AirspaceCheckPathRequestVm req = new AirspaceCheckPathRequestVm(vmPts, 200.0);
        DegradedData<Optional<AirspaceCheckPathResponseVm>> res = airspaceClient.checkPathWithStatus(req);
        if (res == null) {
            Optional<AirspaceCheckPathResponseVm> legacy = airspaceClient.checkPath(req);
            return (legacy != null && legacy.isPresent())
                    ? (legacy.get().safe() ? PathAirspaceStatus.CLEAR : PathAirspaceStatus.BLOCKED)
                    : PathAirspaceStatus.DEGRADED;
        }
        if (res.isDegraded() || res.data() == null || res.data().isEmpty()) return PathAirspaceStatus.DEGRADED;
        return res.data().get().safe() ? PathAirspaceStatus.CLEAR : PathAirspaceStatus.BLOCKED;
    }

    private double extractBatteryLevel(EmergencyIncident incident, EmergencyExecutionCache cache) {
        Double fromData = actionValidator.extractBatteryFromData(incident != null ? incident.getDetectionData() : null);
        if (fromData != null) return fromData;
        if (telemetryClient != null && incident != null && incident.getDroneId() != null && !incident.getDroneId().isBlank()) {
            try {
                Optional<TelemetryStreamVm> latest = cache.getLatestTelemetry(incident.getDroneId());
                if (latest.isPresent() && latest.get().batteryPercentage() != null) return latest.get().batteryPercentage();
            } catch (Exception ex) { log.debug("Could not fetch telemetry battery for drone {}: {}", incident.getDroneId(), ex.getMessage()); }
        }
        return 50.0;
    }
}
