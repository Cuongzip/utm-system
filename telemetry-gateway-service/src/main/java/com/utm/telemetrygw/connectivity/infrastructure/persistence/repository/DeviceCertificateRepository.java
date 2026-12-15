package com.utm.telemetrygw.connectivity.infrastructure.persistence.repository;

import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceCertificate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DeviceCertificateRepository extends JpaRepository<DeviceCertificate, String> {

    List<DeviceCertificate> findByDeviceRegistrationIdAndRevokedAtIsNull(String deviceRegistrationId);

    Optional<DeviceCertificate> findFirstByDeviceRegistrationIdAndRevokedAtIsNullOrderByIssuedAtDesc(String deviceRegistrationId);

    @Query("SELECT c FROM DeviceCertificate c WHERE LOWER(c.fingerprint) = LOWER(:fingerprint) AND c.revokedAt IS NULL")
    Optional<DeviceCertificate> findByFingerprintIgnoreCaseAndRevokedAtIsNull(@Param("fingerprint") String fingerprint);
}
