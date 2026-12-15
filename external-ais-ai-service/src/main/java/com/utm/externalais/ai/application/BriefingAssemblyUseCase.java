package com.utm.externalais.ai.application;

import com.utm.starter.ai.LlmReasoningClient;
import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import com.utm.starter.utils.LocaleUtils;
import com.utm.contracts.viewmodel.common.LocalizedMessageVm;
import com.utm.externalais.ai.api.viewmodel.briefing.AiAssessmentDecisionVm;
import com.utm.externalais.ai.api.viewmodel.briefing.BriefingRouteVm;
import com.utm.externalais.ai.api.viewmodel.briefing.BriefingSectionsVm;
import com.utm.externalais.ai.api.viewmodel.briefing.FlightAssessmentVm;
import com.utm.externalais.ai.api.viewmodel.briefing.FlightBriefingVm;
import com.utm.externalais.ai.domain.BriefingDomainModels.AirspacePathCheck;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingEvaluation;
import com.utm.externalais.ai.domain.BriefingDomainModels.BriefingPoint;
import com.utm.externalais.ai.domain.BriefingDomainModels.DeterministicAssessment;
import com.utm.externalais.ai.domain.BriefingDomainModels.DomainMessage;
import com.utm.externalais.ai.domain.BriefingDomainModels.NotamNotice;
import com.utm.externalais.ai.domain.BriefingDomainModels.TrafficContact;
import com.utm.externalais.ai.domain.BriefingDomainModels.WeatherSnapshot;
import com.utm.externalais.ai.domain.BriefingRiskEvaluator;
import com.utm.externalais.ai.application.AsyncContextSupport;
import com.utm.externalais.ai.api.viewmodel.client.AdsbAircraftClientVm;
import com.utm.externalais.ai.api.viewmodel.client.AirspaceCheckPathClientVm;
import com.utm.externalais.ai.api.viewmodel.client.FlightClientVm;
import com.utm.externalais.ai.api.viewmodel.client.HubClientVm;
import com.utm.externalais.ai.api.viewmodel.client.NotamItemClientVm;
import com.utm.externalais.ai.api.viewmodel.client.RoutePointVm;
import com.utm.externalais.ai.api.viewmodel.client.WeatherGoNoGoClientVm;
import com.utm.externalais.ai.application.port.AiInteropClientService;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Service
public class BriefingAssemblyUseCase {

    private final AiInteropClientService interopClient;
    private final LlmReasoningClient llmReasoningClient;
    private final BriefingRiskEvaluator riskEvaluator;

    public BriefingAssemblyUseCase(
            AiInteropClientService interopClient,
            LlmReasoningClient llmReasoningClient,
            BriefingRiskEvaluator riskEvaluator) {
        this.interopClient = interopClient;
        this.llmReasoningClient = llmReasoningClient;
        this.riskEvaluator = riskEvaluator;
    }

