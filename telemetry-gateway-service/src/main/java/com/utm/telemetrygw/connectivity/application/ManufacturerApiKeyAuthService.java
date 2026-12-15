package com.utm.telemetrygw.connectivity.application;

import com.utm.commonlibrary.constants.MessageCode;
import com.utm.commonlibrary.exception.AccessDeniedException;
import com.utm.commonlibrary.exception.NotFoundException;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyCreatedVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyPostVm;
import com.utm.telemetrygw.connectivity.api.viewmodel.integration.ManufacturerApiKeyVm;
import com.utm.telemetrygw.connectivity.domain.policy.CryptoDigestPolicy;
import com.utm.telemetrygw.connectivity.infrastructure.mapper.ManufacturerApiKeyMapper;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.entity.ManufacturerApiKey;
import com.utm.telemetrygw.connectivity.infrastructure.persistence.repository.ManufacturerApiKeyRepository;
import org.mapstruct.factory.Mappers;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@Component
public class ManufacturerApiKeyAuthService {

    private static final List<String> DEFAULT_SCOPES = List.of("telemetry:write", "drone:register", "status:read");
    private static final long KEY_TOUCH_INTERVAL_MS = 60_000L;
    private static final int TOUCH_TRACKER_MAX_SIZE = 2_000;

    private final ManufacturerApiKeyRepository apiKeyRepository;
    private final ManufacturerApiKeyMapper apiKeyMapper;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, Long> lastKeyTouchAt = new ConcurrentHashMap<>();

    public ManufacturerApiKeyAuthService(
            ManufacturerApiKeyRepository apiKeyRepository,
            ManufacturerApiKeyMapper apiKeyMapper,
            TransactionTemplate transactionTemplate) {
        this.apiKeyRepository = apiKeyRepository;
        this.apiKeyMapper = apiKeyMapper != null ? apiKeyMapper : Mappers.getMapper(ManufacturerApiKeyMapper.class);
        this.transactionTemplate = transactionTemplate;
    }

    @Transactional
    public ManufacturerApiKeyCreatedVm createApiKey(ManufacturerApiKeyPostVm postVm) {
        String rawKey = CryptoDigestPolicy.generateRawApiKey();
        String keyPrefix = rawKey.substring(0, 14);
        String keyHash = CryptoDigestPolicy.sha256Hex(rawKey);
        List<String> scopes = (postVm.scopes() != null && !postVm.scopes().isEmpty())
                ? postVm.scopes()
                : DEFAULT_SCOPES;

        ZonedDateTime expiresAt = postVm.expiresAt();
        if (expiresAt == null && postVm.expiresInDays() != null) {
            expiresAt = ZonedDateTime.now(ZoneOffset.UTC).plusDays(postVm.expiresInDays());
        }

        ManufacturerApiKey entity = apiKeyMapper.toEntity(postVm, keyPrefix, keyHash, scopes, expiresAt);
        ManufacturerApiKey saved = apiKeyRepository.saveAndFlush(entity);
        return new ManufacturerApiKeyCreatedVm(rawKey, apiKeyMapper.toVm(saved));
    }

    @Transactional(readOnly = true)
    public List<ManufacturerApiKeyVm> listApiKeys() {
        return apiKeyMapper.toVmList(apiKeyRepository.findAllByOrderByCreatedOnDesc());
    }

    @Transactional
    public ManufacturerApiKeyVm revokeApiKey(String id) {
        ManufacturerApiKey key = apiKeyRepository.findById(id)
                .orElseThrow(() -> new NotFoundException(MessageCode.API_KEY_NOT_FOUND, "id", id));
        key.setActive(false);
        key.setRevokedAt(ZonedDateTime.now(ZoneOffset.UTC));
        lastKeyTouchAt.remove(id);
        return apiKeyMapper.toVm(apiKeyRepository.saveAndFlush(key));
    }

    public ManufacturerApiKey verifyAndTouchKey(String rawApiKey, String requiredScope) {
        if (rawApiKey == null || rawApiKey.isBlank()) {
            throw new AccessDeniedException(MessageCode.API_KEY_INVALID_OR_REVOKED);
        }
        String hash = CryptoDigestPolicy.sha256Hex(rawApiKey.trim());
        ManufacturerApiKey key = apiKeyRepository.findByKeyHash(hash)
                .orElseThrow(() -> new AccessDeniedException(MessageCode.API_KEY_INVALID_OR_REVOKED));

        ZonedDateTime now = ZonedDateTime.now(ZoneOffset.UTC);
        if (!key.isActive() || key.getRevokedAt() != null
                || (key.getExpiresAt() != null && now.isAfter(key.getExpiresAt()))) {
            throw new AccessDeniedException(MessageCode.API_KEY_INVALID_OR_REVOKED);
        }
        if (requiredScope != null && (key.getScopes() == null || !key.getScopes().contains(requiredScope))) {
            throw new AccessDeniedException(MessageCode.API_KEY_SCOPE_FORBIDDEN);
        }

        String touchKey = key.getId() != null ? key.getId() : hash;
        if (claimTouchIfDue(lastKeyTouchAt, touchKey, System.currentTimeMillis(), KEY_TOUCH_INTERVAL_MS)) {
            key.setLastUsedAt(now);
            runInTransactionResult(() -> {
                if (key.getId() != null) {
                    apiKeyRepository.touchLastUsedAt(key.getId(), now);
                } else {
                    apiKeyRepository.save(key);
                }
                return null;
            });
        }
        return key;
    }

    static boolean claimTouchIfDue(Map<String, Long> tracker, String key, long nowMs, long intervalMs) {
        if (key == null || key.isBlank()) {
            return false;
        }
        if (tracker.size() >= TOUCH_TRACKER_MAX_SIZE) {
            tracker.entrySet().removeIf(e -> nowMs - e.getValue() >= intervalMs);
        }
        Long prev = tracker.get(key);
        if (prev != null && (nowMs - prev) < intervalMs) {
            return false;
        }
        return prev == null
                ? tracker.putIfAbsent(key, nowMs) == null
                : tracker.replace(key, prev, nowMs);
    }

    private <T> T runInTransactionResult(Supplier<T> supplier) {
        return transactionTemplate != null ? transactionTemplate.execute(status -> supplier.get()) : supplier.get();
    }
}
