package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.FlightDomainModels.DroneEnergyProfile;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationInput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationOutput;
import com.utm.flightops.flight.domain.model.Verdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: FlightEnergyCalculator")
class FlightEnergyCalculatorTest {

    private final FlightEnergyCalculator calculator = new FlightEnergyCalculator();

    @Test
    @DisplayName("Evaluates GO on nominal short route and NO_GO with solutions when wind exceeds tolerance")
    void evaluate_nominalAndWindExceeded_returnExpectedVerdicts() {
        DroneEnergyProfile drone = new DroneEnergyProfile(
                500.0, 220.0, 180.0, 12.0, 100.0, 10.0, 4.0, 35.0, 95.0);

        EnergyEvaluationOutput nominal = calculator.evaluate(new EnergyEvaluationInput(
                drone, 2000.0, 60.0, 1.0,
                List.of(List.of(106.70, 10.77, 0.0), List.of(106.70, 10.788, 60.0)),
                3.0, null, null));
        assertThat(nominal.verdict()).isEqualTo(Verdict.GO);
        assertThat(nominal.windExceeded()).isFalse();
        assertThat(nominal.marginPct()).isGreaterThan(15.0);
        assertThat(nominal.solutions()).isEmpty();

        EnergyEvaluationOutput windy = calculator.evaluate(new EnergyEvaluationInput(
                drone, 2000.0, 60.0, 1.0, null, 14.0, null, 18.0));
        assertThat(windy.verdict()).isEqualTo(Verdict.NO_GO);
        assertThat(windy.windExceeded()).isTrue();
        assertThat(windy.solutions()).isNotEmpty();
    }
}
