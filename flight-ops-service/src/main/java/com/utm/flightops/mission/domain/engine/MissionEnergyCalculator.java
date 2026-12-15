package com.utm.flightops.mission.domain.engine;

import com.utm.flightops.mission.domain.model.BatteryCycleSegmentDomain;
import com.utm.flightops.mission.domain.model.DroneEnergyProfile;
import com.utm.flightops.mission.domain.model.MissionLegDomain;
import com.utm.flightops.mission.domain.model.MissionWaypointNode;
import com.utm.starter.math.EnergyMath;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MissionEnergyCalculator {

    public static final double DEFAULT_CRUISE_POWER_W = 200.0;
    public static final double DEFAULT_HOVER_POWER_W = 250.0;
    public static final double DEFAULT_CRUISE_SPEED_MS = 12.0;
    public static final double DEFAULT_CLIMB_SPEED_MS = EnergyMath.DEFAULT_CLIMB_SPEED_MS;
    public static final double DEFAULT_MAX_PAYLOAD_KG = 5.0;
    public static final double DEFAULT_BATTERY_CAPACITY_WH = 500.0;
    public static final double RESERVE_FRACTION = EnergyMath.DEFAULT_RESERVE_FRACTION;
    public static final double K_PAYLOAD = 0.50;
    public static final double CLIMB_SURCHARGE = 0.15;
    public static final double TAKEOFF_LANDING_OVERHEAD_SEC = 30.0;

    public double usableBatteryWh(DroneEnergyProfile drone, double batteryPct) {
        return EnergyMath.usableBatteryWh(resolveCapacityWh(drone), resolveHealthPct(drone), batteryPct, RESERVE_FRACTION);
    }

    public double effectiveBatteryCapacityWh(DroneEnergyProfile drone) {
        return resolveCapacityWh(drone) * (resolveHealthPct(drone) / 100.0);
    }

    public double estimateEnergyWh(
            double distanceMeters,
            double hoverSeconds,
            double payloadKg,
            DroneEnergyProfile drone) {
        return estimateEnergyWh(distanceMeters, hoverSeconds, payloadKg, drone, 1.0);
    }

    public double estimateEnergyWh(
            double distanceMeters,
            double hoverSeconds,
            double payloadKg,
            DroneEnergyProfile drone,
            double windFactor) {
        double safeWind = Math.max(1.0, windFactor);
        double payloadFactor = EnergyMath.payloadFactor(Math.max(0.0, payloadKg), resolveMaxPayloadKg(drone), K_PAYLOAD);
        double cruiseWh = EnergyMath.cruiseEnergyWh(
                Math.max(0.0, distanceMeters), resolveCruiseSpeedMs(drone), resolveCruisePowerW(drone),
                payloadFactor, safeWind);
        double hoverWh = EnergyMath.hoverEnergyWh(
                Math.max(0.0, hoverSeconds), resolveHoverPowerW(drone), payloadFactor) * Math.sqrt(safeWind);
        double climbWh = (cruiseWh + hoverWh) * CLIMB_SURCHARGE;
        return Math.round((cruiseWh + hoverWh + climbWh) * 10.0) / 10.0;
    }

    public double computeMaxSingleChargeRangeMeters(
            double usableWh,
            double payloadKg,
            DroneEnergyProfile drone,
            double windFactor) {
        if (usableWh <= 0.0) {
            return 0.0;
        }
        double safeWind = Math.max(1.0, windFactor);
        double payloadFactor = EnergyMath.payloadFactor(Math.max(0.0, payloadKg), resolveMaxPayloadKg(drone), K_PAYLOAD);
        double climbMul = 1.0 + CLIMB_SURCHARGE;
        double overheadWh = EnergyMath.hoverEnergyWh(
                TAKEOFF_LANDING_OVERHEAD_SEC, resolveHoverPowerW(drone), payloadFactor) * Math.sqrt(safeWind) * climbMul;
        double availCruiseWh = Math.max(0.0, usableWh - overheadWh + 0.1);
        double whPerMeter = (resolveCruisePowerW(drone) / (resolveCruiseSpeedMs(drone) * 3600.0))
                * payloadFactor * safeWind * climbMul;
        return whPerMeter > 0.0 ? (availCruiseWh / whPerMeter) * 1.02 + 100.0 : 0.0;
    }

    public double estimateAdmissibleMinEnergyWh(
            double distanceMeters,
            double hoverSeconds,
            double minPayloadKg,
            DroneEnergyProfile drone,
            double windFactor) {
        double safeWind = Math.max(1.0, windFactor);
        double payloadFactor = EnergyMath.payloadFactor(Math.max(0.0, minPayloadKg), resolveMaxPayloadKg(drone), K_PAYLOAD);
        double cruiseWh = EnergyMath.cruiseEnergyWh(
                Math.max(0.0, distanceMeters), resolveCruiseSpeedMs(drone), resolveCruisePowerW(drone),
                payloadFactor, safeWind);
        double hoverWh = EnergyMath.hoverEnergyWh(
                Math.max(0.0, hoverSeconds), resolveHoverPowerW(drone), payloadFactor) * Math.sqrt(safeWind);
        return Math.max(0.0, (cruiseWh + hoverWh) * (1.0 + CLIMB_SURCHARGE) - 0.1);
    }

    public List<BatteryCycleSegmentDomain> calculateCumulativeBatterySegments(
            List<MissionLegDomain> legs,
            DroneEnergyProfile drone,
            double windFactor) {
        if (legs == null || legs.isEmpty()) {
            return List.of();
        }
        List<BatteryCycleSegmentDomain> segments = new ArrayList<>();
        int startLegIdx = 0;
        double cumulativeWh = 0.0;
        List<Integer> legIndices = new ArrayList<>();

        for (int i = 0; i < legs.size(); i++) {
            MissionLegDomain leg = legs.get(i);
            cumulativeWh += estimateEnergyWh(
                    leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone, windFactor);
            legIndices.add(leg.legIndex());

            boolean resetsAfterLeg = leg.stopoverType() != null && leg.stopoverType().resetsBattery();
            boolean isLastLeg = i == legs.size() - 1;
            if (resetsAfterLeg || isLastLeg) {
                segments.add(new BatteryCycleSegmentDomain(
                        segments.size(), startLegIdx, leg.legIndex(), segments.isEmpty(),
                        Math.round(cumulativeWh * 10.0) / 10.0, List.copyOf(legIndices)));
                cumulativeWh = 0.0;
                legIndices.clear();
                if (!isLastLeg) {
                    startLegIdx = legs.get(i + 1).legIndex();
                }
            }
        }
        return segments;
    }

    public Map<Integer, Double> computeExpectedInitialBatteryPcts(
            List<MissionLegDomain> legs,
            DroneEnergyProfile drone,
            double windFactor) {
        Map<Integer, Double> result = new HashMap<>();
        if (legs == null || legs.isEmpty()) {
            return result;
        }
        double effectiveCapWh = Math.max(1.0, effectiveBatteryCapacityWh(drone));
        double currentSocPct = drone != null && drone.currentBatteryPct() != null
                ? Math.max(0.0, Math.min(100.0, drone.currentBatteryPct()))
                : 100.0;

        for (MissionLegDomain leg : legs) {
            result.put(leg.legIndex(), Math.round(currentSocPct * 10.0) / 10.0);
            double legWh = estimateEnergyWh(
                    leg.distanceMeters(), leg.totalHoverSeconds(), leg.payloadWeightKg(), drone, windFactor);
            if (leg.stopoverType() != null && leg.stopoverType().resetsBattery()) {
                currentSocPct = 100.0;
            } else {
                currentSocPct = Math.max(0.0, currentSocPct - (legWh / effectiveCapWh) * 100.0);
            }
        }
        return result;
    }

    public double extractTotalHoverSeconds(List<MissionWaypointNode> waypoints) {
        if (waypoints == null || waypoints.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (MissionWaypointNode wp : waypoints) {
            total += extractWaypointHoverSeconds(wp);
        }
        return total;
    }

    public double extractWaypointHoverSeconds(MissionWaypointNode wp) {
        if (wp == null) {
            return 0.0;
        }
        if (wp.hoverDurationSec() != null && wp.hoverDurationSec() > 0) {
            return wp.hoverDurationSec();
        }
        if (wp.actions() != null) {
            Object raw = wp.actions().get("durationS");
            if (raw == null) {
                raw = wp.actions().get("hoverDurationSec");
            }
            if (raw instanceof Number n && n.doubleValue() > 0) {
                return n.doubleValue();
            }
        }
        return 0.0;
    }

    public double resolveCruiseSpeedMs(DroneEnergyProfile drone) {
        return drone != null && drone.cruiseSpeedMs() != null && drone.cruiseSpeedMs() > 0
                ? drone.cruiseSpeedMs() : DEFAULT_CRUISE_SPEED_MS;
    }

    private double resolveCapacityWh(DroneEnergyProfile drone) {
        return drone != null && drone.batteryCapacityWh() != null && drone.batteryCapacityWh() > 0
                ? drone.batteryCapacityWh() : DEFAULT_BATTERY_CAPACITY_WH;
    }

    private double resolveHealthPct(DroneEnergyProfile drone) {
        return drone != null && drone.batteryHealthPct() != null
                ? Math.max(10.0, Math.min(100.0, drone.batteryHealthPct())) : 100.0;
    }

    private double resolveCruisePowerW(DroneEnergyProfile drone) {
        return drone != null && drone.cruisePowerW() != null && drone.cruisePowerW() > 0
                ? drone.cruisePowerW() : DEFAULT_CRUISE_POWER_W;
    }

    private double resolveHoverPowerW(DroneEnergyProfile drone) {
        return drone != null && drone.hoverPowerW() != null && drone.hoverPowerW() > 0
                ? drone.hoverPowerW() : DEFAULT_HOVER_POWER_W;
    }

    private double resolveMaxPayloadKg(DroneEnergyProfile drone) {
        return drone != null && drone.maxPayloadKg() != null && drone.maxPayloadKg() > 0
                ? drone.maxPayloadKg() : DEFAULT_MAX_PAYLOAD_KG;
    }
}
