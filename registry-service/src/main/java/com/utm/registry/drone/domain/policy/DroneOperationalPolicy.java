package com.utm.registry.drone.domain.policy;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.registry.drone.domain.model.DroneStatus;

public final class DroneOperationalPolicy {

    private DroneOperationalPolicy() {
    }

    public static void validateOrganizationActive(String organizationId, String status) {
        if (status != null && !"active".equalsIgnoreCase(status)) {
            throw new BadRequestException(MessageCode.ORGANIZATION_NOT_ACTIVE, "id", organizationId);
        }
    }

    public static void validateHubActive(String hubId, String status) {
        if (status != null && !"active".equalsIgnoreCase(status)) {
            throw new BadRequestException(MessageCode.HUB_NOT_ACTIVE, "id", hubId);
        }
    }

    public static void validateInFlightUpdate(
            DroneStatus currentStatus,
            String registrationNumberOrId,
            String currentHomeHubId,
            String currentParkedHubId,
            Double currentMaxPayload,
            String requestedHomeHubId,
            String requestedCurrentHubId,
            Double requestedMaxPayload,
            DroneStatus requestedStatus) {
        if (currentStatus != DroneStatus.IN_FLIGHT) {
            return;
        }
        boolean changingHub = (requestedHomeHubId != null && !requestedHomeHubId.trim().equals(currentHomeHubId))
                || (requestedCurrentHubId != null && !requestedCurrentHubId.trim().equals(currentParkedHubId));
        boolean changingPayload = requestedMaxPayload != null && !requestedMaxPayload.equals(currentMaxPayload);
        boolean changingToUnsafeStatus = isUnsafeStatusForInFlight(requestedStatus);
        if (changingHub || changingPayload || changingToUnsafeStatus) {
            throw new BadRequestException(MessageCode.DRONE_IN_FLIGHT_CANNOT_UPDATE,
                    "registrationNumber", registrationNumberOrId);
        }
    }

    public static void validateInFlightStatusChange(
            DroneStatus currentStatus,
            String registrationNumberOrId,
            DroneStatus newStatus) {
        if (currentStatus == DroneStatus.IN_FLIGHT && isUnsafeStatusForInFlight(newStatus)) {
            throw new BadRequestException(MessageCode.DRONE_IN_FLIGHT_CANNOT_UPDATE,
                    "registrationNumber", registrationNumberOrId);
        }
    }

    public static void validateInFlightHubChange(
            DroneStatus currentStatus,
            String registrationNumberOrId,
            String currentHomeHubId,
            String currentParkedHubId,
            String requestedHomeHubId,
            String requestedCurrentHubId) {
        if (currentStatus != DroneStatus.IN_FLIGHT) {
            return;
        }
        boolean changingHub = (requestedHomeHubId != null && !requestedHomeHubId.trim().equals(currentHomeHubId))
                || (requestedCurrentHubId != null && !requestedCurrentHubId.trim().equals(currentParkedHubId));
        if (changingHub) {
            throw new BadRequestException(MessageCode.DRONE_IN_FLIGHT_CANNOT_UPDATE,
                    "registrationNumber", registrationNumberOrId);
        }
    }

    public static void validateCanDelete(DroneStatus currentStatus, String registrationNumberOrId) {
        if (currentStatus == DroneStatus.IN_FLIGHT) {
            throw new BadRequestException(MessageCode.DRONE_IN_FLIGHT_CANNOT_DELETE,
                    "registrationNumber", registrationNumberOrId);
        }
    }

    public static boolean isUnavailableForTakeoff(DroneStatus status) {
        return status == DroneStatus.MAINTENANCE
                || status == DroneStatus.OFFLINE
                || status == DroneStatus.RETIRED;
    }

    private static boolean isUnsafeStatusForInFlight(DroneStatus status) {
        return status == DroneStatus.MAINTENANCE
                || status == DroneStatus.OFFLINE
                || status == DroneStatus.RETIRED;
    }
}
