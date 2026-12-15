package com.utm.safety.foresight.infrastructure.redis;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.commonlibrary.config.CommonJacksonConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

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
        return parseTypedJson(raw, typeRef);
    }

    <T> T parseTypedJson(String raw, TypeReference<T> typeRef) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(raw, typeRef);
        } catch (Exception ex) {
            log.warn("Redis foresight typed JSON decode fallback: {}", ex.getMessage());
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
        Optional<String> opt = readOptionalValue(key);
        return opt != null ? opt.orElse(null) : null;
    }

    Optional<String> readOptionalValue(String key) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) {
            return null;
        }
        try {
            return Optional.ofNullable(tpl.opsForValue().get(key));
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

    void addSetMember(String indexKey, String member, Duration ttl) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || member == null || member.isBlank()) return;
        try {
            var setOps = tpl.opsForSet();
            if (setOps == null) return;
            setOps.add(indexKey, member);
            if (ttl != null) tpl.expire(indexKey, ttl);
        } catch (Exception ex) {
            log.warn("Redis foresight index add fallback for {}: {}", indexKey, ex.getMessage());
        }
    }

    void removeSetMember(String indexKey, String member) {
        StringRedisTemplate tpl = redis();
        if (tpl == null || member == null || member.isBlank()) return;
        try {
            var setOps = tpl.opsForSet();
            if (setOps == null) return;
            setOps.remove(indexKey, member);
        } catch (Exception ex) {
            log.warn("Redis foresight index remove fallback for {}: {}", indexKey, ex.getMessage());
        }
    }

    Set<String> readSetMembers(String indexKey) {
        StringRedisTemplate tpl = redis();
        if (tpl == null) return null;
        try {
            var setOps = tpl.opsForSet();
            if (setOps == null) return null;
            Set<String> members = setOps.members(indexKey);
            return members != null ? members : Set.of();
        } catch (Exception ex) {
            log.warn("Redis foresight index read fallback for {}: {}", indexKey, ex.getMessage());
            return null;
        }
    }

    void deleteIndexedGroup(String indexKey, Set<String> localKeys, Function<String, String> keyMapper) {
        Set<String> allIds = new HashSet<>(localKeys);
        Set<String> indexed = readSetMembers(indexKey);
        if (indexed != null) allIds.addAll(indexed);
        for (String id : allIds) {
            deleteKey(keyMapper.apply(id));
        }
        deleteKey(indexKey);
    }
}
