package com.utm.flightops.flight.infrastructure.scheduler;

import com.utm.flightops.flight.application.FlightConformanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ConformanceWatchdogScheduler {

    private final FlightConformanceService conformanceService;

    @Scheduled(fixedDelay = 5000)
    public void runConformanceWatchdog() {
        conformanceService.checkActiveFlightsConformance();
    }
}
