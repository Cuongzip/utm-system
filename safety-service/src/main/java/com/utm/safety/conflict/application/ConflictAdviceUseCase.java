package com.utm.safety.conflict.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.commonlibrary.utils.LocaleUtils;
import com.utm.commonlibrary.viewmodel.common.LocalizedMessageVm;
import com.utm.safety.conflict.api.viewmodel.client.FlightBriefVm;
import com.utm.safety.conflict.api.viewmodel.client.TelemetryBriefVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ConflictResolutionAdviceVm;
import com.utm.safety.conflict.api.viewmodel.conflict.ResolutionAdviceOptionVm;
import com.utm.safety.conflict.domain.model.ConflictType;
import com.utm.safety.conflict.domain.model.EncounterGeometry;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.AdviceOptionPlan;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.LateralBypassCandidates;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.LateralBypassPlan;
import com.utm.safety.conflict.domain.model.ResolutionAdviceModels.LocalizedDescriptor;
import com.utm.safety.conflict.domain.policy.ResolutionRuleAdvisor;
import com.utm.safety.conflict.domain.policy.SeraPriorityPolicy;
import com.utm.safety.conflict.infrastructure.client.ConflictAirspaceClient;
import com.utm.safety.conflict.infrastructure.client.ConflictFlightClient;
import com.utm.safety.conflict.infrastructure.client.ConflictLlmAdviceClient;
import com.utm.safety.conflict.infrastructure.client.ConflictLlmAdviceClient.LlmAdviceEnrichment;
import com.utm.safety.conflict.infrastructure.client.ConflictTelemetryClient;
import com.utm.safety.conflict.infrastructure.persistence.entity.Conflict;
import com.utm.safety.conflict.infrastructure.persistence.repository.ConflictRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

@Service
@Slf4j
public class ConflictAdviceUseCase {

    private final ConflictRepository conflictRepository;
    private final ConflictFlightClient flightClient;
    private final ConflictTelemetryClient telemetryClient;
    private final ConflictAirspaceClient airspaceClient;
    private final ConflictLlmAdviceClient llmAdviceClient;
    private final ConflictDomainAdapter domainAdapter;
    private final SeraPriorityPolicy seraPriorityPolicy;
    private final ResolutionRuleAdvisor resolutionRuleAdvisor;

    public ConflictAdviceUseCase(
            ConflictRepository conflictRepository,
            ConflictFlightClient flightClient,
            ConflictTelemetryClient telemetryClient,
            ConflictAirspaceClient airspaceClient,
            ConflictLlmAdviceClient llmAdviceClient,
            ConflictDomainAdapter domainAdapter,
            SeraPriorityPolicy seraPriorityPolicy,
            ResolutionRuleAdvisor resolutionRuleAdvisor) {
        this.conflictRepository = conflictRepository;
        this.flightClient = flightClient;
        this.telemetryClient = telemetryClient;
        this.airspaceClient = airspaceClient;
        this.llmAdviceClient = llmAdviceClient;
        this.domainAdapter = domainAdapter;
        this.seraPriorityPolicy = seraPriorityPolicy;
        this.resolutionRuleAdvisor = resolutionRuleAdvisor;
    }

    public ConflictResolutionAdviceVm getResolutionAdvice(String conflictId) {
        Conflict conflict = conflictRepository.findById(conflictId)
                .orElseThrow(() -> new NotFoundException(MessageCode.CONFLICT_NOT_FOUND, "id", conflictId));
        boolean vi = LocaleUtils.isVietnamese();
        FlightBriefVm primaryFlight = null;
        FlightBriefVm secondaryFlight = null;
        TelemetryBriefVm primaryTel = null;
        TelemetryBriefVm secondaryTel = null;
        SecurityContext sc = SecurityContextHolder.getContext();
        LocaleContext lc = LocaleContextHolder.getLocaleContext();
        String pId = conflict.getPrimaryFlightId();
        String sId = conflict.getSecondaryFlightId();
        if (flightClient != null || telemetryClient != null) {
            try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
                Future<FlightBriefVm> pf = flightClient != null
                        ? submitWithContext(ex, sc, lc, () -> flightClient.getFlightById(pId)) : null;
                Future<FlightBriefVm> sf = flightClient != null && sId != null
                        ? submitWithContext(ex, sc, lc, () -> flightClient.getFlightById(sId)) : null;
                Future<TelemetryBriefVm> pt = telemetryClient != null
                        ? submitWithContext(ex, sc, lc, () -> telemetryClient.getLatestTelemetry(pId)) : null;
                Future<TelemetryBriefVm> st = telemetryClient != null && sId != null
                        ? submitWithContext(ex, sc, lc, () -> telemetryClient.getLatestTelemetry(sId)) : null;
                primaryFlight = pf != null ? awaitOrNull(pf, "primary flight brief") : null;
                secondaryFlight = sf != null ? awaitOrNull(sf, "secondary flight brief") : null;
                primaryTel = pt != null ? awaitOrNull(pt, "primary telemetry") : null;
                secondaryTel = st != null ? awaitOrNull(st, "secondary telemetry") : null;
            }
        }

