package com.utm.safety.conflict.infrastructure.redis;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.domain.model.SeparationThresholds;
import com.utm.safety.conflict.domain.policy.ConflictSpatialPairIndex;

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
        double maxRangeM = ConflictSpatialPairIndex.conservativeGridRangeMeters(thresholds);
        if (ConflictSpatialPairIndex.requiresGlobalFallback(lat, lon, maxRangeM)) {
            for (FlightBriefVm flight : activeFlights) {
                if (flight != null && flight.id() != null && !flight.id().equals(selfFlightId)) {
                    candidates.add(flight.id());
                }
            }
            return candidates;
        }
        double cellDegLat = ConflictSpatialPairIndex.conservativeCellDegLat(maxRangeM);
        double cellDegLon = 2.0 * cellDegLat;
        double latPadDeg = ConflictSpatialPairIndex.conservativeLatPadDeg(maxRangeM);
        double lonPadDeg = ConflictSpatialPairIndex.conservativeLonPadDeg(lat, maxRangeM);
        int minGy = (int) Math.floor((lat - latPadDeg) / cellDegLat);
        int maxGy = (int) Math.floor((lat + latPadDeg) / cellDegLat);
        int minGx = (int) Math.floor((lon - lonPadDeg) / cellDegLon);
        int maxGx = (int) Math.floor((lon + lonPadDeg) / cellDegLon);
        for (int gx = minGx; gx <= maxGx; gx++) {
            for (int gy = minGy; gy <= maxGy; gy++) {
                Set<String> bucket = telemetrySpatialGrid.get(ConflictSpatialPairIndex.packCellKey(gx, gy));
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

    private static long spatialCellKey(double lat, double lon, SeparationThresholds t) {
        double cellDegLat = ConflictSpatialPairIndex.conservativeCellDegLat(
                ConflictSpatialPairIndex.conservativeGridRangeMeters(t));
        double cellDegLon = 2.0 * cellDegLat;
        return ConflictSpatialPairIndex.packCellKey(
                (int) Math.floor(lon / cellDegLon), (int) Math.floor(lat / cellDegLat));
    }
}
