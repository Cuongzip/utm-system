package com.utm.flightops.flight.infrastructure.redis;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
final class ConformanceStateBatchScripts {

    static final int BATCH_CHUNK_SIZE = 125;

    private static final DefaultRedisScript<String> BATCH_READ_SCRIPT = new DefaultRedisScript<>(
            "local out = {} "
                    + "local n = #KEYS / 2 "
                    + "for i = 1, n do "
                    + "  local h = redis.call('HGETALL', KEYS[2 * i - 1]) "
                    + "  if #h == 0 then h = cjson.empty_array end "
                    + "  local e = redis.call('SMEMBERS', KEYS[2 * i]) "
                    + "  if #e == 0 then e = cjson.empty_array end "
                    + "  out[2 * i - 1] = h "
                    + "  out[2 * i] = e "
                    + "end "
                    + "return cjson.encode(out)",
            String.class);

    private static final DefaultRedisScript<Long> BATCH_WRITE_SCRIPT = new DefaultRedisScript<>(
            "local ops = cjson.decode(ARGV[1]) "
                    + "local ttl = tonumber(ARGV[2]) "
                    + "for i = 1, #ops do "
                    + "  local op = ops[i] "
                    + "  local sk = KEYS[2 * i - 1] "
                    + "  local ek = KEYS[2 * i] "
                    + "  local puts = op.p "
                    + "  if puts and #puts > 0 then "
                    + "    redis.call('HSET', sk, unpack(puts)) "
                    + "    redis.call('EXPIRE', sk, ttl) "
                    + "  end "
                    + "  local pnx = op.n "
                    + "  if pnx and #pnx > 0 then "
                    + "    for j = 1, #pnx, 2 do "
                    + "      if redis.call('HSETNX', sk, pnx[j], pnx[j + 1]) == 1 then "
                    + "        redis.call('EXPIRE', sk, ttl) "
                    + "      end "
                    + "    end "
                    + "  end "
                    + "  local dels = op.d "
                    + "  if dels and #dels > 0 then "
                    + "    redis.call('HDEL', sk, unpack(dels)) "
                    + "  end "
                    + "  if op.c == 1 then "
                    + "    redis.call('DEL', ek) "
                    + "  end "
                    + "end "
                    + "return #ops",
            Long.class);

    record LoadedFlight(Map<String, String> hash, Set<String> emergencies) {
    }

    private ConformanceStateBatchScripts() {
    }

    static Map<String, LoadedFlight> readBatch(
            StringRedisTemplate redis, ObjectMapper mapper, List<String> flightIds) {
        Map<String, LoadedFlight> loaded = new LinkedHashMap<>(flightIds.size());
        try {
            for (int start = 0; start < flightIds.size(); start += BATCH_CHUNK_SIZE) {
                List<String> chunk = flightIds.subList(start, Math.min(flightIds.size(), start + BATCH_CHUNK_SIZE));
                List<String> keys = new ArrayList<>(chunk.size() * 2);
                for (String id : chunk) {
                    keys.add(ConformanceStateRedisOps.stateKey(id));
                    keys.add(ConformanceStateRedisOps.emergencyKey(id));
                }
                String raw = redis.execute(BATCH_READ_SCRIPT, keys);
                if (raw == null) {
                    return null;
                }
                JsonNode root = mapper.readTree(raw);
                for (int i = 0; i < chunk.size(); i++) {
                    loaded.put(chunk.get(i), new LoadedFlight(
                            parseFlatHash(root.get(i * 2)),
                            parseStringSet(root.get(i * 2 + 1))));
                }
            }
            return loaded;
        } catch (Exception ex) {
            log.debug("Redis batch conformance read failed ({} flights); falling back to local cache: {}",
                    flightIds.size(), ex.getMessage());
            return null;
        }
    }

    static void writeBatch(
            StringRedisTemplate redis, ObjectMapper mapper, Duration ttl,
            List<String> flightIds, List<Map<String, Object>> opsPayload) {
        String ttlSec = Long.toString(Math.max(1L, ttl.toSeconds()));
        for (int start = 0; start < flightIds.size(); start += BATCH_CHUNK_SIZE) {
            int end = Math.min(flightIds.size(), start + BATCH_CHUNK_SIZE);
            List<String> keys = new ArrayList<>((end - start) * 2);
            for (int i = start; i < end; i++) {
                String id = flightIds.get(i);
                keys.add(ConformanceStateRedisOps.stateKey(id));
                keys.add(ConformanceStateRedisOps.emergencyKey(id));
            }
            try {
                String json = mapper.writeValueAsString(opsPayload.subList(start, end));
                redis.execute(BATCH_WRITE_SCRIPT, keys, json, ttlSec);
            } catch (Exception ex) {
                log.debug("Redis batch conformance write failed ({} flights): {}", end - start, ex.getMessage());
            }
        }
    }

    static void deleteKeysBatch(StringRedisTemplate redis, Collection<String> flightIds) {
        if (redis == null || flightIds == null || flightIds.isEmpty()) {
            return;
        }
        List<String> keys = new ArrayList<>(flightIds.size() * 3);
        for (String id : flightIds) {
            keys.add(ConformanceStateRedisOps.stateKey(id));
            keys.add(ConformanceStateRedisOps.emergencyKey(id));
            keys.add(ConformanceStateRedisOps.landingLockKey(id));
        }
        try {
            redis.delete(keys);
        } catch (Exception ex) {
            log.debug("Redis batch delete failed ({} keys): {}", keys.size(), ex.getMessage());
        }
    }

    static Instant recordOrGetTouchdown(
            StringRedisTemplate redis, ConformanceStateCodec codec, String key, Instant now, Duration ttl) {
        String redisKey = ConformanceStateRedisOps.stateKey(key);
        String encodedNow = now.toString();
        Boolean inserted = redis.opsForHash().putIfAbsent(
                redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, encodedNow);
        if (inserted == null) {
            return null;
        }
        if (inserted) {
            redis.expire(redisKey, ttl);
            return now;
        }
        Instant existing = codec.decodeInstant(
                redis.opsForHash().get(redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE));
        if (existing != null) {
            return existing;
        }
        if (Boolean.TRUE.equals(redis.opsForHash().putIfAbsent(
                redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE, encodedNow))) {
            redis.expire(redisKey, ttl);
            return now;
        }
        Instant afterRetry = codec.decodeInstant(
                redis.opsForHash().get(redisKey, ConformanceStateCodec.FIELD_EXTERNAL_TOUCHDOWN_SINCE));
        return afterRetry != null ? afterRetry : now;
    }

    private static Map<String, String> parseFlatHash(JsonNode node) {
        Map<String, String> map = new HashMap<>();
        if (node != null && node.isArray()) {
            for (int i = 0; i + 1 < node.size(); i += 2) {
                map.put(node.get(i).asText(), node.get(i + 1).asText());
            }
        }
        return map;
    }

    private static Set<String> parseStringSet(JsonNode node) {
        Set<String> set = new HashSet<>();
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                set.add(item.asText());
            }
        }
        return set;
    }
}
