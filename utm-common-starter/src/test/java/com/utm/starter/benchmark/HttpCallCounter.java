package com.utm.starter.benchmark;

import org.springframework.http.client.ClientHttpRequestInterceptor;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

public final class HttpCallCounter {

    private final LongAdder totalCalls = new LongAdder();
    private final ConcurrentHashMap<String, LongAdder> byMethod = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, LongAdder> byPath = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, LongAdder> byFullTarget = new ConcurrentHashMap<>();

    public record Snapshot(
            long totalCalls,
            Map<String, Long> byMethod,
            Map<String, Long> byPath,
            Map<String, Long> byFullTarget) {

        public long countByPathPrefix(String prefix) {
            return byPath.entrySet().stream()
                    .filter(e -> e.getKey().startsWith(prefix))
                    .mapToLong(Map.Entry::getValue)
                    .sum();
        }

        public long countMatchingTarget(String substring) {
            return byFullTarget.entrySet().stream()
                    .filter(e -> e.getKey().contains(substring))
                    .mapToLong(Map.Entry::getValue)
                    .sum();
        }

        public String formatSummary() {
            return "total=" + totalCalls + " methods=" + byMethod + " paths=" + byPath.size();
        }
    }

    public void record(String method, URI uri) {
        String path = uri != null && uri.getRawPath() != null ? uri.getRawPath() : "";
        String target = (uri != null && uri.getRawQuery() != null && !uri.getRawQuery().isEmpty())
                ? path + "?" + uri.getRawQuery()
                : path;
        record(method, path, target);
    }

    public void record(String method, String path) {
        String safePath = path != null ? path : "";
        int queryIdx = safePath.indexOf('?');
        String cleanPath = queryIdx >= 0 ? safePath.substring(0, queryIdx) : safePath;
        record(method, cleanPath, safePath);
    }

    private void record(String method, String path, String fullTarget) {
        String m = (method == null || method.isBlank()) ? "UNKNOWN" : method.trim().toUpperCase(Locale.ROOT);
        totalCalls.increment();
        byMethod.computeIfAbsent(m, k -> new LongAdder()).increment();
        byPath.computeIfAbsent(path, k -> new LongAdder()).increment();
        byFullTarget.computeIfAbsent(m + " " + fullTarget, k -> new LongAdder()).increment();
    }

    public ClientHttpRequestInterceptor restClientInterceptor() {
        return (request, body, execution) -> {
            record(request.getMethod().name(), request.getURI());
            return execution.execute(request, body);
        };
    }

    public void reset() {
        totalCalls.reset();
        byMethod.clear();
        byPath.clear();
        byFullTarget.clear();
    }

    public long totalCalls() {
        return totalCalls.sum();
    }

    public Snapshot snapshot() {
        Map<String, Long> methods = new TreeMap<>();
        byMethod.forEach((k, v) -> methods.put(k, v.sum()));
        Map<String, Long> paths = new TreeMap<>();
        byPath.forEach((k, v) -> paths.put(k, v.sum()));
        Map<String, Long> targets = new TreeMap<>();
        byFullTarget.forEach((k, v) -> targets.put(k, v.sum()));
        return new Snapshot(totalCalls.sum(), Map.copyOf(methods), Map.copyOf(paths), Map.copyOf(targets));
    }
}
