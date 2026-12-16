package com.utm.simulation.simulation.application;

import com.utm.simulation.simulation.api.viewmodel.client.TelemetryPushVm;
import com.utm.simulation.simulation.domain.model.PendingAck;
import com.utm.simulation.simulation.domain.model.PendingEvent;
import com.utm.simulation.simulation.domain.model.RuntimeSnapshot;
import com.utm.simulation.simulation.domain.model.SimulationSessionRuntime;
import com.utm.simulation.simulation.infrastructure.client.FlightClientService;
import com.utm.simulation.simulation.infrastructure.kafka.SimulationCommandAckPublisher;
import com.utm.simulation.simulation.infrastructure.telemetry.TelemetryBatchFlusher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
@Slf4j
public class SimulationTickSideEffectPublisher {

    public static final class TickEffects {
        public TelemetryPushVm telemetryPush;
        public RuntimeSnapshot snapshotToPersist;
        public PendingEvent pendingEvent;
        public PendingEvent failsafeEvent;
        public PendingEvent scenarioClearedEvent;
        public final List<PendingAck> pendingAcks = new ArrayList<>();
        public String completionLandingHubId;
        public String terminalLog;
    }

    private final SimulationStatePersistenceService persistenceService;
    private final TelemetryBatchFlusher telemetryBatchFlusher;
    private final FlightClientService flightClientService;
    private final SimulationCommandAckPublisher commandAckPublisher;

    public SimulationTickSideEffectPublisher(
            SimulationStatePersistenceService persistenceService,
            TelemetryBatchFlusher telemetryBatchFlusher,
            FlightClientService flightClientService,
            SimulationCommandAckPublisher commandAckPublisher) {
        this.persistenceService = persistenceService;
        this.telemetryBatchFlusher = telemetryBatchFlusher;
        this.flightClientService = flightClientService;
        this.commandAckPublisher = commandAckPublisher;
    }

    public void flush(SimulationSessionRuntime runtime, TickEffects effects, boolean synchronousTelemetry) {
        String effectiveToken = persistenceService.resolveRuntimeBearerToken(runtime);
        if (effects.telemetryPush != null) {
            telemetryBatchFlusher.enqueueOrPush(effects.telemetryPush, effectiveToken, synchronousTelemetry);
        }
        for (PendingAck ack : effects.pendingAcks) {
            if (commandAckPublisher != null && ack.commandId() != null && !ack.commandId().isBlank()) {
                commandAckPublisher.publishAck(
                        ack.commandId(), ack.droneId(), ack.flightId(), ack.commandType(), ack.status(), ack.message());
            }
        }
        if (effects.snapshotToPersist != null) {
            if (synchronousTelemetry) {
                persistenceService.persistRuntimeState(effects.snapshotToPersist);
            } else {
                persistenceService.enqueueOrPersistRuntimeState(effects.snapshotToPersist);
            }
        }
        recordPendingEvent(effects.failsafeEvent);
        if (effects.scenarioClearedEvent != null) {
            recordPendingEvent(effects.scenarioClearedEvent);
            log.info("Auto-cleared scenario '{}' for simulation session '{}' after configured simulation duration",
                    effects.scenarioClearedEvent.scenario(), effects.scenarioClearedEvent.sessionId());
        }
        if (effects.pendingEvent != null) {
            recordPendingEvent(effects.pendingEvent);
            syncFlightTerminalStatus(runtime, effects, effectiveToken);
            if (effects.terminalLog != null) {
                if ("CRITICAL".equals(effects.pendingEvent.severity())) {
                    log.warn(effects.terminalLog);
                } else {
                    log.info(effects.terminalLog);
                }
            }
        }
    }

    private void recordPendingEvent(PendingEvent event) {
        if (event != null) {
            persistenceService.recordEvent(
                    event.sessionId(), event.eventType(), event.scenario(),
                    event.message(), event.severity(), event.configJson());
        }
    }

    private void syncFlightTerminalStatus(
            SimulationSessionRuntime runtime, TickEffects effects, String effectiveToken) {
        if (runtime.flightId == null) {
            return;
        }
        String eventType = effects.pendingEvent.eventType();
        if ("SESSION_COMPLETED".equals(eventType)) {
            if (effects.completionLandingHubId != null && !effects.completionLandingHubId.isBlank()) {
                flightClientService.completeFlight(runtime.flightId, effects.completionLandingHubId, effectiveToken);
            } else if (effectiveToken != null && !effectiveToken.isBlank()) {
                flightClientService.completeFlight(runtime.flightId, effectiveToken);
            } else {
                flightClientService.completeFlight(runtime.flightId);
            }
        } else if ("MOTOR_CRASH".equals(eventType)
                || "BATTERY_EXHAUSTED".equals(eventType)
                || "EMERGENCY_LANDED".equals(eventType)) {
            if (effectiveToken != null && !effectiveToken.isBlank()) {
                flightClientService.abortFlight(runtime.flightId, effects.pendingEvent.message(), effectiveToken);
            } else {
                flightClientService.abortFlight(runtime.flightId, effects.pendingEvent.message());
            }
        }
    }
}
