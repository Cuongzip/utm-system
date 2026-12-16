package com.utm.flightops.flight.infrastructure.redis;

public interface ConformanceStateSession extends AutoCloseable {

    ConformanceStateSession NOOP = new ConformanceStateSession() {
    };

    default void beginSpeculative(String flightId) {
    }

    default void commitSpeculative(String flightId) {
    }

    default void rollbackSpeculative(String flightId) {
    }

    default boolean hasSpeculativeEmergency(String flightId) {
        return false;
    }

    default void discardFlight(String flightId) {
    }

    default void flush() {
    }

    @Override
    default void close() {
        flush();
    }
}
