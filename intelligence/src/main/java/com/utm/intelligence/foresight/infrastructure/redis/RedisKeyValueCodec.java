package com.utm.intelligence.foresight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

@Slf4j
final class RedisKeyValueCodec {

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    RedisKeyValueCodec(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
    }

    private StringRedisTemplate redis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    void writeJson(String key, Object value, Duration ttl) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return;
        }
        try {
            tpl.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (Exception ex) {
            log.warn("Redis foresight JSON write fallback for {}: {}", key, ex.getMessage());
        }
    }

    <T> T readJson(String key, Class<T> type) {
        String raw = readValue(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, type);
        } catch (Exception ex) {
            log.warn("Redis foresight JSON decode fallback for {}: {}", key, ex.getMessage());
            return null;
        }
    }

    <T> T readTypedJson(String key, TypeReference<T> typeRef) {
        String raw = readValue(key);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, typeRef);
        } catch (Exception ex) {
            log.warn("Redis foresight typed JSON decode fallback for {}: {}", key, ex.getMessage());
            return null;
        }
    }

    void writeValue(String key, String value, Duration ttl) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || value == null) {
            return;
        }
        try {
            tpl.opsForValue().set(key, value, ttl);
        } catch (Exception ex) {
            log.warn("Redis foresight value write fallback for {}: {}", key, ex.getMessage());
        }
    }

    String readValue(String key) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) {
            return null;
        }
        try {
            return tpl.opsForValue().get(key);
        } catch (Exception ex) {
            log.warn("Redis foresight value read fallback for {}: {}", key, ex.getMessage());
            return null;
        }
    }

    void deleteKey(String key) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) {
            return;
        }
        try {
            tpl.delete(key);
        } catch (Exception ex) {
            log.warn("Redis foresight delete fallback for {}: {}", key, ex.getMessage());
        }
    }
}
