package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.GeoMath;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.util.List;

public class TakeoffActivationGate {

    public static final long EXTERNAL_TELEMETRY_FRESHNESS_SEC = 30L;

    public record FallbackEnergyCheck(double usableWh, double requiredWh) {
        public boolean hasSufficientBattery() {
            return usableWh >= requiredWh;
        }
    }

    public boolean isAuthorizationExpired(ZonedDateTime activationDeadline, ZonedDateTime now) {
        return activationDeadline != null && now != null && now.isAfter(activationDeadline);
    }

    public boolean isExecutionStatusBlocked(String rawExecutionStatus) {
        if (rawExecutionStatus == null || rawExecutionStatus.isBlank()) {
            return false;
        }
        String normalized = rawExecutionStatus.trim().toLowerCase();
        return "paused".equals(normalized) || "aborted".equals(normalized) || "failed".equals(normalized);
    }

    public long elapsedTurnaroundMinutes(ZonedDateTime previousActualArrival, ZonedDateTime now) {
        if (previousActualArrival == null || now == null) {
            return Long.MAX_VALUE;
        }
        return Math.max(0L, Duration.between(previousActualArrival, now).toMinutes());
    }

    public boolean isDroneStatusBlockedForTakeoff(String droneStatus, boolean hasOtherActiveFlight) {
        if (droneStatus == null) {
            return false;
        }
        boolean blockedByOtherFlight = "in_flight".equalsIgnoreCase(droneStatus) && hasOtherActiveFlight;
        return blockedByOtherFlight
                || "charging".equalsIgnoreCase(droneStatus)
                || "maintenance".equalsIgnoreCase(droneStatus)
                || "offline".equalsIgnoreCase(droneStatus)
                || "retired".equalsIgnoreCase(droneStatus);
    }

    public boolean isDroneAtDifferentHub(String droneCurrentHubId, String departureHubId) {
        return droneCurrentHubId != null && !droneCurrentHubId.isBlank()
                && departureHubId != null && !departureHubId.isBlank()
                && !droneCurrentHubId.equals(departureHubId);
    }

    public boolean isExternalTelemetryFresh(ZonedDateTime telemetryTimestamp, ZonedDateTime now) {
        if (telemetryTimestamp == null || now == null) {
            return false;
        }
        long ageSec = Duration.between(telemetryTimestamp, now).abs().toSeconds();
        return ageSec <= EXTERNAL_TELEMETRY_FRESHNESS_SEC;
    }

    public double evaluateDepartureGpsDistanceMeters(double telLat, double telLon, double depLat, double depLon) {
        return GeoMath.haversineMeters(telLat, telLon, depLat, depLon);
    }

    public double calculateHorizontalRouteDistanceMeters(List<List<Double>> coordinates) {
        if (coordinates == null || coordinates.size() < 2) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < coordinates.size() - 1; i++) {
            List<Double> p1 = coordinates.get(i);
            List<Double> p2 = coordinates.get(i + 1);
            if (p1 != null && p2 != null && p1.size() >= 2 && p2.size() >= 2
                    && p1.get(0) != null && p1.get(1) != null && p2.get(0) != null && p2.get(1) != null) {
                total += GeoMath.haversineMeters(p1.get(1), p1.get(0), p2.get(1), p2.get(0));
            }
        }
        return total;
    }

    public FallbackEnergyCheck evaluateFallbackTakeoffEnergy(
            double batteryCapacityWh,
            double currentBatteryPct,
            Double batteryHealthPct,
            Double cruisePowerW,
            Double hoverPowerW,
            Double cruiseSpeedMs,
            Double windToleranceMs,
            Double maxPayloadKg,
            double distanceM,
            double hoverSec,
            double payloadKg,
            Double windSpeedMs) {
        double health = batteryHealthPct != null ? batteryHealthPct : FeasibilityConstants.DEFAULT_BATTERY_HEALTH_PCT;
        double usableWh = EnergyMath.usableBatteryWh(
                batteryCapacityWh, health, currentBatteryPct, FeasibilityConstants.RESERVE_FRACTION);
        double effectiveCruisePowerW = positiveOrDefault(cruisePowerW, FeasibilityConstants.DEFAULT_CRUISE_POWER_W);
        double effectiveHoverPowerW = positiveOrDefault(hoverPowerW, FeasibilityConstants.DEFAULT_HOVER_POWER_W);
        double effectiveCruiseSpeedMs = positiveOrDefault(cruiseSpeedMs, FeasibilityConstants.DEFAULT_CRUISE_SPEED_MS);
        double effectiveWindTolMs = positiveOrDefault(windToleranceMs, FeasibilityConstants.DEFAULT_WIND_TOLERANCE_MS);
        double effectiveMaxPayloadKg = positiveOrDefault(maxPayloadKg, FeasibilityConstants.DEFAULT_MAX_PAYLOAD_KG);

        double payloadFactor = EnergyMath.payloadFactor(payloadKg, effectiveMaxPayloadKg, FeasibilityConstants.K_PAYLOAD);
        double windFactor = (windSpeedMs != null && windSpeedMs > 0.0)
                ? EnergyMath.scalarWindFactor(windSpeedMs, effectiveWindTolMs, FeasibilityConstants.K_WIND)
                : 1.0;
        double cruiseWh = EnergyMath.cruiseEnergyWh(
                distanceM, effectiveCruiseSpeedMs, effectiveCruisePowerW, payloadFactor, windFactor);
        double hoverWh = EnergyMath.hoverEnergyWh(hoverSec, effectiveHoverPowerW, payloadFactor);
        double requiredWh = (cruiseWh + hoverWh) * (1.0 + FeasibilityConstants.CLIMB_SURCHARGE);
        return new FallbackEnergyCheck(usableWh, requiredWh);
    }

    private static double positiveOrDefault(Double value, double fallback) {
        return value != null && value > 0.0 ? value : fallback;
    }
}
