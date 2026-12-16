package com.utm.flightops.flight.infrastructure.persistence.entity;

import com.utm.starter.model.AbstractAuditEntity;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.ZonedDateTime;
import java.util.List;

@Entity
@Table(name = "flight_conformance", schema = "flight")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FlightConformance extends AbstractAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "flight_id", nullable = false, unique = true)
    private Flight flight;

    @Column(name = "flight_id", insertable = false, updatable = false)
    private String flightId;

    public String resolveFlightId() {
        return flightId != null ? flightId : (flight != null ? flight.getId() : null);
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 30, nullable = false)
    @Builder.Default
    private ConformanceStatus status = ConformanceStatus.UNKNOWN;

    @Column(name = "cross_track_error_m")
    private Double crossTrackErrorM;

    @Column(name = "vertical_error_m")
    private Double verticalErrorM;

    @Column(name = "corridor_radius_m", nullable = false)
    @Builder.Default
    private Double corridorRadiusM = 15.0;

    @Column(name = "altitude_buffer_m", nullable = false)
    @Builder.Default
    private Double altitudeBufferM = 10.0;

    @Column(name = "current_latitude")
    private Double currentLatitude;

    @Column(name = "current_longitude")
    private Double currentLongitude;

    @Column(name = "current_altitude")
    private Double currentAltitude;

    @Column(name = "current_speed")
    private Double currentSpeed;

    @Column(name = "current_heading")
    private Double currentHeading;

    @Column(name = "last_telemetry_time")
    private ZonedDateTime lastTelemetryTime;

    @Column(name = "last_evaluated_at")
    private ZonedDateTime lastEvaluatedAt;

    @Column(name = "non_conforming_since")
    private ZonedDateTime nonConformingSince;

    @Column(name = "current_excursion_started_at")
    private ZonedDateTime currentExcursionStartedAt;

    @Column(name = "excursion_count", nullable = false)
    @Builder.Default
    private Integer excursionCount = 0;

    @Column(name = "total_evaluated_seconds", nullable = false)
    @Builder.Default
    private Long totalEvaluatedSeconds = 0L;

    @Column(name = "total_non_conforming_seconds", nullable = false)
    @Builder.Default
    private Long totalNonConformingSeconds = 0L;

    @Column(name = "conformance_rate_pct", nullable = false)
    @Builder.Default
    private Double conformanceRatePct = 100.0;

    @Column(name = "last_time_sync_drift_s")
    private Double lastTimeSyncDriftS;

    @Column(name = "operational_status", length = 30)
    private String operationalStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "violations_json", columnDefinition = "jsonb")
    private List<Object> violations;
}
