package com.utm.emergency.kafka;

import com.utm.commonlibrary.exception.DuplicatedException;
import com.utm.contracts.event.FlightConformanceBreachedEvent;
import com.utm.emergency.model.enumeration.EmergencySeverity;
import com.utm.emergency.model.enumeration.EmergencyType;
import com.utm.emergency.service.EmergencyIncidentService;
import com.utm.emergency.viewmodel.incident.EmergencyIncidentPostVm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmergencyFlightConformanceHandler {

    private static final String SYSTEM_SOURCE = "flight-conformance";

    private final EmergencyIncidentService emergencyIncidentService;

    @Transactional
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
