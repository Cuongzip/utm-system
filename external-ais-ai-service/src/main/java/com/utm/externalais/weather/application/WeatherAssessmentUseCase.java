package com.utm.externalais.weather.application;

import com.utm.contracts.constants.MessageCode;
import com.utm.contracts.exception.NotFoundException;
import com.utm.contracts.viewmodel.common.LocalizedMessageVm;
import com.utm.externalais.weather.api.viewmodel.client.HubBriefVm;
import com.utm.externalais.weather.api.viewmodel.weather.CurrentWeatherVm;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.SigmetReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.TafReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherAlertVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherForecastVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;
import com.utm.externalais.weather.domain.model.AerodromeCoord;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.CurrentConditionsInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.GoNoGoAssessment;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.MetarInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.ReasonEntry;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.SigmetInput;
import com.utm.externalais.weather.domain.policy.GoNoGoAssessmentPolicy;
import com.utm.externalais.weather.infrastructure.client.AwcClient;
import com.utm.externalais.weather.infrastructure.client.HubClientService;
import com.utm.externalais.weather.infrastructure.client.OpenMeteoClient;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

@Service
public class WeatherAssessmentUseCase {

    private static final long HUB_CACHE_TTL_MS = 300_000L;
    private static final int MAX_HUB_CACHE_ENTRIES = 512;
    private static final Executor VIRTUAL_EXECUTOR = Executors.newVirtualThreadPerTaskExecutor();

    private record CachedHub(HubBriefVm hub, Instant expiresAt) {
        boolean isFresh() {
            return Instant.now().isBefore(expiresAt);
        }
    }

    private final HubClientService hubClientService;
    private final AwcClient awcClient;
    private final OpenMeteoClient openMeteoClient;
    private final GoNoGoAssessmentPolicy goNoGoPolicy;
    private final Map<String, CachedHub> hubCache = new ConcurrentHashMap<>();

    public WeatherAssessmentUseCase(
            HubClientService hubClientService,
            AwcClient awcClient,
            OpenMeteoClient openMeteoClient,
            GoNoGoAssessmentPolicy goNoGoPolicy) {
        this.hubClientService = hubClientService;
        this.awcClient = awcClient;
        this.openMeteoClient = openMeteoClient;
        this.goNoGoPolicy = goNoGoPolicy;
    }

    public List<MetarReportVm> getMetar(String ids) {
        return awcClient.getMetar(ids);
    }

    public List<TafReportVm> getTaf(String ids) {
        return awcClient.getTaf(ids);
    }

    public List<SigmetReportVm> getSigmet(String fir) {
        return awcClient.getSigmet(fir);
    }

    public CurrentWeatherVm getCurrentWeather(String hubId) {
        return openMeteoClient.getCurrentWeather(requireHubWithCoordinates(hubId));
    }

    public WeatherForecastVm getForecast(String hubId) {
        return openMeteoClient.getForecast(requireHubWithCoordinates(hubId));
    }

    public List<WeatherAlertVm> getAlerts(String hubId) {
        CurrentWeatherVm current = getCurrentWeather(hubId);
        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        return goNoGoPolicy.evaluateAlerts(toCurrentInput(current)).stream()
                .map(alert -> new WeatherAlertVm(
                        alert.type(),
                        alert.severity(),
                        alert.title(),
                        alert.message(),
                        alert.value(),
                        alert.threshold(),
                        alert.unit(),
                        now,
                        toLocalizedMessage(alert.titleReason()),
                        toLocalizedMessage(alert.messageReason())))
                .toList();
    }