        boolean isAirspaceOrGeofence = conflict.getConflictType() == ConflictType.AIRSPACE_BREACH
                || conflict.getConflictType() == ConflictType.GEOFENCE_VIOLATION
                || conflict.getSecondaryFlightId() == null;
        SeraPriorityPolicy.Decision sera = null;
        String encounterGeomVal = conflict.getEncounterGeometry() != null
                ? conflict.getEncounterGeometry().getValue()
                : (isAirspaceOrGeofence ? EncounterGeometry.AIRSPACE_OR_SINGLE.getValue() : null);
        String giveWayFlightId = conflict.getGiveWayFlightId();
        String rightOfWayRule = conflict.getRightOfWayRule();

        if (!isAirspaceOrGeofence) {
            FlightBriefVm pBrief = primaryFlight != null ? primaryFlight : new FlightBriefVm(pId, pId, null, conflict.getHubId());
            FlightBriefVm sBrief = secondaryFlight != null ? secondaryFlight : new FlightBriefVm(sId, sId, null, conflict.getHubId());
            sera = seraPriorityPolicy.evaluate(
                    seraPriorityPolicy.participant(domainAdapter.toFlightCandidate(pBrief), domainAdapter.toTelemetrySample(primaryTel), false),
                    seraPriorityPolicy.participant(domainAdapter.toFlightCandidate(sBrief), domainAdapter.toTelemetrySample(secondaryTel), false));
            if (sera.encounterGeometry() != EncounterGeometry.UNKNOWN) {
                encounterGeomVal = sera.encounterGeometry().getValue();
                giveWayFlightId = sera.giveWayFlightId();
                rightOfWayRule = sera.rightOfWayRule();
            } else if (giveWayFlightId == null) {
                giveWayFlightId = pId;
                rightOfWayRule = sera.rightOfWayRule();
            }
        } else {
            encounterGeomVal = EncounterGeometry.AIRSPACE_OR_SINGLE.getValue();
            giveWayFlightId = pId;
            rightOfWayRule = rightOfWayRule != null ? rightOfWayRule : "AIRSPACE_COMPLIANCE";
        }

        boolean secondaryYields = !isAirspaceOrGeofence && sId != null && sId.equals(giveWayFlightId);
        FlightBriefVm actingFlight = secondaryYields ? secondaryFlight : primaryFlight;
        TelemetryBriefVm actingTel = secondaryYields ? secondaryTel : primaryTel;
        TelemetryBriefVm partnerTel = secondaryYields ? primaryTel : secondaryTel;
        String actingFlightId = giveWayFlightId != null ? giveWayFlightId : pId;

        double currentAlt = (actingTel != null && actingTel.effectiveAltitudeM() != null && actingTel.effectiveAltitudeM() > 5.0)
                ? actingTel.effectiveAltitudeM() : (conflict.getAltitude() != null ? conflict.getAltitude() : 60.0);
        double recommendedAlt = resolutionRuleAdvisor.chooseSafeVerticalTarget(
                currentAlt, partnerTel != null ? partnerTel.effectiveAltitudeM() : null);
        double baseLat = (actingTel != null && actingTel.latitude() != null)
                ? actingTel.latitude() : (conflict.getLocationLat() != null ? conflict.getLocationLat() : 10.7769);
        double baseLon = (actingTel != null && actingTel.longitude() != null)
                ? actingTel.longitude() : (conflict.getLocationLon() != null ? conflict.getLocationLon() : 106.7009);
        double headingDeg = (actingTel != null && actingTel.heading() != null)
                ? actingTel.heading() : resolutionRuleAdvisor.extractRouteHeadingDeg(domainAdapter.toFlightCandidate(actingFlight), 90.0);
        double speedMps = (actingTel != null && actingTel.speed() != null && actingTel.speed() >= 5.0) ? actingTel.speed() : 15.0;
        int tcpa = (conflict.getTimeToConflictSec() != null && conflict.getTimeToConflictSec() > 0) ? conflict.getTimeToConflictSec() : 45;

        LateralBypassCandidates cand = resolutionRuleAdvisor.computeLateralBypassCandidates(
                baseLat, baseLon, headingDeg, speedMps, isAirspaceOrGeofence);
        Boolean[] safety = evaluateBypassSafety(baseLat, baseLon, currentAlt, cand, isAirspaceOrGeofence);
        LateralBypassPlan bypass = resolutionRuleAdvisor.selectOptimalLateralBypass(
                cand, conflict.getLocationLat(), conflict.getLocationLon(), speedMps,
                domainAdapter.toTelemetrySample(partnerTel), isAirspaceOrGeofence,
                sera != null ? sera.encounterGeometry() : conflict.getEncounterGeometry(), safety[0], safety[1]);

