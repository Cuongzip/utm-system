package com.utm.intelligence.foresight.application;

import com.utm.intelligence.foresight.application.ForesightAltitudeTimerSupport.ActivationOutcome;
import com.utm.intelligence.foresight.application.port.ForesightStateStore;
import com.utm.intelligence.foresight.domain.model.ForesightConstants;
import com.utm.intelligence.foresight.domain.model.ForesightDomainModels.ActiveManeuverOverride;
import com.utm.intelligence.shared.application.AsyncContextSupport;
import com.utm.intelligence.shared.port.IntelligenceInteropClientService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Component
@Slf4j
public class ForesightResumeTimerCoordinator {

    private final IntelligenceInteropClientService interopClient;
    private final ForesightStateStore stateStore;
    private final ForesightAltitudeTimerSupport timerSupport;
    private final Clock clock;
    private final boolean scheduleWallClockResumeTimers;
    private final ScheduledExecutorService maneuverScheduler;
    private final Map<String, ScheduledFuture<?>> scheduledManeuverFutures = new ConcurrentHashMap<>();

    public ForesightResumeTimerCoordinator(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            ForesightAltitudeTimerSupport timerSupport,
            Clock clock) {
        this(interopClient, stateStore, timerSupport, clock, true);
    }

    private ForesightResumeTimerCoordinator(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            ForesightAltitudeTimerSupport timerSupport,
            Clock clock,
            boolean scheduleWallClockResumeTimers) {
        this.interopClient = interopClient;
        this.stateStore = stateStore;
        this.timerSupport = timerSupport;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.scheduleWallClockResumeTimers = scheduleWallClockResumeTimers;
        this.maneuverScheduler = scheduleWallClockResumeTimers
                ? Executors.newScheduledThreadPool(4, Thread.ofVirtual().name("foresight-maneuver-", 0).factory())
                : null;
    }

    public static ForesightResumeTimerCoordinator create(
            IntelligenceInteropClientService interopClient,
            ForesightStateStore stateStore,
            ForesightAltitudeTimerSupport timerSupport,
            Clock clock,
            boolean scheduleWallClockResumeTimers) {
        return new ForesightResumeTimerCoordinator(
                interopClient, stateStore, timerSupport, clock, scheduleWallClockResumeTimers);
    }

    public boolean isWallClockSchedulingEnabled() {
        return scheduleWallClockResumeTimers;
    }

    public ScheduledFuture<?> scheduleWatchdog(Runnable tickTask, long initialDelaySec, long delaySec) {
        if (maneuverScheduler == null) {
            return null;
        }
        return maneuverScheduler.scheduleWithFixedDelay(tickTask, initialDelaySec, delaySec, TimeUnit.SECONDS);
    }

    public void scheduleDelayedResume(
            String objectId, String droneId, String flightId, ActiveManeuverOverride expectedOverride, long delaySec) {
        if (!scheduleWallClockResumeTimers || maneuverScheduler == null) {
            return;
        }
        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
        ScheduledFuture<?> future = maneuverScheduler.schedule(
                () -> AsyncContextSupport.runWithFallbackAuth(callerAuth, () -> {
                    if (stateStore.removeManeuverOverride(objectId, expectedOverride)) {
                        scheduledManeuverFutures.remove(objectId);
                        interopClient.sendDroneCommand(droneId, flightId, "RESUME", 1, Map.of());
                    }
                }), delaySec, TimeUnit.SECONDS);
        scheduledManeuverFutures.put(objectId, future);
    }

    public void scheduleAltitudeClearOfConflictResume(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseAltM, long startedAtMs, ActiveManeuverOverride altOverride) {
        if (!scheduleWallClockResumeTimers || maneuverScheduler == null) {
            return;
        }
        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
        AtomicReference<ScheduledFuture<?>> selfFutureRef = new AtomicReference<>();
        ScheduledFuture<?> future = maneuverScheduler.scheduleAtFixedRate(
                () -> AsyncContextSupport.runWithFallbackAuth(callerAuth, () -> {
                    boolean finished = tryResumeAltitudeIfClear(
                            objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs, altOverride);
                    if (finished) {
                        cancelSelf(objectId, selfFutureRef.get());
                    }
                }),
                ForesightConstants.ALTITUDE_RESUME_MIN_HOLD_SEC,
                ForesightConstants.ALTITUDE_RESUME_POLL_SEC,
                TimeUnit.SECONDS);
        registerAndGuardOverride(objectId, altOverride, selfFutureRef, future);
    }

