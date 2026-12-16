package com.utm.safety.foresight.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;

public final class Ed269ScheduleEvaluator {

    private Ed269ScheduleEvaluator() {
    }

    public record ParsedSchedule(
            boolean empty,
            boolean disabled,
            ZoneId zoneId,
            EnumSet<DayOfWeek> daysOfWeek,
            LocalTime startTime,
            LocalTime endTime) {
        public static final ParsedSchedule ALWAYS_ACTIVE = new ParsedSchedule(true, false, null, null, null, null);
        public static final ParsedSchedule DISABLED = new ParsedSchedule(false, true, null, null, null, null);
    }

    public static ParsedSchedule parseSchedule(Map<String, Object> schedule) {
        if (schedule == null || schedule.isEmpty()) {
            return ParsedSchedule.ALWAYS_ACTIVE;
        }
        if (Boolean.FALSE.equals(schedule.get("enabled")) || Boolean.FALSE.equals(schedule.get("active"))) {
            return ParsedSchedule.DISABLED;
        }
        ZoneId zoneId = parseZoneId(schedule.get("timezone"));
        EnumSet<DayOfWeek> daysOfWeek = null;
        Object daysObj = schedule.get("daysOfWeek");
        if (daysObj == null) {
            daysObj = schedule.get("days");
        }
        if (daysObj instanceof Collection<?> days && !days.isEmpty()) {
            daysOfWeek = EnumSet.noneOf(DayOfWeek.class);
            for (Object token : days) {
                addMatchedDays(token, daysOfWeek);
            }
        }
        return new ParsedSchedule(false, false, zoneId, daysOfWeek,
                parseLocalTime(schedule.get("startTime")), parseLocalTime(schedule.get("endTime")));
    }

    public static boolean isEffectiveAt(
            ZonedDateTime effectiveStart, ZonedDateTime effectiveEnd, ParsedSchedule parsedSchedule, ZonedDateTime now) {
        if (effectiveStart != null && now.isBefore(effectiveStart)) {
            return false;
        }
        if (effectiveEnd != null && now.isAfter(effectiveEnd)) {
            return false;
        }
        return isWithinParsedSchedule(parsedSchedule, now);
    }

    public static boolean isEffectiveInWindow(
            ZonedDateTime effectiveStart,
            ZonedDateTime effectiveEnd,
            ParsedSchedule ps,
            ZonedDateTime windowStart,
            ZonedDateTime windowEnd,
            ZonedDateTime fallbackNow) {
        if (windowStart == null && windowEnd == null) {
            return isEffectiveAt(effectiveStart, effectiveEnd, ps, fallbackNow);
        }
        if (windowEnd == null) {
            return isEffectiveAt(effectiveStart, effectiveEnd, ps, windowStart);
        }
        if (windowStart == null || !windowEnd.isAfter(windowStart)) {
            return isEffectiveAt(effectiveStart, effectiveEnd, ps, windowEnd);
        }
        if (effectiveStart != null && !windowEnd.isAfter(effectiveStart)) {
            return false;
        }
        if (effectiveEnd != null && !windowStart.isBefore(effectiveEnd)) {
            return false;
        }
        if (ps == null || ps.empty()) {
            return true;
        }
        if (ps.disabled()) {
            return false;
        }
        ZonedDateTime overlapStart = (effectiveStart != null && effectiveStart.isAfter(windowStart))
                ? effectiveStart : windowStart;
        ZonedDateTime overlapEnd = (effectiveEnd != null && effectiveEnd.isBefore(windowEnd))
                ? effectiveEnd : windowEnd;
        if (!overlapStart.isBefore(overlapEnd)) {
            return isWithinParsedSchedule(ps, overlapStart);
        }
        return isScheduleEffectiveInWindow(ps, overlapStart, overlapEnd);
    }

