package com.utm.externalais.weather.domain.policy;

import com.utm.externalais.weather.domain.model.AerodromeCoord;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.CloudLayer;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.CurrentConditionsInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.GoNoGoAssessment;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.MetarInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.SigmetInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.WeatherAlertEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Pure Domain Unit Tests: Weather-AIS Policies")
class WeatherDomainPoliciesTest {

    private final MetarTafParser parser = new MetarTafParser();
    private final GoNoGoAssessmentPolicy goNoGoPolicy = new GoNoGoAssessmentPolicy(parser);
    private final NotamClassificationPolicy notamPolicy = new NotamClassificationPolicy();
    private final AeronauticalGeoPolicy geoPolicy = new AeronauticalGeoPolicy();

    @Test
    @DisplayName("MetarTafParser decodes QNH, ceiling, convective flags, RMK-safe precipitation, and visibility")
    void metarTafParser_decodesAviationTokensAccurately() {
        String raw = "VVTS 241500Z VRB04KT 6000 TSRA BKN008CB OVC020 27/25 Q1009 RMK NOSIG RADAR";

        assertThat(parser.parseMetarQnhHpa(null, raw)).isEqualTo(1009.0);
        assertThat(parser.parseMetarQnhHpa(29.92, null)).isEqualTo(1013.2);
        assertThat(parser.parseLowestCloudCeilingFt(List.of(), raw)).isEqualTo(800);
        assertThat(parser.parseLowestCloudCeilingFt(
                List.of(new CloudLayer("FEW", 400), new CloudLayer("BKN", 1200)), raw)).isEqualTo(1200);
        assertThat(parser.hasConvectiveWeather(null, raw)).isTrue();
        assertThat(parser.deriveMetarPrecipitation(null, raw)).isEqualTo("TSRA");
        assertThat(parser.deriveMetarPrecipitation(null, "VVTS 241500Z 14006KT 9999 RMK RADAR")).isEqualTo("NONE");
        assertThat(parser.isMetarWindVariable(null, raw)).isTrue();
        assertThat(parser.parseVisibilityMeters(null, "10+")).isEqualTo(10000.0);
        assertThat(parser.worstFlightCategory("MVFR", "IFR")).isEqualTo("IFR");
    }

    @Test
    @DisplayName("GoNoGoAssessmentPolicy enforces NO_GO, CAUTION, and GO thresholds deterministically")
    void goNoGoPolicy_evaluatesThresholdsAndAlerts() {
        MetarInput nominalMetar = new MetarInput(
                "VVTS", 4.0, 6.0, 140, 10000.0, "VFR", 1012.0, 4500, false, "NONE", false);
        CurrentConditionsInput nominalCurrent = new CurrentConditionsInput(
                3.5, 5.0, 145, 10000.0, 0.0, 1, "VFR", 1012.0, null, false, "NONE", false);

        GoNoGoAssessment go = goNoGoPolicy.assess("VVTS", nominalMetar, nominalCurrent, List.of());
        assertThat(go.verdict()).isEqualTo("GO");
        assertThat(go.windSource()).isEqualTo("METAR");
        assertThat(go.reasons()).isEmpty();

        CurrentConditionsInput severeCurrent = new CurrentConditionsInput(
                13.5, 16.5, 220, 1200.0, 5.0, 95, "LIFR", 1004.0, null, true, "THUNDERSTORM", false);
        GoNoGoAssessment noGo = goNoGoPolicy.assess("VVTS", null, severeCurrent, List.of(new SigmetInput("VVHM", "TS")));
        assertThat(noGo.verdict()).isEqualTo("NO_GO");
        assertThat(noGo.reasonEntries()).extracting(e -> e.code())
                .contains("WEATHER_NOGO_WIND", "WEATHER_NOGO_GUST", "WEATHER_NOGO_VISIBILITY",
                        "WEATHER_NOGO_FLIGHT_CATEGORY", "WEATHER_NOGO_THUNDERSTORM", "WEATHER_NOGO_SIGMET");

        List<WeatherAlertEntry> alerts = goNoGoPolicy.evaluateAlerts(severeCurrent);
        assertThat(alerts).extracting(WeatherAlertEntry::type)
                .containsExactly("HIGH_WIND", "WIND_GUST", "LOW_VISIBILITY", "THUNDERSTORM");
    }

    @Test
    @DisplayName("AerodromeCoord, NotamClassificationPolicy, and AeronauticalGeoPolicy compute deterministic values")
    void aerodromeNotamAndGeoPolicies_computeExpectedValues() {
        AerodromeCoord nearest = AerodromeCoord.findNearest(10.7769, 106.7009);
        assertThat(nearest.icao()).isEqualTo("VVTS");

        assertThat(notamPolicy.classifySeverity("RP")).isEqualTo("critical");
        assertThat(notamPolicy.classifySeverity("GG")).isEqualTo("warning");
        assertThat(notamPolicy.isUasTfr("RT", "UAS TFR 49 U.S.C. 44812")).isTrue();
        assertThat(notamPolicy.isUasTfr("AT", "QUASAR TFR CALIBRATION")).isFalse();
        assertThat(notamPolicy.parseAltitudeLimitFt("FL180", null, 0)).isEqualTo(18000);

        double[] mercator = geoPolicy.lonLatToWebMercator(106.6519, 10.8188);
        assertThat(mercator).hasSize(2);
        assertThat(mercator[0]).isGreaterThan(11_000_000.0);
        assertThat(geoPolicy.mapOpenaipType(4)).isEqualTo("CTR");
        assertThat(geoPolicy.mapOpenaipSeverity("PROHIBITED")).isEqualTo("critical");
    }
}
