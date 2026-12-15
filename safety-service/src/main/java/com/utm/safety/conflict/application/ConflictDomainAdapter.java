package com.utm.safety.conflict.application;

import com.utm.safety.alert.api.AlertTriggerCommand;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.GeoJsonLineStringVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.domain.model.CpaResult;
import com.utm.safety.conflict.domain.model.FlightCandidate;
import com.utm.safety.conflict.domain.model.TelemetrySample;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.emergency.api.CollisionIncidentCommand;
import com.utm.contracts.trajectory.Trajectory4DEngine;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Component
public class ConflictDomainAdapter {

    public TelemetrySample toTelemetrySample(TelemetryBriefVm vm) {
        if (vm == null) {
            return null;
        }
        return new TelemetrySample(
                vm.flightId(),
                vm.droneId(),
                vm.latitude(),
                vm.longitude(),
                vm.effectiveAltitudeM(),
                vm.speed(),
                vm.heading(),
                vm.verticalSpeed(),
                vm.flightMode(),
                vm.effectiveHorizontalAccuracyM(),
                vm.effectiveVerticalAccuracyM(),
                vm.isEmergencyManeuverOrStatus(),
                vm.timestamp() != null ? vm.timestamp().toInstant() : null);
    }

    public FlightCandidate toFlightCandidate(FlightBriefVm vm) {
        if (vm == null) {
            return null;
        }
        return new FlightCandidate(
                vm.id(),
                vm.flightNumber(),
                vm.droneId(),
                vm.departureHubId(),
                vm.arrivalHubId(),
                vm.status(),
                vm.cruisingAltitudeM(),
                vm.scheduledDeparture() != null ? vm.scheduledDeparture().toInstant() : null,
                vm.scheduledArrival() != null ? vm.scheduledArrival().toInstant() : null,
                extractWaypoints(vm.plannedRoute(), vm.cruisingAltitudeM()),
                extractWaypoints(vm.contingencyRoute(), vm.cruisingAltitudeM()),
                vm.corridorRadiusM(),
                vm.altitudeBufferM(),
                vm.priority(),
                vm.specialOperation(),
                vm.createdOn() != null ? vm.createdOn().toInstant() : null,
                vm.flightType());
    }

    public List<Trajectory4DEngine.Waypoint3D> extractWaypoints(GeoJsonLineStringVm route, Double defaultAlt) {
        if (route == null || route.coordinates() == null || route.coordinates().isEmpty()) {
            return List.of();
        }
        double fallbackAlt = defaultAlt != null ? defaultAlt : 50.0;
        List<Trajectory4DEngine.Waypoint3D> points = new ArrayList<>();
        for (List<Double> c : route.coordinates()) {
            if (c != null && c.size() >= 2 && c.get(0) != null && c.get(1) != null) {
                double lon = c.get(0);
                double lat = c.get(1);
                double alt = c.size() >= 3 && c.get(2) != null ? c.get(2) : fallbackAlt;
                points.add(new Trajectory4DEngine.Waypoint3D(lat, lon, alt));
            }
        }
        return points;
    }

    public void applySeraAndDaaMetadata(
            Conflict target, SeraPriorityPolicy.Decision sera,
            double sumHorizPaddingM, double sumVertPaddingM, int persistenceHits) {
        if (target == null) {
            return;
        }
        if (sera != null) {
            target.setEncounterGeometry(sera.encounterGeometry());
            target.setGiveWayFlightId(sera.giveWayFlightId());
            target.setRightOfWayRule(sera.rightOfWayRule());
        }
        target.setSumHorizontalPaddingM(sumHorizPaddingM > 0.0 ? sumHorizPaddingM : null);
        target.setSumVerticalPaddingM(sumVertPaddingM > 0.0 ? sumVertPaddingM : null);
        target.setDaaPersistenceCount(persistenceHits);
    }

    public void attachMessageMetadata(Conflict conflict, String messageKey, Map<String, Object> messageParams) {
        if (conflict == null || messageKey == null || messageKey.isBlank()) {
            return;
        }
        Map<String, Object> dataCopy = conflict.getData() != null
                ? new LinkedHashMap<>(conflict.getData()) : new LinkedHashMap<>();
        dataCopy.put("messageKey", messageKey);
        dataCopy.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
        conflict.setData(dataCopy);
    }