    public void scheduleArmedAltitudeActivation(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double targetAltM, double baseCruiseAltM, int leadSec, long activateAtMs,
            ActiveManeuverOverride armedOverride) {
        if (!scheduleWallClockResumeTimers || maneuverScheduler == null) {
            return;
        }
        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
        AtomicReference<ScheduledFuture<?>> selfFutureRef = new AtomicReference<>();
        ScheduledFuture<?> future = maneuverScheduler.scheduleAtFixedRate(
                () -> AsyncContextSupport.runWithFallbackAuth(callerAuth, () -> {
                    ActivationOutcome outcome = tryActivateArmedAltitude(
                            objectId, droneId, flightId, partnerFlightId,
                            targetAltM, baseCruiseAltM, leadSec, activateAtMs, armedOverride);
                    if (outcome.finished()) {
                        cancelSelf(objectId, selfFutureRef.get());
                        if (outcome.executedOverride() != null) {
                            scheduleAltitudeClearOfConflictResume(
                                    objectId, droneId, flightId, partnerFlightId, baseCruiseAltM,
                                    outcome.executedOverride().startedAtMs(), outcome.executedOverride());
                        }
                    }
                }),
                ForesightConstants.ALTITUDE_ARMED_POLL_SEC,
                ForesightConstants.ALTITUDE_ARMED_POLL_SEC,
                TimeUnit.SECONDS);
        registerAndGuardOverride(objectId, armedOverride, selfFutureRef, future);
    }

    public void scheduleSpeedClearOfConflictRestore(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseSpeedMps, long startedAtMs, ActiveManeuverOverride speedOverride) {
        if (!scheduleWallClockResumeTimers || maneuverScheduler == null) {
            return;
        }
        Authentication callerAuth = SecurityContextHolder.getContext().getAuthentication();
        AtomicReference<ScheduledFuture<?>> selfFutureRef = new AtomicReference<>();
        ScheduledFuture<?> future = maneuverScheduler.scheduleAtFixedRate(
                () -> AsyncContextSupport.runWithFallbackAuth(callerAuth, () -> {
                    boolean finished = tryRestoreSpeedIfClear(
                            objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps, startedAtMs, speedOverride);
                    if (finished) {
                        cancelSelf(objectId, selfFutureRef.get());
                    }
                }),
                ForesightConstants.SPEED_RESTORE_MIN_HOLD_SEC,
                ForesightConstants.SPEED_RESTORE_POLL_SEC,
                TimeUnit.SECONDS);
        registerAndGuardOverride(objectId, speedOverride, selfFutureRef, future);
    }

    public boolean evaluateScheduledAltitudeResumeNow(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseAltM, long startedAtMs) {
        ActiveManeuverOverride current = stateStore.getManeuverOverride(objectId);
        if (current == null || !"altitude".equals(current.kind())) {
            return true;
        }
        return timerSupport.evaluateAltitudeResumeDecision(
                objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs, current);
    }

    public boolean evaluateScheduledAltitudeActivationNow(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double targetAltM, double baseCruiseAltM, int leadSec, long activateAtMs) {
        ActiveManeuverOverride current = stateStore.getManeuverOverride(objectId);
        if (current == null || !current.armed() || !"altitude".equals(current.kind())) {
            return true;
        }
        ActivationOutcome outcome = timerSupport.evaluateAltitudeActivationDecision(
                objectId, droneId, flightId, partnerFlightId, targetAltM, baseCruiseAltM,
                leadSec, activateAtMs, current, scheduleWallClockResumeTimers);
        if (outcome.executedOverride() != null) {
            scheduleAltitudeClearOfConflictResume(
                    objectId, droneId, flightId, partnerFlightId, baseCruiseAltM,
                    outcome.executedOverride().startedAtMs(), outcome.executedOverride());
        }
        return outcome.finished();
    }

