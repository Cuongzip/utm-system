package com.utm.conflict.domain.model;

import java.util.Map;

public record AcasVerticalPlan(
        String climberFlightId,
        String climberDroneId,
        double climberTargetAlt,
        String descenderFlightId,
        String descenderDroneId,
        double descenderTargetAlt,
        Map<String, Object> actions
) {
}
