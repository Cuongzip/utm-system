package com.utm.connectivity.application.port;

import com.utm.connectivity.domain.model.ConnectedAdapterSession;
import com.utm.connectivity.domain.model.NormalizedCommandAck;
import com.utm.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.connectivity.domain.model.OutboundDroneCommand;

import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

public interface ProtocolAdapter {

    String getProtocolName();

    boolean isEnabled();

    boolean isDeviceConnected(String deviceId);

    boolean sendCommand(String deviceId, OutboundDroneCommand command);

    default void pushTelemetryRate(String deviceId, double rateHz, long intervalMs) {
    }

    default boolean uploadFlightMission(String deviceId, List<double[]> waypointsLatLonAlt) {
        return false;
    }

    default void clearFlightMission(String deviceId) {
    }

    default void disconnectDevice(String deviceId) {
    }

    Collection<ConnectedAdapterSession> getConnectedSessions();

    long getMessagesRoutedCount();

    void setTelemetryHandler(Consumer<NormalizedTelemetryMessage> telemetryHandler);

    void setAckHandler(Consumer<NormalizedCommandAck> ackHandler);
}
