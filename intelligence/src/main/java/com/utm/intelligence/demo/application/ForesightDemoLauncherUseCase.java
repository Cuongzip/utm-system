package com.utm.intelligence.demo.application;

import com.utm.intelligence.demo.api.viewmodel.DemoStateVm;
import com.utm.intelligence.foresight.application.ForesightAutoResolveUseCase;
import com.utm.intelligence.foresight.application.ForesightResumeTimerCoordinator;
import com.utm.intelligence.foresight.application.port.ForesightStateStore;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.GeoPoint;
import com.utm.intelligence.foresight.domain.model.ForesightGeoMath;
import com.utm.intelligence.shared.model.DemoFlightLaunchSpec;
import com.utm.intelligence.shared.model.HubClientVm;
import com.utm.intelligence.shared.model.LaunchedDemoFlightVm;
import com.utm.intelligence.shared.model.RoutePointVm;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class ForesightDemoLauncherUseCase {

    private final IntelligenceInteropClientService interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightResumeTimerCoordinator timerCoordinator;
    private final ForesightAutoResolveUseCase autoResolveUseCase;
    private final Clock clock;
    private final ReentrantLock demoLock = new ReentrantLock();

    public ForesightDemoLauncherUseCase(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            ForesightResumeTimerCoordinator timerCoordinator,
            ForesightAutoResolveUseCase autoResolveUseCase,
            Clock clock) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.timerCoordinator = timerCoordinator;
        this.autoResolveUseCase = autoResolveUseCase;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public DemoStateVm startDemo() {
        demoLock.lock();
        try {
            resetInternalStateAndCleanup();

            List<HubClientVm> activeHubs = interopClient.getAllHubs().stream()
                    .filter(h -> h != null && h.id() != null
                            && h.latitude() != null && h.longitude() != null
                            && (h.status() == null || !"inactive".equalsIgnoreCase(h.status())
                                    && !"maintenance".equalsIgnoreCase(h.status())))
                    .toList();

            if (activeHubs.size() >= 2) {
                HubClientVm dep1 = findHubByCode(activeHubs, "HUB-SGN-D1").orElse(activeHubs.getFirst());
                HubClientVm dep2 = findHubByCode(activeHubs, "HUB-SGN-TT")
                        .filter(h -> !h.id().equals(dep1.id()))
                        .orElseGet(() -> activeHubs.stream()
                                .filter(h -> !h.id().equals(dep1.id()))
                                .findFirst()
                                .orElse(activeHubs.get(1)));

                HubClientVm arr2 = findHubByCode(activeHubs, "HUB-SGN-D7")
                        .filter(h -> !h.id().equals(dep2.id()))
                        .orElseGet(() -> activeHubs.stream()
                                .filter(h -> !h.id().equals(dep2.id()) && !h.id().equals(dep1.id()))
                                .findFirst()
                                .orElse(dep1));

                HubClientVm arr1 = findHubByCode(activeHubs, "HUB-SGN-TD")
                        .filter(h -> !h.id().equals(dep1.id()) && !h.id().equals(arr2.id()))
                        .orElseGet(() -> activeHubs.stream()
                                .filter(h -> !h.id().equals(dep1.id()) && !h.id().equals(arr2.id()))
                                .findFirst()
                                .orElse(dep2));

                GeoPoint crossingPoint = ForesightGeoMath.computeEquidistantCrossingPoint(
                        dep1.latitude(), dep1.longitude(),
                        dep2.latitude(), dep2.longitude(),
                        1200.0);

                Optional<LaunchedDemoFlightVm> f1 = interopClient.createAndLaunchDemoFlight(
                        new DemoFlightLaunchSpec(
                                "FL-DEMO-FS1",
                                "VN-DEMO-FS1",
                                dep1.id(),
                                arr1.id(),
                                ForesightConstants.DEMO_CRUISE_ALT_M,
                                ForesightConstants.DEMO_CRUISE_SPEED_MPS,
                                List.of(new RoutePointVm(
                                        crossingPoint.lat(), crossingPoint.lon(), ForesightConstants.DEMO_CRUISE_ALT_M)),
                                85));

                Optional<LaunchedDemoFlightVm> f2 = f1.isPresent()
                        ? interopClient.createAndLaunchDemoFlight(
                                new DemoFlightLaunchSpec(
                                        "FL-DEMO-FS2",
                                        "VN-DEMO-FS2",
                                        dep2.id(),
                                        arr2.id(),
                                        ForesightConstants.DEMO_CRUISE_ALT_M,
                                        ForesightConstants.DEMO_CRUISE_SPEED_MPS,
                                        List.of(new RoutePointVm(
                                                crossingPoint.lat(), crossingPoint.lon(), ForesightConstants.DEMO_CRUISE_ALT_M)),
                                        95))
                        : Optional.empty();

                LaunchedDemoFlightVm launched1 = f1.orElse(null);
                LaunchedDemoFlightVm launched2 = f2.orElse(null);
                if (launched1 != null && launched2 != null) {
                    stateStore.addActiveDemoFlightId(launched1.flightId());
                    stateStore.addActiveDemoFlightId(launched2.flightId());
                    stateStore.putActiveDemoDroneHub(launched1.droneId(), launched1.departureHubId());
                    stateStore.putActiveDemoDroneHub(launched2.droneId(), launched2.departureHubId());
                    stateStore.setDemoStartedAtMs(null);
                    return new DemoStateVm(true, List.copyOf(stateStore.getActiveDemoFlightIds()));
                }

                f1.ifPresent(launched -> stateStore.addActiveDemoFlightId(launched.flightId()));
                f2.ifPresent(launched -> stateStore.addActiveDemoFlightId(launched.flightId()));
                resetInternalStateAndCleanup();
            }

            stateStore.setDemoStartedAtMs(clock.millis());
            return new DemoStateVm(true, List.of());
        } finally {
            demoLock.unlock();
        }
    }

    public DemoStateVm resetDemo() {
        demoLock.lock();
        try {
            resetInternalStateAndCleanup();
            return new DemoStateVm(false, List.of());
        } finally {
            demoLock.unlock();
        }
    }

    public boolean isDemoActive() {
        return !stateStore.getActiveDemoFlightIds().isEmpty() || stateStore.getDemoStartedAtMs() != null;
    }

    private void resetInternalStateAndCleanup() {
        autoResolveUseCase.incrementPolicyEpoch();
        timerCoordinator.cancelAllScheduledManeuvers();
        stateStore.clearManeuverOverrides();
        stateStore.clearArmedClearPollCounts();
        stateStore.clearCooldowns();
        stateStore.clearCachedAiIntents();
        stateStore.setLastAutoResolution(null);
        stateStore.setDemoStartedAtMs(null);
        List<String> flightsSnapshot = new ArrayList<>(stateStore.getActiveDemoFlightIds());
        Map<String, String> dronesSnapshot = new LinkedHashMap<>(stateStore.getActiveDemoDroneHubs());
        stateStore.clearActiveDemoFlightIds();
        stateStore.clearActiveDemoDroneHubs();
        interopClient.cleanupDemoScenario(flightsSnapshot, dronesSnapshot);
    }

    private static Optional<HubClientVm> findHubByCode(List<HubClientVm> hubs, String code) {
        return hubs.stream()
                .filter(h -> h.code() != null && h.code().equalsIgnoreCase(code))
                .findFirst();
    }
}
