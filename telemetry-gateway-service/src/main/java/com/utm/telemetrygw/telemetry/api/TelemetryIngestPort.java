package com.utm.telemetrygw.telemetry.api;

import java.util.List;

public interface TelemetryIngestPort {

    boolean ingestFromGateway(TelemetryIngestCommand command);

    int ingestBatchFromGateway(List<TelemetryIngestCommand> commands);
}
