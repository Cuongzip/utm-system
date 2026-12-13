package com.utm.contracts.client;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

import java.time.Instant;
import java.util.Map;

@HttpExchange(accept = "application/json", contentType = "application/json")
public interface SimulationClient {

    @GetExchange("/api/v1/simulations/{sessionId}")
    SimulationSessionSummary getSession(@PathVariable("sessionId") String sessionId);

    @PostExchange("/api/v1/simulations")
    SimulationSessionSummary createSession(@RequestBody Map<String, Object> request);

    @PostExchange("/api/v1/simulations/{sessionId}/start")
    SimulationSessionSummary startSession(@PathVariable("sessionId") String sessionId);

    @PostExchange("/api/v1/simulations/{sessionId}/stop")
    SimulationSessionSummary stopSession(@PathVariable("sessionId") String sessionId);

    record SimulationSessionSummary(
            String id,
            String flightId,
            String status,
            Double speedMultiplier,
            Instant startedAt) {
    }
}
