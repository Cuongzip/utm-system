package com.utm.flightops.flight.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import com.utm.flightops.flight.api.viewmodel.flight.FlightListVm;
import com.utm.flightops.flight.api.viewmodel.flight.FlightVm;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.infrastructure.mapper.FlightMapper;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.repository.FlightRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class FlightQueryUseCase {

    private final FlightRepository flightRepository;
    private final FlightMapper flightMapper;

    @Transactional(readOnly = true)
    public FlightListVm getFlights(
            String status,
            String authorizationStatus,
            String pilotId,
            String droneId,
            String executionId,
            String hubId,
            String flightType,
            ZonedDateTime from,
            ZonedDateTime to,
            int limit,
            int offset) {
        Specification<Flight> spec = buildSpecification(
                status, authorizationStatus, pilotId, droneId, executionId, hubId, flightType, from, to);

        if (limit <= 0) {
            List<Flight> all = flightRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn"));
            return FlightListVm.of(flightMapper.toVmList(all), all.size());
        }

        int pageIndex = Math.max(0, offset) / limit;
        PageRequest pageRequest = PageRequest.of(pageIndex, limit, Sort.by(Sort.Direction.DESC, "createdOn"));
        Page<Flight> page = flightRepository.findAll(spec, pageRequest);
        return FlightListVm.of(flightMapper.toVmList(page.getContent()), page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<FlightVm> getAllFlights(String status, String pilotId, String droneId) {
        Specification<Flight> spec = buildSpecification(status, null, pilotId, droneId, null, null, null, null, null);
        return flightMapper.toVmList(flightRepository.findAll(spec, Sort.by(Sort.Direction.DESC, "createdOn")));
    }

    @Transactional(readOnly = true)
    public FlightVm getFlightById(String id) {
        Flight flight = flightRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", id));
        return flightMapper.toVm(flight);
    }

    @Transactional(readOnly = true)
    public FlightListVm getFlightsByIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return FlightListVm.of(List.of(), 0);
        }
        LinkedHashSet<String> distinct = new LinkedHashSet<>(ids.size());
        for (String raw : ids) {
            if (raw != null && !raw.isBlank()) {
                distinct.add(raw.trim());
            }
        }
        if (distinct.isEmpty()) {
            return FlightListVm.of(List.of(), 0);
        }
        List<Flight> found = flightRepository.findAllById(distinct);
        Map<String, Flight> byId = HashMap.newHashMap(found.size());
        for (Flight flight : found) {
            if (flight != null && flight.getId() != null) {
                byId.put(flight.getId(), flight);
            }
        }
        List<Flight> ordered = new ArrayList<>(byId.size());
        for (String id : distinct) {
            Flight match = byId.get(id);
            if (match != null) {
                ordered.add(match);
            }
        }
        List<FlightVm> items = flightMapper.toVmList(ordered);
        return FlightListVm.of(items, items.size());
    }

    private Specification<Flight> buildSpecification(
            String status, String authorizationStatus, String pilotId, String droneId,
            String executionId, String hubId, String flightType, ZonedDateTime from, ZonedDateTime to) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (status != null && !status.isBlank()) {
                List<FlightStatus> statuses = new ArrayList<>();
                for (String rawPart : status.split(",")) {
                    String trimmedPart = rawPart.trim();
                    if (trimmedPart.isBlank()) {
                        continue;
                    }
                    try {
                        statuses.add(FlightStatus.fromValue(trimmedPart));
                    } catch (IllegalArgumentException e) {
                        log.warn("Invalid flight status query parameter: {}", trimmedPart);
                    }
                }
                if (!statuses.isEmpty()) {
                    predicates.add(statuses.size() == 1
                            ? cb.equal(root.get("status"), statuses.getFirst())
                            : root.get("status").in(statuses));
                }
            }
            if (authorizationStatus != null && !authorizationStatus.isBlank()) {
                try {
                    FlightAuthorizationStatus authStatus = FlightAuthorizationStatus
                            .fromValue(authorizationStatus.trim());
                    predicates.add(cb.equal(root.get("authorizationStatus"), authStatus));
                } catch (IllegalArgumentException e) {
                    log.warn("Invalid authorization status query parameter: {}", authorizationStatus);
                }
            }
            if (pilotId != null && !pilotId.isBlank()) {
                predicates.add(cb.equal(root.get("pilotId"), pilotId.trim()));
            }
            if (droneId != null && !droneId.isBlank()) {
                predicates.add(cb.equal(root.get("droneId"), droneId.trim()));
            }
            if (executionId != null && !executionId.isBlank()) {
                predicates.add(cb.equal(root.get("executionId"), executionId.trim()));
            }
            if (hubId != null && !hubId.isBlank()) {
                String trimmedHub = hubId.trim();
                predicates.add(cb.or(
                        cb.equal(root.get("departureHubId"), trimmedHub),
                        cb.equal(root.get("arrivalHubId"), trimmedHub)));
            }
            if (flightType != null && !flightType.isBlank()) {
                try {
                    FlightType ft = FlightType.fromValue(flightType.trim());
                    predicates.add(cb.equal(root.get("flightType"), ft));
                } catch (IllegalArgumentException e) {
                    log.warn("Invalid flightType query parameter: {}", flightType);
                }
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("scheduledDeparture"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("scheduledDeparture"), to));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