    public void attachPairConflictMessageMetadata(
            Conflict conflict, String primaryLabel, String secondaryLabel,
            Double distHoriz, Double distVert, Integer timeToConflict) {
        boolean predicted = distHoriz != null && distHoriz >= 150.0;
        String pLabel = primaryLabel != null && !primaryLabel.isBlank() ? primaryLabel : "unknown";
        String sLabel = secondaryLabel != null && !secondaryLabel.isBlank() ? secondaryLabel : "unknown";
        if (predicted) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("primaryFlight", pLabel);
            params.put("secondaryFlight", sLabel);
            params.put("horizM", Math.round(distHoriz * 10.0) / 10.0);
            params.put("tcpaSec", timeToConflict != null ? timeToConflict : 0);
            attachMessageMetadata(conflict, "CONFLICT_PREDICTED_CONVERGENCE", params);
        } else {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("primaryFlight", pLabel);
            params.put("secondaryFlight", sLabel);
            params.put("horizM", distHoriz != null ? Math.round(distHoriz * 10.0) / 10.0 : 0.0);
            params.put("vertM", distVert != null ? Math.round(distVert * 10.0) / 10.0 : 0.0);
            attachMessageMetadata(conflict, "CONFLICT_LOSS_OF_SEPARATION", params);
        }
    }

    public AlertTriggerCommand buildOperationalAlertPayload(
            String droneId, String flightId, String conflictId, String alertType, String severity,
            String message, Double breachValue, Double thresholdValue,
            String messageKey, Map<String, Object> messageParams) {
        Map<String, Object> details = new LinkedHashMap<>();
        if (breachValue != null || thresholdValue != null) {
            details.put("breachValue", breachValue != null ? Math.round(breachValue * 100.0) / 100.0 : 0.0);
            details.put("thresholdValue", thresholdValue != null ? Math.round(thresholdValue * 100.0) / 100.0 : 0.0);
        }
        if (messageKey != null && !messageKey.isBlank()) {
            details.put("messageKey", messageKey);
            details.put("messageParams", messageParams != null ? new LinkedHashMap<>(messageParams) : Map.of());
        }
        return new AlertTriggerCommand(
                alertType, severity, flightId, droneId, null, conflictId, null, message,
                details.isEmpty() ? null : details);
    }

    public Map<String, Object> buildPairAlertParams(
            boolean isSeparationLoss, String otherFlightLabel, double distHoriz, CpaResult cpa, double horizThresholdM) {
        if (isSeparationLoss) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("flight", otherFlightLabel != null && !otherFlightLabel.isBlank() ? otherFlightLabel : "unknown");
            params.put("horizM", Math.round(distHoriz * 10.0) / 10.0);
            return params;
        }
        double dcpa = cpa != null ? cpa.dcpa() : distHoriz;
        double vertCpa = cpa != null ? cpa.projectedVertDist() : 0.0;
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("horizM", Math.round(dcpa * 10.0) / 10.0);
        params.put("minHorizM", Math.round(horizThresholdM));
        params.put("vertM", Math.round(vertCpa * 10.0) / 10.0);
        return params;
    }

    public String buildPairAlertMessage(
            boolean isSeparationLoss, String otherFlightLabel, double distHoriz, CpaResult cpa, double horizThresholdM) {
        if (isSeparationLoss) {
            return String.format(Locale.US, "Loss of separation with flight %s (%.1fm)", otherFlightLabel, distHoriz);
        }
        double dcpa = cpa != null ? cpa.dcpa() : distHoriz;
        double vertCpa = cpa != null ? cpa.projectedVertDist() : 0.0;
        return String.format(Locale.US,
                "Predicted separation loss: %.1fm horizontal (min %.0fm), %.1fm vertical",
                dcpa, horizThresholdM, vertCpa);
    }

    public CollisionIncidentCommand buildCollisionEmergencyPayload(
            String droneId, String flightId, String otherFlightNumber, String conflictId, String executedAction,
            double lat, double lon, double alt, double distHoriz, double distVert) {
        Map<String, Object> detectionData = new LinkedHashMap<>();
        detectionData.put("horizontalDistanceM", Math.round(distHoriz * 10.0) / 10.0);
        detectionData.put("verticalDistanceM", Math.round(distVert * 10.0) / 10.0);
        detectionData.put("otherFlightNumber", otherFlightNumber != null ? otherFlightNumber : "");
        detectionData.put("delegatedFromConflict", true);
        if (conflictId != null && !conflictId.isBlank()) {
            detectionData.put("conflictId", conflictId);
        }
        detectionData.put("executedAction", executedAction != null ? executedAction : "CLIMB");
        Map<String, Object> emergencyMsgParams = new LinkedHashMap<>();
        emergencyMsgParams.put("otherFlight", otherFlightNumber != null ? otherFlightNumber : "unknown");
        emergencyMsgParams.put("horizM", Math.round(distHoriz * 10.0) / 10.0);
        emergencyMsgParams.put("vertM", Math.round(distVert * 10.0) / 10.0);
        detectionData.put("messageKey", "EMERGENCY_NMAC_SEPARATION_LOSS");
        detectionData.put("messageParams", emergencyMsgParams);
        return new CollisionIncidentCommand(
                droneId, flightId, conflictId, "collision_aircraft", "critical",
                String.format(Locale.US,
                        "CRITICAL mid-air separation loss with flight %s (horiz=%.1fm, vert=%.1fm)",
                        otherFlightNumber != null ? otherFlightNumber : "unknown", distHoriz, distVert),
                lat, lon, alt, detectionData, executedAction);
    }
}
