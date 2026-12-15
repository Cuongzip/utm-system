package com.utm.safety.emergency.service;

import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.application.ResponseExecutorServiceImpl;
import com.utm.safety.emergency.infrastructure.mapper.BlackboxEntryMapper;
import com.utm.safety.emergency.infrastructure.mapper.EmergencyIncidentMapper;
import com.utm.safety.emergency.infrastructure.persistence.entity.BlackboxEntry;
import com.utm.safety.emergency.infrastructure.persistence.entity.EmergencyIncident;
import com.utm.safety.emergency.domain.model.IncidentStatus;
import com.utm.safety.emergency.domain.model.ResponseAction;
import com.utm.safety.emergency.infrastructure.persistence.repository.BlackboxEntryRepository;
import com.utm.safety.emergency.infrastructure.persistence.repository.EmergencyIncidentRepository;
import com.utm.safety.emergency.infrastructure.client.AirspaceClientService;
import com.utm.safety.emergency.infrastructure.client.DroneClientService;
import com.utm.safety.emergency.infrastructure.client.FlightClientService;
import com.utm.safety.emergency.infrastructure.client.HubClientService;
import com.utm.safety.emergency.infrastructure.client.TelemetryClientService;
import com.utm.safety.emergency.api.viewmodel.client.AirspaceCheckPathResponseVm;
import com.utm.safety.emergency.api.viewmodel.client.DroneBriefVm;
import com.utm.safety.emergency.api.viewmodel.client.FlightSummaryVm;
import com.utm.safety.emergency.api.viewmodel.client.HubLocationVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: ResponseExecutorServiceImpl (Specification-Driven)")
class ResponseExecutorServiceTest {

    @Mock
    private EmergencyIncidentRepository incidentRepo;

    @Mock
    private BlackboxEntryRepository blackboxRepo;

    @Mock
    private DroneClientService droneClient;

    @Mock
    private FlightClientService flightClient;

    @Mock
    private HubClientService hubClient;

    @Mock
    private TelemetryClientService telemetryClient;

    @Mock
    private EmergencyIncidentMapper incidentMapper;

    @Mock
    private BlackboxEntryMapper blackboxMapper;

    @Mock
    private SimpMessagingTemplate messagingTemplate;

    private ResponseExecutorServiceImpl responseExecutorService;

    @BeforeEach
    void setUp() {
        responseExecutorService = EmergencyTestAssembler.assembleResponseExecutor(
                incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, null, null);
    }

    @Nested
    @DisplayName("validateAction Tests")
    class ValidateActionTests {

        @Test
        @DisplayName("validateAction returns safe for standard vertical and hover maneuvers")
        void validateAction_standardManeuvers_areAlwaysSafe() {
            EmergencyIncident incident = EmergencyIncident.builder().build();

            assertThat(responseExecutorService.validateAction(incident, ResponseAction.LAND).safe()).isTrue();
            assertThat(responseExecutorService.validateAction(incident, ResponseAction.HOVER).safe()).isTrue();
            assertThat(responseExecutorService.validateAction(incident, ResponseAction.DESCEND).safe()).isTrue();
            assertThat(responseExecutorService.validateAction(incident, ResponseAction.CLIMB).safe()).isTrue();
            assertThat(responseExecutorService.validateAction(incident, ResponseAction.ESTOP).safe()).isTrue();
        }

        @Test
        @DisplayName("validateAction for RTH fails when flightId is missing")
        void validateAction_rth_whenNoFlight_fails() {
            EmergencyIncident incident = EmergencyIncident.builder().flightId(null).build();

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(result.reason()).contains("No flight associated");
        }

        @Test
        @DisplayName("validateAction for RTH fails when departure hub coordinates are missing")
        void validateAction_rth_whenHubCoordinatesMissing_fails() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .flightId("fl-1")
                    .latitude(10.762)
                    .longitude(106.660)
                    .build();

            when(flightClient.getFlightById("fl-1")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-1", "FL-100", "dr-1", "hub-1", "hub-2", "active")));
            when(hubClient.getHubById("hub-1")).thenReturn(Optional.of(
                    new HubLocationVm("hub-1", "SGN", "Saigon Hub", null, null, "active")));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(result.reason()).contains("coordinates unavailable");
        }

        @Test
        @DisplayName("validateAction for RTH fails when battery is insufficient for return distance")
        void validateAction_rth_whenInsufficientBattery_fails() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .flightId("fl-2")
                    .latitude(37.98)
                    .longitude(23.72)
                    .detectionData(Map.of("batteryPercent", 12.0))
                    .build();

            when(flightClient.getFlightById("fl-2")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-2", "FL-200", "dr-2", "hub-ath", "hub-skg", "active")));
            when(hubClient.getHubById("hub-ath")).thenReturn(Optional.of(
                    new HubLocationVm("hub-ath", "ATH", "Athens Hub", 40.64, 22.94, "active")));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(result.reason()).contains("Insufficient battery for RTH");
        }

        @Test
        @DisplayName("validateAction for RTH reads batteryPercentage key and rejects low battery")
        void validateAction_rth_whenBatteryPercentageKeyIsLow_fails() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .flightId("fl-2b")
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .detectionData(Map.of("batteryPercentage", 5.0))
                    .build();

