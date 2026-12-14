package com.utm.connectivity.infrastructure.client;

import com.utm.connectivity.api.viewmodel.client.TelemetryIngestClientVm;

public interface TelemetryClientService {
    boolean forwardTelemetry(TelemetryIngestClientVm payload);
}
