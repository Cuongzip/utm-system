package com.utm.flightops.flight.infrastructure.persistence.repository;

import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.domain.model.FlightStatus;
import jakarta.persistence.LockModeType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface FlightRepository extends JpaRepository<Flight, String>, JpaSpecificationExecutor<Flight> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM Flight f WHERE f.id = :id")
    Optional<Flight> findByIdForUpdate(@Param("id") String id);

    boolean existsByFlightNumber(String flightNumber);

    boolean existsByAuthorizationNumber(String authorizationNumber);

    List<Flight> findByStatus(FlightStatus status);

    List<Flight> findByStatusIn(Collection<FlightStatus> statuses);

    default List<Flight> findStrategic4dCandidates(
            Collection<FlightStatus> statuses,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            double minLat,
            double maxLat,
            Double minLon,
            Double maxLon,
            double maxIndexedCorridorRadiusM,
            String excludeId
    ) {
        if (statuses == null || statuses.isEmpty()) {
            return List.of();
        }
        Specification<Flight> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(root.get("status").in(statuses));
            predicates.add(cb.or(
                    cb.lessThan(root.get("scheduledDeparture"), windowEnd),
                    cb.and(root.get("status").in(List.of(FlightStatus.ACTIVE, FlightStatus.DIVERTED)),
                            cb.isNotNull(root.get("actualDeparture")),
                            cb.lessThan(root.get("actualDeparture"), windowEnd))));
            predicates.add(cb.or(
                    cb.greaterThan(root.get("scheduledArrival"), windowStart),
                    cb.lessThanOrEqualTo(root.get("scheduledArrival"), root.get("scheduledDeparture")),
                    cb.and(cb.isNotNull(root.get("actualDeparture")),
                            cb.greaterThanOrEqualTo(root.get("actualDeparture"), root.get("scheduledArrival")))));
            if (excludeId != null && !excludeId.isBlank()) {
                predicates.add(cb.notEqual(root.get("id"), excludeId));
            }
            Predicate bboxNull = cb.or(
                    cb.isNull(root.get("routeMinLat")),
                    cb.isNull(root.get("routeMaxLat")),
                    cb.isNull(root.get("routeMinLon")),
                    cb.isNull(root.get("routeMaxLon")));
            Predicate largeCorridor = cb.greaterThan(root.get("corridorRadiusM"), maxIndexedCorridorRadiusM);
            Predicate latOverlap = cb.and(
                    cb.greaterThanOrEqualTo(root.get("routeMaxLat"), minLat),
                    cb.lessThanOrEqualTo(root.get("routeMinLat"), maxLat));
            if (minLon != null && maxLon != null) {
                Predicate lonOverlap = cb.or(
                        cb.and(cb.greaterThanOrEqualTo(root.get("routeMaxLon"), minLon),
                                cb.lessThanOrEqualTo(root.get("routeMinLon"), maxLon)),
                        cb.greaterThan(cb.diff(root.<Double>get("routeMaxLon"), root.<Double>get("routeMinLon")), 180.0));
                predicates.add(cb.or(bboxNull, largeCorridor, cb.and(latOverlap, lonOverlap)));
            } else {
                predicates.add(cb.or(bboxNull, largeCorridor, latOverlap));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return findAll(spec);
    }

    List<Flight> findByDroneId(String droneId);

    boolean existsByDroneIdAndStatusInAndIdNot(String droneId, Collection<FlightStatus> statuses, String id);

    default List<Flight> findOverlappingFlights(
            String droneId,
            Collection<FlightStatus> statuses,
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            String excludeId
    ) {
        Specification<Flight> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("droneId"), droneId));
            predicates.add(root.get("status").in(statuses));
            predicates.add(cb.lessThan(root.get("scheduledDeparture"), scheduledArrival));
            predicates.add(cb.greaterThan(root.get("scheduledArrival"), scheduledDeparture));
            if (excludeId != null && !excludeId.isBlank()) {
                predicates.add(cb.notEqual(root.get("id"), excludeId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return findAll(spec);
    }

    long countByDepartureHubIdAndStatusIn(String departureHubId, Collection<FlightStatus> statuses);

    long countByArrivalHubIdAndStatusIn(String arrivalHubId, Collection<FlightStatus> statuses);

    default List<Flight> findHubFlightsInWindow(
            String hubId,
            Collection<FlightStatus> statuses,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            String excludeId
    ) {
        if (hubId == null || hubId.isBlank()) {
            return List.of();
        }
        Specification<Flight> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.or(
                    cb.equal(root.get("departureHubId"), hubId),
                    cb.equal(root.get("arrivalHubId"), hubId)));
            predicates.add(root.get("status").in(statuses));
            if (windowEnd != null) {
                predicates.add(cb.lessThan(root.get("scheduledDeparture"), windowEnd));
            }
            if (windowStart != null) {
                predicates.add(cb.greaterThan(root.get("scheduledArrival"), windowStart));
            }
            if (excludeId != null && !excludeId.isBlank()) {
                predicates.add(cb.notEqual(root.get("id"), excludeId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return findAll(spec);
    }

    default long countOverlappingHubFlights(
            String hubId,
            boolean departure,
            Collection<FlightStatus> statuses,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            String excludeId
    ) {
        if (hubId == null || windowStart == null || windowEnd == null) {
            return departure
                    ? countByDepartureHubIdAndStatusIn(hubId, statuses)
                    : countByArrivalHubIdAndStatusIn(hubId, statuses);
        }
        Specification<Flight> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get(departure ? "departureHubId" : "arrivalHubId"), hubId));
            predicates.add(root.get("status").in(statuses));
            predicates.add(cb.lessThan(root.get("scheduledDeparture"), windowEnd));
            predicates.add(cb.greaterThan(root.get("scheduledArrival"), windowStart));
            if (excludeId != null && !excludeId.isBlank()) {
                predicates.add(cb.notEqual(root.get("id"), excludeId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return count(spec);
    }
}
