package com.utm.flightops.flight.api.viewmodel.feasibility;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.flight.domain.model.Verdict;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Internal energy calculation result details")
public record EnergyCalculationResultVm(
        Verdict verdict,
        double marginPct,
        double usableWh,
        double requiredWh,
        double cruiseWh,
        double hoverWh,
        double climbWh,
        double payloadFactor,
        double windFactor,
        String confidence,
        boolean windExceeded,
        List<FeasibilitySolutionVm> solutions,
        String explanation,
        String explanationSource,
        List<LocalizedMessageVm> explanationMessages
) {
    public EnergyCalculationResultVm {
        explanationMessages = explanationMessages != null ? List.copyOf(explanationMessages) : List.of();
    }

    public EnergyCalculationResultVm(
            Verdict verdict,
            double marginPct,
            double usableWh,
            double requiredWh,
            double cruiseWh,
            double hoverWh,
            double climbWh,
            double payloadFactor,
            double windFactor,
            String confidence,
            boolean windExceeded,
            List<FeasibilitySolutionVm> solutions,
            String explanation,
            String explanationSource
    ) {
        this(verdict, marginPct, usableWh, requiredWh, cruiseWh, hoverWh, climbWh,
                payloadFactor, windFactor, confidence, windExceeded, solutions,
                explanation, explanationSource, List.of());
    }
}
