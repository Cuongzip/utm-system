package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import com.utm.telemetrygw.connectivity.domain.policy.TelemetryProtocolNormalizer;
import io.dronefleet.mavlink.common.GlobalPositionInt;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

final class MavlinkPeerState {

    static final int DEFAULT_MAV_COMPONENT = 1;
    static final float PX4_DEFAULT_CRUISE_SPEED_MS = 15.0f;

    record TimestampedStatus(String text, long recordedAtMs) {
    }

    final int systemId;
    volatile int componentId = DEFAULT_MAV_COMPONENT;
    volatile SocketAddress address;
    volatile String deviceId;
    volatile String deviceIdentifier;
    volatile String droneId;
    final ZonedDateTime connectedAt;
    volatile ZonedDateTime lastSeenAt;
    volatile Instant lastSeenInstant;
    volatile long lastResolutionAttemptMs = 0L;
    volatile boolean warnedUnregistered = false;
    final AtomicBoolean resolutionInFlight = new AtomicBoolean(false);
    final AtomicBoolean socketUpdateInFlight = new AtomicBoolean(false);
    final AtomicReference<GlobalPositionInt> pendingInitialPosition = new AtomicReference<>();

    volatile int autopilotType = TelemetryProtocolNormalizer.MAV_AUTOPILOT_PX4;
    volatile boolean armed = false;
    volatile String flightMode = "STANDBY";
    volatile String systemStatus = "STANDBY";
    volatile float cruiseSpeedMs = PX4_DEFAULT_CRUISE_SPEED_MS;
    volatile int currentMissionSeq = 0;
    volatile boolean missionModifiedByCommand = false;
    volatile boolean holdingByOperator = false;
    volatile List<double[]> originalMissionWaypoints = List.of();
    volatile List<double[]> activeMissionWaypoints = List.of();
    volatile int[] missionSeqToWaypointIdx = new int[0];
    volatile boolean hasDepartureHome = false;
    volatile double departureHomeLat = 0.0;
    volatile double departureHomeLon = 0.0;

    volatile boolean hasPosition = false;
    volatile double latitude;
    volatile double longitude;
    volatile double altitudeMsl;
    volatile double altitudeAgl;

    volatile Double rollDeg;
    volatile Double pitchDeg;
    volatile Double yawDeg;
    volatile long attitudeUpdatedAtMs;
    volatile Double batteryVoltage;
    volatile long batteryVoltageUpdatedAtMs;
    volatile Double batteryPercentage;
    volatile long batteryPctUpdatedAtMs;
    volatile Double batteryTemperature;
    volatile long batteryTempUpdatedAtMs;
    volatile Double batteryDischargeRate;
    volatile long batteryDischargeUpdatedAtMs;
    volatile Double signalStrength;
    volatile long radioUpdatedAtMs;
    volatile Double gpsHdop;
    volatile Integer gpsSatellites;
    volatile long gpsUpdatedAtMs;
    volatile Double fallbackSpeed;
    volatile Double fallbackHeading;
    volatile Double fallbackVerticalSpeed;
    volatile long vfrHudUpdatedAtMs;

    final Object statusBuffersLock = new Object();
    final Deque<TimestampedStatus> warnings = new ArrayDeque<>(5);
    final Deque<TimestampedStatus> errors = new ArrayDeque<>(5);

    MavlinkPeerState(int systemId, Instant nowInstant, ZonedDateTime nowUtc) {
        this.systemId = systemId;
        this.connectedAt = nowUtc;
        this.lastSeenAt = nowUtc;
        this.lastSeenInstant = nowInstant;
    }

    String endpointString() {
        if (address instanceof InetSocketAddress inet) {
            return "udp://" + inet.getHostString() + ":" + inet.getPort() + " (sysId=" + systemId + ")";
        }
        return "udp://unknown (sysId=" + systemId + ")";
    }
}
