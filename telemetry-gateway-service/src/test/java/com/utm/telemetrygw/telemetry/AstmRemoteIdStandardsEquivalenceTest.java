package com.utm.telemetrygw.telemetry;

import com.utm.telemetrygw.telemetry.domain.model.RidOperationalStatus;
import com.utm.telemetrygw.telemetry.domain.policy.AstmTelemetryNormalizationPolicy;
import com.utm.telemetrygw.telemetry.domain.policy.InvalidTelemetryValueException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Standards Equivalence: ASTM F3411-22a Remote ID Sentinels & Status Precedence")
class AstmRemoteIdStandardsEquivalenceTest {

    private static final int SAMPLES = Integer.getInteger("equivalence.samples", 1000);
    private final AstmTelemetryNormalizationPolicy policy = new AstmTelemetryNormalizationPolicy();

    @Test
    @DisplayName("Height, speed, vertical speed, and heading sentinels and bounds match ASTM F3411-22a Table 1")
    void sentinelsAndBounds_randomizedFuzz_matchAstmF3411() {
        assertThat(policy.normalizeHeight(-1000.0)).isNull();
        assertThat(policy.normalizeSpeed(255.0)).isNull();
        assertThat(policy.normalizeVerticalSpeed(63.0)).isNull();
        assertThat(policy.normalizeVerticalSpeed(-63.0)).isNull();
        assertThat(policy.normalizeHeading(361.0)).isNull();
        assertThat(policy.normalizeHeading(360.0)).isEqualTo(0.0);
        assertThat(policy.normalizeSpeed(0.0)).isEqualTo(0.0);
        assertThat(policy.normalizeSpeed(254.25)).isEqualTo(254.25);
        assertThat(policy.normalizeVerticalSpeed(62.0)).isEqualTo(62.0);
        assertThat(policy.normalizeVerticalSpeed(-62.0)).isEqualTo(-62.0);
        assertThatThrownBy(() -> policy.normalizeSpeed(254.26)).isInstanceOf(InvalidTelemetryValueException.class);
        assertThatThrownBy(() -> policy.normalizeSpeed(-0.01)).isInstanceOf(InvalidTelemetryValueException.class);
        assertThatThrownBy(() -> policy.normalizeVerticalSpeed(62.01)).isInstanceOf(InvalidTelemetryValueException.class);
        assertThatThrownBy(() -> policy.normalizeVerticalSpeed(-62.01)).isInstanceOf(InvalidTelemetryValueException.class);
        assertThatThrownBy(() -> policy.normalizeHeading(360.5)).isInstanceOf(InvalidTelemetryValueException.class);
        assertThatThrownBy(() -> policy.normalizeHeading(-0.1)).isInstanceOf(InvalidTelemetryValueException.class);
        assertThatThrownBy(() -> policy.validateTimestampAccuracy(-0.001)).isInstanceOf(InvalidTelemetryValueException.class);

        Random rng = new Random(20261216L);
        for (int i = 0; i < SAMPLES; i++) {
            double h = -1200.0 + rng.nextDouble() * 2400.0;
            if (Math.abs(h + 1000.0) >= 1e-6) {
                assertThat(policy.normalizeHeight(h)).isEqualTo(h);
            }
            double spd = -10.0 + rng.nextDouble() * 280.0;
            if (Math.abs(spd - 255.0) < 1e-6) {
                assertThat(policy.normalizeSpeed(spd)).isNull();
            } else if (spd >= 0.0 && spd <= 254.25) {
                assertThat(policy.normalizeSpeed(spd)).isEqualTo(spd);
            } else {
                assertThatThrownBy(() -> policy.normalizeSpeed(spd)).isInstanceOf(InvalidTelemetryValueException.class);
            }
            double vs = -70.0 + rng.nextDouble() * 140.0;
            if (Math.abs(Math.abs(vs) - 63.0) < 1e-6) {
                assertThat(policy.normalizeVerticalSpeed(vs)).isNull();
            } else if (Math.abs(vs) <= 62.0) {
                assertThat(policy.normalizeVerticalSpeed(vs)).isEqualTo(vs);
            } else {
                assertThatThrownBy(() -> policy.normalizeVerticalSpeed(vs)).isInstanceOf(InvalidTelemetryValueException.class);
            }
            double hdg = -10.0 + rng.nextDouble() * 380.0;
            if (Math.abs(hdg - 361.0) < 1e-6) {
                assertThat(policy.normalizeHeading(hdg)).isNull();
            } else if (Math.abs(hdg - 360.0) < 1e-6) {
                assertThat(policy.normalizeHeading(hdg)).isEqualTo(0.0);
            } else if (hdg >= 0.0 && hdg <= 360.0) {
                assertThat(policy.normalizeHeading(hdg)).isEqualTo(hdg);
            } else {
                assertThatThrownBy(() -> policy.normalizeHeading(hdg)).isInstanceOf(InvalidTelemetryValueException.class);
            }
        }
    }

    @Test
    @DisplayName("EMERGENCY operational status overrides every non-emergency explicit status, flight mode, and altitude")
    void resolveOperationalStatus_emergencyPrecedence_alwaysWins() {
        String[] sysStatuses = {"ACTIVE", "STANDBY", "EMERGENCY", "CRITICAL", "emergency", null};
        String[] modes = {"AUTO", "LANDED", "IDLE", "STANDBY", "AUTO_READY", "EMERGENCY_STOP", null};
        RidOperationalStatus[] explicits = {
                null, RidOperationalStatus.UNDECLARED, RidOperationalStatus.GROUND,
                RidOperationalStatus.AIRBORNE, RidOperationalStatus.EMERGENCY,
                RidOperationalStatus.REMOTE_ID_SYSTEM_FAILURE
        };
        Random rng = new Random(20261216L + 3L);
        for (int i = 0; i < SAMPLES; i++) {
            RidOperationalStatus explicit = explicits[rng.nextInt(explicits.length)];
            String sys = sysStatuses[rng.nextInt(sysStatuses.length)];
            String mode = modes[rng.nextInt(modes.length)];
            String flightId = rng.nextBoolean() ? "fl-" + i : null;
            Double alt = rng.nextBoolean() ? rng.nextDouble() * 100.0 : null;
            Double spd = rng.nextBoolean() ? rng.nextDouble() * 20.0 : null;

            RidOperationalStatus actual = policy.resolveOperationalStatus(explicit, sys, mode, flightId, alt, spd);
            boolean mustBeEmergency = explicit == RidOperationalStatus.EMERGENCY
                    || (sys != null && (sys.equalsIgnoreCase("EMERGENCY") || sys.equalsIgnoreCase("CRITICAL")))
                    || "EMERGENCY_STOP".equalsIgnoreCase(mode);
            if (mustBeEmergency) {
                assertThat(actual).isEqualTo(RidOperationalStatus.EMERGENCY);
            } else if (explicit != null) {
                assertThat(actual).isEqualTo(explicit);
            }
        }
    }
}
