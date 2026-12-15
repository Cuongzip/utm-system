package com.utm.intelligence.foresight.application;

import com.utm.intelligence.foresight.api.viewmodel.LatLonVm;
import com.utm.intelligence.foresight.domain.LateralBypassPlanner;
import com.utm.intelligence.foresight.domain.RouteWaypointExtractor;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.AgentState;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.BypassSelection;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;
import com.utm.intelligence.shared.model.FlightClientVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class ForesightLateralResolutionHelper {

    private final IntelligenceInteropClientService interopClient;
    private final ForesightStateGatherer stateGatherer;
    private final LateralBypassPlanner bypassPlanner;
    private final ForesightAirspaceSafetyAdapter safetyAdapter;

    public ForesightLateralResolutionHelper(
            IntelligenceInteropClientService interopClient,
            ForesightStateGatherer stateGatherer,
            LateralBypassPlanner bypassPlanner,
            ForesightAirspaceSafetyAdapter safetyAdapter) {
        this.interopClient = interopClient;
        this.stateGatherer = stateGatherer;
        this.bypassPlanner = bypassPlanner;
        this.safetyAdapter = safetyAdapter;
    }

    public BypassSelection resolveLateralSelection(
            String objectId, FlightClientVm flight, String partnerFlightId, double curLat, double curLon,
            double baseCruiseAlt, double curHeading, double offsetMag,
            List<AgentState> precomputedStates, LatLonVm conflictLocation) {
        List<List<Double>> plannedCoords = flight.plannedRoute() != null ? flight.plannedRoute().coordinates() : null;
        List<List<Double>> contingencyCoords = flight.contingencyRoute() != null
                ? flight.contingencyRoute().coordinates() : null;
        boolean contingency = RouteWaypointExtractor.isContingencyFlight(flight.status(), "");
        List<GeoPoint> remainingWps = RouteWaypointExtractor.extractRemainingWaypoints(
                plannedCoords, contingencyCoords, curLat, curLon, curHeading, contingency, "", false);
        double forwardM = !remainingWps.isEmpty()
                ? Math.max(450.0, Math.min(2500.0, ForesightGeoMath.haversineMeters(
                        curLat, curLon, remainingWps.getFirst().lat(), remainingWps.getFirst().lon())))
                : 600.0;
        List<AgentState> liveTrafficStates = precomputedStates != null
                ? precomputedStates : stateGatherer.gatherNowState();
        AgentState selfState = ForesightGeoMath.findStateById(liveTrafficStates, objectId);
        GeoPoint cpaHint = conflictLocation != null
                ? new GeoPoint(conflictLocation.lat(), conflictLocation.lon()) : null;
        if (cpaHint == null && selfState != null && partnerFlightId != null && !partnerFlightId.isBlank()) {
            AgentState partnerState = ForesightGeoMath.findStateById(liveTrafficStates, "flight:" + partnerFlightId);
            if (partnerState != null && partnerState.object() != null) {
                cpaHint = new GeoPoint(
                        (selfState.object().lat() + partnerState.object().lat()) * 0.5,
                        (selfState.object().lon() + partnerState.object().lon()) * 0.5);
            }
        }
        if (cpaHint == null && selfState != null) {
            cpaHint = ForesightGeoMath.findNearestTrafficMidpoint(selfState.object(), liveTrafficStates);
        }
        return bypassPlanner.chooseSafeLateralBypass(
                objectId, curLat, curLon, baseCruiseAlt, curHeading, forwardM, offsetMag, cpaHint,
                liveTrafficStates, remainingWps, true,
                ForesightVmMapper.toDomainZones(interopClient.getActiveAirspaceZones()), null, null, safetyAdapter);
    }
}
