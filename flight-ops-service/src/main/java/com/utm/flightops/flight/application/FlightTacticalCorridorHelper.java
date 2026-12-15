package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;

import java.util.List;
import java.util.Optional;

final class FlightTacticalCorridorHelper {

    private FlightTacticalCorridorHelper() {
    }

    static List<List<Double>> buildDivertCorridor(
            FlightContingencyCalculator contingencyCalculator,
            Flight target, Optional<TelemetryBriefVm> latestTel, HubBriefVm divertHub) {
        double cruiseAlt = target.getCruisingAltitudeM() != null && target.getCruisingAltitudeM() > 0
                ? target.getCruisingAltitudeM() : HubRouteAnchoringEngine.DEFAULT_CRUISING_ALT_AGL;
        List<List<Double>> existing = FlightRouteAndTelemetrySupport.parseRouteCoordinates(target.getPlannedRoute());
        Double fbLon = !existing.isEmpty() && existing.getFirst() != null && existing.getFirst().size() >= 2
                ? existing.getFirst().get(0) : null;
        Double fbLat = !existing.isEmpty() && existing.getFirst() != null && existing.getFirst().size() >= 2
                ? existing.getFirst().get(1) : null;
        Double curLat = latestTel.map(TelemetryBriefVm::latitude).orElse(fbLat);
        Double curLon = latestTel.map(TelemetryBriefVm::longitude).orElse(fbLon);
        if (curLat == null || curLon == null) {
            return List.of();
        }
        double curAlt = latestTel.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a > 0.0).orElse(cruiseAlt);
        double safeAlt = Math.max(curAlt, Math.max(cruiseAlt, 40.0));
        return contingencyCalculator.buildTwoPhaseContingencyCorridor(
                curLat, curLon, safeAlt, divertHub.location().lat(), divertHub.location().lng());
    }

    static List<List<Double>> resolveRthCorridor(
            HubRouteAnchoringEngine anchoringEngine,
            FlightContingencyCalculator contingencyCalculator,
            Flight target, List<List<Double>> explicitCorridor,
            Optional<TelemetryBriefVm> latestTel, Optional<HubBriefVm> depHubOpt) {
        double baseCruiseAlt = target.getCruisingAltitudeM() != null && target.getCruisingAltitudeM() > 0
                ? target.getCruisingAltitudeM() : HubRouteAnchoringEngine.DEFAULT_CRUISING_ALT_AGL;
        List<List<Double>> normalized = anchoringEngine.normalizeExplicitRthCorridor(explicitCorridor, baseCruiseAlt);
        if (normalized.size() >= 2) {
            return normalized;
        }
        List<List<Double>> existing = FlightRouteAndTelemetrySupport.parseRouteCoordinates(target.getPlannedRoute());
        Double depLat = depHubOpt.filter(FlightRouteAndTelemetrySupport::hasValidCoordinates)
                .map(h -> h.location().lat()).orElse(null);
        Double depLon = depHubOpt.filter(FlightRouteAndTelemetrySupport::hasValidCoordinates)
                .map(h -> h.location().lng()).orElse(null);
        if ((depLat == null || depLon == null) && !existing.isEmpty() && existing.getFirst().size() >= 2) {
            depLon = existing.getFirst().get(0);
            depLat = existing.getFirst().get(1);
        }
        Double curLat = latestTel.map(TelemetryBriefVm::latitude).orElse(depLat);
        Double curLon = latestTel.map(TelemetryBriefVm::longitude).orElse(depLon);
        if (depLat == null || depLon == null || curLat == null || curLon == null) {
            return List.of();
        }
        double curAlt = latestTel.map(TelemetryBriefVm::getEffectiveAltitudeAgl).filter(a -> a > 0.0).orElse(baseCruiseAlt);
        return contingencyCalculator.buildBacktrackRthCorridor(
                existing, curLat, curLon, curAlt, Math.max(curAlt, Math.max(baseCruiseAlt, 40.0)), depLat, depLon).coordinates();
    }
}