    public boolean evaluateScheduledSpeedRestoreNow(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseSpeedMps, long startedAtMs) {
        ActiveManeuverOverride current = stateStore.getManeuverOverride(objectId);
        if (current == null || !"speed".equals(current.kind())) {
            return true;
        }
        return timerSupport.evaluateSpeedRestoreDecision(
                objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps, startedAtMs, current);
    }

    public void cancelScheduledManeuverForObject(String objectId) {
        if (objectId == null) return;
        stateStore.removeArmedClearPollCount(objectId);
        ScheduledFuture<?> prev = scheduledManeuverFutures.remove(objectId);
        if (prev != null) prev.cancel(false);
    }

    public void cancelAllScheduledManeuvers() {
        for (ScheduledFuture<?> future : scheduledManeuverFutures.values()) {
            if (future != null) future.cancel(false);
        }
        scheduledManeuverFutures.clear();
    }

    public void shutdown() {
        cancelAllScheduledManeuvers();
        if (maneuverScheduler != null) {
            maneuverScheduler.shutdownNow();
        }
    }

    private boolean tryResumeAltitudeIfClear(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseAltM, long startedAtMs, ActiveManeuverOverride expectedOverride) {
        try {
            return timerSupport.evaluateAltitudeResumeDecision(
                    objectId, droneId, flightId, partnerFlightId, baseCruiseAltM, startedAtMs, expectedOverride);
        } catch (Exception ex) {
            log.warn("Failed evaluating Clear-of-Conflict RESUME for {}: {}", objectId, ex.getMessage());
            if (Math.max(0L, clock.millis() - startedAtMs) >= ForesightConstants.ALTITUDE_RESUME_MAX_WAIT_SEC * 1000L) {
                stateStore.removeManeuverOverride(objectId, expectedOverride);
                return true;
            }
            return false;
        }
    }

    private ActivationOutcome tryActivateArmedAltitude(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double targetAltM, double baseCruiseAltM, int leadSec, long activateAtMs,
            ActiveManeuverOverride expectedOverride) {
        try {
            return timerSupport.evaluateAltitudeActivationDecision(
                    objectId, droneId, flightId, partnerFlightId, targetAltM, baseCruiseAltM,
                    leadSec, activateAtMs, expectedOverride, scheduleWallClockResumeTimers);
        } catch (Exception ex) {
            log.warn("Failed evaluating armed tactical altitude activation for {}: {}", objectId, ex.getMessage());
            if (clock.millis() >= expectedOverride.expiresAtMs()) {
                stateStore.removeArmedClearPollCount(objectId);
                stateStore.removeManeuverOverride(objectId, expectedOverride);
                return new ActivationOutcome(true, null);
            }
            return new ActivationOutcome(false, null);
        }
    }

    private boolean tryRestoreSpeedIfClear(
            String objectId, String droneId, String flightId, String partnerFlightId,
            double baseCruiseSpeedMps, long startedAtMs, ActiveManeuverOverride expectedOverride) {
        try {
            return timerSupport.evaluateSpeedRestoreDecision(
                    objectId, droneId, flightId, partnerFlightId, baseCruiseSpeedMps, startedAtMs, expectedOverride);
        } catch (Exception ex) {
            log.warn("Failed evaluating Clear-of-Conflict speed restore for {}: {}", objectId, ex.getMessage());
            if (Math.max(0L, clock.millis() - startedAtMs) >= ForesightConstants.SPEED_RESTORE_MAX_WAIT_SEC * 1000L) {
                stateStore.removeManeuverOverride(objectId, expectedOverride);
                return true;
            }
            return false;
        }
    }

    private void registerAndGuardOverride(
            String objectId, ActiveManeuverOverride expected,
            AtomicReference<ScheduledFuture<?>> ref, ScheduledFuture<?> future) {
        ref.set(future);
        scheduledManeuverFutures.put(objectId, future);
        if (!expected.equals(stateStore.getManeuverOverride(objectId))) {
            scheduledManeuverFutures.remove(objectId, future);
            future.cancel(false);
        }
    }

    private void cancelSelf(String objectId, ScheduledFuture<?> self) {
        if (self != null) {
            scheduledManeuverFutures.remove(objectId, self);
            self.cancel(false);
        }
    }
}