    public FlightBriefingVm getFlightBriefing(String flightId) {
        FlightClientVm flight = interopClient.getFlightById(flightId)
                .orElseThrow(() -> new NotFoundException(MessageCode.FLIGHT_NOT_FOUND, "id", flightId));

        SecurityContext callerContext = SecurityContextHolder.getContext();
        Locale callerLocale = LocaleUtils.currentLocale();
        double altM = flight.maxAltitudeM() != null
                ? flight.maxAltitudeM()
                : (flight.cruisingAltitudeM() != null ? flight.cruisingAltitudeM() : 120.0);

        HubClientVm depHub;
        HubClientVm arrHub;
        List<BriefingPoint> domainRoutePoints;
        List<RoutePointVm> routePoints;
        Optional<WeatherGoNoGoClientVm> weatherOpt;
        Optional<AirspaceCheckPathClientVm> airspaceOpt;
        List<AdsbAircraftClientVm> adsbList;
        List<NotamItemClientVm> notamList;

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<Optional<HubClientVm>> depHubFuture = flight.departureHubId() != null
                    ? CompletableFuture.supplyAsync(AsyncContextSupport.withExecutionContext(
                            callerContext, callerLocale, () -> interopClient.getHubById(flight.departureHubId())), executor)
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<HubClientVm>> arrHubFuture = flight.arrivalHubId() != null
                    ? (Objects.equals(flight.arrivalHubId(), flight.departureHubId()) ? depHubFuture
                            : CompletableFuture.supplyAsync(AsyncContextSupport.withExecutionContext(
                                    callerContext, callerLocale, () -> interopClient.getHubById(flight.arrivalHubId())), executor))
                    : CompletableFuture.completedFuture(Optional.empty());
            CompletableFuture<Optional<WeatherGoNoGoClientVm>> weatherFuture = CompletableFuture.supplyAsync(
                    AsyncContextSupport.withExecutionContext(callerContext, callerLocale,
                            () -> flight.departureHubId() != null
                                    ? interopClient.getWeatherGoNoGo(flight.departureHubId())
                                    : Optional.empty()),
                    executor);
            CompletableFuture<List<AdsbAircraftClientVm>> adsbFuture = CompletableFuture.supplyAsync(
                    AsyncContextSupport.withExecutionContext(callerContext, callerLocale, interopClient::getAdsbAircraft),
                    executor);
            CompletableFuture<List<NotamItemClientVm>> notamFuture = CompletableFuture.supplyAsync(
                    AsyncContextSupport.withExecutionContext(callerContext, callerLocale, interopClient::getNotams),
                    executor);

            depHub = AsyncContextSupport.joinUnchecked(depHubFuture).orElse(null);
            arrHub = AsyncContextSupport.joinUnchecked(arrHubFuture).orElse(null);
            domainRoutePoints = riskEvaluator.extractRoutePoints(
                    flight.plannedRoute() != null ? flight.plannedRoute().coordinates() : null,
                    depHub != null ? depHub.latitude() : null,
                    depHub != null ? depHub.longitude() : null,
                    arrHub != null ? arrHub.latitude() : null,
                    arrHub != null ? arrHub.longitude() : null,
                    altM);
            routePoints = domainRoutePoints.stream()
                    .map(p -> new RoutePointVm(p.lat(), p.lon(), p.altM()))
                    .toList();
            CompletableFuture<Optional<AirspaceCheckPathClientVm>> airspaceFuture = routePoints.isEmpty()
                    ? CompletableFuture.completedFuture(Optional.empty())
                    : CompletableFuture.supplyAsync(AsyncContextSupport.withExecutionContext(
                            callerContext, callerLocale, () -> interopClient.checkAirspacePath(routePoints)), executor);

            weatherOpt = AsyncContextSupport.joinUnchecked(weatherFuture);
            airspaceOpt = AsyncContextSupport.joinUnchecked(airspaceFuture);
            adsbList = AsyncContextSupport.joinUnchecked(adsbFuture);
            notamList = AsyncContextSupport.joinUnchecked(notamFuture);
        }

        BriefingEvaluation evaluation = riskEvaluator.evaluate(
                domainRoutePoints,
                altM,
                weatherOpt.map(w -> new WeatherSnapshot(
                        w.verdict(), w.flightCategory(), w.windSpeedMs(), w.nearestStation(), w.reasons())).orElse(null),
                airspaceOpt.map(a -> new AirspacePathCheck(a.safe(), a.violations())).orElse(null),
                adsbList.stream().map(ac -> new TrafficContact(
                        ac.hex(), ac.callsign(), ac.lat(), ac.lon(), ac.altitudeFt(), ac.onGround())).toList(),
                notamList.stream().map(n -> new NotamNotice(
                        n.id(), n.subject(), n.significance(), n.scope(), n.text(), n.effectiveEnd(),
                        n.permanent(), n.effectiveLowerFt(), n.latitude(), n.longitude(), n.radiusNm())).toList());

