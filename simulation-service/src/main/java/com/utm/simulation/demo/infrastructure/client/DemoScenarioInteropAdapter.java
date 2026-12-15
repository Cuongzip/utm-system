package com.utm.simulation.demo.infrastructure.client;

import com.utm.contracts.common.DegradedData;
import com.utm.simulation.demo.api.viewmodel.client.DemoFlightLaunchSpec;
import com.utm.simulation.demo.api.viewmodel.client.HubClientVm;
import com.utm.simulation.demo.api.viewmodel.client.LaunchedDemoFlightVm;
import com.utm.simulation.demo.application.port.DemoScenarioInteropPort;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class DemoScenarioInteropAdapter implements DemoScenarioInteropPort {

    private final DemoRegistryFlightHttpClient registryFlightClient;
    private final DemoFlightLauncherAdapter launcherAdapter;
    private final DemoScenarioCleanupAdapter cleanupAdapter;
    private final DemoSafetyCleanupHttpClient safetyCleanupClient;

    public DemoScenarioInteropAdapter(
            DemoRegistryFlightHttpClient registryFlightClient,
            DemoFlightLauncherAdapter launcherAdapter,
            DemoScenarioCleanupAdapter cleanupAdapter,
            DemoSafetyCleanupHttpClient safetyCleanupClient) {
        this.registryFlightClient = registryFlightClient;
        this.launcherAdapter = launcherAdapter;
        this.cleanupAdapter = cleanupAdapter;
        this.safetyCleanupClient = safetyCleanupClient;
    }

    @Override
    public List<HubClientVm> getAllHubs() {
        DegradedData<List<HubClientVm>> result = registryFlightClient.fetchAllHubs();
        return result.isAvailable() ? result.data() : Collections.emptyList();
    }

    @Override
    public Optional<LaunchedDemoFlightVm> createAndLaunchDemoFlight(DemoFlightLaunchSpec spec) {
        DegradedData<Optional<LaunchedDemoFlightVm>> result = launcherAdapter.createAndLaunchDemoFlight(spec);
        return result.isAvailable() ? result.data() : Optional.empty();
    }

    @Override
    public void cleanupDemoScenario(Collection<String> trackedFlightIds, Map<String, String> trackedDroneHubs) {
        cleanupAdapter.cleanupDemoScenario(trackedFlightIds, trackedDroneHubs);
    }

    @Override
    public void resetForesightTacticalState() {
        safetyCleanupClient.resetForesightTacticalState();
    }
}
