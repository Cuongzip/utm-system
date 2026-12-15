package com.utm.registry.drone.infrastructure.persistence.entity;

import com.utm.commonlibrary.model.AbstractAuditEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.ZonedDateTime;

@Entity
@Table(name = "drone_device_link_projection", schema = "drone")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DroneDeviceLinkProjection extends AbstractAuditEntity {

    @Id
    @Column(name = "drone_id", length = 36, nullable = false, updatable = false)
    private String droneId;

    @Column(name = "device_id", length = 36, nullable = false)
    private String deviceId;

    @Column(name = "device_identifier", length = 200)
    private String deviceIdentifier;

    @Column(name = "protocol", length = 50)
    private String protocol;

    @Column(name = "connection_status", length = 50, nullable = false)
    private String connectionStatus;

    @Column(name = "registration_status", length = 50, nullable = false)
    private String registrationStatus;

    @Column(name = "last_seen_at")
    private ZonedDateTime lastSeenAt;

    @Column(name = "last_event_at")
    private ZonedDateTime lastEventAt;
}
