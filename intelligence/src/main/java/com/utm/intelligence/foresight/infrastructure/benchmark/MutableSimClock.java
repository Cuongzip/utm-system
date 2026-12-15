package com.utm.intelligence.foresight.infrastructure.benchmark;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;

public final class MutableSimClock extends Clock {

    private final AtomicLong epochMillis;
    private final ZoneId zone;

    public MutableSimClock(Instant initialInstant) {
        this(initialInstant, ZoneOffset.UTC);
    }

    public MutableSimClock(Instant initialInstant, ZoneId zone) {
        this.epochMillis = new AtomicLong(initialInstant.toEpochMilli());
        this.zone = zone;
    }

    public void advanceSeconds(long deltaSeconds) {
        if (deltaSeconds != 0L) {
            epochMillis.addAndGet(deltaSeconds * 1000L);
        }
    }

    public void advanceMillis(long deltaMillis) {
        if (deltaMillis != 0L) {
            epochMillis.addAndGet(deltaMillis);
        }
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return new MutableSimClock(instant(), zone);
    }

    @Override
    public long millis() {
        return epochMillis.get();
    }

    @Override
    public Instant instant() {
        return Instant.ofEpochMilli(epochMillis.get());
    }
}
