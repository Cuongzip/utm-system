package com.utm.safety.conflict.application;

import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckPostVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryCheckResultVm;
import com.utm.safety.conflict.api.viewmodel.conflict.StrategicTrajectoryPointVm;
import com.utm.safety.conflict.api.viewmodel.conflict.TrajectoryConflictDetailVm;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.StrategicConflictMatch;
import com.utm.safety.conflict.domain.policy.LiveSeparationEvaluator;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.safety.conflict.infrastructure.config.ConflictThresholdsProperties;
import com.utm.contracts.common.DegradedData;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import org.springframework.stereotype.Service;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

@Service
public class StrategicTrajectoryUseCase {

    private final ConflictFlightClient flightClient;
    private final ConflictDomainAdapter domainAdapter;
    private final LiveSeparationEvaluator separationEvaluator;
    private final ConflictThresholdsProperties thresholdsProperties;

    public StrategicTrajectoryUseCase(
            ConflictFlightClient flightClient,
            ConflictDomainAdapter domainAdapter,
            LiveSeparationEvaluator separationEvaluator,
            ConflictThresholdsProperties thresholdsProperties) {
        this.flightClient = flightClient;
        this.domainAdapter = domainAdapter;
        this.separationEvaluator = separationEvaluator;
        this.thresholdsProperties = thresholdsProperties;
    }

    public StrategicTrajectoryCheckResultVm checkTrajectory4D(StrategicTrajectoryCheckPostVm request) {
        if (request == null || request.waypoints() == null || request.waypoints().size() < 2) {
            return new StrategicTrajectoryCheckResultVm(true, 0, List.of(),
                    "Trajectory clear (insufficient waypoints for 4D comparison)");
        }
        List<Trajectory4DEngine.Waypoint3D> waypoints = request.waypoints().stream()
                .map(p -> new Trajectory4DEngine.Waypoint3D(p.lat(), p.lon(), p.alt()))
                .toList();
        DegradedData<List<FlightBriefVm>> nonTerminalData = flightClient.fetchNonTerminalFlights();
        if (nonTerminalData == null || nonTerminalData.isDegraded()) {
            List<String> sources = nonTerminalData != null && !nonTerminalData.degradedSources().isEmpty()
                    ? nonTerminalData.degradedSources()
                    : List.of("flight");
            return new StrategicTrajectoryCheckResultVm(
                    false,
                    0,
                    List.of(),
                    "DEGRADED: Strategic 4D trajectory check unavailable because upstream flight service is degraded",
                    List.of(),
                    true,
                    sources);
        }
        List<FlightBriefVm> nonTerminal = nonTerminalData.data() != null ? nonTerminalData.data() : List.of();
        List<FlightCandidate> candidates = nonTerminal.stream()
                .map(domainAdapter::toFlightCandidate)
                .toList();

        ZonedDateTime reqStart = request.scheduledDeparture() != null
                ? request.scheduledDeparture()
                : ZonedDateTime.now(ZoneOffset.UTC);

        StrategicConflictMatch.StrategicEvaluation eval = separationEvaluator.evaluateStrategicTrajectories(
                waypoints,
                reqStart,
                request.scheduledArrival(),
                request.speedMps(),
                request.excludeFlightId(),
                request.corridorRadiusM(),
                request.altitudeBufferM(),
                request.priority(),
                request.specialOperation(),
                request.submittedAt() != null ? request.submittedAt().toInstant() : null,
                candidates,
                thresholdsProperties.toSeparationThresholds());

        List<TrajectoryConflictDetailVm> detailVms = eval.conflicts().stream()
                .map(m -> new TrajectoryConflictDetailVm(
                        m.conflictingFlightId(),
                        m.conflictingFlightNumber(),
                        m.horizontalDistanceM(),
                        m.verticalDistanceM(),
                        m.conflictTime().atZone(reqStart.getZone()),
                        m.midLat(),
                        m.midLon(),
                        m.midAltitudeM(),
                        m.severity().getValue(),
                        m.reason(),
                        m.blocking(),
                        m.arbitration(),
                        m.candidatePriority(),
                        m.existingPriority()))
                .toList();

        return new StrategicTrajectoryCheckResultVm(
                eval.clear(),
                eval.evaluatedFlightsCount(),
                detailVms,
                eval.recommendation(),
                eval.preemptedFlightIds());
    }
}
