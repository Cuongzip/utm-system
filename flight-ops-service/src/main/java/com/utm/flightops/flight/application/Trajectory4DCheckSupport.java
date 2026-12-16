package com.utm.flightops.flight.application;

import com.utm.contracts.trajectory.Trajectory4DEngine.SeparationThresholds;
import com.utm.contracts.trajectory.Trajectory4DEngine.Trajectory4D;
import com.utm.contracts.trajectory.Trajectory4DEngine.TrajectoryConflict;
import com.utm.contracts.trajectory.TrajectoryAabbBounds;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class Trajectory4DCheckSupport {

    static final long WINDOW_START_PAD_SEC = 15L * 60L;
    static final long WINDOW_END_PAD_SEC = 30L * 60L;
    static final double MAX_INDEXED_PEER_CORRIDOR_M = 500.0;

    record QueryWindow(
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            double minLat,
            double maxLat,
            Double minLon,
            Double maxLon) {
    }

    private Trajectory4DCheckSupport() {
    }

    static QueryWindow buildQueryWindow(Trajectory4D candidate) {
        TrajectoryAabbBounds bounds = TrajectoryAabbBounds.fromWaypoints(candidate.waypoints());
        double marginM = Math.max(SeparationThresholds.DEFAULT.horizontalMinM(),
                candidate.corridorRadiusM() + MAX_INDEXED_PEER_CORRIDOR_M);
        double latPad = TrajectoryAabbBounds.latPadDeg(marginM);
        double minLat = bounds.minLat() - latPad;
        double maxLat = bounds.maxLat() + latPad;
        double maxAbsLat = Math.max(Math.abs(minLat), Math.abs(maxLat));
        boolean bypassLon = maxAbsLat >= TrajectoryAabbBounds.POLAR_BYPASS_LAT_DEG
                || TrajectoryAabbBounds.spansAntimeridian(bounds.minLon(), bounds.maxLon());
        Double minLon = null;
        Double maxLon = null;
        if (!bypassLon) {
            double lonPad = TrajectoryAabbBounds.lonPadDeg(marginM, maxAbsLat);
            double lo = bounds.minLon() - lonPad;
            double hi = bounds.maxLon() + lonPad;
            if (lo >= -180.0 && hi <= 180.0) {
                minLon = lo;
                maxLon = hi;
            }
        }
        ZonedDateTime windowStart = ZonedDateTime.ofInstant(
                candidate.startTime().minusSeconds(WINDOW_START_PAD_SEC), ZoneOffset.UTC);
        ZonedDateTime windowEnd = ZonedDateTime.ofInstant(
                candidate.endTime().plusSeconds(WINDOW_END_PAD_SEC), ZoneOffset.UTC);
        return new QueryWindow(windowStart, windowEnd, minLat, maxLat, minLon, maxLon);
    }

    static void classifyConflict(
            Flight flight, Flight other, int candidatePriority, TrajectoryConflict conflict,
            List<Map<String, Object>> blockingConflicts, List<String> blockingLabels, List<String> preemptedIds) {
        int otherPriority = effectivePriority(other);
        boolean earlierSubmissionPreemption = candidatePriority == otherPriority
                && (other.getStatus() == FlightStatus.PLANNED || other.getStatus() == FlightStatus.SCHEDULED)
                && flight.getCreatedOn() != null && other.getCreatedOn() != null
                && flight.getCreatedOn().isBefore(other.getCreatedOn());
        if (candidatePriority > otherPriority || earlierSubmissionPreemption) {
            if (other.getId() != null) {
                preemptedIds.add(other.getId());
            }
            return;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("otherFlightId", other.getId());
        detail.put("otherFlightNumber", other.getFlightNumber());
        detail.put("conflictTime", conflict.conflictTime().toString());
        detail.put("horizontalDistanceM", conflict.horizontalDistanceM());
        detail.put("verticalDistanceM", conflict.verticalDistanceM());
        detail.put("latitude", conflict.midLat());
        detail.put("longitude", conflict.midLon());
        detail.put("altitude", conflict.midAltitudeM());
        detail.put("severity", conflict.severity().name());
        blockingConflicts.add(detail);
        blockingLabels.add(other.getFlightNumber() != null ? other.getFlightNumber() : other.getId());
    }

    static int effectivePriority(Flight flight) {
        int raw = flight.getPriority() != null ? flight.getPriority() : 0;
        int clamped = Math.max(0, Math.min(100, raw));
        return Boolean.TRUE.equals(flight.getSpecialOperation()) ? Math.max(100, clamped) : clamped;
    }
}
