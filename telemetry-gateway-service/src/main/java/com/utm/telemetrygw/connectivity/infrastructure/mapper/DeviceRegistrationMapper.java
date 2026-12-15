package com.utm.telemetrygw.connectivity.infrastructure.mapper;

import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.domain.model.DeviceType;
import com.utm.telemetrygw.connectivity.api.viewmodel.client.DroneBriefVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.device.DeviceRegistrationVm;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.MappingTarget;
import org.mapstruct.Named;
import org.mapstruct.NullValuePropertyMappingStrategy;
import org.mapstruct.ReportingPolicy;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, builder = @Builder(disableBuilder = true), unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface DeviceRegistrationMapper {

    @Mapping(target = "id", source = "entity.id")
    @Mapping(target = "droneId", source = "entity.droneId")
    @Mapping(target = "droneRegistrationNumber", source = "drone.registrationNumber")
    @Mapping(target = "droneModel", source = "drone.model")
    @Mapping(target = "deviceIdentifier", source = "entity.deviceIdentifier")
    @Mapping(target = "registrationStatus", source = "entity.registrationStatus")
    @Mapping(target = "connectionStatus", source = "entity.connectionStatus")
    @Mapping(target = "socketId", source = "entity.socketId")
    @Mapping(target = "certificateFingerprint", source = "entity.certificateFingerprint")
    @Mapping(target = "lastSeenAt", source = "entity.lastSeenAt")
    @Mapping(target = "createdOn", source = "entity.createdOn")
    @Mapping(target = "createdBy", source = "entity.createdBy")
    @Mapping(target = "lastModifiedOn", source = "entity.lastModifiedOn")
    @Mapping(target = "lastModifiedBy", source = "entity.lastModifiedBy")
    DeviceRegistrationVm toVm(DeviceRegistration entity, DroneBriefVm drone);

    default DeviceRegistrationVm toVm(DeviceRegistration entity) {
        return toVm(entity, null);
    }

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "registrationStatus", constant = "ACTIVE")
    @Mapping(target = "connectionStatus", constant = "OFFLINE")
    @Mapping(target = "socketId", ignore = true)
    @Mapping(target = "lastSeenAt", ignore = true)
    @Mapping(target = "droneId", qualifiedByName = "trimString")
    @Mapping(target = "deviceIdentifier", qualifiedByName = "trimString")
    @Mapping(target = "certificateFingerprint", qualifiedByName = "trimString")
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    DeviceRegistration toEntity(DeviceRegistrationPostVm postVm);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "deviceType", constant = "DRONE")
    @Mapping(target = "droneId", source = "droneId")
    @Mapping(target = "hubId", source = "hubId")
    @Mapping(target = "deviceIdentifier", source = "deviceIdentifier")
    @Mapping(target = "registrationStatus", constant = "ACTIVE")
    @Mapping(target = "connectionStatus", constant = "ONLINE")
    @Mapping(target = "telemetryMode", constant = "NORMAL")
    @Mapping(target = "supportedProtocols", expression = "java(java.util.List.of(\"rest_api\"))")
    @Mapping(target = "metadata", source = "metadata")
    @Mapping(target = "lastSeenAt", source = "lastSeenAt")
    @Mapping(target = "socketId", ignore = true)
    @Mapping(target = "certificateFingerprint", ignore = true)
    @Mapping(target = "telemetryModeReason", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    DeviceRegistration toOemEntity(
            String droneId,
            String hubId,
            String deviceIdentifier,
            Map<String, Object> metadata,
            ZonedDateTime lastSeenAt);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "deviceType", source = "effectiveType")
    @Mapping(target = "droneId", source = "trimmedDroneId")
    @Mapping(target = "hubId", source = "trimmedHubId")
    @Mapping(target = "deviceIdentifier", source = "trimmedIdentifier")
    @Mapping(target = "registrationStatus", constant = "ACTIVE")
    @Mapping(target = "connectionStatus", constant = "OFFLINE")
    @Mapping(target = "socketId", expression = "java(null)")
    @Mapping(target = "certificateFingerprint", source = "postVm.certificateFingerprint", qualifiedByName = "trimBlankToNull")
    @Mapping(target = "supportedProtocols", source = "postVm.supportedProtocols", qualifiedByName = "nonEmptyProtocols", nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "metadata", source = "postVm.metadata", nullValuePropertyMappingStrategy = NullValuePropertyMappingStrategy.IGNORE)
    @Mapping(target = "telemetryMode", expression = "java(target.getTelemetryMode() != null ? target.getTelemetryMode() : com.utm.telemetrygw.connectivity.domain.model.TelemetryMode.NORMAL)")
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    void reactivateEntity(
            @MappingTarget DeviceRegistration target,
            DeviceRegistrationPostVm postVm,
            DeviceType effectiveType,
            String trimmedDroneId,
            String trimmedHubId,
            String trimmedIdentifier);

    @Named("trimString")
    default String trimString(String value) {
        return value != null ? value.trim() : null;
    }

    @Named("trimBlankToNull")
    default String trimBlankToNull(String value) {
        return value != null && !value.isBlank() ? value.trim() : null;
    }

    @Named("nonEmptyProtocols")
    default List<String> nonEmptyProtocols(List<String> protocols) {
        return protocols != null && !protocols.isEmpty() ? protocols : null;
    }
}
