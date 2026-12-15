package com.utm.registry.drone.application;

import com.utm.contracts.event.DeviceLinkContractEvent;
import com.utm.registry.drone.infrastructure.persistence.entity.DroneDeviceLinkProjection;
import com.utm.registry.drone.infrastructure.persistence.repository.DroneDeviceLinkProjectionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class DroneDeviceLinkProjectionHandler {

    private static final Set<String> ALLOWED_CONNECTION_STATUSES = Set.of("ONLINE", "OFFLINE", "CONNECTING", "ERROR");
    private static final Set<String> ALLOWED_REGISTRATION_STATUSES = Set.of("ACTIVE", "REVOKED", "SUSPENDED", "UNBOUND");

    private final DroneDeviceLinkProjectionRepository projectionRepository;

    @Transactional
    public void handle(DeviceLinkContractEvent event) {
        if (event == null || event.droneId() == null || event.droneId().isBlank()
                || event.deviceId() == null || event.deviceId().isBlank()) {
            return;
        }
        String droneId = event.droneId().trim();
        ZonedDateTime eventTime = event.occurredAt() != null
                ? event.occurredAt().atZone(ZoneOffset.UTC)
                : ZonedDateTime.now(ZoneOffset.UTC);

        DroneDeviceLinkProjection projection = projectionRepository.findById(droneId)
                .orElseGet(() -> DroneDeviceLinkProjection.builder()
                        .droneId(droneId)
                        .deviceId(event.deviceId().trim())
                        .connectionStatus("OFFLINE")
                        .registrationStatus("ACTIVE")
                        .build());

        if (projection.getLastEventAt() != null && eventTime.isBefore(projection.getLastEventAt())) {
            log.debug("Ignoring stale device link event {} for drone {} (eventTime={} < lastEventAt={})",
                    event.eventType(), droneId, eventTime, projection.getLastEventAt());
            return;
        }

        projection.setDeviceId(event.deviceId().trim());
        if (event.deviceIdentifier() != null && !event.deviceIdentifier().isBlank()) {
            projection.setDeviceIdentifier(event.deviceIdentifier().trim());
        }
        if (event.protocol() != null && !event.protocol().isBlank()) {
            projection.setProtocol(event.protocol().trim().toUpperCase(Locale.ROOT));
        }

        String normalizedConnection = resolveConnectionStatus(event);
        String normalizedRegistration = resolveRegistrationStatus(event);
        projection.setConnectionStatus(normalizedConnection);
        projection.setRegistrationStatus(normalizedRegistration);

        if (event.lastSeenAt() != null) {
            projection.setLastSeenAt(event.lastSeenAt().atZone(ZoneOffset.UTC));
        } else if ("ONLINE".equals(normalizedConnection)) {
            projection.setLastSeenAt(eventTime);
        }
        projection.setLastEventAt(eventTime);

        projectionRepository.save(projection);
        log.debug("Projected device link for drone {} (deviceId={}, conn={}, reg={})",
                droneId, projection.getDeviceId(), normalizedConnection, normalizedRegistration);
    }

    private static String resolveConnectionStatus(DeviceLinkContractEvent event) {
        if (DeviceLinkContractEvent.DEVICE_REVOKED.equals(event.eventType())
                || DeviceLinkContractEvent.DEVICE_UNBOUND.equals(event.eventType())
                || DeviceLinkContractEvent.DEVICE_DISCONNECTED.equals(event.eventType())) {
            return "OFFLINE";
        }
        if (event.connectionStatus() != null && !event.connectionStatus().isBlank()) {
            String upper = event.connectionStatus().trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_CONNECTION_STATUSES.contains(upper)) {
                return upper;
            }
        }
        return DeviceLinkContractEvent.DEVICE_CONNECTED.equals(event.eventType()) ? "ONLINE" : "OFFLINE";
    }

    private static String resolveRegistrationStatus(DeviceLinkContractEvent event) {
        if (DeviceLinkContractEvent.DEVICE_REVOKED.equals(event.eventType())) {
            return "REVOKED";
        }
        if (DeviceLinkContractEvent.DEVICE_UNBOUND.equals(event.eventType())) {
            return "UNBOUND";
        }
        if (event.registrationStatus() != null && !event.registrationStatus().isBlank()) {
            String upper = event.registrationStatus().trim().toUpperCase(Locale.ROOT);
            if (ALLOWED_REGISTRATION_STATUSES.contains(upper)) {
                return upper;
            }
        }
        return "ACTIVE";
    }
}