        List<AdviceOptionPlan> plans = resolutionRuleAdvisor.buildDeterministicOptions(
                isAirspaceOrGeofence, actingFlightId, currentAlt, recommendedAlt, headingDeg, speedMps,
                tcpa, bypass, sera != null && sera.bothMustAlterRight());
        List<ResolutionAdviceOptionVm> options = plans.stream().map(this::toOptionVm).toList();
        LocalizedMessageVm defaultSummaryMsg = toLocalizedVm(
                resolutionRuleAdvisor.buildGeometrySummary(conflict.getSeparationDistance(), currentAlt, headingDeg, speedMps, tcpa));

        LlmAdviceEnrichment ai = llmAdviceClient != null ? llmAdviceClient.refineAdvice(
                conflict.getConflictType() != null ? conflict.getConflictType().getValue() : null,
                conflict.getSeverity() != null ? conflict.getSeverity().getValue() : null,
                options, defaultSummaryMsg, vi) : null;
        return new ConflictResolutionAdviceVm(
                conflict.getId(), pId, sId,
                conflict.getConflictType() != null ? conflict.getConflictType().getValue() : null,
                conflict.getSeverity() != null ? conflict.getSeverity().getValue() : null,
                ai != null ? ai.options() : options, ZonedDateTime.now(),
                ai != null ? "ai" : "deterministic",
                ai != null ? ai.summary() : defaultSummaryMsg.defaultMessage(),
                ai != null ? ai.summaryMessage() : defaultSummaryMsg,
                encounterGeomVal, giveWayFlightId, rightOfWayRule);
    }

    private Boolean[] evaluateBypassSafety(
            double baseLat, double baseLon, double alt, LateralBypassCandidates c, boolean isAirspace) {
        if (airspaceClient == null) return new Boolean[]{null, null};
        SecurityContext sc = SecurityContextHolder.getContext();
        LocaleContext lc = LocaleContextHolder.getLocaleContext();
        try (ExecutorService ex = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<Boolean> rf = submitWithContext(ex, sc, lc,
                    () -> airspaceClient.checkPathOrPointSafe(baseLat, baseLon, c.rightPoint().lat(), c.rightPoint().lon(), alt));
            Future<Boolean> lf = submitWithContext(ex, sc, lc,
                    () -> airspaceClient.checkPathOrPointSafe(baseLat, baseLon, c.leftPoint().lat(), c.leftPoint().lon(), alt));
            Boolean rightSafe = awaitOrNull(rf, "right bypass airspace check");
            Boolean leftSafe = awaitOrNull(lf, "left bypass airspace check");
            if (isAirspace && Boolean.FALSE.equals(rightSafe) && Boolean.FALSE.equals(leftSafe)) {
                Future<Boolean> rEnd = submitWithContext(ex, sc, lc,
                        () -> airspaceClient.checkPointSafe(c.rightPoint().lat(), c.rightPoint().lon(), alt));
                Future<Boolean> lEnd = submitWithContext(ex, sc, lc,
                        () -> airspaceClient.checkPointSafe(c.leftPoint().lat(), c.leftPoint().lon(), alt));
                rightSafe = awaitOrNull(rEnd, "right bypass endpoint check");
                leftSafe = awaitOrNull(lEnd, "left bypass endpoint check");
            }
            return new Boolean[]{rightSafe, leftSafe};
        }
    }

    private ResolutionAdviceOptionVm toOptionVm(AdviceOptionPlan p) {
        return new ResolutionAdviceOptionVm(p.strategy(), p.rank(), p.commandType(), p.recommendedActions(),
                p.expectedSeparationGainM(), p.estimatedDelaySeconds(), p.rationale(), toLocalizedVm(p.rationaleDescriptor()));
    }

    private LocalizedMessageVm toLocalizedVm(LocalizedDescriptor d) {
        if (d == null) return null;
        return d.params() == null || d.params().isEmpty()
                ? new LocalizedMessageVm(d.code(), d.defaultMessage())
                : new LocalizedMessageVm(d.code(), d.params(), d.defaultMessage());
    }

    private static <T> Future<T> submitWithContext(
            ExecutorService ex, SecurityContext sc, LocaleContext lc, Callable<T> task) {
        return ex.submit(() -> {
            SecurityContextHolder.setContext(sc);
            LocaleContextHolder.setLocaleContext(lc);
            try { return task.call(); } finally {
                SecurityContextHolder.clearContext();
                LocaleContextHolder.resetLocaleContext();
            }
        });
    }

    private <T> T awaitOrNull(Future<T> future, String label) {
        try { return future.get(); }
        catch (InterruptedException ie) { Thread.currentThread().interrupt(); return null; }
        catch (ExecutionException ee) {
            log.debug("Parallel {} failed: {}", label, ee.getCause() != null ? ee.getCause().getMessage() : ee.getMessage());
            return null;
        }
    }
}
