package com.utm.telemetrygw.connectivity.infrastructure.mavlink;

import com.utm.telemetrygw.connectivity.domain.model.NormalizedTelemetryMessage;
import com.utm.telemetrygw.connectivity.infrastructure.mavlink.MavlinkPeerState.TimestampedStatus;
import io.dronefleet.mavlink.common.Attitude;
import io.dronefleet.mavlink.common.BatteryStatus;
import io.dronefleet.mavlink.common.GlobalPositionInt;
import io.dronefleet.mavlink.common.GpsRawInt;
import io.dronefleet.mavlink.common.RadioStatus;
import io.dronefleet.mavlink.common.Statustext;
import io.dronefleet.mavlink.common.SysStatus;
import io.dronefleet.mavlink.common.VfrHud;

import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

public class MavlinkTelemetryAssembler {

    private static final long STATUS_TEXT_TTL_MS = 30_000L;
    private static final long SENSOR_STALE_TTL_MS = 5_000L;
    private static final double DEFAULT_SIGNAL_STRENGTH_PCT = 100.0;

    private final AtomicLong messagesRoutedCount;
    private volatile Consumer<NormalizedTelemetryMessage> telemetryHandler;

    public MavlinkTelemetryAssembler(AtomicLong messagesRoutedCount) {
        this.messagesRoutedCount = messagesRoutedCount;
    }

    public void setTelemetryHandler(Consumer<NormalizedTelemetryMessage> telemetryHandler) {
        this.telemetryHandler = telemetryHandler;
    }

    public void recordAttitude(MavlinkPeerState peer, Attitude att, long nowMs) {
        peer.rollDeg = Math.toDegrees(att.roll());
        peer.pitchDeg = Math.toDegrees(att.pitch());
        double yawDeg = Math.toDegrees(att.yaw());
        peer.yawDeg = yawDeg < 0 ? yawDeg + 360.0 : yawDeg;
        peer.attitudeUpdatedAtMs = nowMs;
    }

    public void recordSysStatus(MavlinkPeerState peer, SysStatus sys, long nowMs) {
        if (sys.voltageBattery() > 0 && sys.voltageBattery() != 65535) {
            peer.batteryVoltage = sys.voltageBattery() / 1000.0;
            peer.batteryVoltageUpdatedAtMs = nowMs;
        }
        if (sys.batteryRemaining() >= 0 && sys.batteryRemaining() <= 100) {
            peer.batteryPercentage = (double) sys.batteryRemaining();
            peer.batteryPctUpdatedAtMs = nowMs;
        }
        if (sys.currentBattery() >= 0) {
            peer.batteryDischargeRate = sys.currentBattery() / 100.0;
            peer.batteryDischargeUpdatedAtMs = nowMs;
        }
    }

    public void recordBatteryStatus(MavlinkPeerState peer, BatteryStatus bat, long nowMs) {
        // Isolate primary propulsion battery pack (id == 0) so auxiliary/payload packs do not overwrite SoC.
        if (bat.id() != 0) {
            return;
        }
        if (bat.batteryRemaining() >= 0 && bat.batteryRemaining() <= 100) {
            peer.batteryPercentage = (double) bat.batteryRemaining();
            peer.batteryPctUpdatedAtMs = nowMs;
        }
        if (bat.temperature() != Short.MAX_VALUE) {
            peer.batteryTemperature = bat.temperature() / 100.0;
            peer.batteryTempUpdatedAtMs = nowMs;
        }
    }

    public void recordGpsRawInt(MavlinkPeerState peer, GpsRawInt gps, long nowMs) {
        boolean updated = false;
        if (gps.satellitesVisible() != 255) {
            peer.gpsSatellites = gps.satellitesVisible();
            updated = true;
        }
        if (gps.eph() != 65535) {
            peer.gpsHdop = gps.eph() / 100.0;
            updated = true;
        }
        if (updated) {
            peer.gpsUpdatedAtMs = nowMs;
        }
    }

    public void recordRadioStatus(MavlinkPeerState peer, RadioStatus radio, long nowMs) {
        int rssi = radio.rssi();
        if (rssi >= 0 && rssi <= 254) {
            peer.signalStrength = Math.max(0.0, Math.min(100.0, (rssi / 254.0) * 100.0));
            peer.radioUpdatedAtMs = nowMs;
        }
    }

    public void recordVfrHud(MavlinkPeerState peer, VfrHud hud, long nowMs) {
        peer.fallbackSpeed = (double) hud.groundspeed();
        peer.fallbackHeading = (double) hud.heading();
        peer.fallbackVerticalSpeed = (double) hud.climb();
        peer.vfrHudUpdatedAtMs = nowMs;
    }

    public void recordStatusText(MavlinkPeerState peer, Statustext st, long nowMs) {
        String text = st.text() != null ? st.text().replace("\0", "").trim() : "";
        if (text.isBlank()) {
            return;
        }
        int sev = st.severity() != null ? st.severity().value() : 6;
        synchronized (peer.statusBuffersLock) {
            if (sev <= 3) {
                pruneExpiredStatuses(peer.errors, nowMs);
                pushBounded(peer.errors, new TimestampedStatus(text, nowMs), 5);
            } else if (sev == 4) {
                pruneExpiredStatuses(peer.warnings, nowMs);
                pushBounded(peer.warnings, new TimestampedStatus(text, nowMs), 5);
            }
        }
    }

