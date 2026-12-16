package com.utm.registry.airspace.infrastructure.redis;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.utm.contracts.ais.AisRedisKeys;
import com.utm.contracts.ais.AisSnapshotEnvelope;
import com.utm.contracts.common.DegradedData;
import com.utm.registry.airspace.api.viewmodel.client.OpenaipFeedClientVm.OpenaipAirspaceItemVm;
import com.utm.registry.airspace.api.viewmodel.zone.GeoJsonPolygonVm;
import com.utm.starter.config.CommonJacksonConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@Service
@Slf4j
public class RedisOpenaipFeedReader implements OpenaipFeedReader {

    static final long LOCAL_CACHE_TTL_MS = 5_000L;
    private static final String SOURCE = "weather-ais-openaip";
    private static final TypeReference<AisSnapshotEnvelope<RawOpenaipSnapshot>> ENVELOPE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectReader envelopeReader;
    private final Clock clock;
    private volatile CachedEnvelope cachedEnvelope;

    public RedisOpenaipFeedReader(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider,
            Clock clock) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolvedMapper = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        ObjectMapper effectiveMapper = resolvedMapper != null ? resolvedMapper : CommonJacksonConfig.SHARED_MAPPER;
        this.envelopeReader = effectiveMapper.readerFor(ENVELOPE_TYPE);
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public static RedisOpenaipFeedReader withDependencies(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectMapper objectMapper,
            Clock clock) {
        ObjectProvider<ObjectMapper> mapperProvider = new ObjectProvider<>() {
            @Override
            public ObjectMapper getObject() {
                return objectMapper;
            }

            @Override
            public ObjectMapper getIfAvailable() {
                return objectMapper;
            }

            @Override
            public ObjectMapper getIfUnique() {
                return objectMapper;
            }
        };
        return new RedisOpenaipFeedReader(redisTemplateProvider, mapperProvider, clock);
    }

    @Override
    public DegradedData<List<OpenaipAirspaceItemVm>> getOpenaipAirspaces() {
        StringRedisTemplate redisTemplate = redisTemplateProvider != null
                ? redisTemplateProvider.getIfAvailable()
                : null;
        if (redisTemplate == null) {
            log.warn("Redis template unavailable while reading OpenAIP zones from {}", AisRedisKeys.OPENAIP_ZONES);
            return DegradedData.unavailable(SOURCE);
        }
        Instant now = clock.instant();
        long nowMs = now.toEpochMilli();
        CachedEnvelope cached = cachedEnvelope;
        if (cached != null && nowMs >= cached.cachedAtMs() && (nowMs - cached.cachedAtMs()) < LOCAL_CACHE_TTL_MS) {
            DegradedData<List<OpenaipAirspaceItemVm>> view = cached.envelope().toDegradedData(now, SOURCE);
            if (!view.isLive() || cached.envelope().staleAfter() == null || !now.isAfter(cached.envelope().staleAfter())) {
                return view;
            }
        }
        try {
            String raw = redisTemplate.opsForValue().get(AisRedisKeys.OPENAIP_ZONES);
            if (raw == null || raw.isBlank()) {
                log.debug("Cold Redis cache for OpenAIP key {}", AisRedisKeys.OPENAIP_ZONES);
                return DegradedData.unavailable(SOURCE);
            }
            byte[] digest = sha256(raw);
            cached = cachedEnvelope;
            if (cached != null && cached.rawLength() == raw.length() && Arrays.equals(cached.sha256(), digest)) {
                cachedEnvelope = new CachedEnvelope(cached.rawLength(), cached.sha256(), cached.envelope(), nowMs);
                return cached.envelope().toDegradedData(now, SOURCE);
            }
            AisSnapshotEnvelope<RawOpenaipSnapshot> rawEnvelope = envelopeReader.readValue(raw);
            if (rawEnvelope == null) {
                return DegradedData.unavailable(SOURCE);
            }
            DegradedData<RawOpenaipSnapshot> degradedSnapshot = rawEnvelope.toDegradedData(now, SOURCE);
            if (!degradedSnapshot.isAvailable()) {
                return DegradedData.unavailable(degradedSnapshot.degradedSources(), degradedSnapshot.asOf());
            }
            List<RawOpenaipZone> zones = degradedSnapshot.data().airspaces();
            List<OpenaipAirspaceItemVm> items;
            if (zones == null || zones.isEmpty()) {
                items = List.of();
            } else {
                List<OpenaipAirspaceItemVm> mapped = new ArrayList<>(zones.size());
                for (RawOpenaipZone zone : zones) {
                    if (zone != null) {
                        mapped.add(new OpenaipAirspaceItemVm(
                                zone.id(),
                                zone.name(),
                                zone.type(),
                                zone.severity(),
                                zone.lowerLimitM(),
                                zone.upperLimitM(),
                                zone.geometry()));
                    }
                }
                items = List.copyOf(mapped);
            }
            AisSnapshotEnvelope<List<OpenaipAirspaceItemVm>> typed = new AisSnapshotEnvelope<>(
                    items, rawEnvelope.fetchedAt(), rawEnvelope.staleAfter(), rawEnvelope.source());
            cachedEnvelope = new CachedEnvelope(raw.length(), digest, typed, nowMs);
            return new DegradedData<>(
                    degradedSnapshot.status(),
                    items,
                    degradedSnapshot.degradedSources(),
                    degradedSnapshot.asOf());
        } catch (Exception ex) {
            log.warn("Failed to read OpenAIP zones from Redis key {}: {}", AisRedisKeys.OPENAIP_ZONES, ex.getMessage());
            return DegradedData.unavailable(SOURCE);
        }
    }

