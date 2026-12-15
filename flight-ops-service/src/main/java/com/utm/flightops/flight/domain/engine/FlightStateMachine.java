package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightDomainModels.HubPadInterval;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.OperationalIntentState;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class FlightStateMachine {

    public static final long OI_MAX_PLAN_HORIZON_DAYS = 30L;
    public static final int OI_MAX_VERTICES = 10_000;
    public static final long ACTIVATION_GRACE_MINUTES = 15L;
    public static final long HUB_DEPARTURE_PREP_MINUTES = 5L;
    public static final long HUB_DEPARTURE_CLIMB_MINUTES = 3L;
    public static final long HUB_ARRIVAL_APPROACH_MINUTES = 3L;
    public static final long HUB_DEFAULT_ARRIVAL_TURNAROUND_MINUTES = 10L;
    public static final long HUB_CAPACITY_QUERY_PADDING_MINUTES = 60L;

    public static final List<FlightStatus> SCHEDULE_CONFLICT_STATUSES = List.of(
            FlightStatus.PLANNED,
            FlightStatus.SCHEDULED,
            FlightStatus.AUTHORIZED,
            FlightStatus.ACTIVE,
            FlightStatus.DIVERTED);

    public static final List<FlightStatus> CAPACITY_CONFLICT_STATUSES = List.of(
            FlightStatus.ACTIVE,
            FlightStatus.AUTHORIZED);

    public boolean canEdit(FlightStatus status) {
        return status != FlightStatus.ACTIVE
                && status != FlightStatus.COMPLETED
                && status != FlightStatus.CANCELLED
                && status != FlightStatus.EMERGENCY_LANDING
                && status != FlightStatus.DIVERTED;
    }

    public boolean canOverrideFeasibility(FlightStatus status) {
        return canEdit(status);
    }

    public boolean canAuthorize(FlightStatus status, FlightAuthorizationStatus authStatus) {
        return (status == FlightStatus.PLANNED || status == FlightStatus.SCHEDULED)
                && authStatus == FlightAuthorizationStatus.PENDING;
    }

    public boolean canReject(FlightStatus status, FlightAuthorizationStatus authStatus) {
        return (status == FlightStatus.PLANNED
                || status == FlightStatus.SCHEDULED
                || status == FlightStatus.AUTHORIZED)
                && authStatus != FlightAuthorizationStatus.REJECTED;
    }

    public boolean canStart(FlightStatus status, FlightAuthorizationStatus authStatus) {
        return status == FlightStatus.AUTHORIZED && authStatus == FlightAuthorizationStatus.APPROVED;
    }

    public boolean canComplete(FlightStatus status) {
        return status == FlightStatus.ACTIVE || status == FlightStatus.DIVERTED;
    }

    public boolean canAbort(FlightStatus status) {
        return status != FlightStatus.COMPLETED
                && status != FlightStatus.CANCELLED
                && status != FlightStatus.EMERGENCY_LANDING;
    }

    public boolean canDivert(FlightStatus status) {
        return status == FlightStatus.ACTIVE || status == FlightStatus.DIVERTED;
    }

    public boolean isAirborne(FlightStatus status) {
        return status == FlightStatus.ACTIVE || status == FlightStatus.DIVERTED;
    }

    public boolean isScheduleWindowValid(ZonedDateTime scheduledDeparture, ZonedDateTime scheduledArrival) {
        return scheduledDeparture == null
                || scheduledArrival == null
                || scheduledArrival.isAfter(scheduledDeparture);
    }

    public boolean isWithinStrategicHorizon(
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival,
            ZonedDateTime now) {
        ZonedDateTime maxAllowed = now.plusDays(OI_MAX_PLAN_HORIZON_DAYS);
        boolean depExceeded = scheduledDeparture != null && scheduledDeparture.isAfter(maxAllowed);
        boolean arrExceeded = scheduledArrival != null && scheduledArrival.isAfter(maxAllowed);
        return !depExceeded && !arrExceeded;
    }

    public boolean exceedsStrategicVertexLimit(int waypointCount, int routeCount) {
        return Math.max(waypointCount, routeCount) > OI_MAX_VERTICES;
    }

    public ZonedDateTime computeActivationDeadline(
            ZonedDateTime scheduledDeparture,
            ZonedDateTime scheduledArrival) {
        if (scheduledDeparture == null) {
            return null;
        }
        ZonedDateTime baseDeadline = scheduledDeparture.plusMinutes(ACTIVATION_GRACE_MINUTES);
        return (scheduledArrival != null && baseDeadline.isAfter(scheduledArrival))
                ? scheduledArrival
                : baseDeadline;
    }

    public List<String> findMissingAnnexIvFields(
            OperationCategory operationCategory,
            LostC2LinkProcedure lostC2LinkProcedure,
            IdentificationTechnology identificationTechnology,
            Double corridorRadiusM,
            Double altitudeBufferM) {
        List<String> missing = new ArrayList<>();
        if (operationCategory == null) {
            missing.add("operationCategory");
        }
        if (lostC2LinkProcedure == null) {
            missing.add("lostC2LinkProcedure");
        }
        if (identificationTechnology == null) {
            missing.add("identificationTechnology");
        }
        if (corridorRadiusM == null || corridorRadiusM < 1.0) {
            missing.add("corridorRadiusM");
        }
        if (altitudeBufferM == null || altitudeBufferM < 1.0) {
            missing.add("altitudeBufferM");
        }
        return List.copyOf(missing);
    }

    public int resolveEffectivePriority(FlightType flightType, Boolean specialOperation, Integer rawPriority) {
        boolean emergencyOrSpecial = flightType == FlightType.EMERGENCY || Boolean.TRUE.equals(specialOperation);
        if (emergencyOrSpecial) {
            int p = rawPriority != null ? rawPriority : 100;
            return Math.max(100, p);
        }
        int p = rawPriority != null ? rawPriority : 0;
        return Math.max(0, Math.min(100, p));
    }

    public int clampGroundMitigation(Integer score) {
        return score == null ? 0 : Math.max(0, Math.min(4, score));
    }

    public int clampArcStrategicMitigation(Integer score) {
        return score == null ? 0 : Math.max(0, Math.min(1, score));
    }

    public OperationalIntentState resolveDesiredOperationalIntentState(
            FlightStatus flightStatus,
            OperationalIntentState currentState,
            ConformanceStatus conformanceStatus) {
        if (flightStatus != FlightStatus.ACTIVE && flightStatus != FlightStatus.DIVERTED) {
            return currentState;
        }
        if (conformanceStatus == null) {
            return currentState;
        }
        return switch (conformanceStatus) {
            case CONFORMANT -> (flightStatus == FlightStatus.DIVERTED
                    && currentState == OperationalIntentState.CONTINGENT)
                            ? OperationalIntentState.CONTINGENT
                            : OperationalIntentState.ACTIVATED;
            case NON_CONFORMING -> (flightStatus == FlightStatus.DIVERTED
                    && currentState == OperationalIntentState.CONTINGENT)
                            ? OperationalIntentState.CONTINGENT
                            : OperationalIntentState.NONCONFORMING;
            case CONTINGENT -> OperationalIntentState.CONTINGENT;
            default -> currentState;
        };
    }

    public HubPadInterval computeDeparturePadWindow(ZonedDateTime scheduledDeparture) {
        return new HubPadInterval(
                scheduledDeparture.minusMinutes(HUB_DEPARTURE_PREP_MINUTES).toInstant(),
                scheduledDeparture.plusMinutes(HUB_DEPARTURE_CLIMB_MINUTES).toInstant());
    }

    public HubPadInterval computeArrivalPadWindow(ZonedDateTime scheduledArrival, Integer minimumTurnaroundMinutes) {
        long turnaroundMin = (minimumTurnaroundMinutes != null && minimumTurnaroundMinutes > 0)
                ? minimumTurnaroundMinutes
                : HUB_DEFAULT_ARRIVAL_TURNAROUND_MINUTES;
        return new HubPadInterval(
                scheduledArrival.minusMinutes(HUB_ARRIVAL_APPROACH_MINUTES).toInstant(),
                scheduledArrival.plusMinutes(turnaroundMin).toInstant());
    }

    public int computePeakHubPadOccupancy(
            Instant candidateStart,
            Instant candidateEnd,
            List<HubPadInterval> peerIntervals) {
        if (candidateStart == null || candidateEnd == null || peerIntervals == null || peerIntervals.isEmpty()) {
            return 0;
        }
        record PadEvent(Instant time, int delta) {
        }
        List<PadEvent> events = new ArrayList<>(peerIntervals.size() * 2);
        for (HubPadInterval interval : peerIntervals) {
            if (interval == null || interval.start() == null || interval.end() == null) {
                continue;
            }
            Instant overlapStart = interval.start().isAfter(candidateStart) ? interval.start() : candidateStart;
            Instant overlapEnd = interval.end().isBefore(candidateEnd) ? interval.end() : candidateEnd;
            if (overlapStart.isBefore(overlapEnd)) {
                events.add(new PadEvent(overlapStart, 1));
                events.add(new PadEvent(overlapEnd, -1));
            }
        }
        if (events.isEmpty()) {
            return 0;
        }
        events.sort(Comparator.comparing(PadEvent::time).thenComparingInt(PadEvent::delta));
        int active = 0;
        int peak = 0;
        for (PadEvent ev : events) {
            active += ev.delta();
            if (active > peak) {
                peak = active;
            }
        }
        return peak;
    }
}
