package com.utm.starter.math;

public final class EnergyMath {

    public static final double DEFAULT_RESERVE_FRACTION = 0.20;
    public static final double DEFAULT_K_PAYLOAD = 0.35;
    public static final double DEFAULT_K_WIND = 0.25;
    public static final double DEFAULT_CLIMB_SPEED_MS = 3.0;
    public static final double DEFAULT_CLIMB_POWER_MULTIPLIER = 1.35;
    public static final double MIN_VECTOR_GROUNDSPEED_MS = 1.0;

    public record WindGroundSpeed(
            double groundSpeedMs,
            double headwindMs,
            double crosswindMs,
            boolean flyable
    ) {
    }

    private EnergyMath() {
    }

    public static double usableBatteryWh(
            double capacityWh,
            double healthPct,
            double currentChargePct,
            double reserveFraction) {
        if (capacityWh <= 0.0) {
            return 0.0;
        }
        double clampedHealth = clamp(healthPct, 0.0, 100.0) / 100.0;
        double clampedCharge = clamp(currentChargePct, 0.0, 100.0) / 100.0;
        double clampedReserve = clamp(reserveFraction, 0.0, 0.99);
        return capacityWh * clampedHealth * clampedCharge * (1.0 - clampedReserve);
    }

    public static double payloadFactor(double payloadKg, double maxPayloadKg, double kPayload) {
        if (payloadKg <= 0.0 || maxPayloadKg <= 0.0) {
            return 1.0;
        }
        return 1.0 + Math.max(0.0, kPayload) * (payloadKg / maxPayloadKg);
    }

    public static double scalarWindFactor(double windSpeedMs, double windToleranceMs, double kWind) {
        if (windSpeedMs <= 0.0 || windToleranceMs <= 0.0) {
            return 1.0;
        }
        return 1.0 + Math.max(0.0, kWind) * (windSpeedMs / windToleranceMs);
    }

    public static WindGroundSpeed computeWindGroundSpeed(
            double airspeedMs,
            double trackBearingDeg,
            double windSpeedMs,
            double windFromDeg) {
        if (airspeedMs <= 0.0) {
            return new WindGroundSpeed(0.0, 0.0, 0.0, false);
        }
        double effectiveWind = Math.max(0.0, windSpeedMs);
        double relRad = Math.toRadians(windFromDeg - trackBearingDeg);
        double headwindMs = effectiveWind * Math.cos(relRad);
        double crosswindMs = effectiveWind * Math.sin(relRad);
        if (Math.abs(crosswindMs) >= airspeedMs) {
            return new WindGroundSpeed(0.0, headwindMs, crosswindMs, false);
        }
        double groundSpeedMs = Math.sqrt(airspeedMs * airspeedMs - crosswindMs * crosswindMs) - headwindMs;
        boolean flyable = groundSpeedMs > MIN_VECTOR_GROUNDSPEED_MS;
        return new WindGroundSpeed(Math.max(0.0, groundSpeedMs), headwindMs, crosswindMs, flyable);
    }

    public static double cruiseEnergyWh(
            double distanceM,
            double groundSpeedMs,
            double cruisePowerW,
            double payloadFactor,
            double windFactor) {
        if (distanceM <= 0.0 || groundSpeedMs <= 0.0 || cruisePowerW <= 0.0) {
            return 0.0;
        }
        double hours = (distanceM / groundSpeedMs) / 3600.0;
        return cruisePowerW * hours * Math.max(0.0, payloadFactor) * Math.max(0.0, windFactor);
    }

    public static double hoverEnergyWh(double hoverTimeSeconds, double hoverPowerW, double payloadFactor) {
        if (hoverTimeSeconds <= 0.0 || hoverPowerW <= 0.0) {
            return 0.0;
        }
        return hoverPowerW * (hoverTimeSeconds / 3600.0) * Math.max(0.0, payloadFactor);
    }

    public static double climbEnergyWh(
            double totalPositiveClimbM,
            double climbSpeedMs,
            double hoverPowerW,
            double climbPowerMultiplier,
            double payloadFactor) {
        if (totalPositiveClimbM <= 0.0 || climbSpeedMs <= 0.0 || hoverPowerW <= 0.0) {
            return 0.0;
        }
        double climbHours = (totalPositiveClimbM / climbSpeedMs) / 3600.0;
        return hoverPowerW * Math.max(1.0, climbPowerMultiplier) * climbHours * Math.max(0.0, payloadFactor);
    }

    public static double energyMarginPct(double usableWh, double requiredWh) {
        if (usableWh <= 0.0) {
            return -100.0;
        }
        return ((usableWh - Math.max(0.0, requiredWh)) / usableWh) * 100.0;
    }

    public static double remainingBatteryPct(
            double startBatteryPct,
            double consumedWh,
            double capacityWh,
            double healthPct) {
        if (capacityWh <= 0.0 || healthPct <= 0.0) {
            return 0.0;
        }
        double effectiveCapacityWh = capacityWh * (clamp(healthPct, 0.0, 100.0) / 100.0);
        double consumedPct = (Math.max(0.0, consumedWh) / effectiveCapacityWh) * 100.0;
        return clamp(startBatteryPct - consumedPct, 0.0, 100.0);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
