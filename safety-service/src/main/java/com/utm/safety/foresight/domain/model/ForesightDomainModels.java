package com.utm.safety.foresight.domain.model;

import com.utm.safety.foresight.domain.MultiObjectiveCostEvaluator.CostBreakdown;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

public final class ForesightDomainModels {

    private ForesightDomainModels() {
    }

    public record GeoPoint(double lat, double lon) {
    }

    public record WindObservation(
            String station,
            Double latitude,
            Double longitude,
            Double windSpeedMs,
            Double windGustMs
    ) {
    }

    public record RestrictedZone(
            String id,
            String zoneType,
            Double altitudeFloor,
            Double altitudeCeiling,
            String status,
            List<List<List<Double>>> rings,
            String restriction,
            String reason,
            String verticalReference,
            ZonedDateTime effectiveStart,
            ZonedDateTime effectiveEnd,
            Map<String, Object> rules,
            Map<String, Object> schedule
    ) {
        public RestrictedZone(
                String id,
                String zoneType,
                Double altitudeFloor,
                Double altitudeCeiling,
                String status,
                List<List<List<Double>>> rings) {
            this(id, zoneType, altitudeFloor, altitudeCeiling, status, rings,
                    null, null, null, null, null, null, null);
        }
    }

    public record ForesightAgent(
            String id,
            String kind,
            String label,
            double lat,
            double lon,
            double altitudeM,
            double headingDeg,
            double speedMps,
            double verticalSpeedMps
    ) {
    }

