package com.utm.flight.service;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flight.config.FeasibilityConfig;
import com.utm.flight.model.enumeration.SolutionKind;
import com.utm.flight.model.enumeration.Verdict;
import com.utm.flight.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flight.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flight.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flight.viewmodel.feasibility.FeasibilitySolutionVm;
import com.utm.flight.viewmodel.feasibility.MissionProfileVm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
@Slf4j
public class EnergyModelServiceImpl implements EnergyModelService {

        private static final double EARTH_RADIUS_M = 6_371_000.0;
        private static final double DEFAULT_CLIMB_SPEED_MS = 3.0;
        private static final double CLIMB_POWER_MULTIPLIER = 1.35;
        private static final double GUST_TOLERANCE_MULTIPLIER = 1.25;
        private static final double MIN_VECTOR_GROUNDSPEED_MS = 1.0;

        @Override
        public EnergyCalculationResultVm calculateEnergy(
                        DroneEnergySpecVm droneSpec,
                        MissionProfileVm missionProfile,
                        EnvConditionsVm envConditions) {

                double batteryCapacityWh = (droneSpec != null && droneSpec.batteryCapacityWh() != null
                                && droneSpec.batteryCapacityWh() > 0)
                                                ? droneSpec.batteryCapacityWh()
                                                : 500.0;

                double batteryHealthPct = (droneSpec != null && droneSpec.batteryHealthPct() != null
                                && droneSpec.batteryHealthPct() >= 0.0)
                                                ? Math.min(100.0, droneSpec.batteryHealthPct())
                                                : FeasibilityConfig.DEFAULT_BATTERY_HEALTH_PCT;

                double hoverPowerW = (droneSpec != null && droneSpec.hoverPowerW() != null
                                && droneSpec.hoverPowerW() > 0)
                                                ? droneSpec.hoverPowerW()
                                                : FeasibilityConfig.DEFAULT_HOVER_POWER_W;

                double cruisePowerW = (droneSpec != null && droneSpec.cruisePowerW() != null
                                && droneSpec.cruisePowerW() > 0)
                                                ? droneSpec.cruisePowerW()
                                                : FeasibilityConfig.DEFAULT_CRUISE_POWER_W;

                double cruiseSpeedMs = (droneSpec != null && droneSpec.cruiseSpeedMs() != null
                                && droneSpec.cruiseSpeedMs() > 0)
                                                ? droneSpec.cruiseSpeedMs()
                                                : FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS;

                double windToleranceMs = (droneSpec != null && droneSpec.windToleranceMs() != null
                                && droneSpec.windToleranceMs() > 0)
                                                ? droneSpec.windToleranceMs()
                                                : FeasibilityConfig.DEFAULT_WIND_TOLERANCE_MS;

                double maxPayloadKg = (droneSpec != null && droneSpec.maxPayloadKg() != null
                                && droneSpec.maxPayloadKg() > 0)
                                                ? droneSpec.maxPayloadKg()
                                                : FeasibilityConfig.DEFAULT_MAX_PAYLOAD_KG;

                double currentBatteryPct = (droneSpec != null && droneSpec.currentBatteryPct() != null
                                && droneSpec.currentBatteryPct() >= 0.0)
                                                ? Math.min(100.0, droneSpec.currentBatteryPct())
                                                : 100.0;

                double usableWh = batteryCapacityWh
                                * (batteryHealthPct / 100.0)
                                * (currentBatteryPct / 100.0)
                                * (1.0 - FeasibilityConfig.RESERVE_FRACTION);

                double distanceM = missionProfile != null ? Math.max(0.0, missionProfile.distanceM()) : 0.0;
                double hoverTimeS = missionProfile != null ? Math.max(0.0, missionProfile.hoverTimeS())
                                : FeasibilityConfig.DEFAULT_HOVER_TIME_S;
                double payloadKg = missionProfile != null ? Math.max(0.0, missionProfile.payloadKg()) : 0.0;
                List<List<Double>> routeCoordinates = missionProfile != null ? missionProfile.routeCoordinates() : null;

                double payloadFactor = 1.0 + FeasibilityConfig.K_PAYLOAD * (payloadKg / maxPayloadKg);

                Double windSpeedMs = envConditions != null ? envConditions.windSpeedMs() : null;
                Double windDirectionDeg = envConditions != null ? envConditions.windDirectionDeg() : null;
                Double windGustMs = envConditions != null ? envConditions.windGustMs() : null;

                double windFactor = 1.0;
                boolean windExceeded = false;
                boolean vectorWindUnflyable = false;
                if (windSpeedMs != null && windSpeedMs > windToleranceMs) {
                        windExceeded = true;
                }
                if (windGustMs != null && windGustMs > windToleranceMs * GUST_TOLERANCE_MULTIPLIER) {
                        windExceeded = true;
                }

                double totalClimbM = computeTotalPositiveClimbMeters(routeCoordinates);
                boolean useVectorWind = windDirectionDeg != null
                                && windSpeedMs != null && windSpeedMs > 0.0
                                && routeCoordinates != null && routeCoordinates.size() >= 2;

                double cruiseTimeHours;
                double cruiseWh;
                if (useVectorWind) {
                        VectorWindResult vectorResult = computeVectorWindCruise(
                                        routeCoordinates, distanceM, cruiseSpeedMs, windSpeedMs, windDirectionDeg);
                        if (vectorResult.unflyable()) {
                                windExceeded = true;
                                vectorWindUnflyable = true;
                                double scalarFactor = 1.0 + FeasibilityConfig.K_WIND * (windSpeedMs / windToleranceMs);
                                windFactor = scalarFactor;
                                cruiseTimeHours = (distanceM / cruiseSpeedMs) / 3600.0;
                                cruiseWh = cruisePowerW * cruiseTimeHours * payloadFactor * scalarFactor;
                        } else {
                                cruiseTimeHours = vectorResult.cruiseTimeHours();
                                double nominalCruiseHours = (distanceM / cruiseSpeedMs) / 3600.0;
                                windFactor = nominalCruiseHours > 0.0
                                                ? Math.max(0.5, cruiseTimeHours / nominalCruiseHours)
                                                : 1.0;
                                cruiseWh = cruisePowerW * cruiseTimeHours * payloadFactor;
                        }
                } else {
                        if (windSpeedMs != null && windSpeedMs > 0.0) {
                                windFactor = 1.0 + FeasibilityConfig.K_WIND * (windSpeedMs / windToleranceMs);
                        }
                        cruiseTimeHours = (distanceM / cruiseSpeedMs) / 3600.0;
                        cruiseWh = cruisePowerW * cruiseTimeHours * payloadFactor * windFactor;
                }

                double hoverTimeHours = hoverTimeS / 3600.0;
                double hoverWh = hoverPowerW * hoverTimeHours * payloadFactor;

                double climbTimeHours;
                double climbWh;
                if (totalClimbM > 0.0) {
                        climbTimeHours = (totalClimbM / DEFAULT_CLIMB_SPEED_MS) / 3600.0;
                        climbWh = hoverPowerW * CLIMB_POWER_MULTIPLIER * climbTimeHours * payloadFactor;
                } else {
                        climbTimeHours = 0.0;
                        climbWh = (cruiseWh + hoverWh) * FeasibilityConfig.CLIMB_SURCHARGE;
                }

                double requiredWh = cruiseWh + hoverWh + climbWh;

                double marginPct = usableWh > 0 ? ((usableWh - requiredWh) / usableWh) * 100.0 : -100.0;

                boolean payloadExceeded = payloadKg > maxPayloadKg;
                double totalFlightTimeMin = (cruiseTimeHours + hoverTimeHours + climbTimeHours) * 60.0;
                Double maxFlightTimeMin = (droneSpec != null && droneSpec.maxFlightTimeMin() != null
                                && droneSpec.maxFlightTimeMin() > 0)
                                                ? droneSpec.maxFlightTimeMin()
                                                : null;
                double maxAllowedFlightTimeMin = maxFlightTimeMin != null
                                ? maxFlightTimeMin * (1.0 - FeasibilityConfig.RESERVE_FRACTION)
                                : Double.POSITIVE_INFINITY;
                boolean enduranceExceeded = maxFlightTimeMin != null && totalFlightTimeMin > maxAllowedFlightTimeMin;

                Verdict verdict;
                if (windExceeded || payloadExceeded || enduranceExceeded || marginPct < 0.0) {
                        verdict = Verdict.NO_GO;
                } else if (marginPct < FeasibilityConfig.GO_THRESHOLD_PCT) {
                        verdict = Verdict.MARGINAL;
                } else {
                        verdict = Verdict.GO;
                }

                boolean hasCompleteSpecs = droneSpec != null
                                && droneSpec.batteryCapacityWh() != null && droneSpec.batteryCapacityWh() > 0
                                && droneSpec.hoverPowerW() != null && droneSpec.hoverPowerW() > 0
                                && droneSpec.cruisePowerW() != null && droneSpec.cruisePowerW() > 0
                                && droneSpec.cruiseSpeedMs() != null && droneSpec.cruiseSpeedMs() > 0;
                String confidence;
                if (droneSpec == null || droneSpec.batteryCapacityWh() == null) {
                        confidence = "LOW";
                } else if (!hasCompleteSpecs || windSpeedMs == null) {
                        confidence = "MEDIUM";
                } else {
                        confidence = "HIGH";
                }

                double targetWhForGo = usableWh * (1.0 - FeasibilityConfig.GO_THRESHOLD_PCT / 100.0);
                double maxFeasiblePayloadKg = computeMaxFeasiblePayloadKg(
                                targetWhForGo, requiredWh, payloadFactor, payloadKg, maxPayloadKg);
                double maxFeasibleWindMs = computeMaxFeasibleWindMs(
                                targetWhForGo, cruiseWh, hoverWh, climbWh, totalClimbM > 0.0, windFactor, windToleranceMs);
                double maxSingleChargeDistanceM = computeMaxSingleChargeDistanceM(
                                targetWhForGo, distanceM, cruiseWh, hoverWh, climbWh, totalClimbM > 0.0,
                                cruisePowerW, cruiseSpeedMs, payloadFactor, windFactor);

                List<FeasibilitySolutionVm> solutions = new ArrayList<>();
                if (verdict != Verdict.GO) {
                        if (payloadKg > 0) {
                                double targetPayloadKg = Math.max(0.0, Math.min(maxPayloadKg,
                                                maxFeasiblePayloadKg < payloadKg ? maxFeasiblePayloadKg : payloadKg * 0.7));
                                String detail = String.format(Locale.ROOT,
                                                "Reduce payload from %.1f kg to below %.1f kg to meet energy margin threshold",
                                                payloadKg,
                                                targetPayloadKg);
                                solutions.add(new FeasibilitySolutionVm(
                                                SolutionKind.REDUCE_PAYLOAD,
                                                "Reduce Payload",
                                                detail,
                                                new LocalizedMessageVm("ENERGY_SOLUTION_REDUCE_PAYLOAD_LABEL", "Reduce Payload"),
                                                new LocalizedMessageVm(
                                                                "ENERGY_SOLUTION_REDUCE_PAYLOAD_DETAIL",
                                                                Map.of(
                                                                                "currentKg", fmt1(payloadKg),
                                                                                "targetKg", fmt1(targetPayloadKg)),
                                                                detail)));
                        }
                        if (distanceM > 3000.0 || (maxSingleChargeDistanceM > 0.0 && distanceM > maxSingleChargeDistanceM)) {
                                String label = "Plan Intermediate Charging Stop";
                                String detail = maxSingleChargeDistanceM > 0.0 && distanceM > maxSingleChargeDistanceM
                                                ? String.format(Locale.ROOT,
                                                                "Insert an intermediate vertiport waypoint for mid-mission battery recharging (max single-charge range %.1f km)",
                                                                maxSingleChargeDistanceM / 1000.0)
                                                : "Insert an intermediate vertiport waypoint for mid-mission battery recharging";
                                solutions.add(new FeasibilitySolutionVm(
                                                SolutionKind.CHARGING_STOP,
                                                label,
                                                detail,
                                                new LocalizedMessageVm("ENERGY_SOLUTION_CHARGING_STOP_LABEL", label),
                                                new LocalizedMessageVm("ENERGY_SOLUTION_CHARGING_STOP_DETAIL", detail)));
                        }
                        String otherLabel = "Assign Higher-Capacity Drone";
                        String otherDetail = "Switch to an airframe model with larger battery capacity or greater wind tolerance";
                        solutions.add(new FeasibilitySolutionVm(
                                        SolutionKind.OTHER_DRONE,
                                        otherLabel,
                                        otherDetail,
                                        new LocalizedMessageVm("ENERGY_SOLUTION_OTHER_DRONE_LABEL", otherLabel),
                                        new LocalizedMessageVm("ENERGY_SOLUTION_OTHER_DRONE_DETAIL", otherDetail)));
                        if (windSpeedMs != null && (windExceeded || windSpeedMs > (windToleranceMs * 0.7) || windSpeedMs > maxFeasibleWindMs)) {
                                double targetWindMs = Math.max(0.0, Math.min(windToleranceMs * 0.7, maxFeasibleWindMs));
                                String detail = String.format(Locale.ROOT,
                                                "Postpone mission until sustained wind drops below %.1f m/s (currently %.1f m/s)",
                                                targetWindMs, windSpeedMs);
                                solutions.add(new FeasibilitySolutionVm(
                                                SolutionKind.AWAIT_WIND,
                                                "Await Favorable Wind Conditions",
                                                detail,
                                                new LocalizedMessageVm("ENERGY_SOLUTION_AWAIT_WIND_LABEL", "Await Favorable Wind Conditions"),
                                                new LocalizedMessageVm(
                                                                "ENERGY_SOLUTION_AWAIT_WIND_DETAIL",
                                                                Map.of(
                                                                                "targetMs", fmt1(targetWindMs),
                                                                                "currentMs", fmt1(windSpeedMs)),
                                                                detail)));
                        }
                }

                String baseSummary = String.format(Locale.ROOT,
                                "Usable battery: %.1f Wh (reserve 20%%), Required: %.1f Wh (cruise: %.1f Wh, hover: %.1f Wh, climb: %.1f Wh). Net margin: %.1f%%. Verdict: %s.",
                                usableWh, requiredWh, cruiseWh, hoverWh, climbWh, marginPct, verdict.name());
                List<LocalizedMessageVm> explanationMessages = new ArrayList<>();
                explanationMessages.add(new LocalizedMessageVm(
                                "ENERGY_EXPLANATION_SUMMARY",
                                Map.of(
                                                "usableWh", fmt1(usableWh),
                                                "requiredWh", fmt1(requiredWh),
                                                "cruiseWh", fmt1(cruiseWh),
                                                "hoverWh", fmt1(hoverWh),
                                                "climbWh", fmt1(climbWh),
                                                "marginPct", fmt1(marginPct),
                                                "verdict", verdict.name()),
                                baseSummary));

                StringBuilder explanation = new StringBuilder(baseSummary);

                if (windExceeded) {
                        double reportedWindMs = windSpeedMs != null ? windSpeedMs : (windGustMs != null ? windGustMs : 0.0);
                        String windText = vectorWindUnflyable
                                        ? String.format(Locale.ROOT,
                                                        "Vector headwind/crosswind of %.1f m/s prevents safe forward groundspeed along planned heading (airspeed %.1f m/s).",
                                                        reportedWindMs, cruiseSpeedMs)
                                        : String.format(Locale.ROOT,
                                                        "Sustained wind speed of %.1f m/s exceeds airframe limit (%.1f m/s).",
                                                        reportedWindMs, windToleranceMs);
                        explanation.append(" ").append(windText);
                        explanationMessages.add(new LocalizedMessageVm(
                                        "ENERGY_EXPLANATION_WIND_EXCEEDED",
                                        Map.of("windMs", fmt1(reportedWindMs), "limitMs", fmt1(windToleranceMs)),
                                        windText));
                }
                if (payloadExceeded) {
                        String payloadText = String.format(Locale.ROOT,
                                        "Payload weight %.1f kg exceeds max airframe payload (%.1f kg).",
                                        payloadKg, maxPayloadKg);
                        explanation.append(" ").append(payloadText);
                        explanationMessages.add(new LocalizedMessageVm(
                                        "ENERGY_EXPLANATION_PAYLOAD_EXCEEDED",
                                        Map.of("payloadKg", fmt1(payloadKg), "maxPayloadKg", fmt1(maxPayloadKg)),
                                        payloadText));
                }
                if (enduranceExceeded) {
                        String enduranceText = String.format(Locale.ROOT,
                                        "Estimated flight time %.1f min exceeds safe endurance limit (%.1f min with 20%% reserve).",
                                        totalFlightTimeMin, maxAllowedFlightTimeMin);
                        explanation.append(" ").append(enduranceText);
                        explanationMessages.add(new LocalizedMessageVm(
                                        "ENERGY_EXPLANATION_ENDURANCE_EXCEEDED",
                                        Map.of("flightTimeMin", fmt1(totalFlightTimeMin),
                                                        "maxAllowedMin", fmt1(maxAllowedFlightTimeMin)),
                                        enduranceText));
                }

                return new EnergyCalculationResultVm(
                                verdict,
                                marginPct,
                                usableWh,
                                requiredWh,
                                cruiseWh,
                                hoverWh,
                                climbWh,
                                payloadFactor,
                                windFactor,
                                confidence,
                                windExceeded,
                                solutions,
                                explanation.toString(),
                                "deterministic",
                                explanationMessages);
        }

