package com.utm.emergency.controller;

import com.utm.emergency.api.controller.EmergencyIncidentController;
import com.utm.emergency.domain.model.EmergencySeverity;
import com.utm.emergency.domain.model.EmergencyType;
import com.utm.emergency.domain.model.IncidentStatus;
import com.utm.emergency.domain.model.ResponseAction;
import com.utm.emergency.application.DecisionEngineService;
import com.utm.emergency.application.EmergencyIncidentService;
import com.utm.emergency.api.viewmodel.incident.ConfirmIncidentVm;
import com.utm.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import com.utm.emergency.api.viewmodel.incident.IncidentPageVm;
import com.utm.emergency.api.viewmodel.incident.ResolveIncidentVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: EmergencyIncidentController")
class EmergencyIncidentControllerTest {

    @Mock
    private EmergencyIncidentService incidentService;

    @Mock
    private DecisionEngineService decisionEngine;

    @InjectMocks
    private EmergencyIncidentController incidentController;

    @Test
    @DisplayName("getIncidents returns 200 with paged incident result")
    void getIncidents_validQuery_returnsOkPage() {
        when(incidentService.searchIncidents(any(), any(), any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(new IncidentPageVm(List.of(), 0, 50, 0));

        var result = incidentController.getIncidents(null, null, null, null, null, null, 50, 0);
        assertThat(result).isNotNull();
        assertThat(result.getStatusCode().value()).isEqualTo(200);
        assertThat(result.getBody().total()).isZero();
    }

    @Test
    @DisplayName("confirmIncident delegates to decisionEngine and returns confirmed VM")
    void confirmIncident_approved_returnsExecutingVm() {
        EmergencyIncidentVm vm = new EmergencyIncidentVm(
                "inc-1", "INC-20261107-001", "drone-1", "fl-1", null, EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING,
                IncidentStatus.EXECUTING, "Battery warning", null, 0.0, 0.0, 0.0,
                ResponseAction.RTH, false, true, "pilot", ZonedDateTime.now(), null,
                null, null, true, null, null, null, null,
                null, null, null, List.of(), ZonedDateTime.now(), null, null);

        when(decisionEngine.confirmAction(eq("inc-1"), eq(true), any())).thenReturn(vm);

        var res = incidentController.confirmIncident("inc-1", new ConfirmIncidentVm(true), null);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody().id()).isEqualTo("inc-1");
        assertThat(res.getBody().status()).isEqualTo(IncidentStatus.EXECUTING);
    }

    @Test
    @DisplayName("resolveIncident delegates to incidentService and returns resolved VM")
    void resolveIncident_withNotes_returnsResolvedVm() {
        EmergencyIncidentVm vm = new EmergencyIncidentVm(
                "inc-1", "INC-20261107-001", "drone-1", "fl-1", null, EmergencyType.BATTERY_LOW, EmergencySeverity.WARNING,
                IncidentStatus.RESOLVED, "Battery warning", null, 0.0, 0.0, 0.0,
                ResponseAction.RTH, false, true, "pilot", ZonedDateTime.now(), null,
                null, null, true, null, ZonedDateTime.now(), "operator", "Landed safely",
                null, null, null, List.of(), ZonedDateTime.now(), null, null);

        when(incidentService.resolveIncident("inc-1", "operator", "Landed safely")).thenReturn(vm);

        var res = incidentController.resolveIncident("inc-1", new ResolveIncidentVm("Landed safely"), null);
        assertThat(res.getStatusCode().value()).isEqualTo(200);
        assertThat(res.getBody().status()).isEqualTo(IncidentStatus.RESOLVED);
    }
}
