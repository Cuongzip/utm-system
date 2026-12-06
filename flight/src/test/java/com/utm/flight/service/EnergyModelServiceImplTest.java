package com.utm.flight.service;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flight.model.enumeration.Verdict;
import com.utm.flight.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flight.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flight.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flight.viewmodel.feasibility.FeasibilitySolutionVm;
import com.utm.flight.viewmodel.feasibility.MissionProfileVm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: EnergyModelServiceImpl")
class EnergyModelServiceImplTest {

    private final EnergyModelServiceImpl energyModelService = new EnergyModelServiceImpl();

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
}
