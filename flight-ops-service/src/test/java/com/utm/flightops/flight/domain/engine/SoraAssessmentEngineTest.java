package com.utm.flightops.flight.domain.engine;

import com.utm.flightops.flight.domain.model.AirRiskClass;
import com.utm.flightops.flight.domain.model.AirspaceEncounterCategory;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraAssessmentResult;
import com.utm.flightops.flight.domain.model.FlightDomainModels.SoraInput;
import com.utm.flightops.flight.domain.model.FlightType;
import com.utm.flightops.flight.domain.model.PopulationDensityClass;
import com.utm.flightops.flight.domain.model.SailLevel;
import com.utm.flightops.flight.domain.model.VisualLineOfSightMode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Tests: SoraAssessmentEngine")
class SoraAssessmentEngineTest {

    private final SoraAssessmentEngine engine = new SoraAssessmentEngine();

    @Test
    @DisplayName("Computes JARUS SORA 2.5 GRC, ARC, SAIL, and Vietnam Decree 288 classifications purely in domain")
    void assess_specificBvlosOperation_computesSoraAndVietnamCompliance() {
        SoraInput input = new SoraInput(
                PopulationDensityClass.SUBURBAN_UNDER_500,
                2,
                AirspaceEncounterCategory.AEC_10,
                0,
                1.5,
                100.0,
                120.0,
                List.of(List.of(106.70, 10.77, 100.0), List.of(106.72, 10.78, 100.0)),
                VisualLineOfSightMode.BVLOS,
                false,
                FlightType.DELIVERY,
                3.0,
                500.0,
                6.0,
                22.0,
                15.0);

        SoraAssessmentResult result = engine.assess(input);

        assertThat(result.initialGrc()).isEqualTo(5);
        assertThat(result.finalGrc()).isEqualTo(3);
        assertThat(result.initialArc()).isEqualTo(AirRiskClass.ARC_B);
        assertThat(result.sailLevel()).isEqualTo(SailLevel.SAIL_II);
        assertThat(result.vietnamMtowClass()).isEqualTo("LOAI_3");
        assertThat(result.requiredPilotLicense()).isEqualTo("CLASS_B");
        assertThat(result.certifiedCategoryRequired()).isFalse();
    }
}