    public record AgentState(
            ForesightAgent object,
            Double targetAltitudeM,
            int remainingHoldSec,
            double resumeHeadingDeg,
            double resumeSpeedMps,
            List<GeoPoint> remainingWaypoints,
            String flightType,
            Double batteryPercentage,
            Double returnCruiseAltM,
            Long maneuverStartedAtMs,
            int pendingAltitudeDelaySec,
            Double pendingTargetAltitudeM,
            int remainingSpeedSec,
            Integer priority,
            Boolean specialOperation,
            String flightStatus
    ) {
        public AgentState(
                ForesightAgent object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<GeoPoint> remainingWaypoints) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, null, null, null, null, 0, null, 0, null, null, null);
        }

        public AgentState(
                ForesightAgent object,
                Double targetAltitudeM,
                int remainingHoldSec,
                double resumeHeadingDeg,
                double resumeSpeedMps,
                List<GeoPoint> remainingWaypoints,
                String flightType,
                Double batteryPercentage,
                Double returnCruiseAltM,
                Long maneuverStartedAtMs) {
            this(object, targetAltitudeM, remainingHoldSec, resumeHeadingDeg, resumeSpeedMps,
                    remainingWaypoints, flightType, batteryPercentage, returnCruiseAltM, maneuverStartedAtMs,
                    0, null, 0, null, null, null);
        }
    }

    public record ActiveManeuverOverride(
            String kind,
            Double targetAltitudeM,
            Long holdUntilMs,
            Double overrideHeadingDeg,
            Double overrideSpeedMps,
            GeoPoint bypassTarget,
            List<GeoPoint> bypassWaypoints,
            long expiresAtMs,
            Double returnCruiseAltM,
            Long startedAtMs,
            boolean armed,
            Long activateAtMs,
            String partnerFlightId,
            Integer triggerLeadSec,
            String flightLabel,
            Double returnCruiseSpeedMps
    ) {
        public ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                GeoPoint bypassTarget,
                long expiresAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassTarget != null ? List.of(bypassTarget) : List.of(),
                    expiresAtMs, null, null, false, null, null, null, null, null);
        }

        public ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                GeoPoint bypassTarget,
                List<GeoPoint> bypassWaypoints,
                long expiresAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassWaypoints, expiresAtMs, null, null,
                    false, null, null, null, null, null);
        }

        public ActiveManeuverOverride(
                String kind,
                Double targetAltitudeM,
                Long holdUntilMs,
                Double overrideHeadingDeg,
                Double overrideSpeedMps,
                GeoPoint bypassTarget,
                List<GeoPoint> bypassWaypoints,
                long expiresAtMs,
                Double returnCruiseAltM,
                Long startedAtMs) {
            this(kind, targetAltitudeM, holdUntilMs, overrideHeadingDeg, overrideSpeedMps,
                    bypassTarget, bypassWaypoints, expiresAtMs, returnCruiseAltM, startedAtMs,
                    false, null, null, null, null, null);
        }
    }

    public record ManeuverRequest(
            String objectId,
            String kind,
            Integer delaySec,
            Double altitudeDeltaM,
            Double lateralOffsetM,
            Double targetSpeedMps
    ) {
        public ManeuverRequest(
                String objectId,
                String kind,
                Integer delaySec,
                Double altitudeDeltaM,
                Double lateralOffsetM) {
            this(objectId, kind, delaySec, altitudeDeltaM, lateralOffsetM, null);
        }
    }

    public record DomainLocalizedText(
            String key,
            Map<String, Object> params,
            String defaultMessage
    ) {
        public DomainLocalizedText(String key, String defaultMessage) {
            this(key, Map.of(), defaultMessage);
        }
    }

    public record ManeuverOption(
            String kind,
            String label,
            Integer delaySec,
            Double altitudeDeltaM,
            Double lateralOffsetM,
            String objectId,
            String rationale,
            String sideEffects,
            Double targetSpeedMps,
            DomainLocalizedText labelMessage,
            DomainLocalizedText rationaleMessage,
            DomainLocalizedText sideEffectsMessage
    ) {
    }

    public record VerifiedCandidate(
            ManeuverOption option,
            boolean clearedAll,
            double resultingMinSepM,
            CostBreakdown cost
    ) {
    }

    public record ConflictSummary(
            String id,
            int timeToConflictSec,
            int minSeparationM,
            GeoPoint location,
            int altitudeM,
            String primaryId,
            String primaryLabel,
            String secondaryId,
            String secondaryLabel,
            Integer autoResolveInSec
    ) {
    }

    public record FrameAgentSnapshot(
            String id,
            double lat,
            double lon,
            double altitudeM
    ) {
    }

    public record FrameSnapshot(
            int offsetSec,
            List<FrameAgentSnapshot> objects
    ) {
    }

    public record TrajectoryProjectionResult(
            List<ForesightAgent> initialObjects,
            List<FrameSnapshot> frames,
            List<ConflictSummary> conflicts
    ) {
    }

    public record ScheduledManeuverSummary(
            String objectId,
            String flightLabel,
            String kind,
            String status,
            Double targetAltitudeM,
            Double returnCruiseAltM,
            Double targetSpeedMps,
            Double returnCruiseSpeedMps,
            int activatesInSec
    ) {
    }

    public record AutoResolutionRecord(
            String id,
            String conflictId,
            String executedAt,
            String reason,
            String kind,
            String label,
            String targetLabel
    ) {
    }

    public record CachedAiIntent(
            String kind,
            ManeuverOption option,
            long cachedAtMs,
            String fingerprint
    ) {
    }

    public record BypassSelection(
            GeoPoint waypoint,
            List<GeoPoint> bypassWaypoints,
            boolean airspaceSafe,
            boolean usedAStar,
            double addedKm,
            boolean replaceFirstWaypoint
    ) {
    }

    public record CpaBest(double sepM, int tSec, double lat, double lon, double altM) {
    }

    public record InitialRouteVector(double lat, double lon, double headingDeg) {
    }

    public record SegmentProjection(double distanceM, double t) {
    }

    public record RejoinTarget(GeoPoint point, boolean replaceFirstWaypoint) {
    }

    public record CandidateDeltaResult(
            boolean clearedPrimary,
            int secondaryConflictCount,
            double minPairHorizSepM,
            double minVertSepDuringHorizProximity
    ) {
        public boolean clearedGlobal() {
            return clearedPrimary && secondaryConflictCount == 0;
        }
    }
}
