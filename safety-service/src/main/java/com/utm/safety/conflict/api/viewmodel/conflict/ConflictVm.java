package com.utm.safety.conflict.api.viewmodel.conflict;

import com.utm.safety.conflict.api.viewmodel.client.LocationVm;
import com.utm.safety.conflict.domain.model.ConflictSeverity;
import com.utm.safety.conflict.domain.model.ConflictStatus;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.ResolutionStrategy;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.ZonedDateTime;
import java.util.Map;

@Schema(description = "Airspace Conflict Detail View Model")
public record ConflictVm(
        String id,
        ConflictType conflictType,
        ConflictSeverity severity,
        ConflictStatus status,
        String primaryFlightId,
        String secondaryFlightId,
        String hubId,
        String airspaceZoneId,
        ZonedDateTime detectedAt,
        String detectionMethod,
        LocationVm location,
        Double altitude,
        Double separationDistance,
        Double minSeparationDistance,
        Double verticalSeparation,
        ConflictSeverity maxSeverity,
        Integer timeToConflictSec,
        String description,
        ResolutionStrategy resolutionStrategy,
        Map<String, Object> resolutionActions,
        ZonedDateTime resolvedAt,
        String resolvedBy,
        ZonedDateTime createdOn,
        String createdBy,
        ZonedDateTime lastModifiedOn,
        String lastModifiedBy,
        Map<String, Object> data,
        EncounterGeometry encounterGeometry,
        String giveWayFlightId,
        String rightOfWayRule,
        Double sumHorizontalPaddingM,
        Double sumVerticalPaddingM,
        Integer daaPersistenceCount
) {
    public ConflictVm(
            String id, ConflictType conflictType, ConflictSeverity severity, ConflictStatus status,
            String primaryFlightId, String secondaryFlightId, String hubId, String airspaceZoneId,
            ZonedDateTime detectedAt, String detectionMethod, LocationVm location, Double altitude,
            Double separationDistance, Double minSeparationDistance, Double verticalSeparation,
            ConflictSeverity maxSeverity, Integer timeToConflictSec, String description,
            ResolutionStrategy resolutionStrategy, Map<String, Object> resolutionActions,
            ZonedDateTime resolvedAt, String resolvedBy, ZonedDateTime createdOn, String createdBy,
            ZonedDateTime lastModifiedOn, String lastModifiedBy, Map<String, Object> data) {
        this(id, conflictType, severity, status, primaryFlightId, secondaryFlightId, hubId, airspaceZoneId,
                detectedAt, detectionMethod, location, altitude, separationDistance, minSeparationDistance,
                verticalSeparation, maxSeverity, timeToConflictSec, description, resolutionStrategy,
                resolutionActions, resolvedAt, resolvedBy, createdOn, createdBy, lastModifiedOn, lastModifiedBy,
                data, null, null, null, null, null, null);
    }

    public ConflictVm(
            String id, ConflictType conflictType, ConflictSeverity severity, ConflictStatus status,
            String primaryFlightId, String secondaryFlightId, String hubId, String airspaceZoneId,
            ZonedDateTime detectedAt, String detectionMethod, LocationVm location, Double altitude,
            Double separationDistance, Double minSeparationDistance, Double verticalSeparation,
            ConflictSeverity maxSeverity, Integer timeToConflictSec, String description,
            ResolutionStrategy resolutionStrategy, Map<String, Object> resolutionActions,
            ZonedDateTime resolvedAt, String resolvedBy, ZonedDateTime createdOn, String createdBy,
            ZonedDateTime lastModifiedOn, String lastModifiedBy) {
        this(id, conflictType, severity, status, primaryFlightId, secondaryFlightId, hubId, airspaceZoneId,
                detectedAt, detectionMethod, location, altitude, separationDistance, minSeparationDistance,
                verticalSeparation, maxSeverity, timeToConflictSec, description, resolutionStrategy,
                resolutionActions, resolvedAt, resolvedBy, createdOn, createdBy, lastModifiedOn, lastModifiedBy,
                null, null, null, null, null, null, null);
    }

    public ConflictVm(
            String id, ConflictType conflictType, ConflictSeverity severity, ConflictStatus status,
            String primaryFlightId, String secondaryFlightId, String hubId, ZonedDateTime detectedAt,
            String detectionMethod, LocationVm location, Double altitude, Double separationDistance,
            Double minSeparationDistance, Double verticalSeparation, ConflictSeverity maxSeverity,
            Integer timeToConflictSec, String description, ResolutionStrategy resolutionStrategy,
            Map<String, Object> resolutionActions, ZonedDateTime resolvedAt, String resolvedBy,
            ZonedDateTime createdOn, String createdBy, ZonedDateTime lastModifiedOn, String lastModifiedBy) {
        this(id, conflictType, severity, status, primaryFlightId, secondaryFlightId, hubId, null, detectedAt,
                detectionMethod, location, altitude, separationDistance, minSeparationDistance, verticalSeparation,
                maxSeverity, timeToConflictSec, description, resolutionStrategy, resolutionActions, resolvedAt,
                resolvedBy, createdOn, createdBy, lastModifiedOn, lastModifiedBy,
                null, null, null, null, null, null, null);
    }
}
