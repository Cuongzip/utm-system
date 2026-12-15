package com.utm.flightops.flight.application;

import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.FeasibilitySolutionVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;
import com.utm.flightops.flight.domain.engine.FlightEnergyCalculator;
import com.utm.flightops.flight.domain.model.FeasibilityConstants;
import com.utm.flightops.flight.domain.model.FlightDomainModels.DroneEnergyProfile;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationInput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyEvaluationOutput;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergyMessageSpec;
import com.utm.flightops.flight.domain.model.FlightDomainModels.EnergySolutionSpec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class EnergyModelServiceImpl implements EnergyModelService {

    private final FlightEnergyCalculator energyCalculator;

    public static EnergyModelServiceImpl createDefault() {
        return new EnergyModelServiceImpl(new FlightEnergyCalculator());
    }

    @Override
    public EnergyCalculationResultVm calculateEnergy(
            DroneEnergySpecVm droneSpec,
            MissionProfileVm missionProfile,
            EnvConditionsVm envConditions) {
        DroneEnergyProfile profile = droneSpec != null
                ? new DroneEnergyProfile(
                        droneSpec.batteryCapacityWh(),
                        droneSpec.hoverPowerW(),
                        droneSpec.cruisePowerW(),
                        droneSpec.cruiseSpeedMs(),
                        droneSpec.batteryHealthPct(),
                        droneSpec.windToleranceMs(),
                        droneSpec.maxPayloadKg(),
                        droneSpec.maxFlightTimeMin(),
                        droneSpec.currentBatteryPct())
                : null;
        double distanceM = missionProfile != null ? Math.max(0.0, missionProfile.distanceM()) : 0.0;
        double hoverTimeS = missionProfile != null
                ? Math.max(0.0, missionProfile.hoverTimeS())
                : FeasibilityConstants.DEFAULT_HOVER_TIME_S;
        double payloadKg = missionProfile != null ? Math.max(0.0, missionProfile.payloadKg()) : 0.0;
        List<List<Double>> routeCoords = missionProfile != null ? missionProfile.routeCoordinates() : null;

        EnergyEvaluationOutput output = energyCalculator.evaluate(new EnergyEvaluationInput(
                profile,
                distanceM,
                hoverTimeS,
                payloadKg,
                routeCoords,
                envConditions != null ? envConditions.windSpeedMs() : null,
                envConditions != null ? envConditions.windDirectionDeg() : null,
                envConditions != null ? envConditions.windGustMs() : null));

        return new EnergyCalculationResultVm(
                output.verdict(),
                output.marginPct(),
                output.usableWh(),
                output.requiredWh(),
                output.cruiseWh(),
                output.hoverWh(),
                output.climbWh(),
                output.payloadFactor(),
                output.windFactor(),
                output.confidence(),
                output.windExceeded(),
                output.solutions().stream().map(EnergyModelServiceImpl::toSolutionVm).toList(),
                output.explanation(),
                output.explanationSource(),
                output.explanationMessages().stream().map(EnergyModelServiceImpl::toLocalizedMessage).toList());
    }

    private static FeasibilitySolutionVm toSolutionVm(EnergySolutionSpec spec) {
        return new FeasibilitySolutionVm(
                spec.kind(),
                spec.label(),
                spec.detail(),
                toLocalizedMessage(spec.labelMessage()),
                toLocalizedMessage(spec.detailMessage()));
    }

    private static LocalizedMessageVm toLocalizedMessage(EnergyMessageSpec msg) {
        if (msg == null) {
            return null;
        }
        return msg.params() == null || msg.params().isEmpty()
                ? new LocalizedMessageVm(msg.code(), msg.defaultMessage())
                : new LocalizedMessageVm(msg.code(), msg.params(), msg.defaultMessage());
    }
}
