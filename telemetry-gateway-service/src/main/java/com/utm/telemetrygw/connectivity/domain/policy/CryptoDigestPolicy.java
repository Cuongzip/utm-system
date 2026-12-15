package com.utm.telemetrygw.connectivity.domain.policy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

public final class CryptoDigestPolicy {

    private static final String KEY_CHARS = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private CryptoDigestPolicy() {
    }

    public static String generateRawApiKey() {
        StringBuilder sb = new StringBuilder("utm_live_");
        for (int i = 0; i < 32; i++) {
            sb.append(KEY_CHARS.charAt(RANDOM.nextInt(KEY_CHARS.length())));
        }
        return sb.toString();
    }

    public static String sha256Hex(String raw) {
        return sha256Hex(raw.getBytes(StandardCharsets.UTF_8), false);
    }

    public static String sha256HexUpper(byte[] bytes) {
        return sha256Hex(bytes, true);
    }

    private static String sha256Hex(byte[] bytes, boolean upperCase) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            HexFormat hex = upperCase ? HexFormat.of().withUpperCase() : HexFormat.of();
            return hex.formatHex(md.digest(bytes));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
