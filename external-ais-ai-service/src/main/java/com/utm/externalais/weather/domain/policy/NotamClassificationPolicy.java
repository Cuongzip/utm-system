package com.utm.externalais.weather.domain.policy;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NotamClassificationPolicy {

    public static final double NM_TO_M = 1852.0;
    public static final double FL_TO_M = 30.48;
    public static final double FT_TO_M = 0.3048;
    public static final long PERM_EPOCH = 2147483647L;

    private static final Pattern FT_PATTERN = Pattern.compile("(\\d+)\\s*FT");
    private static final Pattern FL_PATTERN = Pattern.compile("FL\\s*(\\d+)");
    private static final Pattern UAS_WORD_PATTERN = Pattern.compile("\\bUAS\\b");
    private static final Pattern TFR_WORD_PATTERN = Pattern.compile("\\bTFR\\b");
    private static final Pattern FDC_WORD_PATTERN = Pattern.compile("\\bFDC\\b");

    private static final Map<String, String> Q_SUBJECTS = Map.ofEntries(
            Map.entry("RA", "Restricted area"),
            Map.entry("RD", "Danger area"),
            Map.entry("RP", "Prohibited area"),
            Map.entry("RR", "Reserved area"),
            Map.entry("RT", "Temporary restricted area"),
            Map.entry("RO", "Overflying restriction"),
            Map.entry("RM", "Military operating area"),
            Map.entry("WU", "Unmanned aircraft activity"),
            Map.entry("WP", "Parachuting / paragliding"),
            Map.entry("WE", "Aerial exercise"),
            Map.entry("WB", "Aerobatics"),
            Map.entry("WS", "Shooting / blasting"),
            Map.entry("WW", "Significant volcanic activity"),
            Map.entry("WV", "Formation flight"),
            Map.entry("WM", "Missile / gun / rocket firing"),
            Map.entry("WA", "Air display"),
            Map.entry("WT", "Mass movement of aircraft"),
            Map.entry("OB", "Obstacle"),
            Map.entry("OL", "Obstacle lights"),
            Map.entry("GG", "GNSS / GPS outage"),
            Map.entry("GA", "GNSS augmentation outage"),
            Map.entry("FA", "Aerodrome"),
            Map.entry("AF", "Flight information / advisory service"),
            Map.entry("AT", "Terminal control area"),
            Map.entry("AC", "Controlled airspace"),
            Map.entry("AD", "Air defence identification zone"),
            Map.entry("AN", "Area navigation route"),
            Map.entry("AE", "Control area")
    );

    public String subjectFor(String subjectKey) {
        return Q_SUBJECTS.getOrDefault(subjectKey != null ? subjectKey : "", "Aeronautical notice");
    }

    public String classifySeverity(String subjectKey) {
        if (subjectKey == null || subjectKey.isBlank()) {
            return "info";
        }
        String c = subjectKey.trim().toUpperCase(Locale.ROOT);
        return switch (c) {
            case "RP", "RR", "RT", "RD", "RA", "WM", "WU" -> "critical";
            default -> (c.startsWith("W") || c.startsWith("O") || c.startsWith("G") || c.startsWith("R"))
                    ? "warning"
                    : "info";
        };
    }

    public int severityRank(String severity) {
        if ("critical".equalsIgnoreCase(severity)) {
            return 2;
        }
        if ("warning".equalsIgnoreCase(severity)) {
            return 1;
        }
        return 0;
    }

    public Double normalizeAutorouterCoord(Double raw, double maxAbsDeg) {
        if (raw == null || !Double.isFinite(raw)) {
            return null;
        }
        if (Math.abs(raw) > maxAbsDeg) {
            return Math.round((raw / 1e7) * 1e6) / 1e6;
        }
        return raw;
    }

    public double parseAltitudeLimitM(String itemText, Double flFallback, double defaultM) {
        if (itemText != null && !itemText.isBlank()) {
            String upper = itemText.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("GND") || upper.contains("SFC")) {
                return 0.0;
            }
            if (upper.contains("UNL")) {
                return Math.round(999.0 * FL_TO_M * 10.0) / 10.0;
            }
            Matcher ftMatcher = FT_PATTERN.matcher(upper);
            if (ftMatcher.find()) {
                return Math.round(Double.parseDouble(ftMatcher.group(1)) * FT_TO_M * 10.0) / 10.0;
            }
            Matcher flMatcher = FL_PATTERN.matcher(upper);
            if (flMatcher.find()) {
                return Math.round(Double.parseDouble(flMatcher.group(1)) * FL_TO_M * 10.0) / 10.0;
            }
        }
        if (flFallback != null && Double.isFinite(flFallback)) {
            return Math.round(flFallback * FL_TO_M * 10.0) / 10.0;
        }
        return defaultM;
    }

    public int parseAltitudeLimitFt(String itemText, Double flFallback, int defaultFt) {
        if (itemText != null && !itemText.isBlank()) {
            String upper = itemText.trim().toUpperCase(Locale.ROOT);
            if (upper.contains("GND") || upper.contains("SFC")) {
                return 0;
            }
            if (upper.contains("UNL")) {
                return 99900;
            }
            Matcher ftMatcher = FT_PATTERN.matcher(upper);
            if (ftMatcher.find()) {
                return Integer.parseInt(ftMatcher.group(1));
            }
            Matcher flMatcher = FL_PATTERN.matcher(upper);
            if (flMatcher.find()) {
                return Integer.parseInt(flMatcher.group(1)) * 100;
            }
        }
        if (flFallback != null && Double.isFinite(flFallback)) {
            return (int) Math.round(flFallback * 100.0);
        }
        return defaultFt;
    }

    public boolean isUasTfr(String subjectKey, String textUpper) {
        if (textUpper == null) {
            return false;
        }
        return textUpper.contains("44812")
                || textUpper.contains("UAS TFR")
                || textUpper.contains("UNMANNED AIRCRAFT")
                || (UAS_WORD_PATTERN.matcher(textUpper).find()
                        && (textUpper.contains("TEMPORARY FLIGHT RESTRICTION")
                                || TFR_WORD_PATTERN.matcher(textUpper).find()
                                || "RT".equals(subjectKey)));
    }

    public String classifyNotam(
            boolean uasTfr,
            String subjectKey,
            String series,
            String itemA,
            String qCode,
            String textUpper) {
        if (uasTfr) {
            return "UAS_TFR";
        }
        if ("RT".equals(subjectKey)
                || (textUpper != null && (textUpper.contains("TEMPORARY FLIGHT RESTRICTION")
                        || TFR_WORD_PATTERN.matcher(textUpper).find()))) {
            return "FDC_TFR";
        }
        if ("FDC".equalsIgnoreCase(series) || "F".equalsIgnoreCase(series)
                || (textUpper != null && FDC_WORD_PATTERN.matcher(textUpper).find())) {
            return "FDC";
        }
        if (qCode != null && !qCode.isBlank()
                && itemA != null && !itemA.isBlank()
                && !itemA.trim().toUpperCase(Locale.ROOT).startsWith("K")) {
            return "INTERNATIONAL";
        }
        return "NOTAM_D";
    }

    public List<String> parseIcaos(String raw) {
        if (raw == null) {
            return List.of("VVHM");
        }
        List<String> list = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
        return list.isEmpty() ? List.of("VVHM") : list;
    }
}
