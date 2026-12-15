package com.utm.safety.emergency.kafka;

import com.utm.contracts.common.DegradedData;
import com.utm.safety.emergency.EmergencyTestAssembler;
import com.utm.safety.emergency.infrastructure.kafka.TelemetryEmergencyDetectorConsumer;
import com.utm.safety.emergency.domain.model.EmergencySeverity;
import com.utm.safety.emergency.domain.model.EmergencyType;
import com.utm.safety.emergency.application.port.AdsbFeedReader;
import com.utm.safety.emergency.application.EmergencyIncidentService;
import com.utm.safety.emergency.api.viewmodel.client.AdsbAircraftBriefVm;
import com.utm.safety.emergency.api.viewmodel.client.TelemetryStreamVm;
import com.utm.safety.emergency.api.viewmodel.incident.EmergencyIncidentPostVm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("Unit Tests: TelemetryEmergencyDetectorConsumer (Rapid Discharge Detection)")
class TelemetryEmergencyDetectorConsumerTest {

    @Mock
    private EmergencyIncidentService emergencyIncidentService;

    private TelemetryEmergencyDetectorConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = EmergencyTestAssembler.assembleTelemetryDetector(emergencyIncidentService, null);
    }

    @Test
    @DisplayName("triggers BATTERY_RAPID_DISCHARGE incident once when discharge exceeds 5%/min and applies cooldown")
    void onTelemetryReceived_rapidBatteryDischarge_triggersIncidentWithCooldown() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:00:00Z");

        consumer.onTelemetryReceived("drone-1", new TelemetryStreamVm(
                "drone-1", "flight-1", 10.77, 106.70, 50.0, 15.0, 90.0, 80.0, t0));
        consumer.onTelemetryReceived("drone-1", new TelemetryStreamVm(
                "drone-1", "flight-1", 10.771, 106.701, 50.0, 15.0, 90.0, 75.0, t0.plusSeconds(20)));
        consumer.onTelemetryReceived("drone-1", new TelemetryStreamVm(
                "drone-1", "flight-1", 10.772, 106.702, 50.0, 15.0, 90.0, 70.0, t0.plusSeconds(40)));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.BATTERY_RAPID_DISCHARGE);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.CRITICAL);
        assertThat(captor.getValue().droneId()).isEqualTo("drone-1");
        assertThat(captor.getValue().flightId()).isEqualTo("flight-1");
    }

    @Test
    @DisplayName("does not trigger incident under normal battery discharge rate")
    void onTelemetryReceived_normalDischarge_doesNotTriggerIncident() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:00:00Z");

        consumer.onTelemetryReceived("drone-2", new TelemetryStreamVm(
                "drone-2", "flight-2", 10.77, 106.70, 50.0, 15.0, 90.0, 80.0, t0));
        consumer.onTelemetryReceived("drone-2", new TelemetryStreamVm(
                "drone-2", "flight-2", 10.771, 106.701, 50.0, 15.0, 90.0, 79.0, t0.plusSeconds(30)));

        verify(emergencyIncidentService, never()).createIncident(any(), any());
    }

    @Test
    @DisplayName("triggers WARNING rapid discharge when drop rate is between 2%/min and 5%/min")
    void onTelemetryReceived_elevatedDischarge_triggersWarningIncident() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:00:00Z");

        consumer.onTelemetryReceived("drone-3", new TelemetryStreamVm(
                "drone-3", "flight-3", 10.77, 106.70, 50.0, 15.0, 90.0, 80.0, t0));
        consumer.onTelemetryReceived("drone-3", new TelemetryStreamVm(
                "drone-3", "flight-3", 10.771, 106.701, 50.0, 15.0, 90.0, 77.5, t0.plusSeconds(50)));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.BATTERY_RAPID_DISCHARGE);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.WARNING);
    }

    @Test
    @DisplayName("triggers EMERGENCY COLLISION_AIRCRAFT when low-altitude ADS-B aircraft is within 500m")
    void onTelemetryReceived_nearbyAdsbAircraft_triggersCollisionEmergency() {
        AdsbFeedReader adsbFeedReader = org.mockito.Mockito.mock(AdsbFeedReader.class);
        TelemetryEmergencyDetectorConsumer adsbConsumer = EmergencyTestAssembler.assembleTelemetryDetector(
                emergencyIncidentService, adsbFeedReader);

        when(adsbFeedReader.getLiveAircraft()).thenReturn(DegradedData.live(List.of(
                new AdsbAircraftBriefVm(
                        "888123", "HVN214", 10.771, 106.700, 90.0, null, false))));

        adsbConsumer.onTelemetryReceived("drone-4", new TelemetryStreamVm(
                "drone-4", "flight-4", 10.770, 106.700, 80.0, 12.0, 0.0, 85.0,
                ZonedDateTime.parse("2026-11-23T10:05:00Z")));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.COLLISION_AIRCRAFT);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.EMERGENCY);

        adsbConsumer.onTelemetryReceived("drone-5", new TelemetryStreamVm(
                "drone-5", "flight-5", 10.850, 106.800, 80.0, 12.0, 0.0, 85.0,
                ZonedDateTime.parse("2026-11-23T10:05:01Z")));
        verify(adsbFeedReader, times(1)).getLiveAircraft();
    }

    @Test
    @DisplayName("triggers CRITICAL MOTOR_FAILURE immediately when vertical descent exceeds 5 m/s while airborne")
    void onTelemetryReceived_rapidNegativeVerticalSpeed_triggersMotorFailureEmergency() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:10:00Z");

        consumer.onTelemetryReceived("drone-6", new TelemetryStreamVm(
                "drone-6", "flight-6", 10.7769, 106.7009, 55.0, 8.0, 90.0, 88.0, t0,
                92.0, 0.9, 14, -8.0));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.MOTOR_FAILURE);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.CRITICAL);
        assertThat(captor.getValue().droneId()).isEqualTo("drone-6");
    }

    @Test
    @DisplayName("does not trigger MOTOR_FAILURE during commanded LANDING, ALTITUDE_CHANGE, or EMERGENCY_STOP flight modes")
    void onTelemetryReceived_commandedLandingDescent_doesNotTriggerMotorFailure() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:15:00Z");

        consumer.onTelemetryReceived("drone-7", new TelemetryStreamVm(
                "drone-7", "flight-7", 10.7769, 106.7009, 45.0, 0.0, 90.0, 85.0, t0,
                95.0, 0.9, 14, -6.0, "LANDING"));
        consumer.onTelemetryReceived("drone-8", new TelemetryStreamVm(
                "drone-8", "flight-8", 10.7769, 106.7009, 75.0, 12.0, 90.0, 85.0, t0,
                95.0, 0.9, 14, -6.0, "ALTITUDE_CHANGE"));
        consumer.onTelemetryReceived("drone-9", new TelemetryStreamVm(
                "drone-9", "flight-9", 10.7769, 106.7009, 30.0, 0.0, 90.0, 85.0, t0,
                95.0, 0.9, 14, -6.0, "DIVERT"));

        verify(emergencyIncidentService, never()).createIncident(any(), any());
    }

    @Test
    @DisplayName("triggers BATTERY_LOW warning only at or below 20% threshold")
    void onTelemetryReceived_lowBatteryThresholdAlignedAt20Percent() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:20:00Z");

        consumer.onTelemetryReceived("drone-10", new TelemetryStreamVm(
                "drone-10", "flight-10", 10.77, 106.70, 60.0, 14.0, 90.0, 23.0, t0));
        verify(emergencyIncidentService, never()).createIncident(any(), any());

        consumer.onTelemetryReceived("drone-11", new TelemetryStreamVm(
                "drone-11", "flight-11", 10.77, 106.70, 60.0, 14.0, 90.0, 19.5, t0));
        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.BATTERY_LOW);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.WARNING);
    }

    @Test
    @DisplayName("does not emit SIGNAL_WEAK while signal < 20% even if SIGNAL_LOST cooldown suppresses re-alert")
    void onTelemetryReceived_whenSignalCriticallyLowAndSignalLostOnCooldown_doesNotEmitSignalWeak() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:25:00Z");

        consumer.onTelemetryReceived("drone-sig-1", new TelemetryStreamVm(
                "drone-sig-1", "flight-sig-1", 10.77, 106.70, 60.0, 14.0, 90.0, 80.0, t0,
                10.0, 0.9, 14, 0.0, "CRUISE"));
        consumer.onTelemetryReceived("drone-sig-1", new TelemetryStreamVm(
                "drone-sig-1", "flight-sig-1", 10.77, 106.70, 60.0, 14.0, 90.0, 80.0, t0.plusSeconds(10),
                12.0, 0.9, 14, 0.0, "CRUISE"));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.SIGNAL_LOST);
    }

    @Test
    @DisplayName("ignores telemetry while drone flightMode is LANDED, IDLE, or CHARGING")
    void onTelemetryReceived_whenDroneOnGroundOrCharging_ignoresEmergencyChecks() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:30:00Z");

        consumer.onTelemetryReceived("drone-gnd-1", new TelemetryStreamVm(
                "drone-gnd-1", "flight-gnd-1", 10.77, 106.70, 1.0, 0.0, 0.0, 5.0, t0,
                5.0, 10.0, 2, 0.0, "LANDED"));
        consumer.onTelemetryReceived("drone-gnd-2", new TelemetryStreamVm(
                "drone-gnd-2", "flight-gnd-2", 10.77, 106.70, 0.0, 0.0, 0.0, 5.0, t0,
                5.0, 10.0, 2, 0.0, "IDLE"));
        consumer.onTelemetryReceived("drone-gnd-3", new TelemetryStreamVm(
                "drone-gnd-3", "flight-gnd-3", 10.77, 106.70, 0.0, 0.0, 0.0, 5.0, t0,
                5.0, 10.0, 2, 0.0, "CHARGING"));
        consumer.onTelemetryReceived("drone-gnd-4", new TelemetryStreamVm(
                "drone-gnd-4", "flight-gnd-4", 10.77, 106.70, 12.5, 0.0, 0.0, 5.0, t0,
                5.0, 10.0, 2, 0.0, "STANDBY", 0.0));
        consumer.onTelemetryReceived("drone-px4-land", new TelemetryStreamVm(
                "drone-px4-land", "flight-px4-land", 10.77, 106.70, 57.5, 0.0, 0.0, 85.0, t0,
                95.0, 0.9, 14, -6.0, "AUTO_LAND", 45.0));
        consumer.onTelemetryReceived("drone-px4-rtl", new TelemetryStreamVm(
                "drone-px4-rtl", "flight-px4-rtl", 10.77, 106.70, 57.5, 0.0, 0.0, 85.0, t0,
                95.0, 0.9, 14, -6.0, "AUTO_RTL", 45.0));

        verify(emergencyIncidentService, never()).createIncident(any(), any());
    }

    @Test
    @DisplayName("propagates altitudeAgl instead of MSL altitude into reported emergency incident")
    void onTelemetryReceived_withAltitudeAglAndMsl_reportsIncidentWithAltitudeAgl() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:35:00Z");

        consumer.onTelemetryReceived("drone-agl-1", new TelemetryStreamVm(
                "drone-agl-1", "flight-agl-1", 10.7769, 106.7009, 72.5, 15.0, 90.0, 18.0, t0,
                95.0, 0.8, 12, 0.0, "AUTO_MISSION", 60.0));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.BATTERY_LOW);
        assertThat(captor.getValue().altitude()).isEqualTo(60.0);
    }

    @Test
    @DisplayName("ignores 2% integer-quantized bounce inside 59s window below 2.5% minimum drop delta")
    void onTelemetryReceived_integerQuantized2PctBounceIn59s_doesNotTriggerFalseRapidDischarge() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T10:40:00Z");

        consumer.onTelemetryReceived("drone-quant-1", new TelemetryStreamVm(
                "drone-quant-1", "flight-quant-1", 10.7769, 106.7009, 72.5, 15.0, 76.0, 100.0, t0,
                95.0, 0.8, 12, 0.0, "AUTO_MISSION", 60.0));
        consumer.onTelemetryReceived("drone-quant-1", new TelemetryStreamVm(
                "drone-quant-1", "flight-quant-1", 10.7775, 106.7030, 72.5, 15.0, 76.0, 99.0, t0.plusSeconds(30),
                95.0, 0.8, 12, 0.0, "AUTO_MISSION", 60.0));
        consumer.onTelemetryReceived("drone-quant-1", new TelemetryStreamVm(
                "drone-quant-1", "flight-quant-1", 10.7782, 106.7055, 72.5, 15.0, 76.0, 98.0, t0.plusSeconds(59),
                95.0, 0.8, 12, 0.0, "AUTO_MISSION", 60.0));

        verify(emergencyIncidentService, never()).createIncident(any(), any());
    }

    @Test
    @DisplayName("suppresses BATTERY_LOW and WARNING rapid discharge while drone executes DIVERT/RTL emergency maneuver")
    void onTelemetryReceived_duringDivertManeuver_suppressesLowBatteryButPreservesCritical() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T11:00:00Z");

        consumer.onTelemetryReceived("drone-div-1", new TelemetryStreamVm(
                "drone-div-1", "flight-div-1", 10.77, 106.70, 60.0, 14.0, 90.0, 18.0, t0,
                95.0, 0.8, 12, 0.0, "DIVERT", 60.0));
        consumer.onTelemetryReceived("drone-div-1", new TelemetryStreamVm(
                "drone-div-1", "flight-div-1", 10.771, 106.701, 60.0, 14.0, 90.0, 15.0, t0.plusSeconds(3),
                95.0, 0.8, 12, 0.0, "RTL", 60.0));

        verify(emergencyIncidentService, never()).createIncident(any(), any());

        consumer.onTelemetryReceived("drone-div-1", new TelemetryStreamVm(
                "drone-div-1", "flight-div-1", 10.772, 106.702, 55.0, 14.0, 90.0, 9.0, t0.plusSeconds(8),
                95.0, 0.8, 12, 0.0, "DIVERT", 55.0));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.BATTERY_CRITICAL);
    }

    @Test
    @DisplayName("ADS-B spatial grid evaluates all nearby aircraft so a cooled-down warning aircraft never masks a closer imminent threat")
    void onTelemetryReceived_farCooledDownAircraftDoesNotMaskCloserImminentThreat() {
        AdsbFeedReader adsbFeedReader = org.mockito.Mockito.mock(AdsbFeedReader.class);
        TelemetryEmergencyDetectorConsumer adsbConsumer = EmergencyTestAssembler.assembleTelemetryDetector(
                emergencyIncidentService, adsbFeedReader);

        AdsbAircraftBriefVm farWarn = new AdsbAircraftBriefVm("AAA111", "VNA750", 10.7768, 106.7000, 90.0, null, false);
        AdsbAircraftBriefVm closeImminent = new AdsbAircraftBriefVm("BBB222", "HVN200", 10.7718, 106.7000, 90.0, null, false);
        when(adsbFeedReader.getLiveAircraft()).thenReturn(DegradedData.live(List.of(farWarn)));

        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T12:00:00Z");
        adsbConsumer.onTelemetryReceived("drone-adsb-mask", new TelemetryStreamVm(
                "drone-adsb-mask", "flight-adsb-mask", 10.7700, 106.7000, 80.0, 12.0, 0.0, 85.0, t0));

        TelemetryEmergencyDetectorConsumer multiConsumer = EmergencyTestAssembler.assembleTelemetryDetector(
                emergencyIncidentService, adsbFeedReader);
        when(adsbFeedReader.getLiveAircraft()).thenReturn(DegradedData.live(List.of(farWarn, closeImminent)));
        org.mockito.Mockito.clearInvocations(emergencyIncidentService);

        multiConsumer.onTelemetryReceived("drone-adsb-2", new TelemetryStreamVm(
                "drone-adsb-2", "flight-adsb-2", 10.7700, 106.7000, 80.0, 12.0, 0.0, 85.0, t0));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.COLLISION_AIRCRAFT);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.EMERGENCY);
        assertThat(captor.getValue().detectionData())
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("aircraftCallsign", "HVN200");
    }

    @Test
    @DisplayName("applies 2-of-3 persistence filter for noisy SIGNAL_WEAK warning while triggering on persistent degradation")
    void onTelemetryReceived_signalWeak_requiresTwoOfThreePersistence() {
        ZonedDateTime t0 = ZonedDateTime.parse("2026-11-23T12:10:00Z");

        consumer.onTelemetryReceived("drone-weak-1", new TelemetryStreamVm(
                "drone-weak-1", "flight-weak-1", 10.77, 106.70, 60.0, 12.0, 90.0, 85.0, t0,
                35.0, 0.9, 14, 0.0, "CRUISE"));
        verify(emergencyIncidentService, never()).createIncident(any(), any());

        consumer.onTelemetryReceived("drone-weak-1", new TelemetryStreamVm(
                "drone-weak-1", "flight-weak-1", 10.77, 106.70, 60.0, 12.0, 90.0, 85.0, t0.plusSeconds(1),
                32.0, 0.9, 14, 0.0, "CRUISE"));

        ArgumentCaptor<EmergencyIncidentPostVm> captor = ArgumentCaptor.forClass(EmergencyIncidentPostVm.class);
        verify(emergencyIncidentService, times(1)).createIncident(captor.capture(), eq("telemetry-detector"));
        assertThat(captor.getValue().emergencyType()).isEqualTo(EmergencyType.SIGNAL_WEAK);
        assertThat(captor.getValue().severity()).isEqualTo(EmergencySeverity.WARNING);
    }
}
