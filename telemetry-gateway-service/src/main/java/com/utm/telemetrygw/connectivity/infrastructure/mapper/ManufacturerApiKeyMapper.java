package com.utm.telemetrygw.connectivity.infrastructure.mapper;

import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyVm;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;

import java.time.ZonedDateTime;
import java.util.List;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface ManufacturerApiKeyMapper {

    @Mapping(target = "isActive", source = "active")
    ManufacturerApiKeyVm toVm(ManufacturerApiKey entity);

    List<ManufacturerApiKeyVm> toVmList(List<ManufacturerApiKey> entities);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "name", source = "postVm.name", qualifiedByName = "trimKeyString")
    @Mapping(target = "manufacturerName", source = "postVm.manufacturerName", qualifiedByName = "trimKeyString")
    @Mapping(target = "keyPrefix", source = "keyPrefix")
    @Mapping(target = "keyHash", source = "keyHash")
    @Mapping(target = "scopes", source = "scopes")
    @Mapping(target = "active", constant = "true")
    @Mapping(target = "expiresAt", source = "expiresAt")
    @Mapping(target = "lastUsedAt", ignore = true)
    @Mapping(target = "revokedAt", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    ManufacturerApiKey toEntity(
            ManufacturerApiKeyPostVm postVm,
            String keyPrefix,
            String keyHash,
            List<String> scopes,
            ZonedDateTime expiresAt);

    @Named("trimKeyString")
    default String trimKeyString(String value) {
        return value != null ? value.trim() : null;
    }
}
