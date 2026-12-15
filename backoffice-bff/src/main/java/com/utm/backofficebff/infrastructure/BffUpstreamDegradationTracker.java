package com.utm.backofficebff.infrastructure;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientResponseException;

@Component
public class BffUpstreamDegradationTracker {

    public static final String METRIC_NAME = "utm_upstream_degraded_total";

    private static final Logger log = LoggerFactory.getLogger(BffUpstreamDegradationTracker.class);

    private final Supplier<MeterRegistry> registrySupplier;

    public BffUpstreamDegradationTracker(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        this.registrySupplier = meterRegistryProvider != null ? meterRegistryProvider::getIfAvailable : () -> null;
    }

    public static boolean isNotFound(Throwable ex) {
        return ex instanceof WebClientResponseException responseEx
                && responseEx.getStatusCode().value() == HttpStatus.NOT_FOUND.value();
    }

    public static boolean isUnauthorized(Throwable ex) {
        return ex instanceof WebClientResponseException responseEx
                && responseEx.getStatusCode().value() == HttpStatus.UNAUTHORIZED.value();
    }

    public static boolean isForbidden(Throwable ex) {
        return ex instanceof WebClientResponseException responseEx
                && responseEx.getStatusCode().value() == HttpStatus.FORBIDDEN.value();
    }

    public void recordFailure(String upstream, String operation, Throwable ex) {
        incrementCounter(upstream, operation);
        log.warn(
                "BFF upstream degraded: upstream={} operation={} fallback=UNAVAILABLE cause={} message={}",
                sanitizeTag(upstream),
                sanitizeTag(operation),
                ex != null ? ex.getClass().getSimpleName() : "Unknown",
                ex != null ? ex.getMessage() : "no detail");
    }

    private void incrementCounter(String upstream, String operation) {
        MeterRegistry registry = registrySupplier.get();
        if (registry == null) {
            return;
        }
        Counter.builder(METRIC_NAME)
                .description("Count of degraded or failed upstream reactive HTTP calls from backoffice-bff")
                .tag("upstream", sanitizeTag(upstream))
                .tag("operation", sanitizeTag(operation))
                .register(registry)
                .increment();
    }

    private static String sanitizeTag(String value) {
        return (value == null || value.isBlank()) ? "unknown" : value.trim();
    }
}
