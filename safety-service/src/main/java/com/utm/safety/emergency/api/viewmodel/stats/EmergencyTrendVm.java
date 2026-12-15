package com.utm.safety.emergency.api.viewmodel.stats;

public record EmergencyTrendVm(
        String period,
        long total,
        long warnings,
        long critical,
        long emergencies
) {
}