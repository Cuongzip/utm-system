package com.utm.flightops.flight.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.contracts.ais.WeatherGoNoGoSnapshot;
import com.utm.contracts.common.DegradedData;
import com.utm.flightops.flight.api.viewmodel.client.DroneBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.HubBriefVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate;
import com.utm.flightops.flight.domain.engine.TakeoffActivationGate.FallbackEnergyCheck;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.client.AirspaceClientService;
import com.utm.flightops.flight.infrastructure.client.DroneClientService;
import com.utm.flightops.flight.infrastructure.client.HubClientService;
import com.utm.flightops.flight.api.MissionLookupSpi;
import com.utm.flightops.flight.infrastructure.client.TelemetryClientService;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import com.utm.flightops.flight.infrastructure.redis.WeatherFeedReader;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Slf4j
final class FlightTakeoffValidator {

    private FlightTakeoffValidator() {
    }

    record StartPreflightContext(
            Optional<DroneBriefVm> droneOpt,
            Optional<TelemetryBriefVm> latestDroneTelOpt,
            WeatherGoNoGoSnapshot liveWeather) {
    }

    static StartPreflightContext gatherAndValidateStartPreflight(
            Flight flight,
            ZonedDateTime now,
            boolean hasOverride,
            TakeoffActivationGate activationGate,
            AirspaceClientService airspaceClient,
            LocalTrajectory4DChecker trajectory4DChecker,
            WeatherFeedReader weatherReader,
            MissionLookupSpi missionLookup,
            DroneClientService droneClientService,
            TelemetryClientService telemetryClient) {
        Duration plannedDuration = (flight.getScheduledDeparture() != null
                && flight.getScheduledArrival() != null
                && flight.getScheduledArrival().isAfter(flight.getScheduledDeparture()))
                        ? Duration.between(flight.getScheduledDeparture(), flight.getScheduledArrival())
                        : Duration.ofMinutes(30);
        ZonedDateTime effectiveEnd = now.plus(plannedDuration);
        boolean checkWeather = !hasOverride && !Boolean.TRUE.equals(flight.getSpecialOperation())
                && weatherReader != null && flight.getDepartureHubId() != null;
        boolean checkMission = flight.getExecutionId() != null && !flight.getExecutionId().isBlank() && missionLookup != null;
        SecurityContext callerContext = SecurityContextHolder.getContext();
        WeatherGoNoGoSnapshot liveWeather = null;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Void> airspaceFuture = CompletableFuture.runAsync(
                    FlightApplicationSupport.withSecurityContextRunnable(callerContext,
                            () -> FlightAuthorizationSafetyGuard.validateAirspaceCompliance(airspaceClient, flight, now, effectiveEnd)),
                    executor);
            CompletableFuture<Void> conflictFuture = CompletableFuture.runAsync(
                    FlightApplicationSupport.withSecurityContextRunnable(callerContext,
                            () -> FlightAuthorizationSafetyGuard.validateStrategicTrajectoryDeconfliction(trajectory4DChecker, flight)),
                    executor);
            CompletableFuture<DegradedData<WeatherGoNoGoSnapshot>> weatherFuture = checkWeather
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> weatherReader.getWeatherGoNoGo(flight.getDepartureHubId())), executor)
                    : CompletableFuture.completedFuture(DegradedData.unavailable("weather-ais-redis"));
            CompletableFuture<Optional<String>> missionFuture = checkMission
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> missionLookup.getExecutionStatus(flight.getExecutionId())), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<DroneBriefVm>> droneFuture = (droneClientService != null && flight.getDroneId() != null)
                    ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                            () -> droneClientService.getDroneById(flight.getDroneId())), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<TelemetryBriefVm>> telFuture = (telemetryClient != null
                    && flight.getDroneId() != null && !flight.getDroneId().isBlank())
                            ? CompletableFuture.supplyAsync(FlightApplicationSupport.withSecurityContext(callerContext,
                                    () -> telemetryClient.getLatestDroneTelemetry(flight.getDroneId().trim())), executor)
                            : CompletableFuture.completedFuture(Optional.empty());

            FlightApplicationSupport.joinUnchecked(airspaceFuture);
            FlightApplicationSupport.joinUnchecked(conflictFuture);
            DegradedData<WeatherGoNoGoSnapshot> weatherData = FlightApplicationSupport.joinUnchecked(weatherFuture);
            if (checkWeather) {
                FlightApplicationSupport.logWeatherDegradation("startFlight", flight.getDepartureHubId(), weatherData);
            }
            if (weatherData != null && weatherData.isAvailable()) {
                liveWeather = weatherData.data();
                if ("NO_GO".equalsIgnoreCase(liveWeather.verdict())) {
                    throw new BadRequestException(MessageCode.FLIGHT_ACTIVATION_WEATHER_BLOCKED,
                            "hubId", flight.getDepartureHubId(), "verdict", liveWeather.verdict());
                }
            }
            Optional<String> execStatusOpt = FlightApplicationSupport.joinUnchecked(missionFuture);
            if (execStatusOpt.isPresent() && activationGate.isExecutionStatusBlocked(execStatusOpt.get())) {
                throw new BadRequestException(MessageCode.MISSION_EXECUTION_PAUSED,
                        "executionId", flight.getExecutionId(), "status", execStatusOpt.get().trim().toLowerCase());
            }
            return new StartPreflightContext(
                    FlightApplicationSupport.joinUnchecked(droneFuture),
                    FlightApplicationSupport.joinUnchecked(telFuture),
                    liveWeather);
        }
    }

    static void validatePrerequisiteAndTurnaround(
            FlightRepository flightRepository,
            TakeoffActivationGate activationGate,
            Flight flight) {
        if (flight.getDependsOnFlightId() == null || flight.getDependsOnFlightId().isBlank()) {
            return;
        }
        String prevFlightId = flight.getDependsOnFlightId().trim();
        Flight prevFlight = flightRepository.findById(prevFlightId).orElse(null);
        if (prevFlight == null || prevFlight.getStatus() != FlightStatus.COMPLETED) {
            throw new BadRequestException(MessageCode.PREVIOUS_LEG_NOT_COMPLETED, "dependsOnFlightId", prevFlightId);
        }
        int minTurnaroundMin = flight.getMinimumTurnaroundMinutes() != null ? flight.getMinimumTurnaroundMinutes() : 0;
        if (minTurnaroundMin > 0 && Objects.equals(prevFlight.getDroneId(), flight.getDroneId())
                && prevFlight.getActualArrival() != null) {
            long elapsedMin = activationGate.elapsedTurnaroundMinutes(prevFlight.getActualArrival(), ZonedDateTime.now());
            if (elapsedMin < minTurnaroundMin) {
                throw new BadRequestException(MessageCode.TURNAROUND_TIME_NOT_ELAPSED,
                        "requiredMinutes", String.valueOf(minTurnaroundMin),
                        "elapsedMinutes", String.valueOf(elapsedMin));
            }
        }
    }

    static void validateDroneReadyForTakeoff(
            FlightRepository flightRepository,
            TakeoffActivationGate activationGate,
            EnergyModelService energyModelService,
            Flight flight,
            DroneBriefVm drone,
            WeatherGoNoGoSnapshot liveWeather,
            boolean hasOverride) {
        boolean hasOtherActive = "in_flight".equalsIgnoreCase(drone.status())
                && flightRepository.existsByDroneIdAndStatusInAndIdNot(
                        flight.getDroneId(), List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED), flight.getId());
        if (activationGate.isDroneStatusBlockedForTakeoff(drone.status(), hasOtherActive)) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AVAILABLE, Map.of(
                    "droneId", flight.getDroneId(),
                    "registrationNumber", drone.registrationNumber() != null ? drone.registrationNumber() : flight.getDroneId()));
        }
        if (activationGate.isDroneAtDifferentHub(drone.currentHubId(), flight.getDepartureHubId())) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB,
                    "droneHubId", drone.currentHubId(), "departureHubId", flight.getDepartureHubId());
        }
        if (!hasOverride && drone.currentBatteryPct() != null && drone.batteryCapacityWh() != null
                && !FlightRouteAndTelemetrySupport.isRouteEmpty(flight.getPlannedRoute())) {
            validateLiveBatteryForTakeoff(activationGate, energyModelService, flight, drone, liveWeather);
        }
    }

    private static void validateLiveBatteryForTakeoff(
            TakeoffActivationGate activationGate,
            EnergyModelService energyService,
            Flight flight,
            DroneBriefVm drone,
            WeatherGoNoGoSnapshot liveWeather) {
        List<List<Double>> coords = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getPlannedRoute());
        double distanceM = activationGate.calculateHorizontalRouteDistanceMeters(coords);
        if (distanceM <= 0.0) {
            return;
        }
        double hoverSec = 0.0;
        if (flight.getWaypoints() != null) {
            for (var wp : flight.getWaypoints()) {
                if (wp != null && wp.hoverDurationSec() != null && wp.hoverDurationSec() > 0) {
                    hoverSec += wp.hoverDurationSec();
                }
            }
        }
        double payloadKg = flight.getPayloadWeightKg() != null ? flight.getPayloadWeightKg() : 0.0;
        Double windSpeedMs = liveWeather != null && liveWeather.windSpeedMs() != null
                ? Math.max(0.0, liveWeather.windSpeedMs()) : null;
        Double windDirDeg = liveWeather != null && liveWeather.windDirectionDeg() != null
                ? liveWeather.windDirectionDeg().doubleValue() : null;
        Double windGustMs = liveWeather != null && liveWeather.windGustMs() != null && liveWeather.windGustMs() > 0.0
                ? liveWeather.windGustMs() : null;

        if (energyService != null) {
            EnergyCalculationResultVm calc = energyService.calculateEnergy(
                    FlightRouteAndTelemetrySupport.toDroneEnergySpec(drone),
                    new MissionProfileVm(distanceM, hoverSec, payloadKg, coords),
                    new EnvConditionsVm(windSpeedMs, windDirDeg, windGustMs));
            if (calc.usableWh() < calc.requiredWh()) {
                throw new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                        "currentBatteryPct", String.format("%.1f%%", drone.currentBatteryPct()),
                        "usableWh", String.format("%.1f", calc.usableWh()),
                        "requiredWh", String.format("%.1f", calc.requiredWh()));
            }
        } else {
            FallbackEnergyCheck check = activationGate.evaluateFallbackTakeoffEnergy(
                    drone.batteryCapacityWh(), drone.currentBatteryPct(), drone.batteryHealthPct(),
                    drone.cruisePowerW(), drone.hoverPowerW(), drone.cruiseSpeedMs(),
                    drone.windToleranceMs(), drone.maxPayload(), distanceM, hoverSec, payloadKg, windSpeedMs);
            if (!check.hasSufficientBattery()) {
                throw new BadRequestException(MessageCode.INSUFFICIENT_BATTERY_FOR_FLIGHT,
                        "currentBatteryPct", String.format("%.1f%%", drone.currentBatteryPct()),
                        "usableWh", String.format("%.1f", check.usableWh()),
                        "requiredWh", String.format("%.1f", check.requiredWh()));
            }
        }
    }

    static void validateExternalDroneAtDepartureHub(
            HubClientService hubClientService,
            TakeoffActivationGate activationGate,
            double departureGpsMaxDistanceM,
            Flight flight,
            Optional<TelemetryBriefVm> preloadedTel,
            TelemetryClientService telemetryClient) {
        if (telemetryClient == null || flight.getDroneId() == null || flight.getDroneId().isBlank()) {
            return;
        }
        Optional<TelemetryBriefVm> latestOpt = preloadedTel != null
                ? preloadedTel
                : telemetryClient.getLatestDroneTelemetry(flight.getDroneId().trim());
        if (latestOpt.isEmpty()) {
            return;
        }
        TelemetryBriefVm tel = latestOpt.get();
        if (!tel.isExternalSource() || tel.latitude() == null || tel.longitude() == null
                || !activationGate.isExternalTelemetryFresh(tel.timestamp(), ZonedDateTime.now())) {
            return;
        }
        Double depLat = null;
        Double depLon = null;
        if (flight.getDepartureHubId() != null && !flight.getDepartureHubId().isBlank() && hubClientService != null) {
            try {
                Optional<HubBriefVm> hubOpt = hubClientService.getHubById(flight.getDepartureHubId().trim());
                if (hubOpt.isPresent() && FlightRouteAndTelemetrySupport.hasValidCoordinates(hubOpt.get())) {
                    depLat = hubOpt.get().location().lat();
                    depLon = hubOpt.get().location().lng();
                }
            } catch (Exception ex) {
                log.debug("Could not resolve departure hub {} for live GPS gate: {}",
                        flight.getDepartureHubId(), ex.getMessage());
            }
        }
        if (depLat == null || depLon == null) {
            List<List<Double>> coords = FlightRouteAndTelemetrySupport.parseRouteCoordinates(flight.getPlannedRoute());
            if (!coords.isEmpty() && coords.getFirst() != null && coords.getFirst().size() >= 2) {
                depLon = coords.getFirst().get(0);
                depLat = coords.getFirst().get(1);
            }
        }
        if (depLat == null || depLon == null) {
            return;
        }
        double distanceM = activationGate.evaluateDepartureGpsDistanceMeters(
                tel.latitude(), tel.longitude(), depLat, depLon);
        if (distanceM > departureGpsMaxDistanceM) {
            throw new BadRequestException(MessageCode.DRONE_NOT_AT_DEPARTURE_HUB, Map.of(
                    "departureHubId", flight.getDepartureHubId() != null ? flight.getDepartureHubId() : "unknown",
                    "actualDistanceMeters", String.valueOf(Math.round(distanceM)),
                    "maxAllowedMeters", String.valueOf(Math.round(departureGpsMaxDistanceM))));
        }
    }
}