        return new FlightBriefingVm(
                flight.id(),
                flight.flightNumber(),
                evaluation.verdict(),
                new BriefingRouteVm(
                        depHub != null ? depHub.name() : flight.departureHubId(),
                        arrHub != null ? arrHub.name() : flight.arrivalHubId(),
                        routePoints,
                        altM),
                new BriefingSectionsVm(
                        evaluation.weatherSection(),
                        evaluation.airspaceSection(),
                        evaluation.trafficSection(),
                        evaluation.notamSection()),
                ZonedDateTime.now().toString());
    }

    public FlightAssessmentVm assessFlight(String flightId) {
        FlightBriefingVm briefing = getFlightBriefing(flightId);
        boolean aiEnabled = llmReasoningClient != null && llmReasoningClient.isEnabled();
        boolean vi = LocaleUtils.isVietnamese();

        AiAssessmentDecisionVm decision = null;
        if (aiEnabled) {
            String system = "You are a UAS pre-flight authorization officer for DROPS-UTM Vietnam. "
                    + "Reason over the deterministic evidence and return JSON with keys: "
                    + "decision (GO | GO_WITH_CONDITIONS | NO_GO), confidence (low | medium | high), "
                    + "blockingReasons (array of strings), conditions (array of strings), humanSummary (1-3 sentences). "
                    + "Any RED deterministic verdict, prohibited airspace breach, or NO_GO weather MUST be NO_GO."
                    + (vi
                            ? " Write blockingReasons, conditions, and humanSummary in concise, professional civil-aviation Vietnamese (Tiếng Việt), while keeping decision (GO | GO_WITH_CONDITIONS | NO_GO) and confidence (low | medium | high) enum values strictly in English."
                            : "");
            String user = String.format(
                    "Flight=%s, DeterministicVerdict=%s, Weather=%s, Airspace=%s, Traffic=%s, NOTAM=%s",
                    briefing.flightNumber(),
                    briefing.verdict(),
                    briefing.sections().weather(),
                    briefing.sections().airspace(),
                    briefing.sections().traffic(),
                    briefing.sections().notam());
            decision = llmReasoningClient.generateStructuredJson(system, user, AiAssessmentDecisionVm.class, 1024)
                    .orElse(null);
        }

        if (decision == null) {
            decision = toDecisionVm(riskEvaluator.buildDeterministicAssessment(
                    briefing.flightNumber(),
                    briefing.verdict(),
                    briefing.sections().weather(),
                    briefing.sections().airspace(),
                    briefing.sections().traffic()));
        }

        return new FlightAssessmentVm(
                briefing.flightId(),
                briefing.flightNumber(),
                aiEnabled,
                briefing.verdict(),
                llmReasoningClient != null ? llmReasoningClient.getDefaultModel() : "deterministic-rules",
                decision,
                briefing,
                ZonedDateTime.now().toString());
    }

    private static AiAssessmentDecisionVm toDecisionVm(DeterministicAssessment assessment) {
        List<LocalizedMessageVm> blockingMsgs = assessment.blockingMessages().stream()
                .map(BriefingAssemblyUseCase::toLocalizedVm)
                .toList();
        List<LocalizedMessageVm> conditionMsgs = assessment.conditionMessages().stream()
                .map(BriefingAssemblyUseCase::toLocalizedVm)
                .toList();
        DomainMessage sum = assessment.summaryMessage();
        LocalizedMessageVm summaryVm;
        if ("BRIEFING_SUMMARY_BLOCKED".equals(sum.key())) {
            summaryVm = new LocalizedMessageVm(
                    sum.key(),
                    Map.of("flightNumber", sum.params().get("flightNumber"), "items", blockingMsgs),
                    sum.defaultMessage());
        } else if ("BRIEFING_SUMMARY_CONDITIONS".equals(sum.key())) {
            summaryVm = new LocalizedMessageVm(
                    sum.key(),
                    Map.of("flightNumber", sum.params().get("flightNumber"), "items", conditionMsgs),
                    sum.defaultMessage());
        } else {
            summaryVm = toLocalizedVm(sum);
        }
        return new AiAssessmentDecisionVm(
                assessment.decision(),
                assessment.confidence(),
                assessment.blockingReasons(),
                assessment.conditions(),
                assessment.humanSummary(),
                blockingMsgs,
                conditionMsgs,
                summaryVm);
    }

    private static LocalizedMessageVm toLocalizedVm(DomainMessage msg) {
        return msg.params().isEmpty()
                ? new LocalizedMessageVm(msg.key(), msg.defaultMessage())
                : new LocalizedMessageVm(msg.key(), msg.params(), msg.defaultMessage());
    }
}
