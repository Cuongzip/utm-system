package com.utm.registry.hub.domain.policy;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.BadRequestException;
import com.utm.registry.hub.domain.model.HubStatus;

public final class HubOperationalPolicy {

    private HubOperationalPolicy() {
    }

    public static void validateAirspaceBounds(Double floor, Double ceiling) {
        double effectiveFloor = floor != null ? floor : 0.0;
        double effectiveCeiling = ceiling != null ? ceiling : 120.0;
        if (effectiveFloor >= effectiveCeiling) {
            throw new BadRequestException(MessageCode.INVALID_AIRSPACE_BOUNDS);
        }
    }

    public static boolean isClosingActiveHub(HubStatus currentStatus, HubStatus requestedStatus) {
        return currentStatus == HubStatus.ACTIVE
                && (requestedStatus == HubStatus.INACTIVE
                || requestedStatus == HubStatus.MAINTENANCE
                || requestedStatus == HubStatus.OFFLINE);
    }

    public static double calculateUtilizationPct(int occupied, int maxCapacity) {
        if (maxCapacity <= 0) {
            return 0.0;
        }
        return Math.min(100.0, Math.round((occupied * 1000.0) / maxCapacity) / 10.0);
    }
}
