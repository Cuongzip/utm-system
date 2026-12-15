package com.utm.safety.conflict.infrastructure.kafka;

import com.utm.safety.conflict.api.viewmodel.conflict.ConflictPostVm;
import com.utm.safety.conflict.application.ConflictService;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ConflictFlightConformanceHandler {

    private static final String SYSTEM_SOURCE = "flight-conformance";

    private final ConflictService conflictService;

    @Transactional
    public void handle(FlightConformanceBreachedEvent event) {
        if (event == null || event.eventType() == null || event.flightId() == null || event.flightId().isBlank()) {
            return;
        }
        String eventType = event.eventType().trim();
        if (FlightConformanceBreachedEvent.CONFORMANCE_CONFLICT_BREACHED.equals(eventType)) {
            Map<String, Object> data = new LinkedHashMap<>();
            if (event.metadata() != null) {
                data.putAll(event.metadata());
            }
            if (event.alertType() != null && !event.alertType().isBlank()) {
                data.putIfAbsent("alertType", event.alertType());
            }
            if (event.droneId() != null && !event.droneId().isBlank()) {
                data.putIfAbsent("droneId", event.droneId());
            }
            if (event.flightNumber() != null && !event.flightNumber().isBlank()) {
                data.putIfAbsent("flightNumber", event.flightNumber());
            }

            ConflictPostVm postVm = new ConflictPostVm(
                    event.flightId().trim(),
                    null,
                    event.conflictType() != null && !event.conflictType().isBlank()
                            ? event.conflictType()
                            : "geofence_violation",
                    event.severity() != null && !event.severity().isBlank()
                            ? event.severity()
                            : "high",
                    event.hubId(),
                    null,
                    event.latitude(),
                    event.longitude(),
                    event.altitude(),
                    event.crossTrackErrorM(),
                    event.verticalErrorM(),
                    0,
                    event.message(),
                    data.isEmpty() ? null : data
            );
            conflictService.createConflict(postVm, SYSTEM_SOURCE);
            log.info("Processed conformance conflict event for flight {}", event.flightId());
            return;
        }

        if (FlightConformanceBreachedEvent.CONFORMANCE_RECOVERED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_COMPLETED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_CANCELLED.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_EMERGENCY_LANDING.equals(eventType)
                || FlightLifecycleContractEvent.FLIGHT_DIVERTED.equals(eventType)) {
            String reason = event.message() != null && !event.message().isBlank()
                    ? event.message()
                    : "Auto-resolved on flight event " + eventType;
            int resolved = conflictService.resolveConformanceConflictsByFlight(event.flightId().trim(), reason);
            if (resolved > 0) {
                log.info("Resolved {} conformance conflict(s) for flight {} on {}", resolved, event.flightId(), eventType);
            }
        }
    }
}
