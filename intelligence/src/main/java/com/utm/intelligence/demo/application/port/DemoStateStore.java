package com.utm.intelligence.demo.application.port;

import java.util.List;
import java.util.Map;

public interface DemoStateStore {

    Long getDemoStartedAtMs();

    void setDemoStartedAtMs(Long startedAtMs);

    List<String> getActiveDemoFlightIds();

    void addActiveDemoFlightId(String flightId);

    void clearActiveDemoFlightIds();

    Map<String, String> getActiveDemoDroneHubs();

    void putActiveDemoDroneHub(String droneId, String hubId);

    void clearActiveDemoDroneHubs();
}
