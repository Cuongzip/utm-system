package com.utm.safety.conflict.infrastructure.redis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utm.starter.config.CommonJacksonConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
final class RedisKeyValueCodec {

    private static final int BATCH_CHUNK_SIZE = 250;
    private static final DefaultRedisScript<Long> MSET_EX_SCRIPT = new DefaultRedisScript<>(
            "local ttl = ARGV[#KEYS + 1] "
                    + "for i = 1, #KEYS do "
                    + "redis.call('SET', KEYS[i], ARGV[i], 'EX', ttl) "
                    + "end "
                    + "return #KEYS",
            Long.class);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper;

    RedisKeyValueCodec(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
        ObjectMapper resolved = objectMapperProvider != null ? objectMapperProvider.getIfAvailable() : null;
        this.objectMapper = resolved != null ? resolved : CommonJacksonConfig.SHARED_MAPPER;
    }

    boolean isAvailable() {
        return redis() != null;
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

    void writeJsonBatch(Map<String, ?> entries, Duration ttl) {
        if (entries == null || entries.isEmpty()) return;
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        if (entries.size() == 1) {
            Map.Entry<String, ?> only = entries.entrySet().iterator().next();
            writeJson(only.getKey(), only.getValue(), ttl);
            return;
        }
        String ttlSec = String.valueOf(Math.max(1L, ttl != null ? ttl.toSeconds() : 30L));
        List<Map.Entry<String, ?>> list = new ArrayList<>(entries.entrySet());
        for (int start = 0; start < list.size(); start += BATCH_CHUNK_SIZE) {
            int end = Math.min(list.size(), start + BATCH_CHUNK_SIZE);
            int chunkLen = end - start;
            List<String> keys = new ArrayList<>(chunkLen);
            Object[] args = new Object[chunkLen + 1];
            try {
                for (int i = 0; i < chunkLen; i++) {
                    Map.Entry<String, ?> e = list.get(start + i);
                    keys.add(e.getKey());
                    args[i] = objectMapper.writeValueAsString(e.getValue());
                }
                args[chunkLen] = ttlSec;
                rt.execute(MSET_EX_SCRIPT, keys, args);
            } catch (Exception ex) {
                log.warn("Redis conflict JSON batch write failed ({} keys): {}", chunkLen, ex.getMessage());
            }
        }
    }

    <T> T readJson(String key, Class<T> type) {
        return decodeJson(readValue(key), type, key);
    }

    <T> T decodeJson(String raw, Class<T> type, String key) {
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

    void deleteKeys(Collection<String> keys) {
        if (keys == null || keys.isEmpty()) return;
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.delete(keys);
        } catch (Exception ex) {
            log.warn("Redis conflict batch delete failed ({} keys): {}", keys.size(), ex.getMessage());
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

    Set<String> readSetMembers(String key) {
        StringRedisTemplate rt = redis();
        if (rt == null) return null;
        try {
            Set<String> members = rt.opsForSet().members(key);
            return members != null ? members : Set.of();
        } catch (Exception ex) {
            log.warn("Redis conflict set read failed for key {}: {}", key, ex.getMessage());
            return null;
        }
    }

    void removeSetMembers(String key, List<String> stale, boolean deleteIfEmpty, Duration ttl) {
        if (stale == null || stale.isEmpty()) return;
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            rt.opsForSet().remove(key, stale.toArray(new Object[0]));
            if (deleteIfEmpty) {
                rt.delete(key);
            } else if (ttl != null) {
                rt.expire(key, ttl);
            }
        } catch (Exception ex) {
            log.warn("Redis conflict set batch remove failed for key {}: {}", key, ex.getMessage());
        }
    }

    Set<String> retainSetMembersAndReturn(String key, Set<String> activeMembers, Duration ttl) {
        StringRedisTemplate rt = redis();
        if (rt == null) return null;
        try {
            if (activeMembers == null || activeMembers.isEmpty()) {
                rt.delete(key);
                return Set.of();
            }
            Set<String> members = rt.opsForSet().members(key);
            if (members == null || members.isEmpty()) return Set.of();
            List<String> stale = new ArrayList<>();
            Set<String> retained = new HashSet<>();
            for (String m : members) {
                if (activeMembers.contains(m)) {
                    retained.add(m);
                } else {
                    stale.add(m);
                }
            }
            if (!stale.isEmpty()) {
                rt.opsForSet().remove(key, stale.toArray(new Object[0]));
            }
            if (retained.isEmpty()) {
                rt.delete(key);
            } else if (ttl != null) {
                rt.expire(key, ttl);
            }
            return retained;
        } catch (Exception ex) {
            log.warn("Redis conflict set retain failed for key {}: {}", key, ex.getMessage());
            return null;
        }
    }

    Map<String, String> readAllHashEntries(String key) {
        StringRedisTemplate rt = redis();
        if (rt == null) return null;
        try {
            HashOperations<String, String, String> hashOps = rt.opsForHash();
            if (hashOps == null) return null;
            Map<String, String> raw = hashOps.entries(key);
            return raw != null ? new HashMap<>(raw) : Map.of();
        } catch (Exception ex) {
            log.warn("Redis conflict hash read failed for key {}: {}", key, ex.getMessage());
            return null;
        }
    }

    void writeHashJson(String key, String field, Object value, Duration ttl) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            HashOperations<String, String, String> hashOps = rt.opsForHash();
            if (hashOps == null) return;
            hashOps.put(key, field, objectMapper.writeValueAsString(value));
            if (ttl != null) {
                rt.expire(key, ttl);
            }
        } catch (Exception ex) {
            log.warn("Redis conflict hash write failed for key {} field {}: {}", key, field, ex.getMessage());
        }
    }

    void deleteHashField(String key, String field) {
        StringRedisTemplate rt = redis();
        if (rt == null) return;
        try {
            HashOperations<String, String, String> hashOps = rt.opsForHash();
            if (hashOps == null) return;
            hashOps.delete(key, field);
        } catch (Exception ex) {
            log.warn("Redis conflict hash delete failed for key {} field {}: {}", key, field, ex.getMessage());
        }
    }

    private StringRedisTemplate redis() {
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }
}
