package com.utm.simulation.demo.application.port;

import com.utm.simulation.demo.api.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.simulation.demo.api.viewmodel.client.HubClientVm;
import com.utm.simulation.demo.api.viewmodel.client.LaunchedDemoFlightVm;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface DemoScenarioInteropPort {

    List<HubClientVm> getAllHubs();

    Optional<LaunchedDemoFlightVm> createAndLaunchDemoFlight(DemoFlightLaunchSpec spec);

    void cleanupDemoScenario(Collection<String> trackedFlightIds, Map<String, String> trackedDroneHubs);

    void resetForesightTacticalState();
}