            when(flightClient.getFlightById("fl-2b")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-2b", "FL-201", "dr-2b", "hub-d1", "hub-d7", "active")));
            when(hubClient.getHubById("hub-d1")).thenReturn(Optional.of(
                    new HubLocationVm("hub-d1", "HUB1", "District 1 Hub", 10.770000, 106.670000, "active")));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(result.reason()).contains("have 5%");
        }

        @Test
        @DisplayName("validateAction for RTH succeeds when battery is sufficient for return distance")
        void validateAction_rth_whenBatterySufficient_succeeds() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .flightId("fl-3")
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .detectionData(Map.of("batteryPercent", 85.0))
                    .build();

            when(flightClient.getFlightById("fl-3")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-3", "FL-300", "dr-3", "hub-d1", "hub-d7", "active")));
            when(hubClient.getHubById("hub-d1")).thenReturn(Optional.of(
                    new HubLocationVm("hub-d1", "HUB1", "District 1 Hub", 10.770000, 106.670000, "active")));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isTrue();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.RTH);
        }

        @Test
        @DisplayName("validateAction for DIVERT succeeds when active hub is reachable with battery")
        void validateAction_divert_whenHubReachable_succeeds() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .detectionData(Map.of("batteryPercent", 50.0))
                    .build();

            when(hubClient.getActiveHubs()).thenReturn(List.of(
                    new HubLocationVm("hub-safe", "SAFE", "Safe Hub", 10.765000, 106.662000, "active")));

            var result = responseExecutorService.validateAction(incident, ResponseAction.DIVERT);

