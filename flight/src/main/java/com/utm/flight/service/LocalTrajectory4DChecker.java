package com.utm.flight.service;

import com.utm.contracts.trajectory.Trajectory4DEngine;
import com.utm.contracts.trajectory.Trajectory4DEngine.SeparationThresholds;
import com.utm.contracts.trajectory.Trajectory4DEngine.Trajectory4D;
import com.utm.contracts.trajectory.Trajectory4DEngine.TrajectoryConflict;
import com.utm.contracts.trajectory.Trajectory4DEngine.Waypoint3D;
import com.utm.flight.model.Flight;
import com.utm.flight.model.GeoJsonLineString;
import com.utm.flight.model.enumeration.FlightStatus;
import com.utm.flight.repository.FlightRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class LocalTrajectory4DChecker {

    private static final double DEFAULT_ALTITUDE_M = 50.0;
    private static final double DEFAULT_SPEED_MPS = 15.0;
    private static final double EARTH_RADIUS_M = 6_371_000.0;

    private static final List<FlightStatus> ACTIVE_CONFLICT_STATUSES = List.of(
            FlightStatus.PLANNED,
            FlightStatus.SCHEDULED,
            FlightStatus.AUTHORIZED,
            FlightStatus.ACTIVE,
            FlightStatus.DIVERTED
    );

    private final FlightRepository flightRepository;
    private final Trajectory4DEngine engine = new Trajectory4DEngine();

    public Optional<TrajectoryDeconflictionResult> checkTrajectory4D(Flight flight) {
        if (flight == null || flight.getPlannedRoute() == null
                || flight.getPlannedRoute().coordinates() == null
                || flight.getPlannedRoute().coordinates().size() < 2) {
            return Optional.empty();
        }
        return checkCorridor4D(
                flight,
                flight.getPlannedRoute().coordinates(),
                flight.getScheduledDeparture(),
                flight.getScheduledArrival(),
                DEFAULT_SPEED_MPS);
    }

    public Optional<TrajectoryDeconflictionResult> checkCorridor4D(
            Flight flight,
            List<List<Double>> corridorCoordinates,
            ZonedDateTime startTime,
            ZonedDateTime endTime,
            Double speedMps) {
        if (flight == null || corridorCoordinates == null || corridorCoordinates.size() < 2) {
            return Optional.empty();
        }
        double defaultAlt = flight.getCruisingAltitudeM() != null ? flight.getCruisingAltitudeM() : DEFAULT_ALTITUDE_M;
        List<Waypoint3D> candidateWaypoints = toWaypoints(corridorCoordinates, defaultAlt);
        if (candidateWaypoints.size() < 2) {
            return Optional.empty();
        }

        double effectiveSpeed = (speedMps != null && speedMps > 0.5) ? speedMps : DEFAULT_SPEED_MPS;
        Instant candStart = resolveStartInstant(startTime, flight.getActualDeparture(), flight.getScheduledDeparture());
        if (candStart == null) {
            candStart = Instant.now();
        }
        Instant candEnd = resolveEndInstant(endTime, flight.getScheduledArrival(), candStart, candidateWaypoints, effectiveSpeed);

        Trajectory4D candidate = new Trajectory4D(
                flight.getId(),
                candidateWaypoints,
                candStart,
                candEnd,
                resolveCorridorRadius(flight),
                resolveAltitudeBuffer(flight));

        List<Flight> peers = flightRepository.findByStatusIn(ACTIVE_CONFLICT_STATUSES);
        if (peers == null || peers.isEmpty()) {
            return Optional.of(new TrajectoryDeconflictionResult(true, 0, List.of(), "Clear", List.of()));
        }

        int candidatePriority = effectivePriority(flight);
        int evaluatedCount = 0;
        List<Map<String, Object>> blockingConflicts = new ArrayList<>();
        List<String> blockingLabels = new ArrayList<>();
        List<String> preemptedIds = new ArrayList<>();

        for (Flight other : peers) {
            if (other == null || (flight.getId() != null && flight.getId().equals(other.getId()))) {
                continue;
            }
            Trajectory4D otherTraj = toPeerTrajectory(other);
            if (otherTraj == null) {
                continue;
            }
            evaluatedCount++;
            Optional<TrajectoryConflict> conflictOpt = engine.evaluatePair(
                    candidate, otherTraj, SeparationThresholds.DEFAULT);
            if (conflictOpt.isEmpty()) {
                continue;
            }

            TrajectoryConflict conflict = conflictOpt.get();
            int otherPriority = effectivePriority(other);
            boolean earlierSubmissionPreemption = candidatePriority == otherPriority
                    && (other.getStatus() == FlightStatus.PLANNED || other.getStatus() == FlightStatus.SCHEDULED)
                    && flight.getCreatedOn() != null
                    && other.getCreatedOn() != null
                    && flight.getCreatedOn().isBefore(other.getCreatedOn());
            boolean blocking = candidatePriority <= otherPriority && !earlierSubmissionPreemption;

            if (!blocking) {
                if (other.getId() != null) {
                    preemptedIds.add(other.getId());
                }
                continue;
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

        boolean clear = blockingConflicts.isEmpty();
        String recommendation = clear
                ? "Clear"
                : "4D trajectory separation conflict with " + blockingConflicts.size()
                        + " flight(s) [" + String.join(", ", blockingLabels)
                        + "]: adjust departure time or cruising altitude by at least 30m";

        return Optional.of(new TrajectoryDeconflictionResult(
                clear, evaluatedCount, blockingConflicts, recommendation, preemptedIds));
    }

    private Trajectory4D toPeerTrajectory(Flight other) {
        GeoJsonLineString route = (other.getStatus() == FlightStatus.DIVERTED
                && other.getContingencyRoute() != null
                && other.getContingencyRoute().coordinates() != null
                && other.getContingencyRoute().coordinates().size() >= 2)
                ? other.getContingencyRoute()
                : other.getPlannedRoute();
        if (route == null || route.coordinates() == null || route.coordinates().size() < 2) {
            return null;
        }
        double defaultAlt = other.getCruisingAltitudeM() != null ? other.getCruisingAltitudeM() : DEFAULT_ALTITUDE_M;
        List<Waypoint3D> waypoints = toWaypoints(route.coordinates(), defaultAlt);
        if (waypoints.size() < 2) {
            return null;
        }
        Instant start = resolveStartInstant(other.getActualDeparture(), other.getScheduledDeparture(), null);
        if (start == null) {
            return null;
        }
        Instant end = resolveEndInstant(other.getScheduledArrival(), null, start, waypoints, DEFAULT_SPEED_MPS);
        return new Trajectory4D(
                other.getId(),
                waypoints,
                start,
                end,
                resolveCorridorRadius(other),
                resolveAltitudeBuffer(other));
    }

    private static List<Waypoint3D> toWaypoints(List<List<Double>> coords, double defaultAlt) {
        List<Waypoint3D> waypoints = new ArrayList<>(coords.size());
        for (List<Double> coord : coords) {
            if (coord == null || coord.size() < 2 || coord.get(0) == null || coord.get(1) == null) {
                continue;
            }
            double lon = coord.get(0);
            double lat = coord.get(1);
            if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0
                    || !Double.isFinite(lon) || lon < -180.0 || lon > 180.0) {
                continue;
            }
            double alt = (coord.size() >= 3 && coord.get(2) != null && Double.isFinite(coord.get(2)))
                    ? coord.get(2)
                    : defaultAlt;
            waypoints.add(new Waypoint3D(lat, lon, alt));
        }
        return waypoints;
    }

    private static Instant resolveStartInstant(ZonedDateTime primary, ZonedDateTime secondary, ZonedDateTime tertiary) {
        if (primary != null) {
            return primary.toInstant();
        }
        if (secondary != null) {
            return secondary.toInstant();
        }
        return tertiary != null ? tertiary.toInstant() : null;
    }

    private static Instant resolveEndInstant(
            ZonedDateTime primary,
            ZonedDateTime secondary,
            Instant start,
            List<Waypoint3D> waypoints,
            double speedMps) {
        Instant explicit = primary != null
                ? primary.toInstant()
                : (secondary != null ? secondary.toInstant() : null);
        if (explicit != null && explicit.isAfter(start)) {
            return explicit;
        }
        double distM = computePathDistanceMeters(waypoints);
        long estSeconds = Math.max(60L, (long) Math.ceil(distM / Math.max(1.0, speedMps)));
        return start.plusSeconds(estSeconds);
    }

    private static double computePathDistanceMeters(List<Waypoint3D> waypoints) {
        double total = 0.0;
        for (int i = 1; i < waypoints.size(); i++) {
            Waypoint3D prev = waypoints.get(i - 1);
            Waypoint3D cur = waypoints.get(i);
            double dLat = Math.toRadians(cur.lat() - prev.lat());
            double dLon = Math.toRadians(cur.lon() - prev.lon());
            double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                    + Math.cos(Math.toRadians(prev.lat())) * Math.cos(Math.toRadians(cur.lat()))
                            * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
            total += EARTH_RADIUS_M * 2.0 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
        }
        return total;
    }

    private static double resolveCorridorRadius(Flight flight) {
        return flight.getCorridorRadiusM() != null && flight.getCorridorRadiusM() > 0.0
                ? flight.getCorridorRadiusM()
                : 15.0;
    }

    private static double resolveAltitudeBuffer(Flight flight) {
        return flight.getAltitudeBufferM() != null && flight.getAltitudeBufferM() > 0.0
                ? flight.getAltitudeBufferM()
                : 10.0;
    }

    private static int effectivePriority(Flight flight) {
        int raw = flight.getPriority() != null ? flight.getPriority() : 0;
        int clamped = Math.max(0, Math.min(100, raw));
        return Boolean.TRUE.equals(flight.getSpecialOperation()) ? Math.max(100, clamped) : clamped;
    }
}
