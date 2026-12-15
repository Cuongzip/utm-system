package com.utm.flightops.flight.application;

import com.utm.commonlibrary.ai.LlmReasoningClient;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.flightops.flight.api.MissionLookupSummary;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilityCheckPostVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.StandaloneFeasibilityCheckPostVm;
import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

final class FeasibilitySupport {

    private FeasibilitySupport() {
    }

    static double calculateRouteDistance(GeoJsonLineString route) {
        if (route == null || route.coordinates() == null || route.coordinates().size() < 2) {
            return 0.0;
        }
        List<List<Double>> coords = route.coordinates();
        double totalDistance = 0.0;
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> p1 = coords.get(i);
            List<Double> p2 = coords.get(i + 1);
            if (p1 != null && p1.size() >= 2 && p2 != null && p2.size() >= 2
                    && p1.get(0) != null && p1.get(1) != null && p2.get(0) != null && p2.get(1) != null) {
                totalDistance += GeoMath.haversineMeters(p1.get(1), p1.get(0), p2.get(1), p2.get(0));
            }
        }
        return totalDistance;
    }

    static double resolveStandaloneDistance(StandaloneFeasibilityCheckPostVm request, MissionLookupSummary mission) {
        if (request.distanceM() != null && request.distanceM() > 0) {
            return request.distanceM();
        }
        if (mission != null) {
            if (mission.estimatedDistance() != null && mission.estimatedDistance() > 0) {
                return mission.estimatedDistance();
            }
            if (mission.waypoints() != null && mission.waypoints().size() >= 2) {
                List<MissionLookupSummary.WaypointItem> sorted = mission.waypoints().stream()
                        .filter(wp -> wp.latitude() != null && wp.longitude() != null)
                        .sorted(Comparator.comparingInt(wp -> wp.sequence() != null ? wp.sequence() : 0))
                        .toList();
                double total = 0.0;
                for (int i = 0; i < sorted.size() - 1; i++) {
                    total += GeoMath.haversineMeters(
                            sorted.get(i).latitude(), sorted.get(i).longitude(),
                            sorted.get(i + 1).latitude(), sorted.get(i + 1).longitude());
                }
                return total;
            }
        }
        return 1000.0;
    }

    static double resolveFlightHoverTime(FeasibilityCheckPostVm request, Flight flight) {
        if (request != null && request.hoverTimeS() != null && request.hoverTimeS() >= 0) {
            return request.hoverTimeS();
        }
        if (flight != null && flight.getWaypoints() != null && !flight.getWaypoints().isEmpty()) {
            double totalHover = 0.0;
            for (FlightWaypoint wp : flight.getWaypoints()) {
                if (wp != null) {
                    totalHover += FlightRouteAndTelemetrySupport.resolveHoverDurationSec(wp.hoverDurationSec(), wp.actions());
                }
            }
            if (totalHover > 0.0) {
                return totalHover;
            }
        }
        return FeasibilityConstants.DEFAULT_HOVER_TIME_S;
    }

    static List<List<Double>> extractMissionRouteCoordinates(MissionLookupSummary mission) {
        if (mission == null || mission.waypoints() == null || mission.waypoints().size() < 2) {
            return null;
        }
        List<List<Double>> coords = mission.waypoints().stream()
                .filter(wp -> wp.latitude() != null && wp.longitude() != null)
                .sorted(Comparator.comparingInt(wp -> wp.sequence() != null ? wp.sequence() : 0))
                .map(wp -> wp.altitude() != null
                        ? List.of(wp.longitude(), wp.latitude(), wp.altitude())
                        : List.of(wp.longitude(), wp.latitude()))
                .toList();
        return coords.size() >= 2 ? coords : null;
    }

    static double resolveStandaloneHoverTime(StandaloneFeasibilityCheckPostVm request, MissionLookupSummary mission) {
        if (request.hoverTimeS() != null && request.hoverTimeS() >= 0) {
            return request.hoverTimeS();
        }
        if (mission != null && mission.waypoints() != null && !mission.waypoints().isEmpty()) {
            int sumHover = mission.waypoints().stream()
                    .mapToInt(wp -> wp.hoverDurationSec() != null ? Math.max(0, wp.hoverDurationSec()) : 0)
                    .sum();
            if (sumHover > 0) {
                return sumHover;
            }
        }
        return FeasibilityConstants.DEFAULT_HOVER_TIME_S;
    }

    static double resolveStandalonePayload(StandaloneFeasibilityCheckPostVm request, MissionLookupSummary mission) {
        if (request.payloadKg() != null && request.payloadKg() >= 0) {
            return request.payloadKg();
        }
        if (mission != null && mission.payloadWeightKg() != null && mission.payloadWeightKg() >= 0) {
            return mission.payloadWeightKg();
        }
        return 0.0;
    }

    static EnergyCalculationResultVm enrichExplanationWithLlm(
            LlmReasoningClient llmClient,
            EnergyCalculationResultVm deterministic,
            String droneId,
            MissionProfileVm profile,
            Double windSpeedMs,
            String windSource) {
        if (deterministic == null || llmClient == null || !llmClient.isEnabled()) {
            return deterministic;
        }
        boolean vi = LocaleUtils.isVietnamese();
        String systemPrompt = "You are a UTM pre-flight safety analyst. Explain the deterministic energy feasibility outcome concisely in 2 sentences without altering numbers or verdict."
                + (vi ? " Reply in concise, professional civil-aviation Vietnamese (Tiếng Việt)." : "");
        String userPrompt = String.format(
                "Drone=%s, Distance=%.0fm, Hover=%.0fs, Payload=%.2fkg, Wind=%.1fm/s (%s), Usable=%.1fWh, Required=%.1fWh, Margin=%.1f%%, Verdict=%s.",
                droneId, profile.distanceM(), profile.hoverTimeS(), profile.payloadKg(),
                windSpeedMs != null ? windSpeedMs : 0.0, windSource,
                deterministic.usableWh(), deterministic.requiredWh(),
                deterministic.marginPct(), deterministic.verdict());
        return llmClient.generateText(systemPrompt, userPrompt, 180)
                .map(llmText -> new EnergyCalculationResultVm(
                        deterministic.verdict(), deterministic.marginPct(), deterministic.usableWh(),
                        deterministic.requiredWh(), deterministic.cruiseWh(), deterministic.hoverWh(),
                        deterministic.climbWh(), deterministic.payloadFactor(), deterministic.windFactor(),
                        deterministic.confidence(), deterministic.windExceeded(), deterministic.solutions(),
                        llmText, "llm"))
                .orElse(deterministic);
    }

    static EnergyCalculationResultVm applyWeatherNoGoIfNeeded(
            EnergyCalculationResultVm calculated,
            WeatherGoNoGoSnapshot weather,
            boolean hasWindOverride) {
        if (calculated == null || hasWindOverride || weather == null || !"NO_GO".equalsIgnoreCase(weather.verdict())) {
            return calculated;
        }
        String weatherReasons = weather.reasons() != null && !weather.reasons().isEmpty()
                ? String.join("; ", weather.reasons())
                : "Adverse aviation weather conditions at departure hub";
        String combinedExplanation = calculated.explanation() != null && !calculated.explanation().isBlank()
                ? calculated.explanation() + " Weather NO_GO: " + weatherReasons
                : "Weather NO_GO: " + weatherReasons;
        List<LocalizedMessageVm> updatedMessages = new ArrayList<>(calculated.explanationMessages());
        updatedMessages.add(new LocalizedMessageVm(
                "FEASIBILITY_WEATHER_NOGO",
                Map.of("reasons", weatherReasons),
                "Weather NO_GO: " + weatherReasons));
        return new EnergyCalculationResultVm(
                Verdict.NO_GO, calculated.marginPct(), calculated.usableWh(), calculated.requiredWh(),
                calculated.cruiseWh(), calculated.hoverWh(), calculated.climbWh(),
                calculated.payloadFactor(), calculated.windFactor(), calculated.confidence(),
                calculated.windExceeded(), calculated.solutions(), combinedExplanation,
                calculated.explanationSource(), updatedMessages);
    }
}
