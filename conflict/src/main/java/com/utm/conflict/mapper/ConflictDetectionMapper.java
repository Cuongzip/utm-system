package com.utm.conflict.mapper;

import com.utm.conflict.model.Conflict;
import com.utm.conflict.model.enumeration.ConflictSeverity;
import com.utm.conflict.model.enumeration.ConflictType;
import com.utm.conflict.viewmodel.conflict.ConflictScanResultVm;
import com.utm.conflict.viewmodel.client.FlightBriefVm;
import org.mapstruct.BeanMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

import java.time.ZonedDateTime;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        unmappedTargetPolicy = ReportingPolicy.IGNORE,
        builder = @Builder(disableBuilder = true)
)
public interface ConflictDetectionMapper {

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", source = "primaryFlight.id")
    @Mapping(target = "secondaryFlightId", source = "secondaryFlight.id")
    @Mapping(target = "conflictType", source = "conflictType")
    @Mapping(target = "severity", source = "severity")
    @Mapping(target = "status", expression = "java(com.utm.conflict.model.enumeration.ConflictStatus.DETECTED)")
    @Mapping(target = "hubId", source = "hubId")
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "detectedAt", expression = "java(java.time.ZonedDateTime.now())")
    @Mapping(target = "detectionMethod", constant = "automated_telemetry")
    @Mapping(target = "locationLat", source = "midLat")
    @Mapping(target = "locationLon", source = "midLon")
    @Mapping(target = "altitude", source = "midAlt")
    @Mapping(target = "separationDistance", source = "distHoriz")
    @Mapping(target = "minSeparationDistance", source = "distHoriz")
    @Mapping(target = "verticalSeparation", source = "distVert")
    @Mapping(target = "timeToConflictSec", source = "timeToConflict")
    @Mapping(target = "maxSeverity", source = "severity")
    @Mapping(target = "description", expression = "java(distHoriz != null && distHoriz >= 150.0 ? String.format(java.util.Locale.US, \"Predicted 4D convergence between flight %s and %s (horiz: %.1fm, TCPA: %ds)\", primaryFlight != null && primaryFlight.flightNumber() != null ? primaryFlight.flightNumber() : \"unknown\", secondaryFlight != null && secondaryFlight.flightNumber() != null ? secondaryFlight.flightNumber() : \"unknown\", distHoriz, timeToConflict != null ? timeToConflict : 0) : String.format(java.util.Locale.US, \"Loss of separation between flight %s and %s (horiz: %.1fm, vert: %.1fm)\", primaryFlight != null && primaryFlight.flightNumber() != null ? primaryFlight.flightNumber() : \"unknown\", secondaryFlight != null && secondaryFlight.flightNumber() != null ? secondaryFlight.flightNumber() : \"unknown\", distHoriz != null ? distHoriz : 0.0, distVert != null ? distVert : 0.0))")
    @Mapping(target = "resolutionStrategy", ignore = true)
    @Mapping(target = "resolutionActions", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "resolvedBy", ignore = true)
    @Mapping(target = "data", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    Conflict toEntity(
            FlightBriefVm primaryFlight,
            FlightBriefVm secondaryFlight,
            ConflictType conflictType,
            ConflictSeverity severity,
            String hubId,
            Double midLat,
            Double midLon,
            Double midAlt,
            Double distHoriz,
            Double distVert,
            Integer timeToConflict
    );

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", source = "flight.id")
    @Mapping(target = "secondaryFlightId", ignore = true)
    @Mapping(target = "conflictType", source = "conflictType")
    @Mapping(target = "severity", source = "severity")
    @Mapping(target = "status", expression = "java(com.utm.conflict.model.enumeration.ConflictStatus.DETECTED)")
    @Mapping(target = "hubId", source = "flight.departureHubId")
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "detectedAt", expression = "java(java.time.ZonedDateTime.now())")
    @Mapping(target = "detectionMethod", constant = "airspace_geofence_check")
    @Mapping(target = "locationLat", source = "lat")
    @Mapping(target = "locationLon", source = "lon")
    @Mapping(target = "altitude", source = "alt")
    @Mapping(target = "separationDistance", ignore = true)
    @Mapping(target = "minSeparationDistance", ignore = true)
    @Mapping(target = "verticalSeparation", ignore = true)
    @Mapping(target = "timeToConflictSec", constant = "0")
    @Mapping(target = "maxSeverity", source = "severity")
    @Mapping(target = "description", source = "description")
    @Mapping(target = "resolutionStrategy", ignore = true)
    @Mapping(target = "resolutionActions", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "resolvedBy", ignore = true)
    @Mapping(target = "data", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    Conflict toSingleFlightConflict(
            FlightBriefVm flight,
            ConflictType conflictType,
            ConflictSeverity severity,
            Double lat,
            Double lon,
            Double alt,
            String description
    );

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", source = "primaryFlightId")
    @Mapping(target = "secondaryFlightId", source = "secondaryFlight.id")
    @Mapping(target = "conflictType", source = "conflictType")
    @Mapping(target = "severity", source = "severity")
    @Mapping(target = "status", expression = "java(com.utm.conflict.model.enumeration.ConflictStatus.DETECTED)")
    @Mapping(target = "hubId", source = "hubId")
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "detectedAt", expression = "java(java.time.ZonedDateTime.now())")
    @Mapping(target = "detectionMethod", constant = "automated_telemetry")
    @Mapping(target = "locationLat", source = "midLat")
    @Mapping(target = "locationLon", source = "midLon")
    @Mapping(target = "altitude", source = "midAlt")
    @Mapping(target = "separationDistance", source = "distHoriz")
    @Mapping(target = "minSeparationDistance", source = "distHoriz")
    @Mapping(target = "verticalSeparation", source = "distVert")
    @Mapping(target = "timeToConflictSec", source = "timeToConflict")
    @Mapping(target = "maxSeverity", source = "severity")
    @Mapping(target = "description", expression = "java(distHoriz != null && distHoriz >= 150.0 ? String.format(java.util.Locale.US, \"Predicted 4D convergence between flight %s and %s (horiz: %.1fm, TCPA: %ds)\", primaryFlightId, secondaryFlight != null && secondaryFlight.flightNumber() != null ? secondaryFlight.flightNumber() : \"unknown\", distHoriz, timeToConflict != null ? timeToConflict : 0) : String.format(java.util.Locale.US, \"Loss of separation between flight %s and %s (horiz: %.1fm, vert: %.1fm)\", primaryFlightId, secondaryFlight != null && secondaryFlight.flightNumber() != null ? secondaryFlight.flightNumber() : \"unknown\", distHoriz != null ? distHoriz : 0.0, distVert != null ? distVert : 0.0))")
    @Mapping(target = "resolutionStrategy", ignore = true)
    @Mapping(target = "resolutionActions", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "resolvedBy", ignore = true)
    @Mapping(target = "data", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    Conflict toLiveEntity(
            String primaryFlightId,
            FlightBriefVm secondaryFlight,
            ConflictType conflictType,
            ConflictSeverity severity,
            String hubId,
            Double midLat,
            Double midLon,
            Double midAlt,
            Double distHoriz,
            Double distVert,
            Integer timeToConflict
    );

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", source = "primaryFlightId")
    @Mapping(target = "secondaryFlightId", ignore = true)
    @Mapping(target = "conflictType", source = "conflictType")
    @Mapping(target = "severity", source = "severity")
    @Mapping(target = "status", expression = "java(com.utm.conflict.model.enumeration.ConflictStatus.DETECTED)")
    @Mapping(target = "hubId", ignore = true)
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "detectedAt", expression = "java(java.time.ZonedDateTime.now())")
    @Mapping(target = "detectionMethod", constant = "airspace_geofence_check")
    @Mapping(target = "locationLat", source = "lat")
    @Mapping(target = "locationLon", source = "lon")
    @Mapping(target = "altitude", source = "alt")
    @Mapping(target = "separationDistance", constant = "0.0")
    @Mapping(target = "minSeparationDistance", constant = "0.0")
    @Mapping(target = "verticalSeparation", constant = "0.0")
    @Mapping(target = "timeToConflictSec", constant = "0")
    @Mapping(target = "maxSeverity", source = "severity")
    @Mapping(target = "description", source = "description")
    @Mapping(target = "resolutionStrategy", ignore = true)
    @Mapping(target = "resolutionActions", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "resolvedBy", ignore = true)
    @Mapping(target = "data", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    Conflict toLiveSingleFlightConflict(
            String primaryFlightId,
            ConflictType conflictType,
            ConflictSeverity severity,
            Double lat,
            Double lon,
            Double alt,
            String description
    );

    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", ignore = true)
    @Mapping(target = "secondaryFlightId", ignore = true)
    @Mapping(target = "hubId", ignore = true)
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "detectedAt", ignore = true)
    @Mapping(target = "detectionMethod", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "conflictType", ignore = true)
    @Mapping(target = "description", ignore = true)
    @Mapping(target = "resolutionStrategy", ignore = true)
    @Mapping(target = "resolutionActions", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "resolvedBy", ignore = true)
    @Mapping(target = "data", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    @Mapping(target = "separationDistance", source = "distHoriz")
    @Mapping(target = "minSeparationDistance", expression = "java(target.getMinSeparationDistance() == null ? distHoriz : Math.min(target.getMinSeparationDistance(), distHoriz))")
    @Mapping(target = "verticalSeparation", source = "distVert")
    @Mapping(target = "locationLat", source = "midLat")
    @Mapping(target = "locationLon", source = "midLon")
    @Mapping(target = "altitude", source = "midAlt")
    @Mapping(target = "timeToConflictSec", source = "timeToConflict")
    @Mapping(target = "severity", source = "severity")
    @Mapping(target = "maxSeverity", expression = "java(target.getMaxSeverity() == null ? severity : (severity.ordinal() < target.getMaxSeverity().ordinal() ? severity : target.getMaxSeverity()))")
    void updateSeparation(
            @MappingTarget Conflict target,
            Double midLat,
            Double midLon,
            Double midAlt,
            Double distHoriz,
            Double distVert,
            Integer timeToConflict,
            ConflictSeverity severity
    );

    @Mapping(target = "status", expression = "java(com.utm.conflict.model.enumeration.ConflictStatus.RESOLVING)")
    @Mapping(target = "resolutionStrategy", expression = "java(com.utm.conflict.model.enumeration.ResolutionStrategy.ALTITUDE_CHANGE)")
    @Mapping(target = "resolutionActions", source = "actions")
    @Mapping(target = "resolvedBy", constant = "ACAS_AUTO")
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", ignore = true)
    @Mapping(target = "secondaryFlightId", ignore = true)
    @Mapping(target = "hubId", ignore = true)
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "conflictType", ignore = true)
    @Mapping(target = "severity", ignore = true)
    @Mapping(target = "detectedAt", ignore = true)
    @Mapping(target = "detectionMethod", ignore = true)
    @Mapping(target = "locationLat", ignore = true)
    @Mapping(target = "locationLon", ignore = true)
    @Mapping(target = "altitude", ignore = true)
    @Mapping(target = "separationDistance", ignore = true)
    @Mapping(target = "minSeparationDistance", ignore = true)
    @Mapping(target = "verticalSeparation", ignore = true)
    @Mapping(target = "timeToConflictSec", ignore = true)
    @Mapping(target = "maxSeverity", ignore = true)
    @Mapping(target = "description", ignore = true)
    @Mapping(target = "resolvedAt", ignore = true)
    @Mapping(target = "data", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    void markAcasResolving(@MappingTarget Conflict target, java.util.Map<String, Object> actions);

    @Mapping(target = "status", expression = "java(com.utm.conflict.model.enumeration.ConflictStatus.RESOLVED)")
    @Mapping(target = "resolutionStrategy", expression = "java(target.getResolutionStrategy() != null ? target.getResolutionStrategy() : com.utm.conflict.model.enumeration.ResolutionStrategy.AUTO_CLEARED)")
    @Mapping(target = "resolvedAt", expression = "java(java.time.ZonedDateTime.now())")
    @Mapping(target = "resolvedBy", expression = "java(target.getResolvedBy() != null && !target.getResolvedBy().isBlank() ? target.getResolvedBy() : resolvedBy)")
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "primaryFlightId", ignore = true)
    @Mapping(target = "secondaryFlightId", ignore = true)
    @Mapping(target = "hubId", ignore = true)
    @Mapping(target = "airspaceZoneId", ignore = true)
    @Mapping(target = "conflictType", ignore = true)
    @Mapping(target = "severity", expression = "java(target.getMaxSeverity() != null ? target.getMaxSeverity() : target.getSeverity())")
    @Mapping(target = "detectedAt", ignore = true)
    @Mapping(target = "detectionMethod", ignore = true)
    @Mapping(target = "locationLat", ignore = true)
    @Mapping(target = "locationLon", ignore = true)
    @Mapping(target = "altitude", ignore = true)
    @Mapping(target = "separationDistance", ignore = true)
    @Mapping(target = "minSeparationDistance", ignore = true)
    @Mapping(target = "verticalSeparation", ignore = true)
    @Mapping(target = "timeToConflictSec", ignore = true)
    @Mapping(target = "maxSeverity", ignore = true)
    @Mapping(target = "description", ignore = true)
    @Mapping(target = "resolutionActions", ignore = true)
    @Mapping(target = "encounterGeometry", ignore = true)
    @Mapping(target = "giveWayFlightId", ignore = true)
    @Mapping(target = "rightOfWayRule", ignore = true)
    @Mapping(target = "sumHorizontalPaddingM", ignore = true)
    @Mapping(target = "sumVerticalPaddingM", ignore = true)
    @Mapping(target = "daaPersistenceCount", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    void resolveConflictAuto(@MappingTarget Conflict target, String resolvedBy);

    @Mapping(target = "scannedAt", expression = "java(scannedAt != null ? scannedAt : java.time.ZonedDateTime.now())")
    ConflictScanResultVm toScanResultVm(
            int activeFlightsCount,
            int evaluatedPairsCount,
            int newConflictsDetected,
            int existingConflictsUpdated,
            int resolvedConflictsCount,
            ZonedDateTime scannedAt
    );
}

