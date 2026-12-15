package com.utm.flightops.fleet.application;

import com.utm.flightops.fleet.api.viewmodel.config.ScoringWeightsVm;
import com.utm.flightops.fleet.domain.model.ScoringWeights;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Unit Tests: ScoringWeights Balanced Default Parity")
class ScoringWeightsParityTest {

    @Test
    @DisplayName("ScoringWeights.balancedDefault matches ScoringWeightsVm.balancedDefault across every field")
    void balancedDefault_matchesViewModelAndPresetAcrossAllFields() {
        ScoringWeights domainDefault = ScoringWeights.balancedDefault();
        ScoringWeightsVm vmDefault = ScoringWeightsVm.balancedDefault();
        ScoringWeights fromNullVm = ScoringEngineService.toWeights(null);

        assertThat(domainDefault.proximity()).isEqualTo(vmDefault.proximity()).isEqualTo(0.25);
        assertThat(domainDefault.battery()).isEqualTo(vmDefault.battery()).isEqualTo(0.20);
        assertThat(domainDefault.capability()).isEqualTo(vmDefault.capability()).isEqualTo(0.25);
        assertThat(domainDefault.utilization()).isEqualTo(vmDefault.utilization()).isEqualTo(0.15);
        assertThat(domainDefault.maintenance()).isEqualTo(vmDefault.maintenance()).isEqualTo(0.15);
        assertThat(fromNullVm).isEqualTo(domainDefault);
    }
}
