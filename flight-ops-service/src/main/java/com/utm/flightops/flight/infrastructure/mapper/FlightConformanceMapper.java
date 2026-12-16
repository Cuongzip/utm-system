package com.utm.flightops.flight.infrastructure.mapper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.utm.starter.config.CommonJacksonConfig;
import com.utm.flightops.flight.infrastructure.persistence.entity.Flight;
import com.utm.flightops.flight.infrastructure.persistence.entity.FlightConformance;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.api.viewmodel.flight.FlightConformanceVm;
import com.utm.flightops.flight.api.viewmodel.client.TelemetryBriefVm;
import org.mapstruct.BeanMapping;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

import java.util.List;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        unmappedTargetPolicy = ReportingPolicy.IGNORE,
        builder = @Builder(disableBuilder = true)
)
public interface FlightConformanceMapper {

    @Mapping(target = "flightId", source = "flight.id")
    @Mapping(target = "status", source = "status", qualifiedByName = "mapStatusToString")
    @Mapping(target = "violationsJson", source = "violations", qualifiedByName = "violationsToJson")
    FlightConformanceVm toVm(FlightConformance entity);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "flight", source = "flight")
    @Mapping(target = "flightId", ignore = true)
    @Mapping(target = "status", expression = "java(flight.getStatus() == com.utm.flightops.flight.domain.model.FlightStatus.ACTIVE ? com.utm.flightops.flight.domain.model.ConformanceStatus.UNKNOWN : com.utm.flightops.flight.domain.model.ConformanceStatus.CONFORMANT)")
    @Mapping(target = "corridorRadiusM", expression = "java(flight.getCorridorRadiusM() != null ? flight.getCorridorRadiusM() : 15.0)")
    @Mapping(target = "altitudeBufferM", expression = "java(flight.getAltitudeBufferM() != null ? flight.getAltitudeBufferM() : 10.0)")
    @Mapping(target = "crossTrackErrorM", ignore = true)
    @Mapping(target = "verticalErrorM", ignore = true)
    @Mapping(target = "currentLatitude", ignore = true)
    @Mapping(target = "currentLongitude", ignore = true)
    @Mapping(target = "currentAltitude", ignore = true)
    @Mapping(target = "currentSpeed", ignore = true)
    @Mapping(target = "currentHeading", ignore = true)
    @Mapping(target = "lastTelemetryTime", ignore = true)
    @Mapping(target = "lastEvaluatedAt", expression = "java(java.time.ZonedDateTime.now())")
    @Mapping(target = "nonConformingSince", ignore = true)
    @Mapping(target = "currentExcursionStartedAt", ignore = true)
    @Mapping(target = "excursionCount", constant = "0")
    @Mapping(target = "totalEvaluatedSeconds", constant = "0L")
    @Mapping(target = "totalNonConformingSeconds", constant = "0L")
    @Mapping(target = "conformanceRatePct", constant = "100.0")
    @Mapping(target = "lastTimeSyncDriftS", ignore = true)
    @Mapping(target = "operationalStatus", ignore = true)
    @Mapping(target = "violations", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    FlightConformance toEntity(Flight flight);

    @BeanMapping(nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "currentLatitude", source = "latitude")
    @Mapping(target = "currentLongitude", source = "longitude")
    @Mapping(target = "currentAltitude", source = "effectiveAltitudeAgl")
    @Mapping(target = "currentSpeed", source = "speed")
    @Mapping(target = "currentHeading", source = "heading")
    @Mapping(target = "lastTelemetryTime", expression = "java(telemetry.getEffectiveTimestamp())")
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "flight", ignore = true)
    @Mapping(target = "flightId", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "crossTrackErrorM", ignore = true)
    @Mapping(target = "verticalErrorM", ignore = true)
    @Mapping(target = "corridorRadiusM", ignore = true)
    @Mapping(target = "altitudeBufferM", ignore = true)
    @Mapping(target = "lastEvaluatedAt", ignore = true)
    @Mapping(target = "nonConformingSince", ignore = true)
    @Mapping(target = "currentExcursionStartedAt", ignore = true)
    @Mapping(target = "excursionCount", ignore = true)
    @Mapping(target = "totalEvaluatedSeconds", ignore = true)
    @Mapping(target = "totalNonConformingSeconds", ignore = true)
    @Mapping(target = "conformanceRatePct", ignore = true)
    @Mapping(target = "lastTimeSyncDriftS", ignore = true)
    @Mapping(target = "operationalStatus", ignore = true)
    @Mapping(target = "violations", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    void updateFromTelemetry(@MappingTarget FlightConformance entity, TelemetryBriefVm telemetry);

    @Named("mapStatusToString")
    default String mapStatusToString(ConformanceStatus status) {
        return status != null ? status.getValue() : null;
    }

    @Named("violationsToJson")
    default String violationsToJson(List<Object> violations) {
        if (violations == null || violations.isEmpty()) {
            return null;
        }
        try {
            return CommonJacksonConfig.SHARED_MAPPER.writeValueAsString(violations);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }
}