        private record VectorWindResult(double cruiseTimeHours, boolean unflyable) {
        }

        private static VectorWindResult computeVectorWindCruise(
                        List<List<Double>> coords,
                        double targetDistanceM,
                        double airspeedMs,
                        double windSpeedMs,
                        double windFromDeg) {
                double totalRouteDistM = 0.0;
                double totalTimeSec = 0.0;
                for (int i = 0; i < coords.size() - 1; i++) {
                        List<Double> a = coords.get(i);
                        List<Double> b = coords.get(i + 1);
                        if (a == null || b == null || a.size() < 2 || b.size() < 2
                                        || a.get(0) == null || a.get(1) == null || b.get(0) == null || b.get(1) == null) {
                                continue;
                        }
                        double segDistM = haversineMeters(a.get(1), a.get(0), b.get(1), b.get(0));
                        if (segDistM <= 0.5) {
                                continue;
                        }
                        double trackBearingDeg = initialBearingDeg(a.get(1), a.get(0), b.get(1), b.get(0));
                        double relRad = Math.toRadians(windFromDeg - trackBearingDeg);
                        double vHead = windSpeedMs * Math.cos(relRad);
                        double vCross = windSpeedMs * Math.sin(relRad);
                        if (Math.abs(vCross) >= airspeedMs) {
                                return new VectorWindResult(0.0, true);
                        }
                        double groundspeedMs = Math.sqrt(airspeedMs * airspeedMs - vCross * vCross) - vHead;
                        if (groundspeedMs <= MIN_VECTOR_GROUNDSPEED_MS) {
                                return new VectorWindResult(0.0, true);
                        }
                        totalRouteDistM += segDistM;
                        totalTimeSec += segDistM / groundspeedMs;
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
                        if (a != null && b != null && a.size() >= 3 && b.size() >= 3
                                        && a.get(2) != null && b.get(2) != null) {
                                double dz = b.get(2) - a.get(2);
                                if (dz > 0.0) {
                                        totalClimbM += dz;
                                }
                        }
                }
                return totalClimbM;
        }

