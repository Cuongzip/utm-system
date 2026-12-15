package com.utm.externalais.weather.api.viewmodel.weather;

import com.utm.contracts.viewmodel.common.LocalizedMessageVm;

import java.time.ZonedDateTime;

public record WeatherAlertVm(
        String type,
        String severity,
        String title,
        String message,
        Double measuredValue,
        Double thresholdValue,
        String unit,
        ZonedDateTime issuedAt,
        LocalizedMessageVm titleMessage,
        LocalizedMessageVm detailMessage
) {
    public WeatherAlertVm(
            String type,
            String severity,
            String title,
            String message,
            Double measuredValue,
            Double thresholdValue,
            String unit,
            ZonedDateTime issuedAt
    ) {
        this(type, severity, title, message, measuredValue, thresholdValue, unit, issuedAt, null, null);
    }
}
