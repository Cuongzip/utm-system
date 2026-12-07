package com.utm.flight.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.flight.config.FeasibilityConfig;
import com.utm.flight.model.Flight;
import com.utm.flight.viewmodel.client.AirspacePathCheckResultVm;
import com.utm.flight.viewmodel.client.AirspacePathCheckResultVm.AirspacePathViolationVm;
import com.utm.flight.viewmodel.client.DroneBriefVm;
import com.utm.flight.viewmodel.client.TelemetryBriefVm;
import com.utm.flight.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flight.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flight.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flight.viewmodel.feasibility.MissionProfileVm;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

final class FlightContingencyPlanner {

    static final double TAKEOFF_SAFE_CLEARANCE_M = 20.0;
    static final double SLANT_CLIMB_GRADIENT = 0.30;
    static final double MIN_SLANT_LEG_DISTANCE_M = 80.0;
    static final double CONTINGENCY_RESERVE_BATTERY_PCT = 10.0;
    static final double CONTINGENCY_LANDING_HOVER_S = 90.0;
    static final double EARTH_RADIUS_M = 6_371_000.0;

    private static final ObjectMapper JSON = new ObjectMapper();

    private FlightContingencyPlanner() {
    }

    record PlannedCorridor(List<List<Double>> coordinates, boolean backtracked) {
    }

    record EnergyCheck(boolean feasible, Double marginPct, Double requiredPct, Double liveBatteryPct) {
    }

