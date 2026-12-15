package com.utm.safety.conflict.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Set;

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

    void writeValue(String key, String value, Duration ttl) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.opsForValue().set(key, value, ttl);
        } catch (Exception ex) {
            log.warn("Redis conflict state write failed for key {}: {}", key, ex.getMessage());
        }
    }

    String readValue(String key) {
        StringRedisTemplate rt = redis();
        if (rt == null) return null;
        try {
            return rt.opsForValue().get(key);
        } catch (Exception ex) {
            log.warn("Redis conflict state read failed for key {}: {}", key, ex.getMessage());
            return null;
        }
    }

    void writeJson(String key, Object value, Duration ttl) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.opsForValue().set(key, objectMapper.writeValueAsString(value), ttl);
        } catch (Exception ex) {
            log.warn("Redis conflict JSON write failed for key {}: {}", key, ex.getMessage());
        }
    }

    <T> T readJson(String key, Class<T> type) {
        String raw = readValue(key);
        if (raw == null || raw.isBlank()) return null;
        try {
            return objectMapper.readValue(raw, type);
        } catch (Exception ex) {
            log.warn("Redis conflict JSON decode failed for key {}: {}", key, ex.getMessage());
            return null;
        }
    }

    void deleteKey(String key) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.delete(key);
        } catch (Exception ex) {
            log.warn("Redis conflict delete failed for key {}: {}", key, ex.getMessage());
        }
    }

    Instant readInstant(String key) {
        String raw = readValue(key);
        if (raw == null || raw.isBlank()) return null;
        try {
            return Instant.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            log.warn("Redis conflict state malformed instant for key {}, evicting: {}", key, ex.getMessage());
            deleteKey(key);
            return null;
        }
    }

    void addSetMember(String key, String member, Duration ttl) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.opsForSet().add(key, member);
            if (ttl != null) {
                rt.expire(key, ttl);
            }
        } catch (Exception ex) {
            log.warn("Redis conflict set add failed for key {}: {}", key, ex.getMessage());
        }
    }

    void removeSetMember(String key, String member) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.opsForSet().remove(key, member);
        } catch (Exception ex) {
            log.warn("Redis conflict set remove failed for key {}: {}", key, ex.getMessage());
        }
    }

    void retainSetMembers(String key, Set<String> activeMembers, Duration ttl) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            if (activeMembers == null || activeMembers.isEmpty()) {
                rt.delete(key);
                return;
            }
            Set<String> members = rt.opsForSet().members(key);
            if (members == null || members.isEmpty()) return;
            List<String> stale = members.stream().filter(m -> !activeMembers.contains(m)).toList();
            if (!stale.isEmpty()) {
                rt.opsForSet().remove(key, stale.toArray(new Object[0]));
            }
            if (stale.size() >= members.size()) {
                rt.delete(key);
            } else if (ttl != null) {
                rt.expire(key, ttl);
            }
        } catch (Exception ex) {
            log.warn("Redis conflict set retain failed for key {}: {}", key, ex.getMessage());
        }
    }

    boolean isSetMember(String key, String member) {
        StringRedisTemplate rt = redis();
        if (rt == null) return false;
        try {
            return Boolean.TRUE.equals(rt.opsForSet().isMember(key, member));
        } catch (Exception ex) {
            log.warn("Redis conflict set lookup failed for key {}: {}", key, ex.getMessage());
            return false;
        }
    }

    private StringRedisTemplate redis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }
}
