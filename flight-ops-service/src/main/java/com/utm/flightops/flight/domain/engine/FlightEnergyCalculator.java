package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.flightops.flight.domain.model.FlightDomainModels.DroneEnergyProfile;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationInput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationOutput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyMessageSpec;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergySolutionSpec;
import com.utm.flightops.flight.domain.model.SolutionKind;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.starter.math.EnergyMath;
import com.utm.starter.math.EnergyMath.WindGroundSpeed;
import com.utm.starter.math.GeoMath;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FlightEnergyCalculator {

    private static final double GUST_TOLERANCE_MULTIPLIER = 1.25;

    private record VectorWindResult(double cruiseTimeHours, boolean unflyable) {
    }

    public EnergyEvaluationOutput evaluate(EnergyEvaluationInput input) {
        DroneEnergyProfile spec = input.drone();
        double batteryCapacityWh = positiveOrDefault(spec != null ? spec.batteryCapacityWh() : null, 500.0);
        double batteryHealthPct = (spec != null && spec.batteryHealthPct() != null && spec.batteryHealthPct() >= 0.0)
                ? Math.min(100.0, spec.batteryHealthPct())
                : FeasibilityConstants.DEFAULT_BATTERY_HEALTH_PCT;
        double hoverPowerW = positiveOrDefault(spec != null ? spec.hoverPowerW() : null,
                FeasibilityConstants.DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(spec != null ? spec.cruisePowerW() : null,
                FeasibilityConstants.DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(spec != null ? spec.cruiseSpeedMs() : null,
                FeasibilityConstants.DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(spec != null ? spec.windToleranceMs() : null,
                FeasibilityConstants.DEFAULT_WIND_TOLERANCE_MS);
        double maxPayloadKg = positiveOrDefault(spec != null ? spec.maxPayloadKg() : null,
                FeasibilityConstants.DEFAULT_MAX_PAYLOAD_KG);
        double currentBatteryPct = (spec != null && spec.currentBatteryPct() != null && spec.currentBatteryPct() >= 0.0)
                ? Math.min(100.0, spec.currentBatteryPct())
                : 100.0;

        double usableWh = EnergyMath.usableBatteryWh(
                batteryCapacityWh, batteryHealthPct, currentBatteryPct, FeasibilityConstants.RESERVE_FRACTION);

        double distanceM = Math.max(0.0, input.distanceM());
        double hoverTimeS = Math.max(0.0, input.hoverTimeS());
        double payloadKg = Math.max(0.0, input.payloadKg());
        List<List<Double>> routeCoords = input.routeCoordinates();

        double payloadFactor = EnergyMath.payloadFactor(payloadKg, maxPayloadKg, FeasibilityConstants.K_PAYLOAD);

        Double windSpeedMs = input.windSpeedMs();
        Double windDirectionDeg = input.windDirectionDeg();
        Double windGustMs = input.windGustMs();

        double windFactor = 1.0;
        boolean windExceeded = (windSpeedMs != null && windSpeedMs > windToleranceMs)
                || (windGustMs != null && windGustMs > windToleranceMs * GUST_TOLERANCE_MULTIPLIER);
        boolean vectorWindUnflyable = false;

        double totalClimbM = computeTotalPositiveClimbMeters(routeCoords);
        boolean useVectorWind = windDirectionDeg != null
                && windSpeedMs != null && windSpeedMs > 0.0
                && routeCoords != null && routeCoords.size() >= 2;

        double cruiseTimeHours;
        double cruiseWh;
        if (useVectorWind) {
            VectorWindResult vectorResult = computeVectorWindCruise(
                    routeCoords, distanceM, cruiseSpeedMs, windSpeedMs, windDirectionDeg);
            if (vectorResult.unflyable()) {
                windExceeded = true;
                vectorWindUnflyable = true;
                windFactor = EnergyMath.scalarWindFactor(windSpeedMs, windToleranceMs, FeasibilityConstants.K_WIND);
                cruiseTimeHours = (distanceM / cruiseSpeedMs) / 3600.0;
                cruiseWh = EnergyMath.cruiseEnergyWh(distanceM, cruiseSpeedMs, cruisePowerW, payloadFactor, windFactor);
            } else {
                cruiseTimeHours = vectorResult.cruiseTimeHours();
                double nominalCruiseHours = (distanceM / cruiseSpeedMs) / 3600.0;
                windFactor = nominalCruiseHours > 0.0 ? Math.max(0.5, cruiseTimeHours / nominalCruiseHours) : 1.0;
                cruiseWh = cruisePowerW * cruiseTimeHours * payloadFactor;
            }
        } else {
            if (windSpeedMs != null && windSpeedMs > 0.0) {
                windFactor = EnergyMath.scalarWindFactor(windSpeedMs, windToleranceMs, FeasibilityConstants.K_WIND);
            }
            cruiseTimeHours = (distanceM / cruiseSpeedMs) / 3600.0;
            cruiseWh = EnergyMath.cruiseEnergyWh(distanceM, cruiseSpeedMs, cruisePowerW, payloadFactor, windFactor);
        }

        double hoverTimeHours = hoverTimeS / 3600.0;
        double hoverWh = EnergyMath.hoverEnergyWh(hoverTimeS, hoverPowerW, payloadFactor);

        double climbTimeHours;
        double climbWh;
        if (totalClimbM > 0.0) {
            climbTimeHours = (totalClimbM / EnergyMath.DEFAULT_CLIMB_SPEED_MS) / 3600.0;
            climbWh = EnergyMath.climbEnergyWh(
                    totalClimbM, EnergyMath.DEFAULT_CLIMB_SPEED_MS, hoverPowerW,
                    EnergyMath.DEFAULT_CLIMB_POWER_MULTIPLIER, payloadFactor);
        } else {
            climbTimeHours = 0.0;
            climbWh = (cruiseWh + hoverWh) * FeasibilityConstants.CLIMB_SURCHARGE;
        }

        double requiredWh = cruiseWh + hoverWh + climbWh;
        double marginPct = EnergyMath.energyMarginPct(usableWh, requiredWh);

        boolean payloadExceeded = payloadKg > maxPayloadKg;
        double totalFlightTimeMin = (cruiseTimeHours + hoverTimeHours + climbTimeHours) * 60.0;
        Double maxFlightTimeMin = (spec != null && spec.maxFlightTimeMin() != null && spec.maxFlightTimeMin() > 0)
                ? spec.maxFlightTimeMin()
                : null;
        double maxAllowedFlightTimeMin = maxFlightTimeMin != null
                ? maxFlightTimeMin * (1.0 - FeasibilityConstants.RESERVE_FRACTION)
                : Double.POSITIVE_INFINITY;
        boolean enduranceExceeded = maxFlightTimeMin != null && totalFlightTimeMin > maxAllowedFlightTimeMin;

        Verdict verdict = resolveVerdict(windExceeded, payloadExceeded, enduranceExceeded, marginPct);
        String confidence = resolveConfidence(spec, windSpeedMs);

        List<EnergySolutionSpec> solutions = verdict == Verdict.GO
                ? List.of()
                : buildSolutions(usableWh, requiredWh, distanceM, cruiseWh, hoverWh, climbWh,
                        totalClimbM > 0.0, cruisePowerW, cruiseSpeedMs, payloadKg, maxPayloadKg,
                        payloadFactor, windSpeedMs, windFactor, windToleranceMs, windExceeded);

        List<EnergyMessageSpec> explanationMessages = new ArrayList<>();
        String explanation = buildExplanation(
                usableWh, requiredWh, cruiseWh, hoverWh, climbWh, marginPct, verdict,
                windExceeded, vectorWindUnflyable, windSpeedMs, windGustMs, cruiseSpeedMs, windToleranceMs,
                payloadExceeded, payloadKg, maxPayloadKg, enduranceExceeded, totalFlightTimeMin,
                maxAllowedFlightTimeMin, explanationMessages);

        return new EnergyEvaluationOutput(
                verdict, marginPct, usableWh, requiredWh, cruiseWh, hoverWh, climbWh,
                payloadFactor, windFactor, confidence, windExceeded, solutions,
                explanation, "deterministic", explanationMessages);
    }

    private static Verdict resolveVerdict(
            boolean windExceeded, boolean payloadExceeded, boolean enduranceExceeded, double marginPct) {
        if (windExceeded || payloadExceeded || enduranceExceeded || marginPct < 0.0) {
            return Verdict.NO_GO;
        }
        return marginPct < FeasibilityConstants.GO_THRESHOLD_PCT ? Verdict.MARGINAL : Verdict.GO;
    }

    private static String resolveConfidence(DroneEnergyProfile spec, Double windSpeedMs) {
        if (spec == null || spec.batteryCapacityWh() == null) {
            return "LOW";
        }
        boolean complete = spec.batteryCapacityWh() > 0
                && spec.hoverPowerW() != null && spec.hoverPowerW() > 0
                && spec.cruisePowerW() != null && spec.cruisePowerW() > 0
                && spec.cruiseSpeedMs() != null && spec.cruiseSpeedMs() > 0;
        return (!complete || windSpeedMs == null) ? "MEDIUM" : "HIGH";
    }

    private static List<EnergySolutionSpec> buildSolutions(
            double usableWh, double requiredWh, double distanceM,
            double cruiseWh, double hoverWh, double climbWh, boolean explicit3dClimb,
            double cruisePowerW, double cruiseSpeedMs, double payloadKg, double maxPayloadKg,
            double payloadFactor, Double windSpeedMs, double windFactor,
            double windToleranceMs, boolean windExceeded) {
        double targetWhForGo = usableWh * (1.0 - FeasibilityConstants.GO_THRESHOLD_PCT / 100.0);
        double maxFeasiblePayloadKg = computeMaxFeasiblePayloadKg(
                targetWhForGo, requiredWh, payloadFactor, payloadKg, maxPayloadKg);
        double maxFeasibleWindMs = computeMaxFeasibleWindMs(
                targetWhForGo, cruiseWh, hoverWh, climbWh, explicit3dClimb, windFactor, windToleranceMs);
        double maxSingleChargeDistanceM = computeMaxSingleChargeDistanceM(
                targetWhForGo, distanceM, cruiseWh, hoverWh, climbWh, explicit3dClimb,
                cruisePowerW, cruiseSpeedMs, payloadFactor, windFactor);

        List<EnergySolutionSpec> solutions = new ArrayList<>(4);
        if (payloadKg > 0) {
            double targetPayloadKg = Math.max(0.0, Math.min(maxPayloadKg,
                    maxFeasiblePayloadKg < payloadKg ? maxFeasiblePayloadKg : payloadKg * 0.7));
            String currentKgStr = fmt1(payloadKg);
            String targetKgStr = fmt1(targetPayloadKg);
            String detail = "Reduce payload from " + currentKgStr + " kg to below " + targetKgStr
                    + " kg to meet energy margin threshold";
            solutions.add(new EnergySolutionSpec(
                    SolutionKind.REDUCE_PAYLOAD, "Reduce Payload", detail,
                    new EnergyMessageSpec("ENERGY_SOLUTION_REDUCE_PAYLOAD_LABEL", "Reduce Payload"),
                    new EnergyMessageSpec("ENERGY_SOLUTION_REDUCE_PAYLOAD_DETAIL",
                            Map.of("currentKg", currentKgStr, "targetKg", targetKgStr), detail)));
        }
        if (distanceM > 3000.0 || (maxSingleChargeDistanceM > 0.0 && distanceM > maxSingleChargeDistanceM)) {
            String label = "Plan Intermediate Charging Stop";
            String detail = maxSingleChargeDistanceM > 0.0 && distanceM > maxSingleChargeDistanceM
                    ? "Insert an intermediate vertiport waypoint for mid-mission battery recharging (max single-charge range "
                            + fmt1(maxSingleChargeDistanceM / 1000.0) + " km)"
                    : "Insert an intermediate vertiport waypoint for mid-mission battery recharging";
            solutions.add(new EnergySolutionSpec(
                    SolutionKind.CHARGING_STOP, label, detail,
                    new EnergyMessageSpec("ENERGY_SOLUTION_CHARGING_STOP_LABEL", label),
                    new EnergyMessageSpec("ENERGY_SOLUTION_CHARGING_STOP_DETAIL", detail)));
        }
        String otherLabel = "Assign Higher-Capacity Drone";
        String otherDetail = "Switch to an airframe model with larger battery capacity or greater wind tolerance";
        solutions.add(new EnergySolutionSpec(
                SolutionKind.OTHER_DRONE, otherLabel, otherDetail,
                new EnergyMessageSpec("ENERGY_SOLUTION_OTHER_DRONE_LABEL", otherLabel),
                new EnergyMessageSpec("ENERGY_SOLUTION_OTHER_DRONE_DETAIL", otherDetail)));
        if (windSpeedMs != null
                && (windExceeded || windSpeedMs > (windToleranceMs * 0.7) || windSpeedMs > maxFeasibleWindMs)) {
            double targetWindMs = Math.max(0.0, Math.min(windToleranceMs * 0.7, maxFeasibleWindMs));
            String targetMsStr = fmt1(targetWindMs);
            String currentMsStr = fmt1(windSpeedMs);
            String detail = "Postpone mission until sustained wind drops below " + targetMsStr
                    + " m/s (currently " + currentMsStr + " m/s)";
            solutions.add(new EnergySolutionSpec(
                    SolutionKind.AWAIT_WIND, "Await Favorable Wind Conditions", detail,
                    new EnergyMessageSpec("ENERGY_SOLUTION_AWAIT_WIND_LABEL", "Await Favorable Wind Conditions"),
                    new EnergyMessageSpec("ENERGY_SOLUTION_AWAIT_WIND_DETAIL",
                            Map.of("targetMs", targetMsStr, "currentMs", currentMsStr), detail)));
        }
        return solutions;
    }

    private static String buildExplanation(
            double usableWh, double requiredWh, double cruiseWh, double hoverWh, double climbWh,
            double marginPct, Verdict verdict, boolean windExceeded, boolean vectorWindUnflyable,
            Double windSpeedMs, Double windGustMs, double cruiseSpeedMs, double windToleranceMs,
            boolean payloadExceeded, double payloadKg, double maxPayloadKg,
            boolean enduranceExceeded, double totalFlightTimeMin, double maxAllowedFlightTimeMin,
            List<EnergyMessageSpec> messages) {
        String usableStr = fmt1(usableWh), requiredStr = fmt1(requiredWh), cruiseStr = fmt1(cruiseWh);
        String hoverStr = fmt1(hoverWh), climbStr = fmt1(climbWh), marginStr = fmt1(marginPct);
        String verdictName = verdict.name();
        String baseSummary = "Usable battery: " + usableStr + " Wh (reserve 20%), Required: " + requiredStr
                + " Wh (cruise: " + cruiseStr + " Wh, hover: " + hoverStr + " Wh, climb: " + climbStr
                + " Wh). Net margin: " + marginStr + "%. Verdict: " + verdictName + ".";
        messages.add(new EnergyMessageSpec("ENERGY_EXPLANATION_SUMMARY",
                Map.of("usableWh", usableStr, "requiredWh", requiredStr, "cruiseWh", cruiseStr,
                        "hoverWh", hoverStr, "climbWh", climbStr, "marginPct", marginStr,
                        "verdict", verdictName),
                baseSummary));
        if (!windExceeded && !payloadExceeded && !enduranceExceeded) {
            return baseSummary;
        }
        StringBuilder sb = new StringBuilder(baseSummary.length() + 192).append(baseSummary);
        if (windExceeded) {
            double reportedWindMs = windSpeedMs != null ? windSpeedMs : (windGustMs != null ? windGustMs : 0.0);
            String windStr = fmt1(reportedWindMs), limitStr = fmt1(windToleranceMs);
            String windText = vectorWindUnflyable
                    ? "Vector headwind/crosswind of " + windStr
                            + " m/s prevents safe forward groundspeed along planned heading (airspeed "
                            + fmt1(cruiseSpeedMs) + " m/s)."
                    : "Sustained wind speed of " + windStr + " m/s exceeds airframe limit (" + limitStr + " m/s).";
            sb.append(' ').append(windText);
            messages.add(new EnergyMessageSpec("ENERGY_EXPLANATION_WIND_EXCEEDED",
                    Map.of("windMs", windStr, "limitMs", limitStr), windText));
        }
        if (payloadExceeded) {
            String payloadStr = fmt1(payloadKg), maxPayloadStr = fmt1(maxPayloadKg);
            String payloadText = "Payload weight " + payloadStr + " kg exceeds max airframe payload ("
                    + maxPayloadStr + " kg).";
            sb.append(' ').append(payloadText);
            messages.add(new EnergyMessageSpec("ENERGY_EXPLANATION_PAYLOAD_EXCEEDED",
                    Map.of("payloadKg", payloadStr, "maxPayloadKg", maxPayloadStr), payloadText));
        }
        if (enduranceExceeded) {
            String timeStr = fmt1(totalFlightTimeMin), allowedStr = fmt1(maxAllowedFlightTimeMin);
            String enduranceText = "Estimated flight time " + timeStr + " min exceeds safe endurance limit ("
                    + allowedStr + " min with 20% reserve).";
            sb.append(' ').append(enduranceText);
            messages.add(new EnergyMessageSpec("ENERGY_EXPLANATION_ENDURANCE_EXCEEDED",
                    Map.of("flightTimeMin", timeStr, "maxAllowedMin", allowedStr), enduranceText));
        }
        return sb.toString();
    }

    private static VectorWindResult computeVectorWindCruise(
            List<List<Double>> coords, double targetDistanceM, double airspeedMs,
            double windSpeedMs, double windFromDeg) {
        double totalRouteDistM = 0.0;
        double totalTimeSec = 0.0;
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> a = coords.get(i);
            List<Double> b = coords.get(i + 1);
            if (a == null || b == null || a.size() < 2 || b.size() < 2
                    || a.get(0) == null || a.get(1) == null || b.get(0) == null || b.get(1) == null) {
                continue;
            }
            double segDistM = GeoMath.haversineMeters(a.get(1), a.get(0), b.get(1), b.get(0));
            if (segDistM <= 0.5) {
                continue;
            }
            double trackBearingDeg = GeoMath.initialBearingDegrees(a.get(1), a.get(0), b.get(1), b.get(0));
            WindGroundSpeed wgs = EnergyMath.computeWindGroundSpeed(airspeedMs, trackBearingDeg, windSpeedMs, windFromDeg);
            if (!wgs.flyable()) {
                return new VectorWindResult(0.0, true);
            }
            totalRouteDistM += segDistM;
            totalTimeSec += segDistM / wgs.groundSpeedMs();
        }
        if (totalRouteDistM <= 0.0) {
            return new VectorWindResult((targetDistanceM / airspeedMs) / 3600.0, false);
        }
        double scale = targetDistanceM > 0.0 ? (targetDistanceM / totalRouteDistM) : 1.0;
        return new VectorWindResult((totalTimeSec * scale) / 3600.0, false);
    }

    private static double computeTotalPositiveClimbMeters(List<List<Double>> coords) {
        if (coords == null || coords.size() < 2) {
            return 0.0;
        }
        double totalClimbM = 0.0;
        for (int i = 0; i < coords.size() - 1; i++) {
            List<Double> a = coords.get(i);
            List<Double> b = coords.get(i + 1);
            if (a != null && b != null && a.size() >= 3 && b.size() >= 3 && a.get(2) != null && b.get(2) != null) {
                double dz = b.get(2) - a.get(2);
                if (dz > 0.0) {
                    totalClimbM += dz;
                }
            }
        }
        return totalClimbM;
    }

    private static double computeMaxFeasiblePayloadKg(
            double targetWhForGo, double requiredWh, double payloadFactor, double payloadKg, double maxPayloadKg) {
        if (targetWhForGo <= 0.0 || requiredWh <= 0.0 || payloadFactor <= 0.0) {
            return 0.0;
        }
        double baseWhNoPayload = requiredWh / payloadFactor;
        double maxPayloadFactor = targetWhForGo / baseWhNoPayload;
        double algebraicMaxPayload = ((maxPayloadFactor - 1.0) / FeasibilityConstants.K_PAYLOAD) * maxPayloadKg;
        return Math.max(0.0, Math.min(maxPayloadKg, Math.min(payloadKg, algebraicMaxPayload)));
    }

    private static double computeMaxFeasibleWindMs(
            double targetWhForGo, double cruiseWh, double hoverWh, double climbWh,
            boolean explicit3dClimb, double windFactor, double windToleranceMs) {
        if (targetWhForGo <= 0.0) {
            return 0.0;
        }
        double cruiseWhNoWind = windFactor > 0.0 ? (cruiseWh / windFactor) : cruiseWh;
        if (cruiseWhNoWind <= 0.0) {
            return windToleranceMs;
        }
        double availableForCruiseWh = explicit3dClimb
                ? (targetWhForGo - hoverWh - climbWh)
                : ((targetWhForGo / (1.0 + FeasibilityConstants.CLIMB_SURCHARGE)) - hoverWh);
        if (availableForCruiseWh <= 0.0) {
            return 0.0;
        }
        double maxWindFactor = availableForCruiseWh / cruiseWhNoWind;
        return Math.max(0.0, ((maxWindFactor - 1.0) / FeasibilityConstants.K_WIND) * windToleranceMs);
    }

    private static double computeMaxSingleChargeDistanceM(
            double targetWhForGo, double distanceM, double cruiseWh, double hoverWh, double climbWh,
            boolean explicit3dClimb, double cruisePowerW, double cruiseSpeedMs,
            double payloadFactor, double windFactor) {
        if (targetWhForGo <= 0.0) {
            return 0.0;
        }
        double availableCruiseWh = explicit3dClimb
                ? (targetWhForGo - hoverWh - climbWh)
                : ((targetWhForGo / (1.0 + FeasibilityConstants.CLIMB_SURCHARGE)) - hoverWh);
        if (availableCruiseWh <= 0.0) {
            return 0.0;
        }
        double whPerMeter = distanceM > 0.0 && cruiseWh > 0.0
                ? (cruiseWh / distanceM)
                : ((cruisePowerW / (cruiseSpeedMs * 3600.0)) * payloadFactor * Math.max(0.5, windFactor));
        return whPerMeter > 0.0 ? (availableCruiseWh / whPerMeter) : 0.0;
    }

    private static double positiveOrDefault(Double value, double fallback) {
        return value != null && value > 0.0 ? value : fallback;
    }

    private static String fmt1(double value) {
        if (Double.doubleToRawLongBits(value) == 0L) {
            return "0.0";
        }
        double abs = Math.abs(value);
        if (abs > 0.0 && abs < 1.0e10) {
            double scaled = abs * 10.0;
            if (Math.abs((scaled - Math.floor(scaled)) - 0.5) > 1.0e-3) {
                long rounded = Math.round(scaled);
                return (value < 0.0 ? "-" : "") + (rounded / 10L) + "." + (rounded % 10L);
            }
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