    static PlannedCorridor buildBacktrackRthCorridor(
            List<List<Double>> plannedCoords,
            double curLat,
            double curLon,
            double curAlt,
            double safeRtlAlt,
            double depLat,
            double depLon) {
        boolean returningToOrigin = plannedCoords != null
                && plannedCoords.size() >= 3
                && plannedCoords.getFirst() != null
                && plannedCoords.getFirst().size() >= 2
                && haversineMeters(depLat, depLon, plannedCoords.getFirst().get(1),
                        plannedCoords.getFirst().get(0)) <= 50.0;
        if (!returningToOrigin) {
            return new PlannedCorridor(
                    buildTwoPhaseContingencyCorridor(curLat, curLon, safeRtlAlt, depLat, depLon),
                    false);
        }

        double horizToDep = haversineMeters(curLat, curLon, depLat, depLon);
        int bestSegIdx = -1;
        double bestSegDist = Double.MAX_VALUE;
        double metersPerDegLat = EARTH_RADIUS_M * Math.PI / 180.0;
        double metersPerDegLon = metersPerDegLat * Math.max(1e-6, Math.cos(Math.toRadians(curLat)));
        for (int i = 0; i < plannedCoords.size() - 1; i++) {
            List<Double> a = plannedCoords.get(i);
            List<Double> b = plannedCoords.get(i + 1);
            if (a == null || b == null || a.size() < 2 || b.size() < 2
                    || a.get(0) == null || a.get(1) == null || b.get(0) == null || b.get(1) == null) {
                continue;
            }
            double ax = (a.get(0) - curLon) * metersPerDegLon;
            double ay = (a.get(1) - curLat) * metersPerDegLat;
            double bx = (b.get(0) - curLon) * metersPerDegLon;
            double by = (b.get(1) - curLat) * metersPerDegLat;
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            if (lenSq <= 4.0) {
                continue;
            }
            double t = Math.max(0.0, Math.min(1.0, ((-ax) * dx + (-ay) * dy) / lenSq));
            double px = ax + t * dx;
            double py = ay + t * dy;
            double d = Math.hypot(px, py);
            if (d < bestSegDist) {
                bestSegDist = d;
                bestSegIdx = i;
            }
        }

        boolean isClosedLoop = plannedCoords.getLast() != null
                && plannedCoords.getLast().size() >= 2
                && plannedCoords.getLast().get(0) != null
                && plannedCoords.getLast().get(1) != null
                && haversineMeters(depLat, depLon, plannedCoords.getLast().get(1),
                        plannedCoords.getLast().get(0)) <= 50.0;

        boolean onInitialClimbSlant = bestSegIdx <= 1 && curAlt >= TAKEOFF_SAFE_CLEARANCE_M;
        double startAlt = (horizToDep > 15.0 && !onInitialClimbSlant)
                ? Math.max(curAlt, safeRtlAlt)
                : curAlt;

        List<List<Double>> corridor = new ArrayList<>();
        corridor.add(List.of(curLon, curLat, startAlt));

        if (horizToDep > 15.0) {
            int maxPassedIdx = bestSegIdx >= 0 ? bestSegIdx : plannedCoords.size() - 2;
            boolean followLoopForward = false;
            if (isClosedLoop && bestSegIdx >= 0) {
                double backwardDist = estimateChainDistanceMeters(
                        plannedCoords, curLat, curLon, maxPassedIdx, 1, -1, depLat, depLon);
                double forwardDist = estimateChainDistanceMeters(
                        plannedCoords, curLat, curLon, Math.min(plannedCoords.size() - 2, maxPassedIdx + 1),
                        plannedCoords.size() - 2, 1, depLat, depLon);
                followLoopForward = forwardDist < backwardDist;
            }

            if (followLoopForward) {
                for (int i = Math.min(plannedCoords.size() - 2, maxPassedIdx + 1); i <= plannedCoords.size() - 2; i++) {
                    appendRthWaypointIfProgress(corridor, plannedCoords.get(i), curLat, curLon, depLat, depLon,
                            safeRtlAlt, startAlt);
                }
            } else {
                double backtrackDist = estimateChainDistanceMeters(
                        plannedCoords, curLat, curLon, maxPassedIdx, 1, -1, depLat, depLon);
                List<Double> firstBtWp = maxPassedIdx >= 1 ? plannedCoords.get(maxPassedIdx) : null;
                boolean startsMovingAway = firstBtWp != null && firstBtWp.size() >= 2
                        && firstBtWp.get(0) != null && firstBtWp.get(1) != null
                        && haversineMeters(firstBtWp.get(1), firstBtWp.get(0), depLat, depLon) > horizToDep + 25.0;
                if (startsMovingAway && backtrackDist > Math.max(2.0 * horizToDep, horizToDep + 1000.0)) {
                    return new PlannedCorridor(
                            buildTwoPhaseContingencyCorridor(curLat, curLon, safeRtlAlt, depLat, depLon),
                            false);
                }
                for (int i = maxPassedIdx; i >= 1; i--) {
                    appendRthWaypointIfProgress(corridor, plannedCoords.get(i), curLat, curLon, depLat, depLon,
                            safeRtlAlt, startAlt);
                }
            }
        }

        List<Double> lastPt = corridor.getLast();
        double approachAlt = lastPt.get(2);
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, approachAlt);
        double lastHorizToDep = haversineMeters(lastPt.get(1), lastPt.get(0), depLat, depLon);
        if (lastHorizToDep >= MIN_SLANT_LEG_DISTANCE_M && approachAlt > hSafe + 0.5) {
            double desiredSlantM = (approachAlt - hSafe) / SLANT_CLIMB_GRADIENT;
            if (lastHorizToDep > desiredSlantM + 5.0) {
                double fracFromDep = desiredSlantM / lastHorizToDep;
                double todLon = roundCoord(depLon + fracFromDep * (lastPt.get(0) - depLon));
                double todLat = roundCoord(depLat + fracFromDep * (lastPt.get(1) - depLat));
                if (haversineMeters(lastPt.get(1), lastPt.get(0), todLat, todLon) > 2.0) {
                    corridor.add(List.of(todLon, todLat, approachAlt));
                }
            }
        } else if (lastHorizToDep > 2.0) {
            corridor.add(List.of(depLon, depLat, approachAlt));
        }
        corridor.add(List.of(depLon, depLat, hSafe));
        corridor.add(List.of(depLon, depLat, 0.0));
        return new PlannedCorridor(corridor, true);
    }

    static List<List<Double>> buildTwoPhaseContingencyCorridor(
            double curLat,
            double curLon,
            double safeAlt,
            double destLat,
            double destLon) {
        List<List<Double>> corridor = new ArrayList<>(4);
        corridor.add(List.of(curLon, curLat, safeAlt));
        double hSafe = Math.min(TAKEOFF_SAFE_CLEARANCE_M, safeAlt);
        double horizM = haversineMeters(curLat, curLon, destLat, destLon);
        if (horizM >= MIN_SLANT_LEG_DISTANCE_M && safeAlt > hSafe + 0.5) {
            double desiredSlantM = (safeAlt - hSafe) / SLANT_CLIMB_GRADIENT;
            if (horizM > desiredSlantM + 5.0) {
                double fracFromDest = desiredSlantM / horizM;
                double todLon = roundCoord(destLon + fracFromDest * (curLon - destLon));
                double todLat = roundCoord(destLat + fracFromDest * (curLat - destLat));
                corridor.add(List.of(todLon, todLat, safeAlt));
            }
        } else if (horizM > 2.0) {
            corridor.add(List.of(destLon, destLat, safeAlt));
        }
        corridor.add(List.of(destLon, destLat, hSafe));
        corridor.add(List.of(destLon, destLat, 0.0));
        return corridor;
    }

    static List<List<Double>> shiftCorridorCruiseAltitude(
            List<List<Double>> corridor,
            double offsetM,
            double minCruiseAlt,
            double maxCruiseAlt) {
        if (corridor == null || corridor.isEmpty() || Math.abs(offsetM) < 0.1) {
            return corridor != null ? corridor : List.of();
        }
        List<List<Double>> shifted = new ArrayList<>(corridor.size());
        for (int i = 0; i < corridor.size(); i++) {
            List<Double> pt = corridor.get(i);
            if (pt == null || pt.size() < 2) {
                continue;
            }
            double alt = pt.size() >= 3 && pt.get(2) != null ? pt.get(2) : minCruiseAlt;
            boolean isTerminalLandingPoint = i >= corridor.size() - 2 && alt <= TAKEOFF_SAFE_CLEARANCE_M + 0.5;
            if (!isTerminalLandingPoint && alt > TAKEOFF_SAFE_CLEARANCE_M + 0.5) {
                alt = Math.round(Math.max(minCruiseAlt, Math.min(maxCruiseAlt, alt + offsetM)) * 10.0) / 10.0;
            }
            shifted.add(List.of(pt.get(0), pt.get(1), alt));
        }
        return shifted;
    }

    static double calculateCorridorDistanceMeters(List<List<Double>> corridor) {
        if (corridor == null || corridor.size() < 2) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < corridor.size() - 1; i++) {
            List<Double> a = corridor.get(i);
            List<Double> b = corridor.get(i + 1);
            if (a != null && b != null && a.size() >= 2 && b.size() >= 2
                    && a.get(0) != null && a.get(1) != null && b.get(0) != null && b.get(1) != null) {
                double horiz = haversineMeters(a.get(1), a.get(0), b.get(1), b.get(0));
                double dz = (a.size() >= 3 && b.size() >= 3 && a.get(2) != null && b.get(2) != null)
                        ? Math.abs(b.get(2) - a.get(2))
                        : 0.0;
                total += Math.hypot(horiz, dz);
            }
        }
        return total;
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

    static EnergyCheck evaluateContingencyEnergy(
            EnergyModelService energyModelService,
            Flight flight,
            DroneBriefVm drone,
            TelemetryBriefVm telemetry,
            double corridorDistanceM,
            Double windSpeedMs) {
        Double liveBatteryPct = telemetry != null && telemetry.batteryPercentage() != null
                ? telemetry.batteryPercentage()
                : (drone != null ? drone.currentBatteryPct() : null);
        if (liveBatteryPct == null) {
            return new EnergyCheck(true, null, null, null);
        }

        double capacityWh = positiveOrDefault(drone != null ? drone.batteryCapacityWh() : null, 500.0);
        double healthPct = positiveOrDefault(drone != null ? drone.batteryHealthPct() : null,
                FeasibilityConfig.DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(drone != null ? drone.hoverPowerW() : null,
                FeasibilityConfig.DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(drone != null ? drone.cruisePowerW() : null,
                FeasibilityConfig.DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(drone != null ? drone.cruiseSpeedMs() : null,
                FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS);
        double windToleranceMs = positiveOrDefault(drone != null ? drone.windToleranceMs() : null,
                FeasibilityConfig.DEFAULT_WIND_TOLERANCE_MS);
        double maxPayloadKg = positiveOrDefault(drone != null ? drone.maxPayload() : null,
                FeasibilityConfig.DEFAULT_MAX_PAYLOAD_KG);
        double payloadKg = flight != null && flight.getPayloadWeightKg() != null
                ? Math.max(0.0, flight.getPayloadWeightKg())
                : 0.0;

        double requiredWh;
        EnergyCalculationResultVm modelResult = null;
        if (energyModelService != null) {
            DroneEnergySpecVm spec = new DroneEnergySpecVm(
                    capacityWh,
                    hoverPowerW,
                    cruisePowerW,
                    cruiseSpeedMs,
                    healthPct,
                    windToleranceMs,
                    maxPayloadKg,
                    drone != null ? drone.maxFlightTimeMin() : null,
                    liveBatteryPct);
            MissionProfileVm profile = new MissionProfileVm(
                    Math.max(0.0, corridorDistanceM),
                    CONTINGENCY_LANDING_HOVER_S,
                    payloadKg);
            EnvConditionsVm env = windSpeedMs != null
                    ? new EnvConditionsVm(windSpeedMs)
                    : null;
            modelResult = energyModelService.calculateEnergy(spec, profile, env);
        }
        if (modelResult != null && modelResult.requiredWh() > 0.0) {
            requiredWh = modelResult.requiredWh();
        } else {
            double payloadFactor = 1.0 + FeasibilityConfig.K_PAYLOAD * (payloadKg / maxPayloadKg);
            double windFactor = (windSpeedMs != null && windSpeedMs > 0.0)
                    ? 1.0 + FeasibilityConfig.K_WIND * (windSpeedMs / windToleranceMs)
                    : 1.0;
            double cruiseWh = cruisePowerW * ((Math.max(0.0, corridorDistanceM) / cruiseSpeedMs) / 3600.0)
                    * payloadFactor * windFactor;
            double hoverWh = hoverPowerW * (CONTINGENCY_LANDING_HOVER_S / 3600.0) * payloadFactor;
            double climbWh = (cruiseWh + hoverWh) * FeasibilityConfig.CLIMB_SURCHARGE;
            requiredWh = cruiseWh + hoverWh + climbWh;
        }

        double effectiveCapacityWh = Math.max(1.0, capacityWh * (healthPct / 100.0));
        double requiredPct = ((requiredWh / effectiveCapacityWh) * 100.0) + CONTINGENCY_RESERVE_BATTERY_PCT;
        double roundedRequiredPct = Math.round(requiredPct * 10.0) / 10.0;
        double marginPct = Math.round((liveBatteryPct - roundedRequiredPct) * 10.0) / 10.0;
        return new EnergyCheck(liveBatteryPct >= roundedRequiredPct, marginPct, roundedRequiredPct, liveBatteryPct);
    }

    static String serializeContingencyCommandPayload(
            String source,
            String rthMode,
            String targetHubId,
            Double targetLat,
            Double targetLon,
            Double cruiseAlt,
            double altitudeOffsetM,
            List<List<Double>> corridor,
            String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("source", source);
        if (rthMode != null && !rthMode.isBlank()) {
            payload.put("rthMode", rthMode);
        }
        if (targetHubId != null && !targetHubId.isBlank()) {
            payload.put("targetHubId", targetHubId);
        }
        if (targetLat != null && targetLon != null) {
            payload.put("latitude", targetLat);
            payload.put("longitude", targetLon);
        }
        if (cruiseAlt != null) {
            payload.put("altitude", Math.round(cruiseAlt * 10.0) / 10.0);
        }
        if (Math.abs(altitudeOffsetM) >= 0.1) {
            payload.put("altitudeOffsetM", Math.round(altitudeOffsetM * 10.0) / 10.0);
        }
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
            if (wps.size() >= 2) {
                payload.put("waypoints", wps);
            }
        }
        if (reason != null && !reason.isBlank()) {
            payload.put("reason", reason.trim());
        }
        try {
            return JSON.writeValueAsString(payload);
        } catch (Exception ex) {
            return "{\"source\":\"" + source + "\"}";
        }
    }

    static String formatSignedMargin(Double marginPct) {
        if (marginPct == null) {
            return "--";
        }
        return String.format(Locale.ROOT, marginPct >= 0.0 ? "+%.1f" : "%.1f", marginPct);
    }

    static String formatSignedOffset(double offsetM) {
        return String.format(Locale.ROOT, offsetM >= 0.0 ? "+%.0f" : "%.0f", offsetM);
    }

    static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

    static double roundCoord(double value) {
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }

    static double estimateOptimisticMaxReachMeters(
            Flight flight,
            DroneBriefVm drone,
            TelemetryBriefVm telemetry) {
        Double liveBatteryPct = telemetry != null && telemetry.batteryPercentage() != null
                ? telemetry.batteryPercentage()
                : (drone != null ? drone.currentBatteryPct() : null);
        if (liveBatteryPct == null) {
            return Double.POSITIVE_INFINITY;
        }
        double usablePct = liveBatteryPct - CONTINGENCY_RESERVE_BATTERY_PCT;
        if (usablePct <= 0.0) {
            return 0.0;
        }
        double capacityWh = positiveOrDefault(drone != null ? drone.batteryCapacityWh() : null, 500.0);
        double healthPct = positiveOrDefault(drone != null ? drone.batteryHealthPct() : null,
                FeasibilityConfig.DEFAULT_BATTERY_HEALTH_PCT);
        double hoverPowerW = positiveOrDefault(drone != null ? drone.hoverPowerW() : null,
                FeasibilityConfig.DEFAULT_HOVER_POWER_W);
        double cruisePowerW = positiveOrDefault(drone != null ? drone.cruisePowerW() : null,
                FeasibilityConfig.DEFAULT_CRUISE_POWER_W);
        double cruiseSpeedMs = positiveOrDefault(drone != null ? drone.cruiseSpeedMs() : null,
                FeasibilityConfig.DEFAULT_CRUISE_SPEED_MS);
        double maxPayloadKg = positiveOrDefault(drone != null ? drone.maxPayload() : null,
                FeasibilityConfig.DEFAULT_MAX_PAYLOAD_KG);
        double payloadKg = flight != null && flight.getPayloadWeightKg() != null
                ? Math.max(0.0, flight.getPayloadWeightKg())
                : 0.0;

        double effectiveCapacityWh = Math.max(1.0, capacityWh * (healthPct / 100.0));
        double availableWh = effectiveCapacityWh * (usablePct / 100.0);
        double payloadFactor = 1.0 + FeasibilityConfig.K_PAYLOAD * (payloadKg / maxPayloadKg);
        double minHoverWh = hoverPowerW * (CONTINGENCY_LANDING_HOVER_S / 3600.0) * payloadFactor
                * (1.0 + FeasibilityConfig.CLIMB_SURCHARGE);
        double cruiseBudgetWh = availableWh - minHoverWh;
        if (cruiseBudgetWh <= 0.0) {
            return 0.0;
        }
        double whPerMeterZeroWind = (cruisePowerW / (cruiseSpeedMs * 3600.0)) * payloadFactor
                * (1.0 + FeasibilityConfig.CLIMB_SURCHARGE);
        return whPerMeterZeroWind > 0.0 ? (cruiseBudgetWh / whPerMeterZeroWind) * 1.05 : Double.POSITIVE_INFINITY;
    }

    private static double estimateChainDistanceMeters(
            List<List<Double>> coords,
            double startLat,
            double startLon,
            int fromIdx,
            int toIdx,
            int step,
            double destLat,
            double destLon) {
        double total = 0.0;
        double prevLat = startLat;
        double prevLon = startLon;
        for (int i = fromIdx; step > 0 ? i <= toIdx : i >= toIdx; i += step) {
            List<Double> wp = coords.get(i);
            if (wp == null || wp.size() < 2 || wp.get(0) == null || wp.get(1) == null) {
                continue;
            }
            double wpLat = wp.get(1);
            double wpLon = wp.get(0);
            if (haversineMeters(wpLat, wpLon, destLat, destLon) <= 25.0) {
                continue;
            }
            total += haversineMeters(prevLat, prevLon, wpLat, wpLon);
            prevLat = wpLat;
            prevLon = wpLon;
        }
        total += haversineMeters(prevLat, prevLon, destLat, destLon);
        return total;
    }

    private static void appendRthWaypointIfProgress(
            List<List<Double>> corridor,
            List<Double> wp,
            double curLat,
            double curLon,
            double depLat,
            double depLon,
            double safeRtlAlt,
            double startAlt) {
        if (wp == null || wp.size() < 2 || wp.get(0) == null || wp.get(1) == null) {
            return;
        }
        double wpLon = wp.get(0);
        double wpLat = wp.get(1);
        double distFromCur = haversineMeters(curLat, curLon, wpLat, wpLon);
        double distFromDep = haversineMeters(wpLat, wpLon, depLat, depLon);
        if (distFromCur > 5.0 && distFromDep > 25.0) {
            List<Double> prevAdded = corridor.getLast();
            if (haversineMeters(prevAdded.get(1), prevAdded.get(0), wpLat, wpLon) > 5.0) {
                double rawAlt = wp.size() >= 3 && wp.get(2) != null ? wp.get(2) : safeRtlAlt;
                double legAlt = rawAlt > TAKEOFF_SAFE_CLEARANCE_M ? rawAlt : safeRtlAlt;
                corridor.add(List.of(wpLon, wpLat, Math.max(legAlt, startAlt)));
            }
        }
    }

    private static double positiveOrDefault(Double value, double fallback) {
        return value != null && value > 0.0 ? value : fallback;
    }
}
