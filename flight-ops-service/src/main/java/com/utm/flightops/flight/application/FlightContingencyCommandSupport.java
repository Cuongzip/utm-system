package com.utm.flightops.flight.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flightops.flight.api.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.domain.engine.FlightContingencyCalculator;
import com.utm.flightops.flight.domain.engine.HubRouteAnchoringEngine;
import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.flightops.flight.domain.model.FlightDomainModels.ContingencyEnergyCheck;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Slf4j
final class FlightContingencyCommandSupport {

    private static final ObjectMapper JSON = CommonJacksonConfig.SHARED_MAPPER;

    private FlightContingencyCommandSupport() {
    }

    static ContingencyEnergyCheck evaluateContingencyEnergy(
            FlightContingencyCalculator contingencyCalculator,
            EnergyModelService energyService,
            Flight flight,
            DroneBriefVm drone,
            TelemetryBriefVm telemetry,
            double corridorDistanceM,
            Double windSpeedMs) {
        Double liveBatteryPct = resolveLiveBatteryPct(drone, telemetry);
        double payloadKg = flight != null && flight.getPayloadWeightKg() != null
                ? Math.max(0.0, flight.getPayloadWeightKg())
                : 0.0;
        Double modelRequiredWh = null;
        if (energyService != null && liveBatteryPct != null) {
            DroneEnergySpecVm spec = new DroneEnergySpecVm(
                    pos(drone != null ? drone.batteryCapacityWh() : null, 500.0),
                    pos(drone != null ? drone.hoverPowerW() : null, FeasibilityConstants.DEFAULT_HOVER_POWER_W),
                    pos(drone != null ? drone.cruisePowerW() : null, FeasibilityConstants.DEFAULT_CRUISE_POWER_W),
                    pos(drone != null ? drone.cruiseSpeedMs() : null, FeasibilityConstants.DEFAULT_CRUISE_SPEED_MS),
                    pos(drone != null ? drone.batteryHealthPct() : null, FeasibilityConstants.DEFAULT_BATTERY_HEALTH_PCT),
                    pos(drone != null ? drone.windToleranceMs() : null, FeasibilityConstants.DEFAULT_WIND_TOLERANCE_MS),
                    pos(drone != null ? drone.maxPayload() : null, FeasibilityConstants.DEFAULT_MAX_PAYLOAD_KG),
                    drone != null ? drone.maxFlightTimeMin() : null,
                    liveBatteryPct);
            EnergyCalculationResultVm modelResult = energyService.calculateEnergy(
                    spec,
                    new MissionProfileVm(Math.max(0.0, corridorDistanceM),
                            FlightContingencyCalculator.CONTINGENCY_LANDING_HOVER_S, payloadKg),
                    windSpeedMs != null ? new EnvConditionsVm(windSpeedMs) : null);
            if (modelResult != null && modelResult.requiredWh() > 0.0) {
                modelRequiredWh = modelResult.requiredWh();
            }
        }
        return contingencyCalculator.evaluateContingencyEnergy(
                FlightRouteAndTelemetrySupport.toDroneEnergyProfile(drone),
                payloadKg, liveBatteryPct, corridorDistanceM, windSpeedMs, modelRequiredWh);
    }

    static String serializeContingencyCommandPayload(
            String source, String rthMode, String targetHubId, Double targetLat, Double targetLon,
            Double cruiseAlt, double altitudeOffsetM, List<List<Double>> corridor, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        if (rthMode != null && !rthMode.isBlank()) payload.put("rthMode", rthMode);
        if (targetHubId != null && !targetHubId.isBlank()) payload.put("targetHubId", targetHubId);
        if (targetLat != null && targetLon != null) {
            payload.put("latitude", targetLat);
            payload.put("longitude", targetLon);
        }
        if (cruiseAlt != null) payload.put("altitude", Math.round(cruiseAlt * 10.0) / 10.0);
        if (Math.abs(altitudeOffsetM) >= 0.1) payload.put("altitudeOffsetM", Math.round(altitudeOffsetM * 10.0) / 10.0);
        if (corridor != null && corridor.size() >= 2) {
            List<Map<String, Object>> wps = new ArrayList<>(corridor.size());
            for (List<Double> pt : corridor) {
                if (pt != null && pt.size() >= 2 && pt.get(0) != null && pt.get(1) != null) {
                    Map<String, Object> wp = new LinkedHashMap<>();
                    wp.put("lat", pt.get(1));
                    wp.put("lon", pt.get(0));
                    wp.put("alt", pt.size() >= 3 && pt.get(2) != null ? pt.get(2) : (cruiseAlt != null ? cruiseAlt : 50.0));
                    wps.add(wp);
                }
            }
            if (wps.size() >= 2) payload.put("waypoints", wps);
        }
        if (reason != null && !reason.isBlank()) payload.put("reason", reason.trim());
        try {
            return JSON.writeValueAsString(payload);
        } catch (Exception ex) {
            return "{\"source\":\"" + source + "\"}";
        }
    }

