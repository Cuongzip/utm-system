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
                                && droneSpec.batteryHealthPct() > 0)
                                                ? droneSpec.batteryHealthPct()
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
                                && droneSpec.currentBatteryPct() > 0)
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

                double payloadFactor = 1.0 + FeasibilityConfig.K_PAYLOAD * (payloadKg / maxPayloadKg);

                Double windSpeedMs = envConditions != null ? envConditions.windSpeedMs() : null;
                double windFactor = 1.0;
                boolean windExceeded = false;
                if (windSpeedMs != null && windSpeedMs > 0) {
                        windFactor = 1.0 + FeasibilityConfig.K_WIND * (windSpeedMs / windToleranceMs);
                        if (windSpeedMs > windToleranceMs) {
                                windExceeded = true;
                        }
                }

                double cruiseTimeHours = (distanceM / cruiseSpeedMs) / 3600.0;
                double cruiseWh = cruisePowerW * cruiseTimeHours * payloadFactor * windFactor;

                double hoverTimeHours = hoverTimeS / 3600.0;
                double hoverWh = hoverPowerW * hoverTimeHours * payloadFactor;

                double climbWh = (cruiseWh + hoverWh) * FeasibilityConfig.CLIMB_SURCHARGE;

                double requiredWh = cruiseWh + hoverWh + climbWh;

                double marginPct = usableWh > 0 ? ((usableWh - requiredWh) / usableWh) * 100.0 : -100.0;

                boolean payloadExceeded = payloadKg > maxPayloadKg;

                Verdict verdict;
                if (windExceeded || payloadExceeded || marginPct < 0.0) {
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

                List<FeasibilitySolutionVm> solutions = new ArrayList<>();
                if (verdict != Verdict.GO) {
                        if (payloadKg > 0) {
                                double targetPayloadKg = Math.max(0.0, payloadKg * 0.7);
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
                        if (distanceM > 3000.0) {
                                String label = "Plan Intermediate Charging Stop";
                                String detail = "Insert an intermediate vertiport waypoint for mid-mission battery recharging";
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
                        if (windSpeedMs != null && windSpeedMs > (windToleranceMs * 0.7)) {
                                double targetWindMs = windToleranceMs * 0.7;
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
                        String windText = String.format(Locale.ROOT,
                                        "Sustained wind speed of %.1f m/s exceeds airframe limit (%.1f m/s).",
                                        windSpeedMs, windToleranceMs);
                        explanation.append(" ").append(windText);
                        explanationMessages.add(new LocalizedMessageVm(
                                        "ENERGY_EXPLANATION_WIND_EXCEEDED",
                                        Map.of("windMs", fmt1(windSpeedMs), "limitMs", fmt1(windToleranceMs)),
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

        private static String fmt1(double value) {
                return String.format(Locale.ROOT, "%.1f", value);
        }
}
