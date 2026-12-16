package com.utm.flightops.flight.infrastructure.persistence.entity;

import com.utm.starter.model.AbstractAuditEntity;
import com.utm.flightops.flight.domain.model.AirRiskClass;
import com.utm.flightops.flight.domain.model.FlightWaypoint;
import com.utm.flightops.flight.domain.model.GeoJsonLineString;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.ConformanceStatus;
import com.utm.flightops.flight.domain.model.FlightAuthorizationStatus;
import com.utm.flightops.flight.domain.model.FlightOperationMode;
import com.utm.flightops.flight.domain.model.FlightStatus;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.IdentificationTechnology;
import com.utm.flightops.flight.domain.model.LostC2LinkProcedure;
import com.utm.flightops.flight.domain.model.OperationCategory;
import com.utm.flightops.flight.domain.model.OperationalIntentState;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.RiskAssessmentLevel;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.Verdict;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import com.utm.flightops.flight.api.viewmodel.flight.SoraAssessmentVm;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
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
@Table(name = "flight", schema = "flight")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Flight extends AbstractAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Column(name = "flight_number", length = 100, nullable = false, unique = true)
    private String flightNumber;

    @Column(name = "drone_id", length = 36, nullable = false)
    private String droneId;

    @Column(name = "departure_hub_id", length = 36, nullable = false)
    private String departureHubId;

    @Column(name = "arrival_hub_id", length = 36, nullable = false)
    private String arrivalHubId;

    @Column(name = "pilot_id", length = 100)
    private String pilotId;

    @Enumerated(EnumType.STRING)
    @Column(name = "flight_type", length = 50, nullable = false)
    @Builder.Default
    private FlightType flightType = FlightType.DELIVERY;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_mode", length = 50, nullable = false)
    @Builder.Default
    private FlightOperationMode operationMode = FlightOperationMode.AUTONOMOUS;

    @Column(name = "scheduled_departure", nullable = false)
    private ZonedDateTime scheduledDeparture;

    @Column(name = "scheduled_arrival", nullable = false)
    private ZonedDateTime scheduledArrival;

    @Column(name = "actual_departure")
    private ZonedDateTime actualDeparture;

    @Column(name = "actual_arrival")
    private ZonedDateTime actualArrival;

    @Column(name = "cruising_altitude_m")
    private Double cruisingAltitudeM;

    @Column(name = "min_altitude_m")
    private Double minAltitudeM;

    @Column(name = "max_altitude_m")
    private Double maxAltitudeM;

    @Column(name = "corridor_radius_m", nullable = false)
    @Builder.Default
    private Double corridorRadiusM = 15.0;

    @Column(name = "altitude_buffer_m", nullable = false)
    @Builder.Default
    private Double altitudeBufferM = 10.0;

    @Column(name = "authorization_number", length = 100, unique = true)
    private String authorizationNumber;

    @Column(name = "authorized_by", length = 100)
    private String authorizedBy;

    @Column(name = "authorized_at")
    private ZonedDateTime authorizedAt;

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

    @Enumerated(EnumType.STRING)
    @Column(name = "identification_technology", length = 30, nullable = false)
    @Builder.Default
    private IdentificationTechnology identificationTechnology = IdentificationTechnology.NETWORK_REMOTE_ID;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "expected_connectivity_methods", columnDefinition = "jsonb")
    private List<String> expectedConnectivityMethods;

    @Column(name = "endurance_minutes")
    private Integer enduranceMinutes;

    @Column(name = "operator_registration_number", length = 100)
    private String operatorRegistrationNumber;

    @Column(name = "aircraft_serial_number", length = 100)
    private String aircraftSerialNumber;

    @Column(name = "priority", nullable = false)
    @Builder.Default
    private Integer priority = 0;

    @Column(name = "special_operation", nullable = false)
    @Builder.Default
    private Boolean specialOperation = Boolean.FALSE;

    @Enumerated(EnumType.STRING)
    @Column(name = "operational_intent_state", length = 30, nullable = false)
    @Builder.Default
    private OperationalIntentState operationalIntentState = OperationalIntentState.PLANNED;

    @Column(name = "authorization_uuid", length = 36, unique = true)
    private String authorizationUuid;

    @Column(name = "activation_confirmed_at")
    private ZonedDateTime activationConfirmedAt;

    @Column(name = "activation_confirmed_by", length = 100)
    private String activationConfirmedBy;

    @Column(name = "activation_deadline")
    private ZonedDateTime activationDeadline;

    @Enumerated(EnumType.STRING)
    @Column(name = "population_density_class", length = 40, nullable = false)
    @Builder.Default
    private PopulationDensityClass populationDensityClass = PopulationDensityClass.SUBURBAN_UNDER_500;

    @Column(name = "ground_mitigation_score", nullable = false)
    @Builder.Default
    private Integer groundMitigationScore = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "airspace_encounter_category", length = 20)
    private AirspaceEncounterCategory airspaceEncounterCategory;

    @Column(name = "arc_strategic_mitigation", nullable = false)
    @Builder.Default
    private Integer arcStrategicMitigation = 0;

    @Column(name = "initial_grc")
    private Integer initialGrc;

    @Column(name = "final_grc")
    private Integer finalGrc;

    @Enumerated(EnumType.STRING)
    @Column(name = "initial_arc", length = 10)
    private AirRiskClass initialArc;

    @Enumerated(EnumType.STRING)
    @Column(name = "residual_arc", length = 10)
    private AirRiskClass residualArc;

    @Enumerated(EnumType.STRING)
    @Column(name = "sail_level", length = 20)
    private SailLevel sailLevel;

    @Column(name = "adjacent_area_radius_km")
    private Double adjacentAreaRadiusKm;

    @Column(name = "ground_risk_buffer_m")
    private Double groundRiskBufferM;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sora_assessment_json", columnDefinition = "jsonb")
    private SoraAssessmentVm soraAssessmentJson;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_assessment", length = 30)
    private RiskAssessmentLevel riskAssessment;

    @Column(name = "mission_type", length = 50)
    private String missionType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "mission_data", columnDefinition = "jsonb")
    private Map<String, Object> missionData;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "weather_conditions", columnDefinition = "jsonb")
    private Map<String, Object> weatherConditions;

    @Column(name = "execution_id", length = 36)
    private String executionId;

    @Column(name = "mission_id", length = 36)
    private String missionId;

    @Column(name = "leg_index")
    private Integer legIndex;

    @Column(name = "total_legs")
    private Integer totalLegs;

    @Column(name = "depends_on_flight_id", length = 36)
    private String dependsOnFlightId;

    @Column(name = "payload_weight_kg", nullable = false)
    @Builder.Default
    private Double payloadWeightKg = 0.0;

    @Column(name = "expected_initial_battery_pct")
    private Double expectedInitialBatteryPct;

    @Column(name = "minimum_turnaround_minutes", nullable = false)
    @Builder.Default
    private Integer minimumTurnaroundMinutes = 0;

    @Column(name = "arrival_stopover_type", length = 30)
    @Builder.Default
    private String arrivalStopoverType = "none";

    @Transient
    private Double endingBatteryPct;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "planned_route", columnDefinition = "jsonb", nullable = false)
    @Builder.Default
    private GeoJsonLineString plannedRoute = GeoJsonLineString.empty();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "contingency_route", columnDefinition = "jsonb")
    private GeoJsonLineString contingencyRoute;

    @Column(name = "route_min_lat")
    private Double routeMinLat;

    @Column(name = "route_max_lat")
    private Double routeMaxLat;

    @Column(name = "route_min_lon")
    private Double routeMinLon;

    @Column(name = "route_max_lon")
    private Double routeMaxLon;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "actual_route", columnDefinition = "jsonb", nullable = false)
    @Builder.Default
    private GeoJsonLineString actualRoute = GeoJsonLineString.empty();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "waypoints", columnDefinition = "jsonb")
    @Builder.Default
    private List<FlightWaypoint> waypoints = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(name = "authorization_status", length = 50, nullable = false)
    @Builder.Default
    private FlightAuthorizationStatus authorizationStatus = FlightAuthorizationStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "conformance_status", length = 50, nullable = false)
    @Builder.Default
    private ConformanceStatus conformanceStatus = ConformanceStatus.CONFORMANT;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 50, nullable = false)
    @Builder.Default
    private FlightStatus status = FlightStatus.SCHEDULED;

    @Enumerated(EnumType.STRING)
    @Column(name = "feasibility_verdict", length = 20, nullable = false)
    @Builder.Default
    private Verdict feasibilityVerdict = Verdict.UNKNOWN;

    @Column(name = "feasibility_override", columnDefinition = "TEXT")
    private String feasibilityOverride;

    @Column(name = "notes", columnDefinition = "TEXT")
    private String notes;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @PrePersist
    void applyDeviationDefaults() {
        if (corridorRadiusM == null) {
            corridorRadiusM = 15.0;
        }
        if (altitudeBufferM == null) {
            altitudeBufferM = 10.0;
        }
        if (operationCategory == null) {
            operationCategory = OperationCategory.SPECIFIC;
        }
        if (vlosMode == null) {
            vlosMode = VisualLineOfSightMode.BVLOS;
        }
        if (lostC2LinkProcedure == null) {
            lostC2LinkProcedure = LostC2LinkProcedure.RETURN_TO_HOME;
        }
        if (identificationTechnology == null) {
            identificationTechnology = IdentificationTechnology.NETWORK_REMOTE_ID;
        }
        if (priority == null) {
            priority = 0;
        }
        if (specialOperation == null) {
            specialOperation = Boolean.FALSE;
        }
        if (operationalIntentState == null) {
            operationalIntentState = OperationalIntentState.PLANNED;
        }
        if (populationDensityClass == null) {
            populationDensityClass = PopulationDensityClass.SUBURBAN_UNDER_500;
        }
        if (groundMitigationScore == null) {
            groundMitigationScore = 0;
        }
        if (arcStrategicMitigation == null) {
            arcStrategicMitigation = 0;
        }
        FlightRouteBounds.applyTo(this);
    }

    @PreUpdate
    void refreshRouteBoundsBeforeUpdate() {
        FlightRouteBounds.applyTo(this);
    }

    public void setPlannedRoute(GeoJsonLineString plannedRoute) {
        this.plannedRoute = plannedRoute;
        FlightRouteBounds.applyTo(this);
    }

    public void setContingencyRoute(GeoJsonLineString contingencyRoute) {
        this.contingencyRoute = contingencyRoute;
        FlightRouteBounds.applyTo(this);
    }
}
