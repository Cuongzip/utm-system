package com.utm.safety.emergency.infrastructure.kafka;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.application.EmergencyIncidentService;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmergencyFlightConformanceHandler {

    private static final String SYSTEM_SOURCE = "flight-conformance";

    private final EmergencyIncidentService emergencyIncidentService;

    public void handle(FlightConformanceBreachedEvent event) {
        if (event == null || !FlightConformanceBreachedEvent.CONFORMANCE_EMERGENCY_BREACHED.equals(event.eventType())) {
            return;
        }
        EmergencyType type = EmergencyType.fromValue(event.emergencyType());
        if (type == null) {
            log.warn("Ignoring unknown conformance emergencyType '{}' for flight {}",
                    event.emergencyType(), event.flightId());
            return;
        }
        EmergencySeverity severity = EmergencySeverity.fromValue(event.severity());
        if (severity == null) {
            severity = EmergencySeverity.CRITICAL;
        }
        String droneId = (event.droneId() != null && !event.droneId().isBlank())
                ? event.droneId().trim()
                : "unknown";
        String message = (event.message() != null && !event.message().isBlank())
                ? event.message()
                : "Emergency incident reported by flight conformance watchdog";

        EmergencyIncidentPostVm postVm = new EmergencyIncidentPostVm(
                null,
                droneId,
                event.flightId(),
                type,
                severity,
                message,
                event.metadata(),
                event.latitude(),
                event.longitude(),
                event.altitude()
        );
        try {
            emergencyIncidentService.createIncident(postVm, SYSTEM_SOURCE);
            log.warn("Created emergency incident [{}-{}] for flight {} from outbox event",
                    type, severity, event.flightId());
        } catch (DuplicatedException ex) {
            log.debug("Skipped duplicate emergency incident [{}] for flight {}: {}",
                    type, event.flightId(), ex.getMessage());
        }
    }
}
