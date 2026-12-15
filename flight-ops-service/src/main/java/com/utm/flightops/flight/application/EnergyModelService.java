package com.utm.flightops.flight.application;

import com.utm.flightops.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flightops.flight.api.viewmodel.feasibility.MissionProfileVm;

public interface EnergyModelService {
    EnergyCalculationResultVm calculateEnergy(
            DroneEnergySpecVm droneSpec,
            MissionProfileVm missionProfile,
            EnvConditionsVm envConditions
    );
}

