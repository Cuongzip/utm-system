package com.utm.commonlibrary.model.listener;

import com.utm.commonlibrary.model.AbstractAuditEntity;
import com.utm.commonlibrary.utils.AuthenticationUtils;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;

public class CustomAuditingEntityListener {

    private static final int MAX_AUDIT_USER_LENGTH = 100;

    @PrePersist
    public void touchForCreate(Object target) {
        if (target instanceof AbstractAuditEntity entity) {
            String currentUserId = getCurrentUserId();
            if (entity.getCreatedBy() == null || entity.getCreatedBy().isBlank()) {
                entity.setCreatedBy(currentUserId);
            } else {
                entity.setCreatedBy(truncateActor(entity.getCreatedBy()));
            }
            if (entity.getLastModifiedBy() == null || entity.getLastModifiedBy().isBlank()) {
                entity.setLastModifiedBy(currentUserId);
            } else {
                entity.setLastModifiedBy(truncateActor(entity.getLastModifiedBy()));
            }
        }
    }

    @PreUpdate
    public void touchForUpdate(Object target) {
        if (target instanceof AbstractAuditEntity entity) {
            entity.setLastModifiedBy(getCurrentUserId());
        }
    }

    private String getCurrentUserId() {
        try {
            return truncateActor(AuthenticationUtils.extractUserId());
        } catch (Exception ignored) {
            return "system";
        }
    }

    private String truncateActor(String actor) {
        String trimmed = actor.trim();
        return trimmed.length() > MAX_AUDIT_USER_LENGTH
                ? trimmed.substring(0, MAX_AUDIT_USER_LENGTH)
                : trimmed;
    }
}
