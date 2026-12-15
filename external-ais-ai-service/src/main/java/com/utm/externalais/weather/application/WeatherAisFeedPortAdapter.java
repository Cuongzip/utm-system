package com.utm.externalais.weather.application;

import com.utm.contracts.exception.NotFoundException;
import com.utm.externalais.weather.api.WeatherAisFeedPort;
import com.utm.externalais.weather.api.viewmodel.adsb.AdsbFeedVm;
import com.utm.externalais.weather.api.viewmodel.notam.NotamFeedVm;
import com.utm.externalais.weather.api.viewmodel.weather.MetarReportVm;
import com.utm.externalais.weather.api.viewmodel.weather.WeatherGoNoGoVm;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class WeatherAisFeedPortAdapter implements WeatherAisFeedPort {

    private final WeatherService weatherService;
    private final AdsbService adsbService;
    private final NotamService notamService;

    public WeatherAisFeedPortAdapter(
            WeatherService weatherService,
            AdsbService adsbService,
            NotamService notamService) {
        this.weatherService = weatherService;
        this.adsbService = adsbService;
        this.notamService = notamService;
    }

    @Override
    public Optional<WeatherGoNoGoSummary> getWeatherGoNoGo(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            return Optional.empty();
        }
        try {
            WeatherGoNoGoVm vm = weatherService.getGoNoGo(hubId.trim());
            if (vm == null) {
                return Optional.empty();
            }
            return Optional.of(new WeatherGoNoGoSummary(
                    vm.hubId(),
                    vm.hubName(),
                    vm.verdict(),
                    vm.windSpeedMs(),
                    vm.windGustMs(),
                    vm.windDirectionDeg(),
                    vm.visibilityM(),
                    vm.flightCategory(),
                    vm.nearestStation(),
                    vm.reasons() != null ? List.copyOf(vm.reasons()) : List.of()));
        } catch (NotFoundException ex) {
            return Optional.empty();
        }
    }

    @Override
    public List<AdsbAircraftSummary> getAdsbAircraft() {
        AdsbFeedVm feed = adsbService.getAircraft();
        if (feed == null || feed.aircraft() == null) {
            return List.of();
        }
        return feed.aircraft().stream()
                .filter(Objects::nonNull)
                .map(ac -> new AdsbAircraftSummary(
                        ac.hex(),
                        ac.callsign(),
                        ac.latitude(),
                        ac.longitude(),
                        ac.altitudeFt(),
                        ac.groundSpeedKt(),
                        ac.headingDeg(),
                        ac.verticalRateFpm(),
                        ac.onGround()))
                .toList();
    }

    @Override
    public List<NotamNoticeSummary> getNotams() {
        NotamFeedVm feed = notamService.getNotams(null);
        if (feed == null || feed.notams() == null) {
            return List.of();
        }
        return feed.notams().stream()
                .filter(Objects::nonNull)
                .map(n -> new NotamNoticeSummary(
                        n.id(),
                        n.icao(),
                        n.subject(),
                        n.severity(),
                        n.notamClass(),
                        n.text(),
                        n.latitude(),
                        n.longitude(),
                        n.radiusNm(),
                        n.lowerLimitFt(),
                        n.upperLimitFt(),
                        n.lowerLimitM(),
                        n.upperLimitM(),
                        n.validFrom() != null ? n.validFrom().toString() : null,
                        n.validTo() != null ? n.validTo().toString() : null,
                        n.validTo() == null))
                .toList();
    }

    @Override
    public List<MetarStationSummary> getMetarReports() {
        List<MetarReportVm> reports = weatherService.getMetar(null);
        if (reports == null) {
            return List.of();
        }
        return reports.stream()
                .filter(Objects::nonNull)
                .map(m -> new MetarStationSummary(
                        m.icaoId(),
                        m.latitude(),
                        m.longitude(),
                        m.windSpeedMs(),
                        m.windGustMs()))
                .toList();
    }
}
