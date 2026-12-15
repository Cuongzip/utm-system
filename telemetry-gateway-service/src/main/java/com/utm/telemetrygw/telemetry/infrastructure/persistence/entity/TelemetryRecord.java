package com.utm.telemetrygw.telemetry.infrastructure.persistence.entity;

import com.utm.commonlibrary.model.AbstractAuditEntity;
import com.utm.telemetrygw.telemetry.domain.model.HeightReferenceType;
import com.utm.telemetrygw.telemetry.domain.model.HorizontalAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.OperatorLocation;
import com.utm.telemetrygw.telemetry.domain.model.RidOperationalStatus;
import com.utm.telemetrygw.telemetry.domain.model.SpeedAccuracy;
import com.utm.telemetrygw.telemetry.domain.model.VerticalAccuracy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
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
@Table(name = "telemetry_record", schema = "telemetry")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TelemetryRecord extends AbstractAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "drone_id", length = 36, nullable = false)
    private String droneId;

    @Column(name = "flight_id", length = 36)
    private String flightId;

    @Column(name = "latitude", nullable = false)
    private Double latitude;

    @Column(name = "longitude", nullable = false)
    private Double longitude;

    @Column(name = "altitude")
    private Double altitude;

    @Column(name = "altitude_agl")
    private Double altitudeAgl;

    @Column(name = "speed")
    private Double speed;

    @Column(name = "vertical_speed")
    private Double verticalSpeed;

    @Column(name = "heading")
    private Double heading;

    @Column(name = "pitch")
    private Double pitch;

    @Column(name = "roll")
    private Double roll;

    @Column(name = "yaw")
    private Double yaw;

    @Column(name = "battery_percentage")
    private Double batteryPercentage;

    @Column(name = "battery_voltage")
    private Double batteryVoltage;

    @Column(name = "battery_temperature")
    private Double batteryTemperature;

    @Column(name = "battery_discharge_rate")
    private Double batteryDischargeRate;

    @Column(name = "signal_strength")
    private Double signalStrength;

    @Column(name = "gps_hdop")
    private Double gpsHdop;

    @Column(name = "gps_satellites")
    private Integer gpsSatellites;

    @Column(name = "flight_mode", length = 50)
    private String flightMode;

    @Column(name = "system_status", length = 50)
    private String systemStatus;

    @Column(name = "source", length = 50)
    private String source;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "motor_rpm", columnDefinition = "jsonb")
    private List<Double> motorRpm;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "warnings", columnDefinition = "jsonb")
    private List<String> warnings;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "errors", columnDefinition = "jsonb")
    private List<String> errors;

    @Enumerated(EnumType.STRING)
    @Column(name = "operational_status", length = 30, nullable = false)
    @Builder.Default
    private RidOperationalStatus operationalStatus = RidOperationalStatus.UNDECLARED;

    @Enumerated(EnumType.STRING)
    @Column(name = "horizontal_accuracy", length = 20, nullable = false)
    @Builder.Default
    private HorizontalAccuracy horizontalAccuracy = HorizontalAccuracy.HA_UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(name = "vertical_accuracy", length = 20, nullable = false)
    @Builder.Default
    private VerticalAccuracy verticalAccuracy = VerticalAccuracy.VA_UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(name = "speed_accuracy", length = 20, nullable = false)
    @Builder.Default
    private SpeedAccuracy speedAccuracy = SpeedAccuracy.SA_UNKNOWN;

    @Enumerated(EnumType.STRING)
    @Column(name = "height_reference", length = 20, nullable = false)
    @Builder.Default
    private HeightReferenceType heightReference = HeightReferenceType.GROUND_LEVEL;

    @Column(name = "timestamp_accuracy_s")
    private Double timestampAccuracyS;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "operator_location", columnDefinition = "jsonb")
    private OperatorLocation operatorLocation;

    @Column(name = "recorded_at", nullable = false)
    private ZonedDateTime recordedAt;
}
