package com.utm.telemetrygw.connectivity.infrastructure.persistence.entity;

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
@Table(name = "connectivity_active_flight_projection", schema = "connectivity")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConnectivityActiveFlightProjection extends AbstractAuditEntity {

    @Id
    @Column(name = "flight_id", length = 36, nullable = false, updatable = false)
    private String flightId;

    @Column(name = "flight_number", length = 100)
    private String flightNumber;

    @Column(name = "drone_id", length = 36, nullable = false)
    private String droneId;

    @Column(name = "status", length = 50, nullable = false)
    private String status;

    @Column(name = "cruising_altitude_m")
    private Double cruisingAltitudeM;

    @Column(name = "planned_route_json", columnDefinition = "TEXT")
    private String plannedRouteJson;

    @Column(name = "waypoints_json", columnDefinition = "TEXT")
    private String waypointsJson;

    @Column(name = "last_event_at")
    private ZonedDateTime lastEventAt;
}
