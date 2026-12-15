package com.utm.registry.hub.infrastructure.persistence.entity;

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
@Table(name = "hub_active_flight_projection", schema = "hub")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HubActiveFlightProjection extends AbstractAuditEntity {

    @Id
    @Column(name = "flight_id", length = 36, nullable = false, updatable = false)
    private String flightId;

    @Column(name = "flight_number", length = 100)
    private String flightNumber;

    @Column(name = "drone_id", length = 36)
    private String droneId;

    @Column(name = "departure_hub_id", length = 36)
    private String departureHubId;

    @Column(name = "arrival_hub_id", length = 36)
    private String arrivalHubId;

    @Column(name = "status", length = 50, nullable = false)
    private String status;

    @Column(name = "last_event_at")
    private ZonedDateTime lastEventAt;
}