    static String extractBlockingZoneSummary(AirspacePathCheckResultVm result) {
        if (result == null || result.safe() || result.violations() == null) {
            return null;
        }
        List<AirspacePathViolationVm> blocking = result.violations().stream()
                .filter(Objects::nonNull)
                .filter(AirspacePathViolationVm::isBlockingAuthorization)
                .toList();
        if (blocking.isEmpty()) {
            return null;
        }
        return blocking.stream()
                .map(v -> v.zoneName() != null && !v.zoneName().isBlank() ? v.zoneName() : v.reason())
                .filter(Objects::nonNull)
                .distinct()
                .reduce((a, b) -> a + ", " + b)
                .orElse("NO_FLY_ZONE");
    }

    static Double resolveLiveBatteryPct(DroneBriefVm drone, TelemetryBriefVm telemetry) {
        return telemetry != null && telemetry.batteryPercentage() != null
                ? telemetry.batteryPercentage()
                : (drone != null ? drone.currentBatteryPct() : null);
    }

    static Optional<TelemetryBriefVm> resolveLiveTelemetry(TelemetryClientService client, Flight flight) {
        if (client == null || flight == null) {
            return Optional.empty();
        }
        Optional<TelemetryBriefVm> byFlight = client.getLatestFlightTelemetry(flight.getId());
        if (byFlight.isPresent()) {
            return byFlight;
        }
        return (flight.getDroneId() != null && !flight.getDroneId().isBlank())
                ? client.getLatestDroneTelemetry(flight.getDroneId().trim())
                : Optional.empty();
    }

    static Optional<DroneBriefVm> resolveDroneBrief(DroneClientService client, String droneId) {
        if (client == null || droneId == null || droneId.isBlank()) {
            return Optional.empty();
        }
        try {
            return client.getDroneById(droneId.trim());
        } catch (Exception ex) {
            log.debug("Could not fetch drone {} for contingency planning: {}", droneId, ex.getMessage());
            return Optional.empty();
        }
    }

