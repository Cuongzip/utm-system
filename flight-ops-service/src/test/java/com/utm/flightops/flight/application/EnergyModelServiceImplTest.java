package com.utm.flightops.flight.application;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilitySolutionVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.domain.model.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: EnergyModelServiceImpl")
class EnergyModelServiceImplTest {

    private final EnergyModelServiceImpl energyModelService = EnergyModelServiceImpl.createDefault();

    @Test
    @DisplayName("calculateEnergy - emits English defaults and structured LocalizedMessageVm codes under Vietnamese locale")
    void calculateEnergy_underVietnameseLocale_returnsEnglishDefaultsAndStructuredMessages() {
        DroneEnergySpecVm spec = new DroneEnergySpecVm(
                400.0, 220.0, 180.0, 12.0, 95.0, 10.0, 3.0, 35.0, 80.0);
        MissionProfileVm profile = new MissionProfileVm(12000.0, 180.0, 4.5);
        EnvConditionsVm env = new EnvConditionsVm(13.5);

        LocaleContextHolder.setLocale(Locale.forLanguageTag("vi"));
        try {
            EnergyCalculationResultVm result = energyModelService.calculateEnergy(spec, profile, env);

            assertThat(result.verdict()).isEqualTo(Verdict.NO_GO);
            assertThat(result.windExceeded()).isTrue();
            assertThat(result.explanation())
                    .contains("Usable battery:")
                    .contains("Sustained wind speed")
                    .contains("Payload weight");

            assertThat(result.explanationMessages())
                    .extracting(LocalizedMessageVm::code)
                    .containsExactly(
                            "ENERGY_EXPLANATION_SUMMARY",
                            "ENERGY_EXPLANATION_WIND_EXCEEDED",
                            "ENERGY_EXPLANATION_PAYLOAD_EXCEEDED");
            assertThat(result.explanationMessages().getFirst().params())
                    .containsKeys("usableWh", "requiredWh", "cruiseWh", "hoverWh", "climbWh", "marginPct", "verdict");

            assertThat(result.solutions())
                    .extracting(s -> s.labelMessage().code())
                    .contains(
                            "ENERGY_SOLUTION_REDUCE_PAYLOAD_LABEL",
                            "ENERGY_SOLUTION_CHARGING_STOP_LABEL",
                            "ENERGY_SOLUTION_OTHER_DRONE_LABEL",
                            "ENERGY_SOLUTION_AWAIT_WIND_LABEL");
            FeasibilitySolutionVm awaitWind = result.solutions().stream()
                    .filter(s -> "ENERGY_SOLUTION_AWAIT_WIND_DETAIL".equals(s.detailMessage().code()))
                    .findFirst()
                    .orElseThrow();
            assertThat(awaitWind.detailMessage().params())
                    .containsEntry("targetMs", "7.0")
                    .containsEntry("currentMs", "13.5");
            assertThat(awaitWind.detail()).contains("Postpone mission until sustained wind drops below");
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }
    }

    @Test
    @DisplayName("calculateEnergy - returns NO_GO with zero usableWh when battery is 0.0 percent")
    void calculateEnergy_zeroPercentBattery_returnsNoGoWithZeroUsableWh() {
        DroneEnergySpecVm depletedSpec = new DroneEnergySpecVm(
                500.0, 220.0, 180.0, 12.0, 100.0, 12.0, 5.0, 40.0, 0.0);
        MissionProfileVm shortMission = new MissionProfileVm(1000.0, 30.0, 1.0);
        EnvConditionsVm calm = new EnvConditionsVm(2.0);

        EnergyCalculationResultVm result = energyModelService.calculateEnergy(depletedSpec, shortMission, calm);

        assertThat(result.verdict()).isEqualTo(Verdict.NO_GO);
        assertThat(result.usableWh()).isEqualTo(0.0);
        assertThat(result.marginPct()).isLessThan(0.0);
    }

    @Test
    @DisplayName("calculateEnergy - vector wind-triangle increases cruise energy into headwind and rejects unflyable crosswind")
    void calculateEnergy_vectorWindTriangle_headwindExceedsTailwindAndUnflyableCrosswindReturnsNoGo() {
        DroneEnergySpecVm spec = new DroneEnergySpecVm(
                500.0, 220.0, 180.0, 12.0, 100.0, 15.0, 5.0, 45.0, 100.0);
        java.util.List<java.util.List<Double>> northboundRoute = java.util.List.of(
                java.util.List.of(106.7000, 10.7000, 60.0),
                java.util.List.of(106.7000, 10.8000, 60.0));
        MissionProfileVm profile = new MissionProfileVm(11119.5, 0.0, 1.0, northboundRoute);

        EnergyCalculationResultVm headwind = energyModelService.calculateEnergy(
                spec, profile, new EnvConditionsVm(6.0, 0.0, null));
        EnergyCalculationResultVm tailwind = energyModelService.calculateEnergy(
                spec, profile, new EnvConditionsVm(6.0, 180.0, null));
        EnergyCalculationResultVm unflyableCrosswind = energyModelService.calculateEnergy(
                spec, profile, new EnvConditionsVm(12.5, 90.0, null));

        assertThat(headwind.cruiseWh()).isGreaterThan(tailwind.cruiseWh());
        assertThat(headwind.requiredWh()).isGreaterThan(tailwind.requiredWh());
        assertThat(unflyableCrosswind.verdict()).isEqualTo(Verdict.NO_GO);
        assertThat(unflyableCrosswind.windExceeded()).isTrue();
    }

    @Test
    @DisplayName("calculateEnergy - returns NO_GO when mission flight time exceeds maxFlightTimeMin endurance budget")
    void calculateEnergy_flightTimeExceedsEnduranceLimit_returnsNoGo() {
        DroneEnergySpecVm spec = new DroneEnergySpecVm(
                2000.0, 200.0, 150.0, 10.0, 100.0, 15.0, 5.0, 15.0, 100.0);
        MissionProfileVm longDurationProfile = new MissionProfileVm(9000.0, 180.0, 1.0);
        EnvConditionsVm calm = new EnvConditionsVm(1.0);

        EnergyCalculationResultVm result = energyModelService.calculateEnergy(spec, longDurationProfile, calm);

        assertThat(result.verdict()).isEqualTo(Verdict.NO_GO);
        assertThat(result.explanationMessages())
                .extracting(LocalizedMessageVm::code)
                .contains("ENERGY_EXPLANATION_ENDURANCE_EXCEEDED");
    }
}