    private static boolean isScheduleEffectiveInWindow(
            ParsedSchedule ps, ZonedDateTime overlapStart, ZonedDateTime overlapEnd) {
        if (ps.daysOfWeek() != null && ps.daysOfWeek().isEmpty()) {
            return false;
        }
        ZonedDateTime start = ps.zoneId() != null ? overlapStart.withZoneSameInstant(ps.zoneId()) : overlapStart;
        ZonedDateTime end = ps.zoneId() != null ? overlapEnd.withZoneSameInstant(ps.zoneId()) : overlapEnd;
        LocalDate firstDate = start.toLocalDate();
        LocalDate lastDate = end.toLocalDate();
        long spanDays = ChronoUnit.DAYS.between(firstDate, lastDate) + 1;
        if (spanDays <= 0) {
            return isWithinParsedSchedule(ps, start);
        }
        if (ps.startTime() == null || ps.endTime() == null) {
            if (ps.daysOfWeek() == null || spanDays >= 7) {
                return true;
            }
            for (int d = 0; d < spanDays; d++) {
                if (ps.daysOfWeek().contains(firstDate.plusDays(d).getDayOfWeek())) {
                    return true;
                }
            }
            return false;
        }
        int daysToCheck = (int) Math.min(8L, spanDays);
        boolean wrapsMidnight = ps.startTime().isAfter(ps.endTime());
        for (int d = 0; d < daysToCheck; d++) {
            LocalDate date = firstDate.plusDays(d);
            DayOfWeek dow = date.getDayOfWeek();
            LocalTime dayStart = d == 0 ? start.toLocalTime() : LocalTime.MIN;
            LocalTime dayEnd = date.equals(lastDate) ? end.toLocalTime() : LocalTime.MAX;
            if (!wrapsMidnight) {
                if (ps.daysOfWeek() != null && !ps.daysOfWeek().contains(dow)) {
                    continue;
                }
                if (!dayEnd.isBefore(ps.startTime()) && !dayStart.isAfter(ps.endTime())) {
                    return true;
                }
            } else {
                boolean todayScheduled = ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow);
                boolean prevDayScheduled = ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow.minus(1));
                if ((todayScheduled && !dayEnd.isBefore(ps.startTime()))
                        || (prevDayScheduled && !dayStart.isAfter(ps.endTime()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isWithinParsedSchedule(ParsedSchedule ps, ZonedDateTime now) {
        if (ps == null || ps.empty()) {
            return true;
        }
        if (ps.disabled()) {
            return false;
        }
        ZonedDateTime zonedNow = ps.zoneId() != null ? now.withZoneSameInstant(ps.zoneId()) : now;
        DayOfWeek dow = zonedNow.getDayOfWeek();
        if (ps.startTime() != null && ps.endTime() != null) {
            LocalTime currentTime = zonedNow.toLocalTime();
            if (!ps.startTime().isAfter(ps.endTime())) {
                if (ps.daysOfWeek() != null && !ps.daysOfWeek().contains(dow)) {
                    return false;
                }
                return !currentTime.isBefore(ps.startTime()) && !currentTime.isAfter(ps.endTime());
            }
            if (!currentTime.isBefore(ps.startTime())) {
                return ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow);
            }
            if (!currentTime.isAfter(ps.endTime())) {
                return ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow.minus(1));
            }
            return false;
        }
        return ps.daysOfWeek() == null || ps.daysOfWeek().contains(dow);
    }

    private static ZoneId parseZoneId(Object tzObj) {
        if (tzObj instanceof String tz && !tz.isBlank()) {
            try {
                return ZoneId.of(tz.trim());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private static void addMatchedDays(Object token, EnumSet<DayOfWeek> target) {
        if (token instanceof Number num) {
            int n = num.intValue();
            if (n == 0 || n == 7) {
                target.add(DayOfWeek.SUNDAY);
            } else if (n >= 1 && n <= 6) {
                target.add(DayOfWeek.of(n));
            }
            return;
        }
        if (token instanceof String raw && !raw.isBlank()) {
            String s = raw.trim().toUpperCase(Locale.ROOT);
            if (s.length() < 3) {
                return;
            }
            for (DayOfWeek dow : DayOfWeek.values()) {
                if (dow.name().startsWith(s)) {
                    target.add(dow);
                }
            }
        }
    }

    private static LocalTime parseLocalTime(Object raw) {
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return LocalTime.parse(s.trim());
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }
}