    static Optional<HubBriefVm> resolveHubBrief(HubClientService client, String hubId) {
        if (client == null || hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        try {
            return client.getHubById(hubId.trim());
        } catch (Exception ex) {
            log.debug("Could not fetch hub {} for contingency planning: {}", hubId, ex.getMessage());
            return Optional.empty();
        }
    }

    static Double resolveHubWindSpeedMs(WeatherFeedReader reader, String hubId) {
        if (reader == null || hubId == null || hubId.isBlank()) {
            return null;
        }
        try {
            DegradedData<WeatherGoNoGoSnapshot> weatherData = reader.getWeatherGoNoGo(hubId.trim());
            FlightApplicationSupport.logWeatherDegradation("resolveHubWindSpeedMs", hubId, weatherData);
            return weatherData != null && weatherData.isAvailable() ? weatherData.data().windSpeedMs() : null;
        } catch (Exception ex) {
            log.debug("Could not fetch wind speed for hub {}: {}", hubId, ex.getMessage());
            return null;
        }
    }

    private static double pos(Double val, double fallback) {
        return val != null && val > 0.0 ? val : fallback;
    }

    static LocalizedMessageVm buildPrimaryRthMessage(
            FlightContingencyCalculator calculator,
            boolean rerouted, String routeMode, double altOffsetM, String depHubCode, String marginText) {
        if (rerouted) {
            return new LocalizedMessageVm("CONTINGENCY_RTH_DIRECT_AIRSPACE_REROUTE",
                    Map.of("hub", depHubCode, "margin", marginText),
                    "Planned return segment blocked by dynamic airspace; executing direct 2-phase RTH to "
                            + depHubCode + " (battery margin " + marginText + "%)");
        }
        if ("backtrack".equals(routeMode) && Math.abs(altOffsetM) >= 0.1) {
            String offsetText = calculator.formatSignedOffset(altOffsetM);
            return new LocalizedMessageVm("CONTINGENCY_RTH_BACKTRACK_DECONFLICTED",
                    Map.of("hub", depHubCode, "offset", offsetText, "margin", marginText),
                    "Return-to-Home active along planned corridor toward " + depHubCode
                            + " with " + offsetText + "m vertical separation (battery margin " + marginText + "%)");
        }
        if ("backtrack".equals(routeMode)) {
            return new LocalizedMessageVm("CONTINGENCY_RTH_BACKTRACK",
                    Map.of("hub", depHubCode, "margin", marginText),
                    "Return-to-Home active along approved planned corridor toward " + depHubCode
                            + " (battery margin " + marginText + "%)");
        }
        return new LocalizedMessageVm("CONTINGENCY_RTH_DIRECT",
                Map.of("hub", depHubCode, "margin", marginText),
                "Executing 2-phase Return-to-Home corridor toward " + depHubCode
                        + " (battery margin " + marginText + "%)");
    }

    static LocalizedMessageVm buildFallbackDivertMessage(
            boolean blockedByAirspace, String airspaceBlockedZones, String altCode, String marginText) {
        return blockedByAirspace
                ? new LocalizedMessageVm("CONTINGENCY_RTH_FALLBACK_DIVERT_AIRSPACE",
                        Map.of("zones", airspaceBlockedZones, "hub", altCode, "margin", marginText),
                        "Return-to-Home blocked by dynamic airspace (" + airspaceBlockedZones
                                + "); automatically diverted to alternate vertiport " + altCode
                                + " (battery margin " + marginText + "%)")
                : new LocalizedMessageVm("CONTINGENCY_RTH_FALLBACK_DIVERT_BATTERY",
                        Map.of("hub", altCode, "margin", marginText),
                        "Insufficient battery to reach departure hub; automatically diverted to nearer vertiport "
                                + altCode + " (battery margin " + marginText + "%)");
    }

    static LocalizedMessageVm buildDivertMessage(
            FlightContingencyCalculator calculator, double altOffsetM, String hubCode, String marginText) {
        if (Math.abs(altOffsetM) >= 0.1) {
            String offsetText = calculator.formatSignedOffset(altOffsetM);
            return new LocalizedMessageVm("CONTINGENCY_DIVERT_DECONFLICTED",
                    Map.of("hub", hubCode, "offset", offsetText, "margin", marginText),
                    "Diversion corridor active toward vertiport " + hubCode + " with " + offsetText
                            + "m vertical separation (battery margin " + marginText + "%)");
        }
        return new LocalizedMessageVm("CONTINGENCY_DIVERT_EXECUTED",
                Map.of("hub", hubCode, "margin", marginText),
                "Diversion corridor verified clear and active toward vertiport " + hubCode
                        + " (battery margin " + marginText + "%)");
    }

    static LocalizedMessageVm buildFallbackLandMessage(String landReason) {
        return new LocalizedMessageVm("CONTINGENCY_RTH_FALLBACK_LAND", Map.of("reason", landReason),
                "No safe return or alternate vertiport reachable (" + landReason
                        + "); executing controlled immediate landing");
    }

    static double resolveCruiseAlt(Flight f) {
        return f.getCruisingAltitudeM() != null && f.getCruisingAltitudeM() > 0
                ? f.getCruisingAltitudeM() : HubRouteAnchoringEngine.DEFAULT_CRUISING_ALT_AGL;
    }

    static double resolveSpeedMps(Optional<DroneBriefVm> droneOpt) {
        return droneOpt.map(DroneBriefVm::cruiseSpeedMs).filter(s -> s != null && s > 0.5)
                .orElse(FeasibilityConstants.DEFAULT_CRUISE_SPEED_MS);
    }

    static String resolveHubCode(HubBriefVm h) {
        return h.code() != null && !h.code().isBlank() ? h.code() : h.name();
    }

    static BadRequestException insufficientBatteryException(ContingencyEnergyCheck c) {
        return new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                "required", c.requiredPct() != null ? String.valueOf(c.requiredPct()) : "N/A",
                "available", c.liveBatteryPct() != null ? String.valueOf(c.liveBatteryPct()) : "N/A");
    }
}
