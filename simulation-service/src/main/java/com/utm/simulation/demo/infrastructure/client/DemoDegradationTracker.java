package com.utm.simulation.demo.infrastructure.client;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;

import java.util.function.Supplier;

@Component
@Slf4j
public class DemoDegradationTracker {

    public static final String METRIC_NAME = "utm_upstream_degraded_total";

    private final Supplier<MeterRegistry> registrySupplier;

    public DemoDegradationTracker(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.registrySupplier = meterRegistryProvider != null ? meterRegistryProvider::getIfAvailable : () -> null;
    }

    public static DemoDegradationTracker forRegistry(MeterRegistry registry) {
        return new DemoDegradationTracker(new ObjectProvider<>() {
            @Override
            public MeterRegistry getObject() {
                return registry;
            }

            @Override
            public MeterRegistry getIfAvailable() {
                return registry;
            }

            @Override
            public MeterRegistry getIfUnique() {
                return registry;
            }
        });
    }

    public static boolean isNotFound(Throwable ex) {
        return ex instanceof HttpClientErrorException.NotFound
                || (ex instanceof HttpStatusCodeException statusEx && statusEx.getStatusCode().value() == 404);
    }

    public void recordFailure(String upstream, String operation, Throwable ex) {
        incrementCounter(upstream, operation);
        log.warn(
                "Demo upstream call degraded: upstream={} operation={} cause={} message={}",
                upstream,
                operation,
                ex != null ? ex.getClass().getSimpleName() : "Unknown",
                ex != null ? ex.getMessage() : "no detail");
    }

    private void incrementCounter(String upstream, String operation) {
        MeterRegistry registry = registrySupplier.get();
        if (registry == null) {
            return;
        }
        Counter.builder(METRIC_NAME)
                .description("Count of degraded or failed upstream calls from simulation-service demo launcher")
                .tag("upstream", sanitizeTag(upstream))
                .tag("operation", sanitizeTag(operation))
                .register(registry)
                .increment();
    }

    private static String sanitizeTag(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value.trim();
    }
}
