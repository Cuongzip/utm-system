package com.utm.externalais.weather.domain.policy;

import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.CurrentConditionsInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.GoNoGoAssessment;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.MetarInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.ReasonEntry;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.SigmetInput;
import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.WeatherAlertEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class GoNoGoAssessmentPolicy {

    private final MetarTafParser parser;

    public GoNoGoAssessmentPolicy(MetarTafParser parser) {
        this.parser = parser != null ? parser : new MetarTafParser();
    }

    public List<WeatherAlertEntry> evaluateAlerts(CurrentConditionsInput current) {
        List<WeatherAlertEntry> alerts = new ArrayList<>();
        if (current == null) {
            return alerts;
        }

        if (current.windSpeedMs() != null) {
            if (current.windSpeedMs() > 12.0) {
                String title = "Excessive Wind Speed";
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 12.0 m/s drone limit", current.windSpeedMs());
                alerts.add(new WeatherAlertEntry(
                        "HIGH_WIND", "critical", title, msg, current.windSpeedMs(), 12.0, "m/s",
                        new ReasonEntry("WEATHER_ALERT_WIND_CRITICAL_TITLE", title),
                        new ReasonEntry("WEATHER_ALERT_WIND_CRITICAL_MSG",
                                Map.of("windMs", fmt1(current.windSpeedMs()), "limitMs", "12.0"), msg)));
            } else if (current.windSpeedMs() > 9.0) {
                String title = "Elevated Wind Speed";
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 9.0 m/s caution threshold", current.windSpeedMs());
                alerts.add(new WeatherAlertEntry(
                        "HIGH_WIND", "warning", title, msg, current.windSpeedMs(), 9.0, "m/s",
                        new ReasonEntry("WEATHER_ALERT_WIND_WARNING_TITLE", title),
                        new ReasonEntry("WEATHER_ALERT_WIND_WARNING_MSG",
                                Map.of("windMs", fmt1(current.windSpeedMs()), "limitMs", "9.0"), msg)));
            }
        }

        if (current.windGustMs() != null) {
            if (current.windGustMs() > 15.0) {
                String title = "Severe Wind Gusts";
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 15.0 m/s safety ceiling", current.windGustMs());
                alerts.add(new WeatherAlertEntry(
                        "WIND_GUST", "critical", title, msg, current.windGustMs(), 15.0, "m/s",
                        new ReasonEntry("WEATHER_ALERT_GUST_CRITICAL_TITLE", title),
                        new ReasonEntry("WEATHER_ALERT_GUST_CRITICAL_MSG",
                                Map.of("gustMs", fmt1(current.windGustMs()), "limitMs", "15.0"), msg)));
            } else if (current.windGustMs() > 12.0) {
                String title = "Moderate Wind Gusts";
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 12.0 m/s caution threshold", current.windGustMs());
                alerts.add(new WeatherAlertEntry(
                        "WIND_GUST", "warning", title, msg, current.windGustMs(), 12.0, "m/s",
                        new ReasonEntry("WEATHER_ALERT_GUST_WARNING_TITLE", title),
                        new ReasonEntry("WEATHER_ALERT_GUST_WARNING_MSG",
                                Map.of("gustMs", fmt1(current.windGustMs()), "limitMs", "12.0"), msg)));
            }
        }

        if (current.visibilityM() != null) {
            if (current.visibilityM() < 1500.0) {
                String title = "Poor Visibility";
                String msg = String.format(Locale.US, "Visibility %.0f m is below 1500 m VLOS minimum", current.visibilityM());
                alerts.add(new WeatherAlertEntry(
                        "LOW_VISIBILITY", "critical", title, msg, current.visibilityM(), 1500.0, "m",
                        new ReasonEntry("WEATHER_ALERT_VISIBILITY_CRITICAL_TITLE", title),
                        new ReasonEntry("WEATHER_ALERT_VISIBILITY_CRITICAL_MSG",
                                Map.of("visibilityM", fmt0(current.visibilityM()), "limitM", "1500"), msg)));
            } else if (current.visibilityM() < 5000.0) {
                String title = "Reduced Visibility";
                String msg = String.format(Locale.US, "Visibility %.0f m is below 5000 m VFR standard", current.visibilityM());
                alerts.add(new WeatherAlertEntry(
                        "LOW_VISIBILITY", "warning", title, msg, current.visibilityM(), 5000.0, "m",
                        new ReasonEntry("WEATHER_ALERT_VISIBILITY_WARNING_TITLE", title),
                        new ReasonEntry("WEATHER_ALERT_VISIBILITY_WARNING_MSG",
                                Map.of("visibilityM", fmt0(current.visibilityM()), "limitM", "5000"), msg)));
            }
        }

        int code = current.weatherCode() != null ? current.weatherCode() : 0;
        if (code >= 95) {
            String title = "Thunderstorm Activity";
            String msg = "Active thunderstorm reported at hub coordinates";
            alerts.add(new WeatherAlertEntry(
                    "THUNDERSTORM", "critical", title, msg, (double) code, 95.0, "WMO",
                    new ReasonEntry("WEATHER_ALERT_THUNDERSTORM_TITLE", title),
                    new ReasonEntry("WEATHER_ALERT_THUNDERSTORM_MSG", msg)));
        } else if (code >= 63 && code <= 67) {
            String title = "Moderate to Heavy Rain";
            String msg = "Precipitation may degrade optical sensors and propulsion efficiency";
            alerts.add(new WeatherAlertEntry(
                    "RAIN", "warning", title, msg, current.precipitationMm(), 2.5, "mm",
                    new ReasonEntry("WEATHER_ALERT_RAIN_TITLE", title),
                    new ReasonEntry("WEATHER_ALERT_RAIN_MSG", msg)));
        }
        return alerts;
    }

    public GoNoGoAssessment assess(
            String nearestIcao,
            MetarInput metar,
            CurrentConditionsInput current,
            List<SigmetInput> sigmets) {
        Double metarWind = metar != null ? metar.windSpeedMs() : null;
        Double curWind = current.windSpeedMs();
        final Double windMs;
        final String windSource;
        if (metarWind != null && curWind != null) {
            if (metarWind >= curWind) {
                windMs = metarWind;
                windSource = "METAR";
            } else {
                windMs = curWind;
                windSource = "Open-Meteo";
            }
        } else if (metarWind != null) {
            windMs = metarWind;
            windSource = "METAR";
        } else {
            windMs = curWind;
            windSource = "Open-Meteo";
        }

        Double metarGust = metar != null ? metar.windGustMs() : null;
        Double curGust = current.windGustMs();
        Double gustMs = (metarGust != null && curGust != null)
                ? Double.valueOf(Math.max(metarGust, curGust))
                : (metarGust != null ? metarGust : curGust);

        Integer windDir = "METAR".equals(windSource) && metar != null && metar.windDirectionDeg() != null
                ? metar.windDirectionDeg()
                : (current.windDirectionDeg() != null
                        ? current.windDirectionDeg()
                        : (metar != null ? metar.windDirectionDeg() : null));

        Double metarVis = metar != null ? metar.visibilityM() : null;
        Double curVis = current.visibilityM();
        Double visibilityM = (metarVis != null && curVis != null)
                ? Math.min(metarVis, curVis)
                : (metarVis != null ? metarVis : curVis);

        String flightCategory = parser.worstFlightCategory(
                metar != null ? metar.flightCategory() : null,
                current.flightCategory());

        List<String> noGoReasons = new ArrayList<>();
        List<ReasonEntry> noGoEntries = new ArrayList<>();
        List<String> cautionReasons = new ArrayList<>();
        List<ReasonEntry> cautionEntries = new ArrayList<>();

        evaluateWindAndGust(windMs, windSource, gustMs, noGoReasons, noGoEntries, cautionReasons, cautionEntries);
        evaluateVisibilityAndCategory(visibilityM, flightCategory, noGoReasons, noGoEntries, cautionReasons, cautionEntries);
        evaluateConvectionAndPrecipitation(nearestIcao, metar, current, noGoReasons, noGoEntries, cautionReasons, cautionEntries);
        Integer ceilingFtAgl = metar != null ? metar.lowestCloudCeilingFtAgl() : current.lowestCloudCeilingFtAgl();
        evaluateCeiling(ceilingFtAgl, noGoReasons, noGoEntries, cautionReasons, cautionEntries);
        evaluateSigmets(sigmets, noGoReasons, noGoEntries, cautionReasons, cautionEntries);

        String verdict;
        List<String> reasons = new ArrayList<>();
        List<ReasonEntry> reasonEntries = new ArrayList<>();
        if (!noGoReasons.isEmpty()) {
            verdict = "NO_GO";
            reasons.addAll(noGoReasons);
            reasons.addAll(cautionReasons);
            reasonEntries.addAll(noGoEntries);
            reasonEntries.addAll(cautionEntries);
        } else if (!cautionReasons.isEmpty()) {
            verdict = "CAUTION";
            reasons.addAll(cautionReasons);
            reasonEntries.addAll(cautionEntries);
        } else {
            verdict = "GO";
        }

        Double qnhHpa = (metar != null && metar.qnhHpa() != null) ? metar.qnhHpa() : current.qnhHpa();
        boolean convective = Boolean.TRUE.equals(current.convectiveActivity())
                || (metar != null && Boolean.TRUE.equals(metar.convectiveActivity()));
        String precipType = (metar != null && metar.precipitationType() != null && !"NONE".equals(metar.precipitationType()))
                ? metar.precipitationType()
                : current.precipitationType();
        boolean windVariable = (metar != null && Boolean.TRUE.equals(metar.windVariable()))
                || Boolean.TRUE.equals(current.windVariable());

        return new GoNoGoAssessment(
                verdict,
                windMs != null ? parser.round1(windMs) : 0.0,
                gustMs != null ? parser.round1(gustMs) : null,
                windDir,
                visibilityM,
                flightCategory != null ? flightCategory : "VFR",
                windSource,
                reasons,
                reasonEntries,
                qnhHpa,
                ceilingFtAgl,
                convective,
                precipType,
                windVariable);
    }

    private void evaluateWindAndGust(
            Double windMs, String windSource, Double gustMs,
            List<String> noGoReasons, List<ReasonEntry> noGoEntries,
            List<String> cautionReasons, List<ReasonEntry> cautionEntries) {
        if (windMs != null) {
            if (windMs > 12.0) {
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 12.0 m/s limit (%s)", windMs, windSource);
                noGoReasons.add(msg);
                noGoEntries.add(new ReasonEntry("WEATHER_NOGO_WIND",
                        Map.of("windMs", fmt1(windMs), "limitMs", "12.0", "source", windSource), msg));
            } else if (windMs > 9.0) {
                String msg = String.format(Locale.US, "Sustained wind %.1f m/s exceeds 9.0 m/s caution threshold (%s)", windMs, windSource);
                cautionReasons.add(msg);
                cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_WIND",
                        Map.of("windMs", fmt1(windMs), "limitMs", "9.0", "source", windSource), msg));
            }
        }
        if (gustMs != null) {
            if (gustMs > 15.0) {
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 15.0 m/s limit", gustMs);
                noGoReasons.add(msg);
                noGoEntries.add(new ReasonEntry("WEATHER_NOGO_GUST",
                        Map.of("gustMs", fmt1(gustMs), "limitMs", "15.0"), msg));
            } else if (gustMs > 12.0) {
                String msg = String.format(Locale.US, "Wind gusts %.1f m/s exceed 12.0 m/s caution threshold", gustMs);
                cautionReasons.add(msg);
                cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_GUST",
                        Map.of("gustMs", fmt1(gustMs), "limitMs", "12.0"), msg));
            }
        }
    }

    private void evaluateVisibilityAndCategory(
            Double visibilityM, String flightCategory,
            List<String> noGoReasons, List<ReasonEntry> noGoEntries,
            List<String> cautionReasons, List<ReasonEntry> cautionEntries) {
        if (visibilityM != null) {
            if (visibilityM < 1500.0) {
                String msg = String.format(Locale.US, "Visibility %.0f m is below 1500 m minimum", visibilityM);
                noGoReasons.add(msg);
                noGoEntries.add(new ReasonEntry("WEATHER_NOGO_VISIBILITY",
                        Map.of("visibilityM", fmt0(visibilityM), "limitM", "1500"), msg));
            } else if (visibilityM < 5000.0) {
                String msg = String.format(Locale.US, "Visibility %.0f m is below 5000 m VFR standard", visibilityM);
                cautionReasons.add(msg);
                cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_VISIBILITY",
                        Map.of("visibilityM", fmt0(visibilityM), "limitM", "5000"), msg));
            }
        }
        if ("IFR".equalsIgnoreCase(flightCategory) || "LIFR".equalsIgnoreCase(flightCategory)) {
            String msg = "Aerodrome flight category is " + flightCategory;
            noGoReasons.add(msg);
            noGoEntries.add(new ReasonEntry("WEATHER_NOGO_FLIGHT_CATEGORY",
                    Map.of("category", flightCategory), msg));
        } else if ("MVFR".equalsIgnoreCase(flightCategory)) {
            String msg = "Aerodrome flight category is MVFR";
            cautionReasons.add(msg);
            cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_MVFR", msg));
        }
    }

    private void evaluateConvectionAndPrecipitation(
            String nearestIcao, MetarInput metar, CurrentConditionsInput current,
            List<String> noGoReasons, List<ReasonEntry> noGoEntries,
            List<String> cautionReasons, List<ReasonEntry> cautionEntries) {
        if (current.weatherCode() != null && current.weatherCode() >= 95) {
            String msg = "Thunderstorm activity detected (WMO code " + current.weatherCode() + ")";
            noGoReasons.add(msg);
            noGoEntries.add(new ReasonEntry("WEATHER_NOGO_THUNDERSTORM",
                    Map.of("wmoCode", current.weatherCode()), msg));
        } else {
            if (current.weatherCode() != null && current.weatherCode() >= 61) {
                String condition = parser.describeWmoCode(current.weatherCode());
                String msg = "Active precipitation at hub (" + condition + ")";
                cautionReasons.add(msg);
                cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_PRECIPITATION",
                        Map.of("wmoCode", current.weatherCode(), "condition", condition), msg));
            }
            if (metar != null && Boolean.TRUE.equals(metar.convectiveActivity())) {
                String msg = "Convective activity reported in METAR (" + nearestIcao + ")";
                noGoReasons.add(msg);
                noGoEntries.add(new ReasonEntry("WEATHER_NOGO_THUNDERSTORM",
                        Map.of("wmoCode", 95), msg));
            }
        }
    }

    private void evaluateCeiling(
            Integer ceilingFtAgl,
            List<String> noGoReasons, List<ReasonEntry> noGoEntries,
            List<String> cautionReasons, List<ReasonEntry> cautionEntries) {
        if (ceilingFtAgl == null) {
            return;
        }
        if (ceilingFtAgl < 500) {
            String msg = "Lowest cloud ceiling " + ceilingFtAgl + " ft AGL is below 500 ft LIFR minimum";
            noGoReasons.add(msg);
            noGoEntries.add(new ReasonEntry("WEATHER_NOGO_CEILING",
                    Map.of("ceilingFt", ceilingFtAgl, "limitFt", 500), msg));
        } else if (ceilingFtAgl < 1000) {
            String msg = "Lowest cloud ceiling " + ceilingFtAgl + " ft AGL is below 1000 ft IFR minimum";
            noGoReasons.add(msg);
            noGoEntries.add(new ReasonEntry("WEATHER_NOGO_CEILING",
                    Map.of("ceilingFt", ceilingFtAgl, "limitFt", 1000), msg));
        } else if (ceilingFtAgl <= 3000) {
            String msg = "Low broken/overcast cloud ceiling " + ceilingFtAgl + " ft AGL";
            cautionReasons.add(msg);
            cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_CEILING",
                    Map.of("ceilingFt", ceilingFtAgl, "limitFt", 3000), msg));
        }
    }

    private void evaluateSigmets(
            List<SigmetInput> sigmets,
            List<String> noGoReasons, List<ReasonEntry> noGoEntries,
            List<String> cautionReasons, List<ReasonEntry> cautionEntries) {
        if (sigmets == null) {
            return;
        }
        for (SigmetInput sigmet : sigmets) {
            String hazard = sigmet.hazard() != null ? sigmet.hazard().toUpperCase(Locale.ROOT) : "SIGMET";
            String firId = sigmet.firId() != null ? sigmet.firId() : "";
            if (hazard.contains("TS") || hazard.contains("SEV") || hazard.contains("TC") || hazard.contains("VA")) {
                String msg = "Active severe SIGMET in FIR " + firId + " (" + hazard + ")";
                noGoReasons.add(msg);
                noGoEntries.add(new ReasonEntry("WEATHER_NOGO_SIGMET",
                        Map.of("firId", firId, "hazard", hazard), msg));
            } else {
                String msg = "Active SIGMET advisory in FIR " + firId + " (" + hazard + ")";
                cautionReasons.add(msg);
                cautionEntries.add(new ReasonEntry("WEATHER_CAUTION_SIGMET",
                        Map.of("firId", firId, "hazard", hazard), msg));
            }
        }
    }

    private static String fmt1(double val) {
        return String.format(Locale.US, "%.1f", val);
    }

    private static String fmt0(double val) {
        return String.format(Locale.US, "%.0f", val);
    }
}
