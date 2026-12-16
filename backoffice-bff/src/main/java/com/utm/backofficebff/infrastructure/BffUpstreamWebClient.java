package com.utm.backofficebff.infrastructure;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Component
public class BffUpstreamWebClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<Object> OBJECT_TYPE =
            new ParameterizedTypeReference<>() {};

    private final WebClient webClient;
    private final BffUpstreamDegradationTracker degradationTracker;
    private final Duration timeout;

    public BffUpstreamWebClient(
            WebClient bffWebClient,
            BffUpstreamDegradationTracker degradationTracker,
            @Value("${bff.upstream.timeout-ms:5000}") long timeoutMs) {
        this.webClient = bffWebClient;
        this.degradationTracker = degradationTracker;
        this.timeout = Duration.ofMillis(Math.max(500L, timeoutMs));
    }

    public record UpstreamResult<T>(T value, boolean degraded, String source) {
        public static <T> UpstreamResult<T> live(T value) {
            return new UpstreamResult<>(value, false, null);
        }

        public static <T> UpstreamResult<T> degraded(T fallback, String source) {
            return new UpstreamResult<>(fallback, true, source);
        }
    }

    public Mono<Map<String, Object>> getRequiredMap(
            String baseUrl,
            String path,
            String bearerToken,
            String acceptLanguage) {
        return buildGetRequest(baseUrl, path, bearerToken, acceptLanguage)
                .retrieve()
                .bodyToMono(MAP_TYPE)
                .timeout(timeout)
                .onErrorMap(WebClientResponseException.class, this::mapRequiredStatusException)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found")));
    }

    public Mono<UpstreamResult<Optional<Map<String, Object>>>> getOptionalMap(
            String baseUrl,
            String path,
            String bearerToken,
            String acceptLanguage,
            String upstreamSource,
            String operation,
            boolean treat404AsEmpty) {
        return buildGetRequest(baseUrl, path, bearerToken, acceptLanguage)
                .retrieve()
                .bodyToMono(MAP_TYPE)
                .timeout(timeout)
                .map(body -> UpstreamResult.live(Optional.of(body)))
                .defaultIfEmpty(UpstreamResult.live(Optional.empty()))
                .onErrorResume(ex -> handleOptionalError(
                        ex,
                        Optional.empty(),
                        upstreamSource,
                        operation,
                        treat404AsEmpty));
    }

    public Mono<UpstreamResult<List<Map<String, Object>>>> getOptionalList(
            String baseUrl,
            String path,
            String bearerToken,
            String acceptLanguage,
            String upstreamSource,
            String operation,
            boolean treat404AsEmpty) {
        return buildGetRequest(baseUrl, path, bearerToken, acceptLanguage)
                .retrieve()
                .bodyToMono(OBJECT_TYPE)
                .timeout(timeout)
                .map(body -> UpstreamResult.live(extractMapList(body)))
                .defaultIfEmpty(UpstreamResult.live(List.of()))
                .onErrorResume(ex -> handleOptionalError(
                        ex,
                        List.of(),
                        upstreamSource,
                        operation,
                        treat404AsEmpty));
    }

    public Mono<UpstreamResult<List<Map<String, Object>>>> postOptionalList(
            String baseUrl,
            String path,
            Object requestBody,
            String bearerToken,
            String acceptLanguage,
            String upstreamSource,
            String operation) {
        WebClient.RequestBodySpec spec = webClient.post()
                .uri(resolveUri(baseUrl, path))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON);
        if (acceptLanguage != null && !acceptLanguage.isBlank()) {
            spec = spec.header(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage);
        }
        return spec.bodyValue(requestBody)
                .retrieve()
                .bodyToMono(OBJECT_TYPE)
                .timeout(timeout)
                .map(body -> UpstreamResult.live(extractMapList(body)))
                .defaultIfEmpty(UpstreamResult.live(List.of()))
                .onErrorResume(ex -> handleOptionalError(
                        ex,
                        List.of(),
                        upstreamSource,
                        operation,
                        false));
    }

    private WebClient.RequestHeadersSpec<?> buildGetRequest(
            String baseUrl,
            String path,
            String bearerToken,
            String acceptLanguage) {
        WebClient.RequestHeadersSpec<?> spec = webClient.get()
                .uri(resolveUri(baseUrl, path))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken)
                .accept(MediaType.APPLICATION_JSON);
        if (acceptLanguage != null && !acceptLanguage.isBlank()) {
            spec = spec.header(HttpHeaders.ACCEPT_LANGUAGE, acceptLanguage);
        }
        return spec;
    }

    private static String resolveUri(String baseUrl, String path) {
        String normalizedBase = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        String normalizedPath = path.startsWith("/") ? path : "/" + path;
        return normalizedBase + normalizedPath;
    }

    private <T> Mono<UpstreamResult<T>> handleOptionalError(
            Throwable ex,
            T fallback,
            String upstreamSource,
            String operation,
            boolean treat404AsEmpty) {
        if (BffUpstreamDegradationTracker.isUnauthorized(ex)) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Upstream rejected bearer token"));
        }
        if (treat404AsEmpty && BffUpstreamDegradationTracker.isNotFound(ex)) {
            return Mono.just(UpstreamResult.live(fallback));
        }
        degradationTracker.recordFailure(upstreamSource, operation, ex);
        return Mono.just(UpstreamResult.degraded(fallback, upstreamSource));
    }

    private ResponseStatusException mapRequiredStatusException(WebClientResponseException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        if (status == HttpStatus.NOT_FOUND) {
            return new ResponseStatusException(HttpStatus.NOT_FOUND, "Requested resource not found", ex);
        }
        if (status == HttpStatus.FORBIDDEN) {
            return new ResponseStatusException(HttpStatus.FORBIDDEN, "Access forbidden by upstream service", ex);
        }
        if (status == HttpStatus.UNAUTHORIZED) {
            return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Upstream rejected bearer token", ex);
        }
        return new ResponseStatusException(
                status != null ? status : HttpStatus.BAD_GATEWAY,
                "Upstream request failed",
                ex);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> extractMapList(Object body) {
        if (body == null) {
            return List.of();
        }
        Object rawList = body;
        if (body instanceof Map<?, ?> map) {
            if (map.get("items") instanceof List<?> items) {
                rawList = items;
            } else if (map.get("data") instanceof List<?> data) {
                rawList = data;
            } else if (map.get("content") instanceof List<?> content) {
                rawList = content;
            } else {
                return List.of();
            }
        }
        if (!(rawList instanceof List<?> list)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> entry) {
                result.add((Map<String, Object>) entry);
            }
        }
        return result;
    }
}