    public WeatherGoNoGoVm evaluateGoNoGo(String hubId) {
        HubBriefVm hub = requireHubWithCoordinates(hubId);
        double lat = hub.location().lat();
        double lon = hub.location().lng();

        AerodromeCoord nearest = AerodromeCoord.findNearest(lat, lon);
        double distanceKm = AerodromeCoord.round1(AerodromeCoord.haversineKm(lat, lon, nearest.lat(), nearest.lon()));

        CompletableFuture<List<MetarReportVm>> metarsFuture = supplyAsyncWithSecurityContext(() -> awcClient.getMetar(nearest.icao()));
        CompletableFuture<CurrentWeatherVm> currentFuture = supplyAsyncWithSecurityContext(() -> openMeteoClient.getCurrentWeather(hub));
        CompletableFuture<List<SigmetReportVm>> sigmetsFuture = supplyAsyncWithSecurityContext(() -> awcClient.getSigmet(null));

        List<MetarReportVm> metars = joinUnchecked(metarsFuture);
        MetarReportVm metar = metars.isEmpty() ? null : metars.getFirst();
        CurrentWeatherVm current = joinUnchecked(currentFuture);
        List<SigmetReportVm> sigmets = joinUnchecked(sigmetsFuture);

        GoNoGoAssessment assessment = goNoGoPolicy.assess(
                nearest.icao(),
                toMetarInput(metar),
                toCurrentInput(current),
                sigmets.stream().map(s -> new SigmetInput(s.firId(), s.hazard())).toList());

        List<LocalizedMessageVm> reasonMessages = assessment.reasonEntries().stream()
                .map(WeatherAssessmentUseCase::toLocalizedMessage)
                .toList();

        return new WeatherGoNoGoVm(
                hub.id(),
                hub.name(),
                assessment.verdict(),
                assessment.windSpeedMs(),
                assessment.windGustMs(),
                assessment.windDirectionDeg(),
                assessment.visibilityM(),
                assessment.flightCategory(),
                nearest.icao(),
                distanceKm,
                assessment.windSource(),
                sigmets.size(),
                assessment.reasons(),
                metar,
                current,
                ZonedDateTime.now(ZoneOffset.UTC),
                reasonMessages,
                assessment.qnhHpa(),
                assessment.lowestCloudCeilingFtAgl(),
                assessment.convectiveActivity(),
                assessment.precipitationType(),
                assessment.windVariable());
    }

    private HubBriefVm requireHubWithCoordinates(String hubId) {
        String cacheKey = hubId != null ? hubId.trim() : "";
        CachedHub cached = hubCache.get(cacheKey);
        if (cached != null && cached.isFresh()) {
            return cached.hub();
        }
        HubBriefVm hub = hubClientService.getHubById(hubId)
                .orElseThrow(() -> new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId));
        if (hub.location() == null || hub.location().lat() == null || hub.location().lng() == null) {
            throw new NotFoundException(MessageCode.HUB_NOT_FOUND, "id", hubId);
        }
        if (hubCache.size() >= MAX_HUB_CACHE_ENTRIES) {
            hubCache.entrySet().removeIf(entry -> !entry.getValue().isFresh());
            if (hubCache.size() >= MAX_HUB_CACHE_ENTRIES) {
                Iterator<String> it = hubCache.keySet().iterator();
                if (it.hasNext()) {
                    it.next();
                    it.remove();
                }
            }
        }
        hubCache.put(cacheKey, new CachedHub(hub, Instant.now().plusMillis(HUB_CACHE_TTL_MS)));
        return hub;
    }

    private static MetarInput toMetarInput(MetarReportVm metar) {
        if (metar == null) {
            return null;
        }
        return new MetarInput(
                metar.icaoId(),
                metar.windSpeedMs(),
                metar.windGustMs(),
                metar.windDirectionDeg(),
                metar.visibilityM(),
                metar.flightCategory(),
                metar.qnhHpa(),
                metar.lowestCloudCeilingFtAgl(),
                metar.convectiveActivity(),
                metar.precipitationType(),
                metar.windVariable());
    }

    private static CurrentConditionsInput toCurrentInput(CurrentWeatherVm current) {
        return new CurrentConditionsInput(
                current.windSpeedMs(),
                current.windGustMs(),
                current.windDirectionDeg(),
                current.visibilityM(),
                current.precipitationMm(),
                current.weatherCode(),
                current.flightCategory(),
                current.qnhHpa(),
                current.lowestCloudCeilingFtAgl(),
                current.convectiveActivity(),
                current.precipitationType(),
                current.windVariable());
    }

    private static LocalizedMessageVm toLocalizedMessage(ReasonEntry reason) {
        return reason.params() == null || reason.params().isEmpty()
                ? new LocalizedMessageVm(reason.code(), reason.defaultMessage())
                : new LocalizedMessageVm(reason.code(), reason.params(), reason.defaultMessage());
    }

    private static <T> CompletableFuture<T> supplyAsyncWithSecurityContext(Supplier<T> supplier) {
        SecurityContext ctx = SecurityContextHolder.getContext();
        return CompletableFuture.supplyAsync(() -> {
            try {
                SecurityContextHolder.setContext(ctx);
                return supplier.get();
            } finally {
                SecurityContextHolder.clearContext();
            }
        }, VIRTUAL_EXECUTOR);
    }

    private static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            if (ex.getCause() instanceof RuntimeException re) {
                throw re;
            }
            if (ex.getCause() instanceof Error err) {
                throw err;
            }
            throw ex;
        }
    }
}
