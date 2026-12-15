package com.utm.conflict.infrastructure.client;

import com.utm.conflict.api.viewmodel.client.TelemetryBriefVm;

import java.util.Map;

public interface ConflictTelemetryClient {

    Map<String, TelemetryBriefVm> getActiveTelemetryByFlight();

    TelemetryBriefVm getLatestTelemetry(String flightId);
}
