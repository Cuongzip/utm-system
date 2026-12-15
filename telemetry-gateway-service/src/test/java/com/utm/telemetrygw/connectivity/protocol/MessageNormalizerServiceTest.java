package com.utm.telemetrygw.connectivity.protocol;

import com.utm.telemetrygw.connectivity.application.MessageNormalizerService;
import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import com.utm.telemetrygw.telemetry.api.TelemetryIngestCommand;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: MessageNormalizerService (PX4/ArduPilot Modes, Units, Validation)")
class MessageNormalizerServiceTest {

    private final MessageNormalizerService normalizer = new MessageNormalizerService(new TelemetryProtocolNormalizer());

    @Test
    @DisplayName("Should decode PX4 custom_mode main and sub modes accurately")
    void decodeFlightMode_px4CustomModes_returnsExpectedLabels() {
        long autoTakeoff = ((long) 4 << 16) | ((long) 2 << 24);
        long autoLoiter = ((long) 4 << 16) | ((long) 3 << 24);
        long autoMission = ((long) 4 << 16) | ((long) 4 << 24);
        long autoRtl = ((long) 4 << 16) | ((long) 5 << 24);
        long autoLand = ((long) 4 << 16) | ((long) 6 << 24);
        long offboard = (long) 6 << 16;
        long posctl = (long) 3 << 16;

        assertThat(normalizer.decodeFlightMode(12, autoTakeoff, 128)).isEqualTo("AUTO_TAKEOFF");
        assertThat(normalizer.decodeFlightMode(12, autoLoiter, 128)).isEqualTo("AUTO_LOITER");
        assertThat(normalizer.decodeFlightMode(12, autoMission, 128)).isEqualTo("AUTO_MISSION");
        assertThat(normalizer.decodeFlightMode(12, autoRtl, 128)).isEqualTo("AUTO_RTL");
        assertThat(normalizer.decodeFlightMode(12, autoLand, 128)).isEqualTo("AUTO_LAND");
        assertThat(normalizer.decodeFlightMode(12, offboard, 128)).isEqualTo("OFFBOARD");
        assertThat(normalizer.decodeFlightMode(12, posctl, 128)).isEqualTo("POSCTL");
    }

    @Test
    @DisplayName("Should decode ArduPilot modes and MAV_STATE values")
    void decodeFlightMode_ardupilotAndSystemStatus_returnsExpectedLabels() {
        assertThat(normalizer.decodeFlightMode(3, 4L, 128)).isEqualTo("GUIDED");
        assertThat(normalizer.decodeFlightMode(3, 6L, 128)).isEqualTo("RTL");
        assertThat(normalizer.decodeSystemStatus(4)).isEqualTo("ACTIVE");
        assertThat(normalizer.decodeSystemStatus(6)).isEqualTo("EMERGENCY");
    }

    @Test
    @DisplayName("Should normalize MAV_RESULT and WebSocket ACK status values")
    void normalizeResults_mapsExpectedStatuses() {
        assertThat(normalizer.normalizeMavResult(0)).isEqualTo("COMPLETED");
        assertThat(normalizer.normalizeMavResult(5)).isEqualTo("EXECUTING");
        assertThat(normalizer.normalizeMavResult(2)).isEqualTo("FAILED");

        assertThat(normalizer.normalizeWsAckStatus("received")).isEqualTo("ACKNOWLEDGED");
        assertThat(normalizer.normalizeWsAckStatus("executing")).isEqualTo("EXECUTING");
        assertThat(normalizer.normalizeWsAckStatus("completed")).isEqualTo("COMPLETED");
        assertThat(normalizer.normalizeWsAckStatus("failed")).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("Should reject unfixed (0,0) GPS and out-of-range coordinates")
    void isValidTelemetry_rejectsInvalidCoordinatesAndAcceptsValidSample() {
        NormalizedTelemetryMessage zeroGps = sampleTelemetry(0.0, 0.0, 12.0, 95.0);
        NormalizedTelemetryMessage badLat = sampleTelemetry(95.0, 106.7, 12.0, 95.0);
        NormalizedTelemetryMessage valid = sampleTelemetry(10.7769, 106.7009, 62.5, 110.0);

        assertThat(normalizer.isValidTelemetry(zeroGps)).isFalse();
        assertThat(normalizer.isValidTelemetry(badLat)).isFalse();
        assertThat(normalizer.isValidTelemetry(valid)).isTrue();

        TelemetryIngestCommand vm = normalizer.toTelemetryIngestCommand(valid, "flt-001");
        assertThat(vm.flightId()).isEqualTo("flt-001");
        assertThat(vm.batteryPercentage()).isEqualTo(100.0);
        assertThat(vm.source()).isEqualTo("mavlink");
    }

    private static NormalizedTelemetryMessage sampleTelemetry(double lat, double lon, double alt, double battery) {
        return new NormalizedTelemetryMessage(
                "dev-1", "PX4-1", "drn-1", "mavlink",
                lat, lon, alt, 50.0, 12.0, 0.5, 90.0, 1.0, -0.5, 90.0,
                battery, 22.4, 31.0, 14.0, 100.0, 0.8, 16,
                "AUTO_MISSION", "ACTIVE", true, List.of(), List.of(), ZonedDateTime.now(ZoneOffset.UTC)
        );
    }
}
