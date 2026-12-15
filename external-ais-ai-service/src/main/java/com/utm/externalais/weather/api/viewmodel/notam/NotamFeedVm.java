package com.utm.externalais.weather.api.viewmodel.notam;

import java.time.ZonedDateTime;
import java.util.List;

public record NotamFeedVm(
        int count,
        boolean enabled,
        List<String> icaos,
        ZonedDateTime updatedAt,
        String source,
        List<NotamItemVm> notams
) {
    public record NotamItemVm(
            String id,
            String seriesNumber,
            String icao,
            String qCode,
            String subject,
            String severity,
            Double latitude,
            Double longitude,
            Double radiusNm,
            Double radiusM,
            Double lowerLimitM,
            Double upperLimitM,
            ZonedDateTime validFrom,
            ZonedDateTime validTo,
            String text,
            String notamClass,
            boolean uasTfr,
            Integer lowerLimitFt,
            Integer upperLimitFt
    ) {
        public NotamItemVm(
                String id,
                String seriesNumber,
                String icao,
                String qCode,
                String subject,
                String severity,
                Double latitude,
                Double longitude,
                Double radiusNm,
                Double radiusM,
                Double lowerLimitM,
                Double upperLimitM,
                ZonedDateTime validFrom,
                ZonedDateTime validTo,
                String text
        ) {
            this(id, seriesNumber, icao, qCode, subject, severity, latitude, longitude,
                    radiusNm, radiusM, lowerLimitM, upperLimitM, validFrom, validTo, text,
                    "NOTAM_D", false, null, null);
        }
    }
}
