package com.utm.telemetrygw.connectivity.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import com.utm.telemetrygw.connectivity.infrastructure.kafka.ConnectivityFlightProjectionHandler;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ConnectivityActiveFlightProjection;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.ConnectivityActiveFlightProjectionRepository;
import com.utm.contracts.event.FlightLifecycleContractEvent;
import com.utm.contracts.event.FlightLifecycleContractEvent.WaypointSummary;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ConnectivityFlightProjectionHandler")
class ConnectivityFlightProjectionHandlerTest {

    @Mock
    private ConnectivityActiveFlightProjectionRepository projectionRepository;

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = CommonJacksonConfig.SHARED_MAPPER;

    @Test
    @DisplayName("Should upsert DB projection with route/waypoints and populate Redis cache on FLIGHT_STARTED")
    void handle_flightStarted_persistsProjectionAndUpdatesRedisCache() {
        when(projectionRepository.findById("flt-1")).thenReturn(Optional.empty());
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        ConnectivityFlightProjectionHandler handler = new ConnectivityFlightProjectionHandler(
                projectionRepository, redisProvider, null);

        FlightLifecycleContractEvent event = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_STARTED,
                "flt-1", "FL-001", null, null, null, null,
                "drone-1", "hub-a", "hub-b", "hub-b", "active",
                null, null, null, Instant.parse("2026-12-13T12:00:00Z"),
                null, null, null,
                80.0,
                List.of(List.of(106.70, 10.77, 80.0), List.of(106.72, 10.78, 80.0)),
                List.of(new WaypointSummary(1, "WP1", 10.77, 106.70, 80.0)));

        handler.handle(event);

        ArgumentCaptor<ConnectivityActiveFlightProjection> captor =
                ArgumentCaptor.forClass(ConnectivityActiveFlightProjection.class);
        verify(projectionRepository).save(captor.capture());
        ConnectivityActiveFlightProjection saved = captor.getValue();
        assertThat(saved.getFlightId()).isEqualTo("flt-1");
        assertThat(saved.getDroneId()).isEqualTo("drone-1");
        assertThat(saved.getStatus()).isEqualTo("ACTIVE");
        assertThat(saved.getCruisingAltitudeM()).isEqualTo(80.0);
        assertThat(handler.parsePlannedRoute(saved)).hasSize(2);
        assertThat(handler.parseWaypoints(saved)).hasSize(1);

        verify(valueOperations).set(
                eq("utm:flight:active:drone:drone-1"), eq("flt-1"), any(Duration.class));
    }

    @Test
    @DisplayName("Should evict Redis active-flight key on FLIGHT_COMPLETED and fall back to DB on Redis miss")
    void handle_flightCompletedAndLookupFallback_evictsRedisAndQueriesDb() {
        when(projectionRepository.findById("flt-1")).thenReturn(Optional.empty());
        when(redisProvider.getIfAvailable()).thenReturn(redisTemplate);

        ConnectivityFlightProjectionHandler handler = new ConnectivityFlightProjectionHandler(
                projectionRepository, redisProvider, null);

        FlightLifecycleContractEvent completed = new FlightLifecycleContractEvent(
                FlightLifecycleContractEvent.FLIGHT_COMPLETED,
                "flt-1", "FL-001", null, null, null, null,
                "drone-1", "hub-a", "hub-b", "hub-b", "completed",
                null, 0.2, null, Instant.parse("2026-12-13T12:15:00Z"),
                null, null, null);
        handler.handle(completed);
        verify(redisTemplate).delete("utm:flight:active:drone:drone-1");

        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("utm:flight:active:drone:drone-2")).thenReturn(null);
        ConnectivityActiveFlightProjection activeProj = ConnectivityActiveFlightProjection.builder()
                .flightId("flt-2")
                .droneId("drone-2")
                .status("ACTIVE")
                .build();
        when(projectionRepository.findFirstByDroneIdAndStatusInOrderByLastEventAtDesc(
                eq("drone-2"), any())).thenReturn(Optional.of(activeProj));

        assertThat(handler.findActiveFlightIdByDroneId("drone-2")).contains("flt-2");
    }
}
