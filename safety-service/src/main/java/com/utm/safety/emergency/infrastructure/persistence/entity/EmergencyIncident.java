package com.utm.safety.emergency.infrastructure.persistence.entity;

import com.utm.commonlibrary.model.AbstractAuditEntity;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.IncidentTimelineEntry;
import com.utm.safety.emergency.domain.model.InterdictionOrderLevel;
import com.utm.safety.emergency.domain.model.OperationalIntentState;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.domain.model.RootCause;
import com.utm.safety.emergency.domain.model.VnAuthorityTier;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

@Entity
@Table(name = "emergency_incidents", schema = "emergency")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EmergencyIncident extends AbstractAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "incident_number", length = 50, nullable = false, unique = true)
    private String incidentNumber;

    @Column(name = "drone_id", length = 36, nullable = false)
    private String droneId;

    @Column(name = "flight_id", length = 36)
    private String flightId;

    @Column(name = "protocol_id", length = 36)
    private String protocolId;

    @Enumerated(EnumType.STRING)
    @Column(name = "emergency_type", length = 50, nullable = false)
    private EmergencyType emergencyType;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", length = 50, nullable = false)
    private EmergencySeverity severity;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 50, nullable = false)
    @Builder.Default
    private IncidentStatus status = IncidentStatus.ACTIVE;

    @Column(name = "message", columnDefinition = "TEXT", nullable = false)
    private String message;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "detection_data", columnDefinition = "jsonb")
    private Map<String, Object> detectionData;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "altitude")
    private Double altitude;

    @Enumerated(EnumType.STRING)
    @Column(name = "response_action", length = 50)
    private ResponseAction responseAction;

    @Column(name = "was_auto_executed", nullable = false)
    @Builder.Default
    private boolean wasAutoExecuted = false;

    @Column(name = "confirmation_required", nullable = false)
    @Builder.Default
    private boolean confirmationRequired = false;

    @Column(name = "confirmed_by", length = 100)
    private String confirmedBy;

    @Column(name = "confirmed_at")
    private ZonedDateTime confirmedAt;

    @Column(name = "confirmation_timeout_at")
    private ZonedDateTime confirmationTimeoutAt;

    @Column(name = "action_started_at")
    private ZonedDateTime actionStartedAt;

    @Column(name = "action_completed_at")
    private ZonedDateTime actionCompletedAt;

    @Column(name = "action_success")
    private Boolean actionSuccess;

    @Column(name = "action_error", columnDefinition = "TEXT")
    private String actionError;

    @Column(name = "resolved_at")
    private ZonedDateTime resolvedAt;

    @Column(name = "resolved_by", length = 100)
    private String resolvedBy;

    @Column(name = "resolution_notes", columnDefinition = "TEXT")
    private String resolutionNotes;

    @Enumerated(EnumType.STRING)
    @Column(name = "root_cause", length = 50)
    private RootCause rootCause;

    @Column(name = "root_cause_notes", columnDefinition = "TEXT")
    private String rootCauseNotes;

    @Column(name = "lessons_learned", columnDefinition = "TEXT")
    private String lessonsLearned;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "timeline", columnDefinition = "jsonb")
    private List<IncidentTimelineEntry> timeline;

    @Column(name = "detected_at", nullable = false)
    private ZonedDateTime detectedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "operational_intent_state", length = 50)
    private OperationalIntentState operationalIntentState;

    @Column(name = "contingent_declared_at")
    private ZonedDateTime contingentDeclaredAt;

    @Column(name = "contingent_notified_at")
    private ZonedDateTime contingentNotifiedAt;

    @Column(name = "lost_c2_procedure_applied", length = 50)
    private String lostC2ProcedureApplied;

    @Column(name = "diversion_hub_id", length = 36)
    private String diversionHubId;

    @Column(name = "diversion_airspace_verified")
    private Boolean diversionAirspaceVerified;

    @Column(name = "diversion_energy_margin_pct")
    private Double diversionEnergyMarginPct;

    @Column(name = "ground_risk_buffer_m")
    private Double groundRiskBufferM;

    @Column(name = "estop_safety_gate_triggered")
    @Builder.Default
    private Boolean estopSafetyGateTriggered = Boolean.FALSE;

    @Column(name = "erp_notified")
    @Builder.Default
    private Boolean erpNotified = Boolean.FALSE;

    @Enumerated(EnumType.STRING)
    @Column(name = "vn_authority_tier", length = 60)
    private VnAuthorityTier vnAuthorityTier;

    @Enumerated(EnumType.STRING)
    @Column(name = "interdiction_order_level", length = 60)
    private InterdictionOrderLevel interdictionOrderLevel;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;
}
