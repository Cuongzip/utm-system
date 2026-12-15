package com.utm.externalais.weather.domain.policy;

import com.utm.externalais.weather.domain.model.WeatherAssessmentModels.CloudLayer;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class MetarTafParser {

    public static final double KNOT_TO_MS = 0.514444;
    public static final double STATUTE_MILE_TO_M = 1609.34;
    public static final double INHG_TO_HPA = 33.8639;

    private static final Pattern METAR_CEILING_PATTERN = Pattern.compile("\\b(BKN|OVC|VV)(\\d{3})(?:CB|TCU)?\\b");
    private static final Pattern METAR_QNH_HPA_PATTERN = Pattern.compile("\\bQ(\\d{4})\\b");
    private static final Pattern METAR_ALT_INHG_PATTERN = Pattern.compile("\\bA(\\d{4})\\b");
    private static final Pattern METAR_CONVECTIVE_PATTERN = Pattern.compile(
            "(?:^|\\s|\\+|-|VC)TS[A-Z]*\\b|CB\\b|TCU\\b|\\b(?:SQ|FC)\\b");
    private static final Pattern METAR_WX_TOKEN_PATTERN = Pattern.compile(
            "(?:^|\\s)(?:\\+|-|VC)?(TSRA|SHRA|TSGR|TS|DZ|RA|SN|GR|PL|SG)\\b");

    public String normalizeIcaoList(String ids, String fallback) {
        String source = (ids != null && !ids.isBlank()) ? ids : fallback;
        if (source == null || source.isBlank()) {
            return "";
        }
        return Arrays.stream(source.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .distinct()
                .collect(Collectors.joining(","));
    }

    public Double knotsToMs(Double knots) {
        return knots != null ? round1(knots * KNOT_TO_MS) : null;
    }

    public Double parseVisibilityMeters(Double numericSm, String rawText) {
        if (numericSm != null) {
            return round1(numericSm * STATUTE_MILE_TO_M);
        }
        if (rawText == null) {
            return null;
        }
        String raw = rawText.trim();
        if (raw.isEmpty()) {
            return null;
        }
        boolean unlimitedPlus = raw.endsWith("+");
        String numeric = unlimitedPlus ? raw.substring(0, raw.length() - 1).trim() : raw;
        try {
            double sm = Double.parseDouble(numeric);
            if (unlimitedPlus && sm >= 6.0) {
                return 10000.0;
            }
            return round1(sm * STATUTE_MILE_TO_M);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public Double parseMetarQnhHpa(Double altim, String rawOb) {
        if (altim != null) {
            return altim <= 40.0 ? round1(altim * INHG_TO_HPA) : round1(altim);
        }
        if (rawOb != null) {
            String upper = rawOb.toUpperCase(Locale.ROOT);
            Matcher qMatcher = METAR_QNH_HPA_PATTERN.matcher(upper);
            if (qMatcher.find()) {
                return Double.parseDouble(qMatcher.group(1));
            }
            Matcher aMatcher = METAR_ALT_INHG_PATTERN.matcher(upper);
            if (aMatcher.find()) {
                return round1((Double.parseDouble(aMatcher.group(1)) / 100.0) * INHG_TO_HPA);
            }
        }
        return null;
    }

    public Integer parseLowestCloudCeilingFt(List<CloudLayer> clouds, String rawOb) {
        Integer lowest = null;
        if (clouds != null) {
            for (CloudLayer layer : clouds) {
                if (layer != null && layer.cover() != null && layer.baseFt() != null) {
                    String upper = layer.cover().trim().toUpperCase(Locale.ROOT);
                    if ("BKN".equals(upper) || "OVC".equals(upper) || "VV".equals(upper)) {
                        lowest = lowest == null ? layer.baseFt() : Math.min(lowest, layer.baseFt());
                    }
                }
            }
        }
        if (lowest == null && rawOb != null) {
            Matcher matcher = METAR_CEILING_PATTERN.matcher(rawOb.toUpperCase(Locale.ROOT));
            while (matcher.find()) {
                int ft = Integer.parseInt(matcher.group(2)) * 100;
                lowest = lowest == null ? ft : Math.min(lowest, ft);
            }
        }
        return lowest;
    }

    public boolean hasConvectiveWeather(String wxStr, String rawOb) {
        for (String candidate : new String[]{wxStr, rawOb}) {
            if (candidate != null && METAR_CONVECTIVE_PATTERN.matcher(candidate.toUpperCase(Locale.ROOT)).find()) {
                return true;
            }
        }
        return false;
    }

    public String deriveMetarPrecipitation(String wxStr, String rawOb) {
        String rawBody = rawOb != null ? rawOb.toUpperCase(Locale.ROOT).replaceFirst("\\bRMK\\b.*", "") : "";
        String combined = ((wxStr != null ? wxStr.toUpperCase(Locale.ROOT) + " " : "") + rawBody).trim();
        Matcher matcher = METAR_WX_TOKEN_PATTERN.matcher(combined);
        String best = "NONE";
        while (matcher.find()) {
            String token = matcher.group(1);
            if ("TSRA".equals(token)) {
                return "TSRA";
            }
            if ("SHRA".equals(token)) {
                best = "SHRA";
            } else if ("TSGR".equals(token) && !"SHRA".equals(best)) {
                best = "TSGR";
            } else if ("DZ".equals(token) && "NONE".equals(best)) {
                best = "DZ";
            } else if ("RA".equals(token) && ("NONE".equals(best) || "DZ".equals(best))) {
                best = "RA";
            } else if ("SN".equals(token) && "NONE".equals(best)) {
                best = "SN";
            } else if ("GR".equals(token) && "NONE".equals(best)) {
                best = "GR";
            }
        }
        return best;
    }

    public boolean isMetarWindVariable(String wdirText, String rawOb) {
        if (wdirText != null && "VRB".equalsIgnoreCase(wdirText.trim())) {
            return true;
        }
        return rawOb != null && rawOb.toUpperCase(Locale.ROOT).contains(" VRB");
    }

    public String deriveFlightCategory(double visibilityM) {
        if (visibilityM < 1600.0) {
            return "LIFR";
        }
        if (visibilityM < 4800.0) {
            return "IFR";
        }
        if (visibilityM <= 8000.0) {
            return "MVFR";
        }
        return "VFR";
    }

    public String deriveCeilingCategory(int ceilingFtAgl) {
        if (ceilingFtAgl < 500) {
            return "LIFR";
        }
        if (ceilingFtAgl < 1000) {
            return "IFR";
        }
        if (ceilingFtAgl <= 3000) {
            return "MVFR";
        }
        return "VFR";
    }

    public String worstFlightCategory(String first, String second) {
        if (first == null || first.isBlank()) {
            return second != null && !second.isBlank() ? second : "VFR";
        }
        if (second == null || second.isBlank()) {
            return first;
        }
        return flightCategorySeverityRank(first) >= flightCategorySeverityRank(second) ? first : second;
    }

    public String deriveFlightConditions(Double windMs, Double gustMs, Double visM, Integer code) {
        double w = windMs != null ? windMs : 0.0;
        double g = gustMs != null ? gustMs : 0.0;
        double v = visM != null ? visM : 10000.0;
        int c = code != null ? code : 0;
        if (w > 12.0 || g > 15.0 || v < 1500.0 || c >= 95) {
            return "UNSAFE";
        }
        if (w > 9.0 || g > 12.0 || v < 5000.0 || c >= 61) {
            return "MARGINAL";
        }
        if (w > 5.0 || g > 8.0 || c >= 3) {
            return "ACCEPTABLE";
        }
        return "OPTIMAL";
    }

    public String describeWmoCode(Integer code) {
        if (code == null) {
            return "Unknown";
        }
        return switch (code) {
            case 0 -> "Clear sky";
            case 1, 2, 3 -> "Partly cloudy";
            case 45, 48 -> "Fog";
            case 51, 53, 55 -> "Drizzle";
            case 61, 63, 65 -> "Rain";
            case 71, 73, 75 -> "Snowfall";
            case 80, 81, 82 -> "Rain showers";
            case 95, 96, 99 -> "Thunderstorm";
            default -> "Weather code " + code;
        };
    }

    public String deriveWmoPrecipitation(Integer code, Double precipMm) {
        if (code == null) {
            return (precipMm != null && precipMm > 0.1) ? "RAIN" : "NONE";
        }
        if (code >= 95) {
            return "THUNDERSTORM";
        }
        if (code >= 80 && code <= 82) {
            return "SHOWERS";
        }
        if (code >= 61 && code <= 67) {
            return "RAIN";
        }
        if (code >= 51 && code <= 57) {
            return "DRIZZLE";
        }
        if ((code >= 71 && code <= 77) || (code >= 85 && code <= 86)) {
            return "SNOW";
        }
        return (precipMm != null && precipMm > 0.1) ? "RAIN" : "NONE";
    }

    public String classifySigmetSeverity(String hazard) {
        return (hazard != null && (hazard.contains("TS") || hazard.contains("TC") || hazard.contains("VA")))
                ? "critical"
                : "warning";
    }

    public double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private int flightCategorySeverityRank(String category) {
        if (category == null) {
            return 0;
        }
        return switch (category.trim().toUpperCase(Locale.ROOT)) {
            case "LIFR" -> 3;
            case "IFR" -> 2;
            case "MVFR" -> 1;
            default -> 0;
        };
    }
}