        private static double computeMaxFeasiblePayloadKg(
                        double targetWhForGo,
                        double requiredWh,
                        double payloadFactor,
                        double payloadKg,
                        double maxPayloadKg) {
                if (targetWhForGo <= 0.0 || requiredWh <= 0.0 || payloadFactor <= 0.0) {
                        return 0.0;
                }
                double baseWhNoPayload = requiredWh / payloadFactor;
                double maxPayloadFactor = targetWhForGo / baseWhNoPayload;
                double algebraicMaxPayload = ((maxPayloadFactor - 1.0) / FeasibilityConfig.K_PAYLOAD) * maxPayloadKg;
                return Math.max(0.0, Math.min(maxPayloadKg, Math.min(payloadKg, algebraicMaxPayload)));
        }

        private static double computeMaxFeasibleWindMs(
                        double targetWhForGo,
                        double cruiseWh,
                        double hoverWh,
                        double climbWh,
                        boolean explicit3dClimb,
                        double windFactor,
                        double windToleranceMs) {
                if (targetWhForGo <= 0.0) {
                        return 0.0;
                }
                double cruiseWhNoWind = windFactor > 0.0 ? (cruiseWh / windFactor) : cruiseWh;
                if (cruiseWhNoWind <= 0.0) {
                        return windToleranceMs;
                }
                double availableForCruiseWh = explicit3dClimb
                                ? (targetWhForGo - hoverWh - climbWh)
                                : ((targetWhForGo / (1.0 + FeasibilityConfig.CLIMB_SURCHARGE)) - hoverWh);
                if (availableForCruiseWh <= 0.0) {
                        return 0.0;
                }
                double maxWindFactor = availableForCruiseWh / cruiseWhNoWind;
                return Math.max(0.0, ((maxWindFactor - 1.0) / FeasibilityConfig.K_WIND) * windToleranceMs);
        }