    private static byte[] sha256(String raw) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private record CachedEnvelope(
            int rawLength,
            byte[] sha256,
            AisSnapshotEnvelope<List<OpenaipAirspaceItemVm>> envelope,
            long cachedAtMs) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawOpenaipSnapshot(List<RawOpenaipZone> airspaces) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawOpenaipZone(
            String id,
            String name,
            String type,
            String severity,
            Double lowerLimitM,
            Double upperLimitM,
            @JsonDeserialize(using = LenientGeoJsonPolygonDeserializer.class)
            GeoJsonPolygonVm geometry) {
    }

    static final class LenientGeoJsonPolygonDeserializer extends JsonDeserializer<GeoJsonPolygonVm> {

        @Override
        public GeoJsonPolygonVm deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            JsonToken token = p.currentToken();
            if (token == JsonToken.VALUE_NULL) {
                return null;
            }
            if (token != JsonToken.START_OBJECT) {
                p.skipChildren();
                return null;
            }
            String type = null;
            List<List<List<Double>>> coordinates = null;
            boolean invalid = false;
            while ((token = p.nextToken()) != null && token != JsonToken.END_OBJECT) {
                String field = p.currentName();
                JsonToken valueToken = p.nextToken();
                if ("type".equals(field)) {
                    if (valueToken == JsonToken.VALUE_STRING) {
                        type = p.getText();
                    } else if (valueToken == JsonToken.VALUE_NULL) {
                        type = null;
                    } else {
                        p.skipChildren();
                        invalid = true;
                    }
                } else if ("coordinates".equals(field)) {
                    if (valueToken == JsonToken.VALUE_NULL) {
                        coordinates = null;
                    } else if (valueToken == JsonToken.START_ARRAY) {
                        coordinates = readRings(p);
                        if (coordinates == null) {
                            invalid = true;
                        }
                    } else {
                        p.skipChildren();
                        invalid = true;
                    }
                } else {
                    p.skipChildren();
                }
            }
            return invalid ? null : new GeoJsonPolygonVm(type, coordinates);
        }

        private static List<List<List<Double>>> readRings(JsonParser p) throws IOException {
            List<List<List<Double>>> rings = new ArrayList<>(2);
            boolean invalid = false;
            JsonToken token;
            while ((token = p.nextToken()) != null && token != JsonToken.END_ARRAY) {
                if (token == JsonToken.VALUE_NULL) {
                    if (!invalid) {
                        rings.add(null);
                    }
                } else if (token == JsonToken.START_ARRAY && !invalid) {
                    List<List<Double>> ring = readPositions(p);
                    if (ring == null) {
                        invalid = true;
                    } else {
                        rings.add(ring);
                    }
                } else {
                    p.skipChildren();
                    invalid = true;
                }
            }
            return invalid ? null : rings;
        }

        private static List<List<Double>> readPositions(JsonParser p) throws IOException {
            List<List<Double>> positions = new ArrayList<>(8);
            boolean invalid = false;
            JsonToken token;
            while ((token = p.nextToken()) != null && token != JsonToken.END_ARRAY) {
                if (token == JsonToken.VALUE_NULL) {
                    if (!invalid) {
                        positions.add(null);
                    }
                } else if (token == JsonToken.START_ARRAY && !invalid) {
                    List<Double> coord = readCoord(p);
                    if (coord == null) {
                        invalid = true;
                    } else {
                        positions.add(coord);
                    }
                } else {
                    p.skipChildren();
                    invalid = true;
                }
            }
            return invalid ? null : positions;
        }

        private static List<Double> readCoord(JsonParser p) throws IOException {
            List<Double> coord = new ArrayList<>(2);
            boolean invalid = false;
            JsonToken token;
            while ((token = p.nextToken()) != null && token != JsonToken.END_ARRAY) {
                if (token == JsonToken.VALUE_NULL) {
                    if (!invalid) {
                        coord.add(null);
                    }
                } else if (token.isNumeric() && !invalid) {
                    coord.add(p.getDoubleValue());
                } else {
                    p.skipChildren();
                    invalid = true;
                }
            }
            return invalid ? null : coord;
        }
    }
}
