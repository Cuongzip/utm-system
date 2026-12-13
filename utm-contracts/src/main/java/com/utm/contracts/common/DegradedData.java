package com.utm.contracts.common;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public record DegradedData<T>(
        Status status,
        T data,
        List<String> degradedSources,
        Instant asOf
) {
    public enum Status {
        LIVE,
        STALE_CACHE,
        UNAVAILABLE
    }

    public DegradedData {
        Objects.requireNonNull(status, "status must not be null");
        degradedSources = degradedSources == null ? List.of() : List.copyOf(degradedSources);
        asOf = asOf == null ? Instant.now() : asOf;
    }

    public static <T> DegradedData<T> live(T data) {
        return new DegradedData<>(Status.LIVE, data, List.of(), Instant.now());
    }

    public static <T> DegradedData<T> live(T data, Instant asOf) {
        return new DegradedData<>(Status.LIVE, data, List.of(), asOf);
    }

    public static <T> DegradedData<T> staleCache(T data, List<String> degradedSources) {
        return new DegradedData<>(Status.STALE_CACHE, data, degradedSources, Instant.now());
    }

    public static <T> DegradedData<T> staleCache(T data, List<String> degradedSources, Instant asOf) {
        return new DegradedData<>(Status.STALE_CACHE, data, degradedSources, asOf);
    }

    public static <T> DegradedData<T> staleCache(T data, String degradedSource) {
        List<String> sources = (degradedSource == null || degradedSource.isBlank())
                ? List.of()
                : List.of(degradedSource);
        return new DegradedData<>(Status.STALE_CACHE, data, sources, Instant.now());
    }

    public static <T> DegradedData<T> unavailable(List<String> degradedSources) {
        return new DegradedData<>(Status.UNAVAILABLE, null, degradedSources, Instant.now());
    }

    public static <T> DegradedData<T> unavailable(List<String> degradedSources, Instant asOf) {
        return new DegradedData<>(Status.UNAVAILABLE, null, degradedSources, asOf);
    }

    public static <T> DegradedData<T> unavailable(String degradedSource) {
        List<String> sources = (degradedSource == null || degradedSource.isBlank())
                ? List.of()
                : List.of(degradedSource);
        return new DegradedData<>(Status.UNAVAILABLE, null, sources, Instant.now());
    }

    public boolean isLive() {
        return status == Status.LIVE;
    }

    public boolean isDegraded() {
        return status != Status.LIVE;
    }

    public boolean isAvailable() {
        return status != Status.UNAVAILABLE && data != null;
    }
}
