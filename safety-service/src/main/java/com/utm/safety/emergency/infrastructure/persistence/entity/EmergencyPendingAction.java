package com.utm.safety.emergency.infrastructure.persistence.entity;

import com.utm.commonlibrary.model.AbstractAuditEntity;
import com.utm.safety.emergency.domain.model.PendingActionStatus;
import com.utm.safety.emergency.domain.model.ResponseAction;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.ZonedDateTime;

@Entity
@Table(name = "emergency_pending_action", schema = "emergency")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmergencyPendingAction extends AbstractAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "incident_id", length = 36, nullable = false, unique = true)
    private String incidentId;

    @Column(name = "drone_id", length = 36, nullable = false)
    private String droneId;

    @Column(name = "protocol_id", length = 36)
    private String protocolId;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_action", length = 50, nullable = false)
    private ResponseAction responseAction;

    @Enumerated(EnumType.STRING)
    @Column(name = "fallback_action", length = 50)
    private ResponseAction fallbackAction;

    @Column(name = "auto_execute_on_timeout", nullable = false)
    @Builder.Default
    private boolean autoExecuteOnTimeout = true;

    @Column(name = "timeout_at", nullable = false)
    private ZonedDateTime timeoutAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30, nullable = false)
    @Builder.Default
    private PendingActionStatus status = PendingActionStatus.PENDING;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
