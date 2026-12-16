package com.utm.telemetrygw.telemetry.infrastructure.cache;

import com.utm.telemetrygw.telemetry.api.viewmodel.TelemetryRecordVm;
import com.utm.telemetrygw.telemetry.application.port.PreEncodedJson;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

@Slf4j
final class TelemetryLatestRedisScripts {

    static final int BATCH_CHUNK_SIZE = 250;

    static final DefaultRedisScript<Long> SET_BATCH_IF_NEWER_SCRIPT = new DefaultRedisScript<>(
            "local function parse_ts(ts) "
                    + "  if type(ts) == 'number' then "
                    + "    local s = math.floor(ts) "
                    + "    return s, math.floor((ts - s) * 1e9 + 0.5) "
                    + "  end "
                    + "  if type(ts) ~= 'string' then return nil, nil end "
                    + "  local y, mo, d, h, mi, se, frac, tz = ts:match('^(%d%d%d%d)%-(%d%d)%-(%d%d)T(%d%d):(%d%d):(%d%d)(%.?%d*)(.*)$') "
                    + "  if not y then return nil, nil end "
                    + "  y, mo, d, h, mi, se = tonumber(y), tonumber(mo), tonumber(d), tonumber(h), tonumber(mi), tonumber(se) "
                    + "  if mo <= 2 then y = y - 1 end "
                    + "  local era = math.floor(y / 400) "
                    + "  local yoe = y - era * 400 "
                    + "  local mp = mo + (mo > 2 and -3 or 9) "
                    + "  local doy = math.floor((153 * mp + 2) / 5) + d - 1 "
                    + "  local doe = yoe * 365 + math.floor(yoe / 4) - math.floor(yoe / 100) + doy "
                    + "  local sec = (era * 146097 + doe - 719468) * 86400 + h * 3600 + mi * 60 + se "
                    + "  if tz and tz ~= '' and tz ~= 'Z' and tz ~= 'z' then "
                    + "    local sign, tzh, tzm, tzs = tz:match('^([%+%-])(%d%d):?(%d?%d?):?(%d?%d?)') "
                    + "    if sign then "
                    + "      local off = tonumber(tzh) * 3600 + (tonumber(tzm) or 0) * 60 + (tonumber(tzs) or 0) "
                    + "      sec = sign == '+' and (sec - off) or (sec + off) "
                    + "    end "
                    + "  end "
                    + "  local nano = 0 "
                    + "  if frac and #frac > 1 then "
                    + "    local f = frac:sub(2, 10) "
                    + "    if #f < 9 then f = f .. string.rep('0', 9 - #f) end "
                    + "    nano = tonumber(f) or 0 "
                    + "  end "
                    + "  return sec, nano "
                    + "end "
                    + "local ttl = tonumber(ARGV[1]) "
                    + "local pcount = tonumber(ARGV[2]) "
                    + "local base = 2 + pcount "
                    + "local written = 0 "
                    + "for i = 1, #KEYS do "
                    + "  local key = KEYS[i] "
                    + "  local offset = base + (i - 1) * 3 "
                    + "  local pidx = tonumber(ARGV[offset + 1]) "
                    + "  local csec_raw = ARGV[offset + 2] "
                    + "  local cnano = tonumber(ARGV[offset + 3]) or 0 "
                    + "  local csec = csec_raw ~= '' and tonumber(csec_raw) or nil "
                    + "  local cur = redis.call('GET', key) "
                    + "  local should_set = false "
                    + "  if not cur then "
                    + "    should_set = true "
                    + "  else "
                    + "    local ok, obj = pcall(cjson.decode, cur) "
                    + "    if not ok or type(obj) ~= 'table' or obj.timestamp == nil or obj.timestamp == cjson.null then "
                    + "      should_set = true "
                    + "    else "
                    + "      local esec, enano = parse_ts(obj.timestamp) "
                    + "      if esec == nil then "
                    + "        should_set = true "
                    + "      elseif csec ~= nil and (csec > esec or (csec == esec and cnano > enano)) then "
                    + "        should_set = true "
                    + "      end "
                    + "    end "
                    + "  end "
                    + "  if should_set then "
                    + "    redis.call('SET', key, ARGV[2 + pidx], 'EX', ttl) "
                    + "    written = written + 1 "
                    + "  end "
                    + "end "
                    + "return written",
            Long.class);

    record KeyWrite(String key, TelemetryRecordVm record, PreEncodedJson payload) {
    }

    private TelemetryLatestRedisScripts() {
    }

    static void writeBatchIfNewer(StringRedisTemplate redisTemplate, List<KeyWrite> writes, Duration ttl) {
        if (redisTemplate == null || writes == null || writes.isEmpty()) {
            return;
        }
        String ttlSec = Long.toString(Math.max(1L, ttl.toSeconds()));
        for (int start = 0; start < writes.size(); start += BATCH_CHUNK_SIZE) {
            int end = Math.min(writes.size(), start + BATCH_CHUNK_SIZE);
            int chunkLen = end - start;
            List<String> keys = new ArrayList<>(chunkLen);
            IdentityHashMap<PreEncodedJson, Integer> payloadIndices = new IdentityHashMap<>(chunkLen);
            List<String> uniquePayloads = new ArrayList<>(chunkLen);
            String[] meta = new String[chunkLen * 3];
            for (int i = 0; i < chunkLen; i++) {
                KeyWrite write = writes.get(start + i);
                keys.add(write.key());
                Integer existingIdx = payloadIndices.get(write.payload());
                if (existingIdx == null) {
                    uniquePayloads.add(write.payload().json());
                    existingIdx = uniquePayloads.size();
                    payloadIndices.put(write.payload(), existingIdx);
                }
                int base = i * 3;
                meta[base] = Integer.toString(existingIdx);
                Instant instant = write.record().timestamp() != null ? write.record().timestamp().toInstant() : null;
                if (instant != null) {
                    meta[base + 1] = Long.toString(instant.getEpochSecond());
                    meta[base + 2] = Integer.toString(instant.getNano());
                } else {
                    meta[base + 1] = "";
                    meta[base + 2] = "0";
                }
            }
            Object[] args = new Object[2 + uniquePayloads.size() + meta.length];
            args[0] = ttlSec;
            args[1] = Integer.toString(uniquePayloads.size());
            for (int i = 0; i < uniquePayloads.size(); i++) {
                args[2 + i] = uniquePayloads.get(i);
            }
            System.arraycopy(meta, 0, args, 2 + uniquePayloads.size(), meta.length);
            try {
                redisTemplate.execute(SET_BATCH_IF_NEWER_SCRIPT, keys, args);
            } catch (Exception ex) {
                log.debug("Failed to batch-write {} telemetry cache key(s) to Redis: {}", chunkLen, ex.getMessage());
            }
        }
    }
}
