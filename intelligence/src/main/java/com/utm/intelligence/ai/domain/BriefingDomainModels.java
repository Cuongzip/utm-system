package com.utm.intelligence.ai.domain;

import java.util.List;
import java.util.Map;

public final class BriefingDomainModels {

    private BriefingDomainModels() {
    }

    public record BriefingPoint(double lat, double lon, double altM) {
    }

    public record WeatherSnapshot(
            String verdict,
            String flightCategory,
            Double windSpeedMs,
            String nearestStation,
            List<String> reasons
    ) {
    }

    public record AirspacePathCheck(
            boolean safe,
            List<Map<String, Object>> violations
    ) {
    }

    public record TrafficContact(
            String hex,
            String callsign,
            Double lat,
            Double lon,
            Double altitudeFt,
            Boolean onGround
    ) {
    }

    public record NotamNotice(
            String id,
            String subject,
            String significance,
            String scope,
            String text,
            String effectiveEnd,
            Boolean permanent,
            Integer effectiveLowerFt,
            Double latitude,
            Double longitude,
            Double radiusNm
    ) {
    }

    public record BriefingEvaluation(
            String verdict,
            Map<String, Object> weatherSection,
            Map<String, Object> airspaceSection,
            Map<String, Object> trafficSection,
            Map<String, Object> notamSection
    ) {
    }

    public record DomainMessage(
            String key,
            Map<String, Object> params,
            String defaultMessage
    ) {
        public DomainMessage(String key, String defaultMessage) {
            this(key, Map.of(), defaultMessage);
        }
    }

    public record DeterministicAssessment(
            String decision,
            String confidence,
            List<String> blockingReasons,
            List<String> conditions,
            String humanSummary,
            List<DomainMessage> blockingMessages,
            List<DomainMessage> conditionMessages,
            DomainMessage summaryMessage
    ) {
    }
}
