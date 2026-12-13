package com.utm.contracts.security;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public enum UtmRole {
    ADMIN(UtmRole.ROLE_NAME_ADMIN),
    ATC(UtmRole.ROLE_NAME_ATC),
    HUB_OPERATOR(UtmRole.ROLE_NAME_HUB_OPERATOR),
    PILOT(UtmRole.ROLE_NAME_PILOT);

    public static final String ROLE_NAME_ADMIN = "admin";
    public static final String ROLE_NAME_ATC = "atc";
    public static final String ROLE_NAME_HUB_OPERATOR = "hub_operator";
    public static final String ROLE_NAME_PILOT = "pilot";

    public static final String ROLE_ADMIN = "ROLE_admin";
    public static final String ROLE_ATC = "ROLE_atc";
    public static final String ROLE_HUB_OPERATOR = "ROLE_hub_operator";
    public static final String ROLE_PILOT = "ROLE_pilot";

    private static final String ROLE_PREFIX = "ROLE_";

    private final String roleName;

    UtmRole(String roleName) {
        this.roleName = roleName;
    }

    public String roleName() {
        return roleName;
    }

    public String authority() {
        return ROLE_PREFIX + roleName;
    }

    public static UtmRole fromValue(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Role value must not be null or blank");
        }
        String normalized = raw.trim();
        if (normalized.regionMatches(true, 0, ROLE_PREFIX, 0, ROLE_PREFIX.length())) {
            normalized = normalized.substring(ROLE_PREFIX.length());
        }
        String lowered = normalized.toLowerCase(Locale.ROOT);
        for (UtmRole role : values()) {
            if (role.roleName.equals(lowered)) {
                return role;
            }
        }
        throw new IllegalArgumentException("Unsupported UTM role: " + raw);
    }

    public static boolean isValid(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            fromValue(raw);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public static List<String> allRoleNames() {
        return Arrays.stream(values()).map(UtmRole::roleName).toList();
    }
}
