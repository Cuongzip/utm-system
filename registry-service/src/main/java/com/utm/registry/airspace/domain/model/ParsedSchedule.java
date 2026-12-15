package com.utm.registry.airspace.domain.model;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;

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
