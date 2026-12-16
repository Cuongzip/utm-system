package com.utm.telemetrygw.connectivity.infrastructure.persistence.repository;

import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.DeviceRegistration;
import com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus;
import com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus;
import com.utm.telemetrygw.connectivity.domain.model.TelemetryMode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface DeviceRegistrationRepository extends JpaRepository<DeviceRegistration, String>, JpaSpecificationExecutor<DeviceRegistration> {

    Optional<DeviceRegistration> findByDroneIdAndRegistrationStatusNot(String droneId, DeviceRegistrationStatus status);

    Optional<DeviceRegistration> findByDeviceIdentifierAndRegistrationStatusNot(String deviceIdentifier, DeviceRegistrationStatus status);

    @Query("SELECT d FROM DeviceRegistration d WHERE LOWER(d.deviceIdentifier) = LOWER(:deviceIdentifier) AND d.registrationStatus <> :status")
    Optional<DeviceRegistration> findByDeviceIdentifierIgnoreCaseAndRegistrationStatusNot(
            @Param("deviceIdentifier") String deviceIdentifier,
            @Param("status") DeviceRegistrationStatus status);

    Optional<DeviceRegistration> findFirstByDeviceIdentifierIgnoreCaseOrderByCreatedOnDesc(String deviceIdentifier);

    Optional<DeviceRegistration> findFirstByIdOrDeviceIdentifierOrDroneIdOrderByCreatedOnDesc(
            String id, String deviceIdentifier, String droneId);

    List<DeviceRegistration> findByConnectionStatus(DeviceConnectionStatus connectionStatus);

    @Query("SELECT d FROM DeviceRegistration d WHERE d.connectionStatus = :status "
            + "AND (d.lastSeenAt IS NULL OR d.lastSeenAt < :cutoff)")
    List<DeviceRegistration> findExpiredByConnectionStatus(
            @Param("status") DeviceConnectionStatus status,
            @Param("cutoff") ZonedDateTime cutoff);

    List<DeviceRegistration> findByRegistrationStatusNot(DeviceRegistrationStatus status);

    List<DeviceRegistration> findByDroneIdInAndRegistrationStatusNot(Collection<String> droneIds, DeviceRegistrationStatus status);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE DeviceRegistration d SET d.connectionStatus = :status, d.lastSeenAt = :lastSeenAt "
            + "WHERE d.id = :id AND d.registrationStatus <> com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus.REVOKED")
    int touchPresence(
            @Param("id") String id,
            @Param("status") DeviceConnectionStatus status,
            @Param("lastSeenAt") ZonedDateTime lastSeenAt);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE DeviceRegistration d SET d.connectionStatus = :status, d.lastSeenAt = :lastSeenAt "
            + "WHERE d.id IN :ids "
            + "AND d.registrationStatus <> com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus.REVOKED "
            + "AND d.connectionStatus = com.utm.telemetrygw.connectivity.domain.model.DeviceConnectionStatus.ONLINE")
    int touchPresenceBatch(
            @Param("ids") Collection<String> ids,
            @Param("status") DeviceConnectionStatus status,
            @Param("lastSeenAt") ZonedDateTime lastSeenAt);

    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE DeviceRegistration d SET d.telemetryMode = :mode, d.telemetryModeReason = :reason "
            + "WHERE d.id = :id AND d.registrationStatus <> com.utm.telemetrygw.connectivity.domain.model.DeviceRegistrationStatus.REVOKED")
    int updateTelemetryMode(
            @Param("id") String id,
            @Param("mode") TelemetryMode mode,
            @Param("reason") String reason);
}
