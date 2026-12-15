package com.utm.flightops.mission.infrastructure.persistence.entity;

import com.utm.commonlibrary.model.AbstractAuditEntity;
import com.utm.flightops.mission.domain.model.FlightType;
import com.utm.flightops.mission.domain.model.LostC2LinkProcedure;
import com.utm.flightops.mission.domain.model.MissionScheduleType;
import com.utm.flightops.mission.domain.model.MissionStatus;
import com.utm.flightops.mission.domain.model.OperationCategory;
import com.utm.flightops.mission.domain.model.VisualLineOfSightMode;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Entity
@Table(name = "mission", schema = "mission")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Mission extends AbstractAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "code", length = 50, nullable = false, unique = true)
    private String code;

    @Column(name = "name", length = 255, nullable = false)
    private String name;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "payload_weight_kg", nullable = false)
    @Builder.Default
    private Double payloadWeightKg = 0.0;

    @Column(name = "departure_hub_id", length = 36, nullable = false)
    private String departureHubId;

    @Column(name = "arrival_hub_id", length = 36, nullable = false)
    private String arrivalHubId;

    @Column(name = "drone_id", length = 36)
    private String droneId;

    @Column(name = "pilot_id", length = 100)
    private String pilotId;

    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_type", length = 50, nullable = false)
    @Builder.Default
    private MissionScheduleType scheduleType = MissionScheduleType.IMMEDIATE;

    @Column(name = "scheduled_at")
    private ZonedDateTime scheduledAt;

    @Column(name = "recurring_pattern", length = 100)
    private String recurringPattern;

    @Column(name = "dispatch_grace_minutes", nullable = false)
    @Builder.Default
    private Integer dispatchGraceMinutes = 30;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "trigger_conditions", columnDefinition = "jsonb")
    private List<Map<String, Object>> triggerConditions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "required_capabilities", columnDefinition = "jsonb")
    private List<String> requiredCapabilities;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "feasibility_override", columnDefinition = "jsonb")
    private Map<String, Object> feasibilityOverride;

    @Column(name = "template_id", length = 36)
    private String templateId;

    @Column(name = "template_version")
    private Integer templateVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "flight_type", length = 50, nullable = false)
    @Builder.Default
    private FlightType flightType = FlightType.DELIVERY;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_category", length = 20, nullable = false)
    @Builder.Default
    private OperationCategory operationCategory = OperationCategory.SPECIFIC;

    @Enumerated(EnumType.STRING)
    @Column(name = "vlos_mode", length = 20, nullable = false)
    @Builder.Default
    private VisualLineOfSightMode vlosMode = VisualLineOfSightMode.BVLOS;

    @Enumerated(EnumType.STRING)
    @Column(name = "lost_c2_link_procedure", length = 40, nullable = false)
    @Builder.Default
    private LostC2LinkProcedure lostC2LinkProcedure = LostC2LinkProcedure.RETURN_TO_HOME;

    @Column(name = "priority", nullable = false)
    @Builder.Default
    private Integer priority = 0;

    @Column(name = "special_operation", nullable = false)
    @Builder.Default
    private Boolean specialOperation = Boolean.FALSE;

    @Column(name = "estimated_distance")
    private Double estimatedDistance;

    @Column(name = "estimated_duration")
    private Integer estimatedDuration;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 50, nullable = false)
    @Builder.Default
    private MissionStatus status = MissionStatus.DRAFT;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @OneToMany(mappedBy = "mission", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("sequence ASC")
    @Builder.Default
    private List<Waypoint> waypoints = new ArrayList<>();

    public void addWaypoint(Waypoint waypoint) {
        if (waypoint != null) {
            if (this.waypoints == null) {
                this.waypoints = new ArrayList<>();
            }
            this.waypoints.add(waypoint);
            waypoint.setMission(this);
        }
    }

    public void removeWaypoint(Waypoint waypoint) {
        if (waypoint != null && this.waypoints != null) {
            this.waypoints.remove(waypoint);
            waypoint.setMission(null);
        }
    }
}