        private static double computeMaxSingleChargeDistanceM(
                        double targetWhForGo,
                        double distanceM,
                        double cruiseWh,
                        double hoverWh,
                        double climbWh,
                        boolean explicit3dClimb,
                        double cruisePowerW,
                        double cruiseSpeedMs,
                        double payloadFactor,
                        double windFactor) {
                if (targetWhForGo <= 0.0) {
                        return 0.0;
                }
                double availableCruiseWh = explicit3dClimb
                                ? (targetWhForGo - hoverWh - climbWh)
                                : ((targetWhForGo / (1.0 + FeasibilityConfig.CLIMB_SURCHARGE)) - hoverWh);
                if (availableCruiseWh <= 0.0) {
                        return 0.0;
                }
                double whPerMeter = distanceM > 0.0 && cruiseWh > 0.0
                                ? (cruiseWh / distanceM)
                                : ((cruisePowerW / (cruiseSpeedMs * 3600.0)) * payloadFactor * Math.max(0.5, windFactor));
                return whPerMeter > 0.0 ? (availableCruiseWh / whPerMeter) : 0.0;
        }

        private static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
                double dLat = Math.toRadians(lat2 - lat1);
                double dLon = Math.toRadians(lon2 - lon1);
                double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                                                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
                return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        }

        private static double initialBearingDeg(double lat1, double lon1, double lat2, double lon2) {
                double phi1 = Math.toRadians(lat1);
                double phi2 = Math.toRadians(lat2);
                double dLon = Math.toRadians(lon2 - lon1);
                double y = Math.sin(dLon) * Math.cos(phi2);
                double x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLon);
                return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0;
        }

        private static String fmt1(double value) {
                return String.format(Locale.ROOT, "%.1f", value);
        }
}
