package com.utm.starter.math;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

@DisplayName("Unit Tests: EnergyMath")
class EnergyMathTest {

    @Test
    @DisplayName("Should calculate usable battery capacity accounting for health, charge, and reserve")
    void usableBatteryWh_validInputs_appliesHealthChargeAndReserve() {
        double usable = EnergyMath.usableBatteryWh(500.0, 90.0, 80.0, 0.20);
        assertThat(usable).isCloseTo(288.0, within(1e-6));
        assertThat(EnergyMath.usableBatteryWh(0.0, 100.0, 100.0, 0.20)).isEqualTo(0.0);
    }

    @Test
    @DisplayName("Should calculate payload and scalar wind multipliers cleanly")
    void multipliers_payloadAndWind_scaleLinearlyWithLimits() {
        assertThat(EnergyMath.payloadFactor(2.5, 5.0, 0.35)).isCloseTo(1.175, within(1e-6));
        assertThat(EnergyMath.payloadFactor(0.0, 5.0, 0.35)).isEqualTo(1.0);
        assertThat(EnergyMath.scalarWindFactor(6.0, 12.0, 0.25)).isCloseTo(1.125, within(1e-6));
        assertThat(EnergyMath.scalarWindFactor(0.0, 12.0, 0.25)).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Should resolve headwind, tailwind, crosswind, and unflyable wind vectors")
    void computeWindGroundSpeed_variousWindAngles_returnsAccurateGroundSpeed() {
        EnergyMath.WindGroundSpeed directHeadwind = EnergyMath.computeWindGroundSpeed(15.0, 90.0, 5.0, 90.0);
        assertThat(directHeadwind.flyable()).isTrue();
        assertThat(directHeadwind.headwindMs()).isCloseTo(5.0, within(1e-6));
        assertThat(directHeadwind.crosswindMs()).isCloseTo(0.0, within(1e-6));
        assertThat(directHeadwind.groundSpeedMs()).isCloseTo(10.0, within(1e-6));

        EnergyMath.WindGroundSpeed directTailwind = EnergyMath.computeWindGroundSpeed(15.0, 90.0, 5.0, 270.0);
        assertThat(directTailwind.flyable()).isTrue();
        assertThat(directTailwind.groundSpeedMs()).isCloseTo(20.0, within(1e-6));

        EnergyMath.WindGroundSpeed excessiveCrosswind = EnergyMath.computeWindGroundSpeed(10.0, 0.0, 12.0, 90.0);
        assertThat(excessiveCrosswind.flyable()).isFalse();
        assertThat(excessiveCrosswind.groundSpeedMs()).isEqualTo(0.0);
    }

    @Test
    @DisplayName("Should calculate cruise, hover, climb energy, margin percentage, and remaining charge")
    void missionEnergyCalculations_typicalProfile_returnsExpectedWhAndPercentages() {
        double cruiseWh = EnergyMath.cruiseEnergyWh(3600.0, 10.0, 300.0, 1.1, 1.0);
        double hoverWh = EnergyMath.hoverEnergyWh(180.0, 360.0, 1.1);
        double climbWh = EnergyMath.climbEnergyWh(90.0, 3.0, 360.0, 1.35, 1.1);

        assertThat(cruiseWh).isCloseTo(33.0, within(1e-6));
        assertThat(hoverWh).isCloseTo(19.8, within(1e-6));
        assertThat(climbWh).isCloseTo(4.455, within(1e-6));

        double totalRequired = cruiseWh + hoverWh + climbWh;
        double marginPct = EnergyMath.energyMarginPct(200.0, totalRequired);
        assertThat(marginPct).isCloseTo(71.3725, within(1e-3));
        assertThat(EnergyMath.energyMarginPct(0.0, totalRequired)).isEqualTo(-100.0);

        double remainingPct = EnergyMath.remainingBatteryPct(100.0, 100.0, 500.0, 100.0);
        assertThat(remainingPct).isCloseTo(80.0, within(1e-6));
    }
}
