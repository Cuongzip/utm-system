package com.utm.flight.application;

import com.utm.flight.api.viewmodel.feasibility.DroneEnergySpecVm;
import com.utm.flight.api.viewmodel.feasibility.EnergyCalculationResultVm;
import com.utm.flight.api.viewmodel.feasibility.EnvConditionsVm;
import com.utm.flight.api.viewmodel.feasibility.MissionProfileVm;

public interface EnergyModelService {
    EnergyCalculationResultVm calculateEnergy(
            DroneEnergySpecVm droneSpec,
            MissionProfileVm missionProfile,
            EnvConditionsVm envConditions
    );
}