    public void handleGlobalPositionInt(
            MavlinkPeerState peer,
            GlobalPositionInt pos,
            long nowMs,
            ZonedDateTime nowUtc) {
        double lat = pos.lat() / 1e7;
        double lon = pos.lon() / 1e7;
        double altMsl = pos.alt() / 1000.0;
        double altAgl = pos.relativeAlt() / 1000.0;
        double vx = pos.vx() / 100.0;
        double vy = pos.vy() / 100.0;
        double vz = pos.vz() / 100.0;
        double speed = Math.hypot(vx, vy);

        boolean vfrFresh = isSensorFresh(peer.vfrHudUpdatedAtMs, nowMs);
        Double fallbackSpeed = vfrFresh ? peer.fallbackSpeed : null;
        Double fallbackHeading = vfrFresh ? peer.fallbackHeading : null;
        Double fallbackVerticalSpeed = vfrFresh ? peer.fallbackVerticalSpeed : null;

        double verticalSpeed = (pos.vz() != 0 || fallbackVerticalSpeed == null) ? -vz : fallbackVerticalSpeed;
        Double heading = pos.hdg() != 65535 ? pos.hdg() / 100.0 : fallbackHeading;

        peer.latitude = lat;
        peer.longitude = lon;
        peer.altitudeMsl = altMsl;
        peer.altitudeAgl = altAgl;
        peer.hasPosition = true;

        if (peer.deviceId == null || peer.droneId == null) {
            peer.pendingInitialPosition.set(pos);
            if (peer.deviceId == null || peer.droneId == null) {
                return;
            }
            if (peer.pendingInitialPosition.getAndSet(null) == null) {
                return;
            }
        }

        List<String> warningsCopy;
        List<String> errorsCopy;
        synchronized (peer.statusBuffersLock) {
            pruneExpiredStatuses(peer.warnings, nowMs);
            pruneExpiredStatuses(peer.errors, nowMs);
            warningsCopy = extractStatusTexts(peer.warnings);
            errorsCopy = extractStatusTexts(peer.errors);
        }

        boolean attitudeFresh = isSensorFresh(peer.attitudeUpdatedAtMs, nowMs);
        Double pitchDeg = attitudeFresh ? peer.pitchDeg : null;
        Double rollDeg = attitudeFresh ? peer.rollDeg : null;
        Double yawDeg = attitudeFresh && peer.yawDeg != null ? peer.yawDeg : heading;

        Double batteryPct = isSensorFresh(peer.batteryPctUpdatedAtMs, nowMs) ? peer.batteryPercentage : null;
        Double batteryVoltage = isSensorFresh(peer.batteryVoltageUpdatedAtMs, nowMs) ? peer.batteryVoltage : null;
        Double batteryTemp = isSensorFresh(peer.batteryTempUpdatedAtMs, nowMs) ? peer.batteryTemperature : null;
        Double batteryDischarge = isSensorFresh(peer.batteryDischargeUpdatedAtMs, nowMs) ? peer.batteryDischargeRate : null;

        boolean gpsFresh = isSensorFresh(peer.gpsUpdatedAtMs, nowMs);
        Double gpsHdop = gpsFresh ? peer.gpsHdop : null;
        Integer gpsSatellites = gpsFresh ? peer.gpsSatellites : null;

        Double signalStrength;
        if (peer.radioUpdatedAtMs == 0L) {
            signalStrength = DEFAULT_SIGNAL_STRENGTH_PCT;
        } else if (isSensorFresh(peer.radioUpdatedAtMs, nowMs)) {
            signalStrength = peer.signalStrength;
        } else {
            signalStrength = null;
        }

        NormalizedTelemetryMessage normalized = new NormalizedTelemetryMessage(
                peer.deviceId,
                peer.deviceIdentifier,
                peer.droneId,
                "mavlink",
                lat, lon, altMsl, altAgl,
                speed > 0 || fallbackSpeed == null ? speed : fallbackSpeed,
                verticalSpeed,
                heading,
                pitchDeg, rollDeg, yawDeg,
                batteryPct, batteryVoltage, batteryTemp, batteryDischarge,
                signalStrength, gpsHdop, gpsSatellites,
                peer.flightMode, peer.systemStatus, peer.armed,
                warningsCopy, errorsCopy, nowUtc);

        messagesRoutedCount.incrementAndGet();
        Consumer<NormalizedTelemetryMessage> handler = this.telemetryHandler;
        if (handler != null) {
            handler.accept(normalized);
        }
    }

    private static boolean isSensorFresh(long updatedAtMs, long nowMs) {
        return updatedAtMs > 0L && (nowMs - updatedAtMs) <= SENSOR_STALE_TTL_MS;
    }

    private static void pruneExpiredStatuses(Deque<TimestampedStatus> deque, long nowMs) {
        while (!deque.isEmpty() && (nowMs - deque.peekFirst().recordedAtMs()) > STATUS_TEXT_TTL_MS) {
            deque.pollFirst();
        }
    }

    private static List<String> extractStatusTexts(Deque<TimestampedStatus> deque) {
        if (deque.isEmpty()) {
            return null;
        }
        List<String> copy = new ArrayList<>(deque.size());
        for (TimestampedStatus item : deque) {
            copy.add(item.text());
        }
        return copy;
    }

    private static <T> void pushBounded(Deque<T> deque, T item, int maxSize) {
        if (deque.size() >= maxSize) {
            deque.pollFirst();
        }
        deque.offerLast(item);
    }
}
