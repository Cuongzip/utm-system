package com.utm.safety.alert.api.controller;

import com.utm.safety.alert.domain.model.AlertSeverity;
import com.utm.safety.alert.domain.model.AlertStatus;
import com.utm.safety.alert.domain.model.AlertType;
import com.utm.safety.alert.application.AlertService;
import com.utm.safety.alert.api.viewmodel.alert.AlertAcknowledgePostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertListVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertPostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertResolvePostVm;
import com.utm.safety.alert.api.viewmodel.alert.AlertVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: AlertsController (Specification-Driven)")
class AlertsControllerTest {

    @Mock
    private AlertService alertService;

    @InjectMocks
    private AlertsController alertsController;

    private AlertVm createSampleAlertVm(String id, AlertType alertType, AlertSeverity severity, AlertStatus status) {
        return new AlertVm(
                id,
                alertType,
                severity,
                status,
                "drone-123",
                "flight-456",
                "hub-789",
                null,
                null,
                "Lateral corridor breach test message",
                Map.of("crossTrackErrorM", 18.5),
                null,
                null,
                null,
                null,
                null,
                ZonedDateTime.now(),
                "SYSTEM_TEST",
                ZonedDateTime.now(),
                null
        );
    }

    @Test
    @DisplayName("GET /api/v1/alerts/active returns active alerts list with 200 OK")
    void getActiveAlerts_activeAlertsExist_returnsListWithOkStatus() {
        AlertVm alert = createSampleAlertVm("alert-1", AlertType.LATERAL_CORRIDOR_BREACH, AlertSeverity.HIGH, AlertStatus.ACTIVE);
        when(alertService.getActiveAlerts()).thenReturn(List.of(alert));

        ResponseEntity<List<AlertVm>> response = alertsController.getActiveAlerts();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull().hasSize(1);
        assertThat(response.getBody().getFirst().id()).isEqualTo("alert-1");
    }

    @Test
    @DisplayName("GET /api/v1/alerts/{id} returns alert detail with 200 OK")
    void getAlertById_existingId_returnsAlertDetailWithOkStatus() {
        AlertVm alert = createSampleAlertVm("alert-1", AlertType.THREE_D_VOLUME_BREACH, AlertSeverity.CRITICAL, AlertStatus.ACTIVE);
        when(alertService.getAlertById("alert-1")).thenReturn(alert);

        ResponseEntity<AlertVm> response = alertsController.getAlertById("alert-1");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().id()).isEqualTo("alert-1");
        assertThat(response.getBody().alertType()).isEqualTo(AlertType.THREE_D_VOLUME_BREACH);
    }

    @Test
    @DisplayName("POST /api/v1/alerts creates alert and returns 201 Created")
    void createAlert_validPayload_returnsCreatedAlertWith201Status() {
        AlertPostVm postVm = new AlertPostVm(
                "LATERAL_CORRIDOR_BREACH",
                "HIGH",
                "flight-456",
                "drone-123",
                "hub-789",
                "Corridor breach detected",
                Map.of("crossTrackErrorM", 16.2)
        );

        AlertVm created = createSampleAlertVm("alert-new-id", AlertType.LATERAL_CORRIDOR_BREACH, AlertSeverity.HIGH, AlertStatus.ACTIVE);
        when(alertService.createAlert(any(AlertPostVm.class))).thenReturn(created);

        ResponseEntity<AlertVm> response = alertsController.createAlert(postVm);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().id()).isEqualTo("alert-new-id");
        verify(alertService).createAlert(postVm);
    }

    @Test
    @DisplayName("POST /api/v1/alerts/{id}/acknowledge acknowledges alert and returns 200 OK")
    void acknowledgeAlert_validPayload_returnsAcknowledgedAlertWithOkStatus() {
        AlertAcknowledgePostVm ackVm = new AlertAcknowledgePostVm("Operator acknowledged", "op_alex");
        AlertVm acknowledged = createSampleAlertVm("alert-1", AlertType.LATERAL_CORRIDOR_BREACH, AlertSeverity.HIGH, AlertStatus.ACKNOWLEDGED);
        when(alertService.acknowledgeAlert(eq("alert-1"), any())).thenReturn(acknowledged);

        ResponseEntity<AlertVm> response = alertsController.acknowledgeAlert("alert-1", ackVm);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(AlertStatus.ACKNOWLEDGED);
        verify(alertService).acknowledgeAlert("alert-1", ackVm);
    }

    @Test
    @DisplayName("POST /api/v1/alerts/{id}/resolve marks alert resolved and returns 200 OK")
    void resolveAlert_validPayload_returnsResolvedAlertWithOkStatus() {
        AlertResolvePostVm resolveVm = new AlertResolvePostVm("Drone restored nominal path", "op_alex");
        AlertVm resolved = createSampleAlertVm("alert-1", AlertType.LATERAL_CORRIDOR_BREACH, AlertSeverity.HIGH, AlertStatus.RESOLVED);
        when(alertService.resolveAlert(eq("alert-1"), any())).thenReturn(resolved);

        ResponseEntity<AlertVm> response = alertsController.resolveAlert("alert-1", resolveVm);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().status()).isEqualTo(AlertStatus.RESOLVED);
        verify(alertService).resolveAlert("alert-1", resolveVm);
    }

    @Test
    @DisplayName("GET /api/v1/alerts queries alerts with pagination and returns 200 OK")
    void getAlerts_withPaginationAndFlightFilter_returnsPagedListVm() {
        AlertVm alert = createSampleAlertVm("alert-1", AlertType.LATERAL_CORRIDOR_BREACH, AlertSeverity.HIGH, AlertStatus.ACTIVE);
        AlertListVm listVm = new AlertListVm(List.of(alert), 0, 10, 1, 1, true);
        when(alertService.getAlerts(null, "flight-456", null, null, null, null, null, 0, 10)).thenReturn(listVm);

        ResponseEntity<AlertListVm> response = alertsController.getAlerts(null, "flight-456", null, null, null, null, null, 0, 10, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().totalElements()).isEqualTo(1);
    }
}

