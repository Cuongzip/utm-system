package com.utm.safety.conflict.infrastructure.redis;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

final class ConflictSpatialIndex {

    private final Map<Long, Set<String>> telemetrySpatialGrid = new ConcurrentHashMap<>();
    private final Map<String, Long> flightSpatialCell = new ConcurrentHashMap<>();

    void update(String flightId, double lat, double lon, SeparationThresholds thresholds) {
        long newCell = spatialCellKey(lat, lon, thresholds);
        Long prevCell = flightSpatialCell.put(flightId, newCell);
        if (prevCell != null && prevCell == newCell) {
            return;
        }
        if (prevCell != null) {
            removeFromCell(flightId, prevCell);
        }
        telemetrySpatialGrid.compute(newCell, (k, set) -> {
            Set<String> target = set != null ? set : ConcurrentHashMap.newKeySet();
            target.add(flightId);
            return target;
        });
    }

    void remove(String flightId) {
        Long prevCell = flightSpatialCell.remove(flightId);
        if (prevCell != null) {
            removeFromCell(flightId, prevCell);
        }
    }

    void clear() {
        telemetrySpatialGrid.clear();
        flightSpatialCell.clear();
    }

    Set<String> trackedFlightIds() {
        return Set.copyOf(flightSpatialCell.keySet());
    }

    Set<String> collectCandidates(
            double lat, double lon, String selfFlightId,
            Set<String> activePartnerFlightIds, List<FlightBriefVm> activeFlights,
            SeparationThresholds thresholds) {
        Set<String> candidates = new LinkedHashSet<>();
        if (Math.abs(lat) > 85.0 || Math.abs(lon) > 179.0) {
            for (FlightBriefVm flight : activeFlights) {
                if (flight != null && flight.id() != null && !flight.id().equals(selfFlightId)) {
                    candidates.add(flight.id());
                }
            }
            return candidates;
        }
        double cellDegLat = resolveSpatialCellDegLat(thresholds);
        double cellDegLon = 2.0 * cellDegLat;
        int baseGy = (int) Math.floor(lat / cellDegLat);
        int baseGx = (int) Math.floor(lon / cellDegLon);
        int lonSpan = Math.abs(lat) <= 60.0
                ? 1
                : (int) Math.ceil(1.0 / Math.max(0.05, 2.0 * Math.cos(Math.toRadians(Math.abs(lat)))));
        for (int dx = -lonSpan; dx <= lonSpan; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                Set<String> bucket = telemetrySpatialGrid.get(packCellKey(baseGx + dx, baseGy + dy));
                if (bucket != null) {
                    for (String id : bucket) {
                        if (!selfFlightId.equals(id)) {
                            candidates.add(id);
                        }
                    }
                }
            }
        }
        if (activePartnerFlightIds != null) {
            for (String partnerId : activePartnerFlightIds) {
                if (partnerId != null && !selfFlightId.equals(partnerId)) {
                    candidates.add(partnerId);
                }
            }
        }
        return candidates;
    }

    private void removeFromCell(String flightId, Long cellKey) {
        telemetrySpatialGrid.computeIfPresent(cellKey, (k, set) -> {
            set.remove(flightId);
            return set.isEmpty() ? null : set;
        });
    }

    private static double resolveSpatialCellDegLat(SeparationThresholds t) {
        double cellSizeM = Math.max(
                Math.max(1000.0, t.predictedMaxDistanceM()),
                Math.max(t.horizontalThresholdM() + LiveSeparationEvaluator.MAX_SUM_HORIZ_PADDING_M, t.acasRaMaxDistanceM()));
        return cellSizeM / LiveSeparationEvaluator.METERS_PER_DEGREE_CONSERVATIVE;
    }

    private static long packCellKey(int gx, int gy) {
        return (((long) gx) << 32) | (gy & 0xFFFFFFFFL);
    }

    private static long spatialCellKey(double lat, double lon, SeparationThresholds t) {
        double cellDegLat = resolveSpatialCellDegLat(t);
        double cellDegLon = 2.0 * cellDegLat;
        return packCellKey((int) Math.floor(lon / cellDegLon), (int) Math.floor(lat / cellDegLat));
    }
}
