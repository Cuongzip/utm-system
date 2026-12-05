package com.utm.intelligence.service.foresight;

import java.util.Locale;

public final class MultiObjectiveCostEvaluator {

    private static final double POWER_HOVER_W = 340.0;
    private static final double POWER_CRUISE_W = 275.0;
    private static final double CLIMB_EXCESS_W = 185.0;
    private static final double LOW_BATTERY_THRESHOLD_PCT = 35.0;

    public enum WeightProfile {
        BALANCED(0.35, 0.20, 0.15, 0.30),
        TIME_CRITICAL(0.35, 0.15, 0.40, 0.10),
        LOW_BATTERY(0.30, 0.45, 0.10, 0.15);

        private final double wSep;
        private final double wEnergy;
        private final double wDelay;
        private final double wAirspace;

        WeightProfile(double wSep, double wEnergy, double wDelay, double wAirspace) {
            this.wSep = wSep;
            this.wEnergy = wEnergy;
            this.wDelay = wDelay;
            this.wAirspace = wAirspace;
        }

        public double wSep() {
            return wSep;
        }

        public double wEnergy() {
            return wEnergy;
        }

        public double wDelay() {
            return wDelay;
        }

        public double wAirspace() {
            return wAirspace;
        }
    }

    public record EvaluationInput(
            String kind,
            boolean clearedPrimary,
            int secondaryConflictCount,
            double horizSepM,
            double horizThresholdM,
            double vertSepM,
            double vertThresholdM,
            int delaySec,
            double altitudeDeltaM,
            double addedPathKm,
            double cruiseSpeedMps,
            boolean airspaceSafe,
            double targetSpeedMps
    ) {
        public EvaluationInput(
                String kind,
                boolean clearedPrimary,
                int secondaryConflictCount,
                double horizSepM,
                double horizThresholdM,
                double vertSepM,
                double vertThresholdM,
                int delaySec,
                double altitudeDeltaM,
                double addedPathKm,
                double cruiseSpeedMps,
                boolean airspaceSafe
        ) {
            this(kind, clearedPrimary, secondaryConflictCount, horizSepM, horizThresholdM,
                    vertSepM, vertThresholdM, delaySec, altitudeDeltaM, addedPathKm,
                    cruiseSpeedMps, airspaceSafe, 0.0);
        }
    }

    public record CostBreakdown(
            double totalCost,
            double riskCost,
            double energyCost,
            double delayCost,
            double airspaceCost,
            double estimatedDeltaWh,
            int estimatedDelaySec,
            WeightProfile profile,
            int secondaryConflictCount
    ) {
    }

    public WeightProfile resolveProfile(String flightType, Double batteryPercentage) {
        if (batteryPercentage != null && batteryPercentage <= LOW_BATTERY_THRESHOLD_PCT) {
            return WeightProfile.LOW_BATTERY;
        }
        if (flightType != null) {
            String normalized = flightType.trim().toLowerCase(Locale.ROOT);
            if ("surveillance".equals(normalized) || "inspection".equals(normalized)) {
                return WeightProfile.TIME_CRITICAL;
            }
        }
        return WeightProfile.BALANCED;
    }

    public int priorityScore(String flightType, Double batteryPercentage) {
        int score = 0;
        if (batteryPercentage != null) {
            if (batteryPercentage <= LOW_BATTERY_THRESHOLD_PCT) {
                score += 30;
            } else if (batteryPercentage <= 50.0) {
                score += 10;
            }
        }
        if (flightType != null) {
            String normalized = flightType.trim().toLowerCase(Locale.ROOT);
            if ("surveillance".equals(normalized) || "inspection".equals(normalized)) {
                score += 20;
            }
        }
        return score;
    }

    public CostBreakdown evaluate(EvaluationInput input, WeightProfile profile) {
        WeightProfile effectiveProfile = profile != null ? profile : WeightProfile.BALANCED;
        String kind = input.kind() != null ? input.kind().trim().toLowerCase(Locale.ROOT) : "";
        int secConflicts = Math.max(0, input.secondaryConflictCount());

        double riskCost;
        if (!input.clearedPrimary() || secConflicts > 0) {
            riskCost = 10.0 + secConflicts * 3.0 + (!input.clearedPrimary() ? 2.0 : 0.0);
        } else if ("altitude".equals(kind)) {
            double vThresh = Math.max(10.0, input.vertThresholdM());
            double marginRatio = Math.min(1.0, Math.max(0.0, (input.vertSepM() - vThresh) / Math.max(15.0, vThresh)));
            riskCost = 0.25 * (1.0 - marginRatio);
        } else {
            double hThresh = Math.max(50.0, input.horizThresholdM());
            double marginRatio = Math.min(1.0, Math.max(0.0, (input.horizSepM() - hThresh) / Math.max(150.0, hThresh)));
            riskCost = 0.25 * (1.0 - marginRatio);
        }

        double deltaWh = estimateDeltaWh(kind, input);
        int effectiveDelaySec = estimateDelaySec(kind, input);

        double energyCost = Math.min(2.0, deltaWh / 6.0);
        double delayCost = Math.min(2.0, effectiveDelaySec / 90.0);
        double airspaceCost;
        if (!input.airspaceSafe()) {
            airspaceCost = 2.5;
        } else if ("lateral".equals(kind)) {
            airspaceCost = 0.45;
        } else if ("hold".equals(kind)) {
            airspaceCost = 0.30;
        } else if ("altitude".equals(kind)) {
            airspaceCost = 0.55;
        } else if ("speed".equals(kind)) {
            airspaceCost = 0.02;
        } else {
            airspaceCost = 0.05;
        }

        double total = effectiveProfile.wSep() * riskCost
                + effectiveProfile.wEnergy() * energyCost
                + effectiveProfile.wDelay() * delayCost
                + effectiveProfile.wAirspace() * airspaceCost;

        return new CostBreakdown(
                round3(total),
                round3(riskCost),
                round3(energyCost),
                round3(delayCost),
                round3(airspaceCost),
                round2(deltaWh),
                effectiveDelaySec,
                effectiveProfile,
                secConflicts);
    }

    private double estimateDeltaWh(String kind, EvaluationInput input) {
        return switch (kind) {
            case "hold" -> (POWER_HOVER_W * Math.max(0, input.delaySec())) / 3600.0;
            case "altitude" -> {
                // Tactical step-down also climbs back to cruise after Clear-of-Conflict
                double climbTimeSec = Math.abs(input.altitudeDeltaM()) / 4.0;
                double overhead = input.altitudeDeltaM() > 0.0 ? 0.30 : 0.15;
                yield (CLIMB_EXCESS_W * climbTimeSec) / 3600.0 + overhead;
            }
            case "speed" -> Math.max(0.08, (POWER_CRUISE_W * 0.25 * Math.max(0, input.delaySec())) / 3600.0);
            case "lateral" -> {
                double speed = Math.max(5.0, input.cruiseSpeedMps());
                double extraSec = (Math.max(0.0, input.addedPathKm()) * 1000.0) / speed;
                yield (POWER_CRUISE_W * extraSec) / 3600.0;
            }
            default -> 0.5;
        };
    }

    private int estimateDelaySec(String kind, EvaluationInput input) {
        return switch (kind) {
            case "hold", "speed" -> Math.max(0, input.delaySec());
            case "altitude" -> 0;
            case "lateral" -> {
                double speed = Math.max(5.0, input.cruiseSpeedMps());
                yield (int) Math.round((Math.max(0.0, input.addedPathKm()) * 1000.0) / speed);
            }
            default -> 0;
        };
    }

    private static double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
