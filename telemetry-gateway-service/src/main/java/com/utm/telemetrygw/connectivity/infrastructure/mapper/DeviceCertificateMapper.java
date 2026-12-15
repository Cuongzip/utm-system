package com.utm.telemetrygw.connectivity.infrastructure.mapper;

import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import com.utm.telemetrygw.connectivity.api.viewmodel.certificate.DeviceCertificateVm;
import org.mapstruct.Builder;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

import java.time.ZonedDateTime;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        builder = @Builder(disableBuilder = true),
        unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface DeviceCertificateMapper {

    @Mapping(target = "deviceIdentifier", source = "deviceIdentifier")
    @Mapping(target = "caCertificatePem", source = "caCertificatePem")
    DeviceCertificateVm toVm(DeviceCertificate cert, String deviceIdentifier, String caCertificatePem);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "revokedAt", ignore = true)
    @Mapping(target = "revocationReason", ignore = true)
    @Mapping(target = "createdOn", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "lastModifiedOn", ignore = true)
    @Mapping(target = "lastModifiedBy", ignore = true)
    DeviceCertificate toEntity(
            String deviceRegistrationId,
            String certificatePem,
            String fingerprint,
            String commonName,
            String serialNumber,
            ZonedDateTime issuedAt,
            ZonedDateTime expiresAt);
}