            assertThat(result.safe()).isTrue();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.DIVERT);
        }

        @Test
        @DisplayName("validateAction for DIVERT fails when no active safe zones are available")
        void validateAction_divert_whenNoActiveHubs_fails() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .build();

            when(hubClient.getActiveHubs()).thenReturn(Collections.emptyList());

            var result = responseExecutorService.validateAction(incident, ResponseAction.DIVERT);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(result.reason()).contains("No active safe zones");
        }

        @Test
        @DisplayName("validateAction for RTH hydrates missing incident coordinates from latest drone telemetry")
        void validateAction_rth_whenCoordinatesMissing_hydratesFromLatestTelemetry() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .droneId("dr-c2-lost")
                    .flightId("fl-c2-lost")
                    .latitude(null)
                    .longitude(null)
                    .detectionData(Map.of("batteryPercentage", 80.0))
                    .build();

            when(flightClient.getFlightById("fl-c2-lost")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-c2-lost", "FL-404", "dr-c2-lost", "hub-d1", "hub-d7", "active")));
            when(hubClient.getHubById("hub-d1")).thenReturn(Optional.of(
                    new HubLocationVm("hub-d1", "HUB1", "District 1 Hub", 10.770000, 106.670000, "active")));
            when(telemetryClient.getLatestByDroneId("dr-c2-lost")).thenReturn(Optional.of(
                    new TelemetryStreamVm("dr-c2-lost", "fl-c2-lost", 10.765000, 106.665000, 60.0, 0.0, 90.0, 80.0,
                            ZonedDateTime.now(ZoneOffset.UTC))));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isTrue();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.RTH);
            assertThat(incident.getLatitude()).isEqualTo(10.765000);
            assertThat(incident.getLongitude()).isEqualTo(106.665000);
        }
    }

    @Nested
    @DisplayName("executeResponse Tests")
    class ExecuteResponseTests {

        @Test
        @DisplayName("executeResponse executes primary action when safe and records emergency blackbox with live telemetry")
        void executeResponse_whenPrimarySafe_executesAndRecordsBlackbox() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-exec-1")
                    .droneId("drone-100")
                    .flightId("flight-100")
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            TelemetryStreamVm liveTelemetry = new TelemetryStreamVm(
                    "drone-100", "flight-100", 10.77, 106.70, 82.0, 12.5, 180.0, 14.2, ZonedDateTime.now(ZoneOffset.UTC));
            when(telemetryClient.getLatestByDroneId("drone-100")).thenReturn(Optional.of(liveTelemetry));
            when(droneClient.sendEmergencyCommand("drone-100", "LAND", "flight-100", "inc-exec-1"))
                    .thenReturn(true);
            BlackboxEntry entry = new BlackboxEntry();
            entry.setId("bb-exec-1");
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.LAND, liveTelemetry)).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);
            EmergencyIncidentVm vm = org.mockito.Mockito.mock(EmergencyIncidentVm.class);
            when(incidentMapper.toVm(incident)).thenReturn(vm);

            responseExecutorService.executeResponse(incident, ResponseAction.LAND, ResponseAction.HOVER);

            assertThat(incident.getStatus()).isEqualTo(IncidentStatus.EXECUTING);
            assertThat(incident.getResponseAction()).isEqualTo(ResponseAction.LAND);
            assertThat(incident.getActionSuccess()).isTrue();

            verify(droneClient).sendEmergencyCommand("drone-100", "LAND", "flight-100", "inc-exec-1");
            verify(blackboxMapper).toEmergencyEntity(incident, ResponseAction.LAND, liveTelemetry);
            verify(blackboxRepo).save(entry);
            verify(incidentRepo, times(2)).save(incident);
            verify(messagingTemplate, times(2)).convertAndSend(eq("/topic/emergency/incidents"), eq(vm));
        }

        @Test
        @DisplayName("executeResponse falls back to fallbackAction when primary action is unsafe")
        void executeResponse_whenPrimaryUnsafe_fallsBackToFallbackAction() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-exec-2")
                    .droneId("drone-200")
                    .flightId(null)
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(telemetryClient.getLatestByDroneId("drone-200")).thenReturn(Optional.empty());
            when(droneClient.sendEmergencyCommand("drone-200", "HOVER", null, "inc-exec-2"))
                    .thenReturn(true);
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.HOVER)).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);

            responseExecutorService.executeResponse(incident, ResponseAction.RTH, ResponseAction.HOVER);

            assertThat(incident.getResponseAction()).isEqualTo(ResponseAction.HOVER);
            assertThat(incident.getActionSuccess()).isTrue();

            verify(droneClient).sendEmergencyCommand("drone-200", "HOVER", null, "inc-exec-2");
        }

        @Test
        @DisplayName("executeResponse records action error when droneClient dispatch fails")
        void executeResponse_whenDispatchFails_recordsError() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-exec-3")
                    .droneId("drone-300")
                    .flightId("flight-300")
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(telemetryClient.getLatestByDroneId("drone-300")).thenReturn(Optional.empty());
            when(droneClient.sendEmergencyCommand("drone-300", "LAND", "flight-300", "inc-exec-3"))
                    .thenReturn(false);
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.LAND)).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);

            responseExecutorService.executeResponse(incident, ResponseAction.LAND, null);

            assertThat(incident.getActionSuccess()).isFalse();
            assertThat(incident.getActionError()).contains("Failed to dispatch failsafe command");

            verify(incidentRepo, times(2)).save(incident);
        }

        @Test
        @DisplayName("executeResponse skips drone command dispatch when resolved action is NONE")
        void executeResponse_whenActionIsNone_skipsDroneCommandDispatch() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-exec-none")
                    .droneId("drone-400")
                    .flightId("flight-400")
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(telemetryClient.getLatestByDroneId("drone-400")).thenReturn(Optional.empty());
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.NONE)).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);

            responseExecutorService.executeResponse(incident, ResponseAction.NONE, null);

            assertThat(incident.getResponseAction()).isEqualTo(ResponseAction.NONE);
            assertThat(incident.getActionSuccess()).isTrue();
            verify(droneClient, never()).sendEmergencyCommand(any(), any(), any(), any());
        }

        @Test
        @DisplayName("executeResponse backfills [-5m, +2m] telemetry series into blackbox without duplicates")
        void executeResponse_backfillsTelemetrySeriesWindowWithoutDuplicates() {
            ZonedDateTime detectedAt = ZonedDateTime.now(ZoneOffset.UTC);
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-exec-bf")
                    .droneId("drone-bf")
                    .flightId("flight-bf")
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(detectedAt)
                    .build();

            TelemetryStreamVm s1 = new TelemetryStreamVm(
                    "drone-bf", "flight-bf", 10.760, 106.680, 100.0, 14.0, 90.0, 28.0, detectedAt.minusMinutes(4));
            TelemetryStreamVm s2 = new TelemetryStreamVm(
                    "drone-bf", "flight-bf", 10.765, 106.685, 100.0, 13.5, 90.0, 19.0, detectedAt.minusMinutes(1));
            TelemetryStreamVm s2Dup = new TelemetryStreamVm(
                    "drone-bf", "flight-bf", 10.765, 106.685, 100.0, 13.5, 90.0, 19.0, detectedAt.minusMinutes(1).plusNanos(20_000_000));
            TelemetryStreamVm s3 = new TelemetryStreamVm(
                    "drone-bf", "flight-bf", 10.770, 106.690, 96.0, 8.0, 90.0, 14.0, detectedAt);

            when(telemetryClient.getFlightHistory(
                    eq("flight-bf"),
                    eq(detectedAt.minusMinutes(5)),
                    eq(detectedAt.plusMinutes(2))))
                    .thenReturn(List.of(s3, s2Dup, s1, s2));
            when(telemetryClient.getLatestByDroneId("drone-bf")).thenReturn(Optional.of(s3));
            when(blackboxRepo.findByIncidentIdOrderByTimestampAsc("inc-exec-bf")).thenReturn(List.of());
            when(droneClient.sendEmergencyCommand("drone-bf", "LAND", "flight-bf", "inc-exec-bf")).thenReturn(true);
            when(blackboxMapper.toBackfillEntity(eq(incident), any(TelemetryStreamVm.class), any()))
                    .thenCallRealMethod();
            when(blackboxMapper.blankToNull(any())).thenCallRealMethod();
            when(blackboxRepo.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            responseExecutorService.executeResponse(incident, ResponseAction.LAND, ResponseAction.HOVER);

            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<List<BlackboxEntry>> batchCaptor =
                    org.mockito.ArgumentCaptor.forClass(List.class);
            verify(blackboxRepo).saveAll(batchCaptor.capture());
            List<BlackboxEntry> savedEntries = batchCaptor.getValue();
            assertThat(savedEntries).hasSize(3);
            assertThat(savedEntries.get(0).getTimestamp()).isEqualTo(s1.timestamp());
            assertThat(savedEntries.get(1).getTimestamp()).isEqualTo(s2.timestamp());
            assertThat(savedEntries.get(2).getTimestamp()).isEqualTo(s3.timestamp());
            assertThat(savedEntries.get(2).getCommandExecuted()).isEqualTo("LAND");
        }

        @Test
        @DisplayName("recordDelegatedConflictAudit records ACAS action and blackbox without sending duplicate drone command")
        void recordDelegatedConflictAudit_recordsTimelineAndBlackboxWithoutDroneDispatch() {
            ZonedDateTime detectedAt = ZonedDateTime.now(ZoneOffset.UTC);
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-delegated-audit")
                    .droneId("drone-acas")
                    .flightId("flight-acas")
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(detectedAt)
                    .build();

            TelemetryStreamVm latest = new TelemetryStreamVm(
                    "drone-acas", "flight-acas", 10.770, 106.700, 118.0, 15.0, 45.0, 82.0, detectedAt);
            BlackboxEntry bbEntry = new BlackboxEntry();
            bbEntry.setId("bb-1");

            when(telemetryClient.getFlightHistory(any(), any(), any())).thenReturn(Collections.emptyList());
            when(telemetryClient.getLatestByDroneId("drone-acas")).thenReturn(Optional.of(latest));
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.CLIMB, latest)).thenReturn(bbEntry);
            when(blackboxRepo.save(bbEntry)).thenReturn(bbEntry);
            when(incidentRepo.save(incident)).thenReturn(incident);

            responseExecutorService.recordDelegatedConflictAudit(incident, ResponseAction.CLIMB);

            assertThat(incident.getStatus()).isEqualTo(IncidentStatus.EXECUTING);
            assertThat(incident.getResponseAction()).isEqualTo(ResponseAction.CLIMB);
            assertThat(incident.getActionSuccess()).isTrue();
            verify(incidentRepo).save(incident);
            verify(blackboxRepo).save(bbEntry);
            verify(droneClient, never()).sendEmergencyCommand(any(), any(), any(), any());
            verify(droneClient, never()).sendEmergencyCommand(any(), any(), any(), any(), any());
        }

        @Test
        @DisplayName("executeResponse forces LAND instead of downgrading to HOVER when battery is insufficient for RTH")
        void executeResponse_whenInsufficientBatteryForRth_forcesLandInsteadOfHoverFallback() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-lowbat-rth")
                    .droneId("drone-205")
                    .flightId("fl-2")
                    .latitude(37.98)
                    .longitude(23.72)
                    .status(IncidentStatus.ACTIVE)
                    .detectionData(Map.of("batteryPercent", 12.0))
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(flightClient.getFlightById("fl-2")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-2", "FL-200", "drone-205", "hub-ath", "hub-skg", "active")));
            when(hubClient.getHubById("hub-ath")).thenReturn(Optional.of(
                    new HubLocationVm("hub-ath", "ATH", "Athens Hub", 40.64, 22.94, "active")));
            when(telemetryClient.getLatestByDroneId("drone-205")).thenReturn(Optional.empty());
            when(droneClient.sendEmergencyCommand("drone-205", "LAND", "fl-2", "inc-lowbat-rth"))
                    .thenReturn(true);
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.LAND)).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);

            responseExecutorService.executeResponse(incident, ResponseAction.RTH, ResponseAction.HOVER);

            assertThat(incident.getResponseAction()).isEqualTo(ResponseAction.LAND);
            verify(droneClient).sendEmergencyCommand("drone-205", "LAND", "fl-2", "inc-lowbat-rth");
            verify(droneClient, never()).sendEmergencyCommand("drone-205", "HOVER", "fl-2", "inc-lowbat-rth");
        }

        @Test
        @DisplayName("validateAction queries telemetryClient battery when detectionData omits battery")
        void validateAction_whenDetectionDataMissingBattery_fetchesFromTelemetryClient() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-tel-bat")
                    .droneId("drone-tel-1")
                    .flightId("fl-tel")
                    .latitude(37.98)
                    .longitude(23.72)
                    .detectionData(Map.of("signalStrength", 10.0))
                    .build();

            when(telemetryClient.getLatestByDroneId("drone-tel-1")).thenReturn(Optional.of(
                    new TelemetryStreamVm("drone-tel-1", "fl-tel", 37.98, 23.72, 80.0, 12.0, 0.0, 12.0, ZonedDateTime.now(ZoneOffset.UTC))));
            when(flightClient.getFlightById("fl-tel")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-tel", "FL-TEL", "drone-tel-1", "hub-ath", "hub-skg", "active")));
            when(hubClient.getHubById("hub-ath")).thenReturn(Optional.of(
                    new HubLocationVm("hub-ath", "ATH", "Athens Hub", 40.64, 22.94, "active")));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(result.reason()).contains("Insufficient battery for RTH");
        }

        @Test
        @DisplayName("executeResponse clamps DESCEND at low altitude and CLIMB above 120m without inverting direction")
        void executeResponse_descendLowAltitudeAndClimbHighAltitude_neverInvertsVerticalDirection() {
            EmergencyIncident lowAltIncident = EmergencyIncident.builder()
                    .id("inc-low-alt")
                    .droneId("drone-alt-1")
                    .flightId("fl-alt-1")
                    .altitude(10.0)
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();
            EmergencyIncident highAltIncident = EmergencyIncident.builder()
                    .id("inc-high-alt")
                    .droneId("drone-alt-2")
                    .flightId("fl-alt-2")
                    .altitude(130.0)
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            when(telemetryClient.getLatestByDroneId("drone-alt-1")).thenReturn(Optional.empty());
            when(telemetryClient.getLatestByDroneId("drone-alt-2")).thenReturn(Optional.empty());
            when(droneClient.sendEmergencyCommand(any(), any(), any(), any(), any())).thenReturn(true);
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(any(), any())).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);

            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<Map<String, Object>> lowParamsCaptor =
                    org.mockito.ArgumentCaptor.forClass(Map.class);
            responseExecutorService.executeResponse(lowAltIncident, ResponseAction.DESCEND, ResponseAction.LAND);
            verify(droneClient).sendEmergencyCommand(
                    eq("drone-alt-1"), eq("DESCEND"), eq("fl-alt-1"), eq("inc-low-alt"), lowParamsCaptor.capture());
            double descendTarget = ((Number) lowParamsCaptor.getValue().get("targetAltitude")).doubleValue();
            assertThat(descendTarget).isLessThanOrEqualTo(10.0);

            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<Map<String, Object>> highParamsCaptor =
                    org.mockito.ArgumentCaptor.forClass(Map.class);
            responseExecutorService.executeResponse(highAltIncident, ResponseAction.CLIMB, ResponseAction.LAND);
            verify(droneClient).sendEmergencyCommand(
                    eq("drone-alt-2"), eq("CLIMB"), eq("fl-alt-2"), eq("inc-high-alt"), highParamsCaptor.capture());
            double climbTarget = ((Number) highParamsCaptor.getValue().get("targetAltitude")).doubleValue();
            assertThat(climbTarget).isGreaterThanOrEqualTo(130.0);
        }

        @Test
        @DisplayName("executeResponse DIVERT hydrates missing altitude from telemetry altitudeAgl rather than MSL altitude")
        void executeResponse_divert_hydratesIncidentAltitudeFromAgl() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-divert-agl")
                    .droneId("drone-px4-1")
                    .flightId("fl-px4-1")
                    .status(IncidentStatus.ACTIVE)
                    .detectionData(Map.of("batteryPercentage", 90.0))
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            TelemetryStreamVm liveTelemetry = new TelemetryStreamVm(
                    "drone-px4-1", "fl-px4-1", 10.7769, 106.7009, 72.5, 15.0, 90.0, 90.0,
                    ZonedDateTime.now(ZoneOffset.UTC), 98.0, 0.8, 12, 0.0, "AUTO_MISSION", 60.0);
            when(telemetryClient.getLatestByDroneId("drone-px4-1")).thenReturn(Optional.of(liveTelemetry));
            when(hubClient.getActiveHubs()).thenReturn(List.of(
                    new HubLocationVm("hub-d1", "HUB1", "District 1 Hub", 10.7769, 106.7009, "active")));
            when(droneClient.sendEmergencyCommand(any(), any(), any(), any(), any())).thenReturn(true);
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.DIVERT, liveTelemetry)).thenReturn(entry);
            when(blackboxRepo.save(entry)).thenReturn(entry);

            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<Map<String, Object>> paramsCaptor =
                    org.mockito.ArgumentCaptor.forClass(Map.class);

            responseExecutorService.executeResponse(incident, ResponseAction.DIVERT, ResponseAction.LAND);

            verify(droneClient).sendEmergencyCommand(
                    eq("drone-px4-1"), eq("DIVERT"), eq("fl-px4-1"), eq("inc-divert-agl"), paramsCaptor.capture());
            assertThat(incident.getAltitude()).isEqualTo(60.0);
            assertThat(((Number) paramsCaptor.getValue().get("altitude")).doubleValue()).isEqualTo(60.0);
        }
    }

    @Nested
    @DisplayName("Wave 5 Physics Energy, Capacity & Airspace Diversion Tests")
    class Wave5PhysicsAndAirspaceTests {

        @Test
        @DisplayName("validateAction RTH uses physics model and DroneBriefVm wind drag factor")
        void validateAction_rth_usesDronePhysicsAndWind() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-phys-1")
                    .droneId("dr-phys-1")
                    .flightId("fl-phys-1")
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .altitude(100.0)
                    .detectionData(Map.of("batteryPercentage", 18.0, "windSpeedMs", 12.0))
                    .build();

            when(flightClient.getFlightById("fl-phys-1")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-phys-1", "FL-PHYS", "dr-phys-1", "hub-orig", "hub-dest", "active",
                            "RETURN_TO_HOME", "SUBURBAN_UNDER_500", 100.0, "SAIL_II", "SPECIFIC", 100.0, "DELIVERY")));
            when(hubClient.getHubById("hub-orig")).thenReturn(Optional.of(
                    new HubLocationVm("hub-orig", "ORIG", "Origin Hub", 10.8050, 106.660172, "active")));
            when(droneClient.getDroneById("dr-phys-1")).thenReturn(Optional.of(
                    new DroneBriefVm("dr-phys-1", 400.0, 90.0, 500.0, 400.0, 10.0, 10.0, 2.0, 18.0)));

            var result = responseExecutorService.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.LAND);
            assertThat(incident.getGroundRiskBufferM()).isEqualTo(100.0);
            assertThat(incident.getDiversionEnergyMarginPct()).isLessThan(0.0);
        }

        @Test
        @DisplayName("validateAction DIVERT skips full and airspace-blocked hubs and selects clear hub")
        void validateAction_divert_filtersCapacityAndAirspacePath() {
            AirspaceClientService airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            ResponseExecutorServiceImpl executorWithAirspace = EmergencyTestAssembler.assembleResponseExecutor(
                    incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                    telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, airspaceClient, null);

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-divert-w5")
                    .droneId("dr-w5")
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .altitude(80.0)
                    .detectionData(Map.of("batteryPercentage", 75.0))
                    .build();

            HubLocationVm fullNearest = new HubLocationVm("hub-full", "FULL", "Full Hub", 10.7630, 106.6610, "active", null, 5, 5);
            HubLocationVm blockedMid = new HubLocationVm("hub-nfz", "NFZ", "NFZ Hub", 10.7680, 106.6650, "active", null, 8, 2);
            HubLocationVm clearSafe = new HubLocationVm("hub-clear", "CLR", "Clear Hub", 10.7750, 106.6700, "active", null, 8, 3);

            when(hubClient.getActiveHubs()).thenReturn(List.of(fullNearest, blockedMid, clearSafe));
            when(airspaceClient.checkPath(any()))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(false, List.of("NFZ-1"))))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(true, List.of())));

            var result = executorWithAirspace.validateAction(incident, ResponseAction.DIVERT);

            assertThat(result.safe()).isTrue();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.DIVERT);
            assertThat(incident.getDiversionHubId()).isEqualTo("hub-clear");
            assertThat(incident.getDiversionAirspaceVerified()).isTrue();
            assertThat(incident.getDiversionEnergyMarginPct()).isGreaterThan(0.0);
        }

        @Test
        @DisplayName("validateAction RTH flags airspace violation on return path and recommends DIVERT")
        void validateAction_rth_airspaceViolationRecommendsDivert() {
            AirspaceClientService airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            ResponseExecutorServiceImpl executorWithAirspace = EmergencyTestAssembler.assembleResponseExecutor(
                    incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                    telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, airspaceClient, null);

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-rth-nfz")
                    .droneId("dr-nfz")
                    .flightId("fl-nfz")
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .altitude(80.0)
                    .detectionData(Map.of("batteryPercentage", 75.0))
                    .build();

            when(flightClient.getFlightById("fl-nfz")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-nfz", "FL-NFZ", "dr-nfz", "hub-orig", "hub-dest", "active")));
            when(hubClient.getHubById("hub-orig")).thenReturn(Optional.of(
                    new HubLocationVm("hub-orig", "ORIG", "Origin Hub", 10.7700, 106.6650, "active")));
            when(airspaceClient.checkPath(any()))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(false, List.of("PROHIBITED-1"))));

            var result = executorWithAirspace.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isFalse();
            assertThat(result.recommendedAction()).isEqualTo(ResponseAction.DIVERT);
            assertThat(result.reason()).contains("airspace");
        }

        @Test
        @DisplayName("executeResponse falls back from RTH to DIVERT when fallbackAction is DIVERT and battery insufficient for RTH")
        void executeResponse_rthInsufficientBattery_fallsBackToSafeDivert() {
            AirspaceClientService airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            ResponseExecutorServiceImpl executorWithAirspace = EmergencyTestAssembler.assembleResponseExecutor(
                    incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                    telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, airspaceClient, null);

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-rth-divert")
                    .droneId("dr-rth-d")
                    .flightId("fl-rth-d")
                    .latitude(10.7769)
                    .longitude(106.7009)
                    .altitude(60.0)
                    .detectionData(Map.of("batteryPercentage", 24.0))
                    .build();

            when(flightClient.getFlightById("fl-rth-d")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-rth-d", "FL-RTHD", "dr-rth-d", "hub-far", "hub-dest", "active")));
            HubLocationVm farOrig = new HubLocationVm("hub-far", "FAR", "Far Origin", 10.8900, 106.7009, "active");
            HubLocationVm nearAlt = new HubLocationVm("hub-near", "NEAR", "Near Alt Hub", 10.7780, 106.7020, "active",
                    null, 6, 1, true, false);
            when(hubClient.getHubById("hub-far")).thenReturn(Optional.of(farOrig));
            when(hubClient.getActiveHubs()).thenReturn(List.of(farOrig, nearAlt));
            when(airspaceClient.checkPath(any()))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(true, List.of())));
            when(droneClient.sendEmergencyCommand(eq("dr-rth-d"), eq("DIVERT"), eq("fl-rth-d"), eq("inc-rth-divert"), any()))
                    .thenReturn(true);
            BlackboxEntry entry = new BlackboxEntry();
            when(blackboxMapper.toEmergencyEntity(incident, ResponseAction.DIVERT)).thenReturn(entry);

            executorWithAirspace.executeResponse(incident, ResponseAction.RTH, ResponseAction.DIVERT);

            verify(droneClient).sendEmergencyCommand(eq("dr-rth-d"), eq("DIVERT"), eq("fl-rth-d"), eq("inc-rth-divert"), any());
            verify(blackboxRepo).save(entry);
        }

        @Test
        @DisplayName("validateAction DIVERT prefers EMI-free and geometry-compliant hub over closer hazard hub")
        void validateAction_divert_prefersEmiFreeGeometryCompliantHub() {
            AirspaceClientService airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            ResponseExecutorServiceImpl executorWithAirspace = EmergencyTestAssembler.assembleResponseExecutor(
                    incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                    telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, airspaceClient, null);

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-div-emi")
                    .droneId("dr-emi")
                    .latitude(10.762622)
                    .longitude(106.660172)
                    .altitude(80.0)
                    .detectionData(Map.of("batteryPercentage", 75.0))
                    .build();

            HubLocationVm closeHazardHub = new HubLocationVm("hub-emi", "EMI", "EMI Hub", 10.7630, 106.6610, "active",
                    null, 5, 1, false, true);
            HubLocationVm cleanSafeHub = new HubLocationVm("hub-clean", "CLN", "Clean Compliant Hub", 10.7680, 106.6650, "active",
                    null, 6, 1, true, false);
            when(hubClient.getActiveHubs()).thenReturn(List.of(closeHazardHub, cleanSafeHub));
            when(airspaceClient.checkPath(any()))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(true, List.of())));

            var result = executorWithAirspace.validateAction(incident, ResponseAction.DIVERT);

            assertThat(result.safe()).isTrue();
            assertThat(incident.getDiversionHubId()).isEqualTo("hub-clean");
        }

        @Test
        @DisplayName("validateAction RTH prioritizes SORA backtrack corridor along plannedRoute and attaches touchdown waypoints")
        void validateAction_rthWithPlannedRoute_prioritizesBacktrackCorridor() {
            AirspaceClientService airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            ResponseExecutorServiceImpl executorWithAirspace = EmergencyTestAssembler.assembleResponseExecutor(
                    incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                    telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, airspaceClient, null);

            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-rth-sora-bt")
                    .droneId("dr-bt")
                    .flightId("fl-bt")
                    .latitude(10.7760)
                    .longitude(106.7120)
                    .altitude(120.0)
                    .detectionData(Map.of("batteryPercentage", 85.0))
                    .build();

            var plannedRoute = new com.utm.safety.emergency.api.viewmodel.client.GeoJsonLineStringClientVm(
                    "LineString",
                    List.of(
                            List.of(106.7000, 10.7700, 0.0),
                            List.of(106.7000, 10.7700, 20.0),
                            List.of(106.7030, 10.7700, 120.0),
                            List.of(106.7120, 10.7700, 120.0),
                            List.of(106.7120, 10.7820, 0.0)));
            when(flightClient.getFlightById("fl-bt")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-bt", "FL-BT", "dr-bt", "hub-dep", "hub-arr", "active",
                            "RETURN_TO_HOME", "SUBURBAN_UNDER_500", 120.0, "SAIL_II", "SPECIFIC", 120.0, "DELIVERY", plannedRoute)));
            when(hubClient.getHubById("hub-dep")).thenReturn(Optional.of(
                    new HubLocationVm("hub-dep", "DEP", "Departure Hub", 10.7700, 106.7000, "active")));
            when(airspaceClient.checkPath(any()))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(true, List.of())));

            var result = executorWithAirspace.validateAction(incident, ResponseAction.RTH);

            assertThat(result.safe()).isTrue();
            assertThat(result.reason()).contains("backtrack");
            assertThat(incident.getDetectionData().get("rthMode")).isEqualTo("BACKTRACK");
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> wps = (List<Map<String, Object>>) incident.getDetectionData().get("backtrackWaypoints");
            assertThat(wps).hasSize(5);
            assertThat(((Number) wps.get(1).get("lat")).doubleValue()).isEqualTo(10.7700);
            assertThat(((Number) wps.get(1).get("lon")).doubleValue()).isEqualTo(106.7120);
            assertThat(((Number) wps.getLast().get("alt")).doubleValue()).isEqualTo(0.0);
        }

        @Test
        @DisplayName("executeResponse preserves 10 Hz (100ms) blackbox telemetry fidelity while deduping sub-50ms duplicates")
        void executeResponse_preserves10HzBlackboxSamples() {
            ZonedDateTime detectedAt = ZonedDateTime.now(ZoneOffset.UTC);
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-10hz")
                    .droneId("drone-10hz")
                    .flightId("flight-10hz")
                    .status(IncidentStatus.ACTIVE)
                    .detectedAt(detectedAt)
                    .build();

            TelemetryStreamVm f0 = new TelemetryStreamVm("drone-10hz", "flight-10hz", 10.770, 106.690, 80.0, 12.0, 90.0, 30.0, detectedAt.minusNanos(400_000_000));
            TelemetryStreamVm f1 = new TelemetryStreamVm("drone-10hz", "flight-10hz", 10.770, 106.691, 80.0, 12.0, 90.0, 29.9, detectedAt.minusNanos(300_000_000));
            TelemetryStreamVm f1Dup = new TelemetryStreamVm("drone-10hz", "flight-10hz", 10.770, 106.691, 80.0, 12.0, 90.0, 29.9, detectedAt.minusNanos(280_000_000));
            TelemetryStreamVm f2 = new TelemetryStreamVm("drone-10hz", "flight-10hz", 10.770, 106.692, 80.0, 12.0, 90.0, 29.8, detectedAt.minusNanos(200_000_000));
            TelemetryStreamVm f3 = new TelemetryStreamVm("drone-10hz", "flight-10hz", 10.770, 106.693, 80.0, 12.0, 90.0, 29.7, detectedAt.minusNanos(100_000_000));
            TelemetryStreamVm f4 = new TelemetryStreamVm("drone-10hz", "flight-10hz", 10.770, 106.694, 80.0, 12.0, 90.0, 29.6, detectedAt);

            when(telemetryClient.getFlightHistory(eq("flight-10hz"), any(), any()))
                    .thenReturn(List.of(f0, f1, f1Dup, f2, f3, f4));
            when(telemetryClient.getLatestByDroneId("drone-10hz")).thenReturn(Optional.of(f4));
            when(blackboxRepo.findByIncidentIdOrderByTimestampAsc("inc-10hz")).thenReturn(List.of());
            when(droneClient.sendEmergencyCommand("drone-10hz", "LAND", "flight-10hz", "inc-10hz")).thenReturn(true);
            when(blackboxMapper.toBackfillEntity(eq(incident), any(TelemetryStreamVm.class), any())).thenCallRealMethod();
            when(blackboxMapper.blankToNull(any())).thenCallRealMethod();
            when(blackboxRepo.saveAll(any())).thenAnswer(inv -> inv.getArgument(0));

            responseExecutorService.executeResponse(incident, ResponseAction.LAND, null);

            @SuppressWarnings("unchecked")
            org.mockito.ArgumentCaptor<List<BlackboxEntry>> captor = org.mockito.ArgumentCaptor.forClass(List.class);
            verify(blackboxRepo).saveAll(captor.capture());
            assertThat(captor.getValue()).hasSize(5);
            assertThat(captor.getValue().getLast().getCommandExecuted()).isEqualTo("LAND");
        }

        @Test
        @DisplayName("validateAction RTH wind-triangle distinguishes headwind vs tailwind and fails fast before airspace check")
        void validateAction_rthWindTriangle_headwindFailsFastWhileTailwindSucceeds() {
            AirspaceClientService airspaceClient = org.mockito.Mockito.mock(AirspaceClientService.class);
            ResponseExecutorServiceImpl executorWithAirspace = EmergencyTestAssembler.assembleResponseExecutor(
                    incidentRepo, blackboxRepo, droneClient, flightClient, hubClient,
                    telemetryClient, incidentMapper, blackboxMapper, messagingTemplate, null, airspaceClient, null);

            // Origin hub is due North (bearing ~0 deg) ~5.5 km from drone.
            when(flightClient.getFlightById("fl-wind")).thenReturn(Optional.of(
                    new FlightSummaryVm("fl-wind", "FL-WIND", "dr-wind", "hub-north", "hub-south", "active")));
            when(hubClient.getHubById("hub-north")).thenReturn(Optional.of(
                    new HubLocationVm("hub-north", "NTH", "North Hub", 10.8200, 106.7000, "active")));
            when(droneClient.getDroneById("dr-wind")).thenReturn(Optional.of(
                    new DroneBriefVm("dr-wind", 400.0, 95.0, 400.0, 320.0, 12.0, 12.0, 2.0, 20.0)));

            EmergencyIncident headwindInc = EmergencyIncident.builder()
                    .id("inc-headwind").droneId("dr-wind").flightId("fl-wind")
                    .latitude(10.7700).longitude(106.7000).altitude(60.0)
                    .detectionData(Map.of("batteryPercentage", 24.0, "windSpeedMs", 8.0, "windDirectionDeg", 0.0))
                    .build();
            var headwindRes = executorWithAirspace.validateAction(headwindInc, ResponseAction.RTH);

            assertThat(headwindRes.safe()).isFalse();
            assertThat(headwindRes.recommendedAction()).isEqualTo(ResponseAction.LAND);
            verify(airspaceClient, never()).checkPath(any());

            when(airspaceClient.checkPath(any()))
                    .thenReturn(Optional.of(new AirspaceCheckPathResponseVm(true, List.of())));
            EmergencyIncident tailwindInc = EmergencyIncident.builder()
                    .id("inc-tailwind").droneId("dr-wind").flightId("fl-wind")
                    .latitude(10.7700).longitude(106.7000).altitude(60.0)
                    .detectionData(Map.of("batteryPercentage", 24.0, "windSpeedMs", 8.0, "windDirectionDeg", 180.0))
                    .build();
            var tailwindRes = executorWithAirspace.validateAction(tailwindInc, ResponseAction.RTH);

            assertThat(tailwindRes.safe()).isTrue();
            assertThat(tailwindInc.getDiversionEnergyMarginPct()).isGreaterThan(headwindInc.getDiversionEnergyMarginPct());
        }

        @Test
        @DisplayName("executeResponse syncs JPA optimistic-lock @Version across detached saves to prevent StaleObjectStateException")
        void executeResponse_syncsOptimisticLockVersionAcrossBothSaves() {
            EmergencyIncident incident = EmergencyIncident.builder()
                    .id("inc-ver")
                    .droneId("drone-ver")
                    .flightId("flight-ver")
                    .status(IncidentStatus.ACTIVE)
                    .version(0L)
                    .detectedAt(ZonedDateTime.now(ZoneOffset.UTC))
                    .build();

            java.util.List<Long> observedVersions = new java.util.ArrayList<>();
            when(incidentRepo.save(any(EmergencyIncident.class))).thenAnswer(inv -> {
                EmergencyIncident arg = inv.getArgument(0);
                observedVersions.add(arg.getVersion());
                long nextVer = (arg.getVersion() != null ? arg.getVersion() : 0L) + 1L;
                return EmergencyIncident.builder()
                        .id(arg.getId())
                        .droneId(arg.getDroneId())
                        .flightId(arg.getFlightId())
                        .status(arg.getStatus())
                        .version(nextVer)
                        .build();
            });
            when(droneClient.sendEmergencyCommand("drone-ver", "LAND", "flight-ver", "inc-ver")).thenReturn(true);

            responseExecutorService.executeResponse(incident, ResponseAction.LAND, null);

            assertThat(observedVersions).containsExactly(0L, 1L);
            assertThat(incident.getVersion()).isEqualTo(2L);
        }
    }
}
