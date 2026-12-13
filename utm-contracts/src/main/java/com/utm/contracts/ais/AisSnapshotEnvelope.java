package com.utm.contracts.ais;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.utm.contracts.common.DegradedData;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AisSnapshotEnvelope<T>(
        T data,
        Instant fetchedAt,
        Instant staleAfter,
        String source
) {
    public static <T> AisSnapshotEnvelope<T> fresh(
            T data,
            Instant fetchedAt,
            Duration freshnessWindow,
            String source) {
        Instant effectiveFetchedAt = fetchedAt != null ? fetchedAt : Instant.now();
        Instant effectiveStaleAfter = freshnessWindow != null
                ? effectiveFetchedAt.plus(freshnessWindow)
                : effectiveFetchedAt;
        return new AisSnapshotEnvelope<>(data, effectiveFetchedAt, effectiveStaleAfter, source);
    }

    public DegradedData<T> toDegradedData(Instant now, String fallbackSource) {
        String effectiveSource = (source != null && !source.isBlank()) ? source : fallbackSource;
        Instant evaluationTime = now != null ? now : Instant.now();
        Instant effectiveFetchedAt = fetchedAt != null ? fetchedAt : evaluationTime;
        if (data == null) {
            return DegradedData.unavailable(effectiveSource);
        }
        if (staleAfter != null && evaluationTime.isAfter(staleAfter)) {
            List<String> sources = (effectiveSource != null && !effectiveSource.isBlank())
                    ? List.of(effectiveSource)
                    : List.of();
            return DegradedData.staleCache(data, sources, effectiveFetchedAt);
        }
        return DegradedData.live(data, effectiveFetchedAt);
    }
}
