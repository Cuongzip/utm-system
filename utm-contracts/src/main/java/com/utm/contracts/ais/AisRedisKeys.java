package com.utm.contracts.ais;

import java.time.Duration;

public final class AisRedisKeys {

    public static final String OPENAIP_ZONES = "utm:ais:openaip:zones";
    public static final String WEATHER_HUB_PREFIX = "utm:ais:weather:hub:";
    public static final String WEATHER_METAR = "utm:ais:weather:metar";
    public static final String ADSB_LIVE = "utm:ais:adsb:live";

    public static final Duration OPENAIP_TTL = Duration.ofHours(1);
    public static final Duration OPENAIP_FRESHNESS = Duration.ofMinutes(30);

    public static final Duration WEATHER_HUB_TTL = Duration.ofMinutes(15);
    public static final Duration WEATHER_HUB_FRESHNESS = Duration.ofMinutes(10);

    public static final Duration WEATHER_METAR_TTL = Duration.ofMinutes(15);
    public static final Duration WEATHER_METAR_FRESHNESS = Duration.ofMinutes(10);

    public static final Duration ADSB_TTL = Duration.ofSeconds(60);
    public static final Duration ADSB_FRESHNESS = Duration.ofSeconds(30);

    private AisRedisKeys() {
    }

    public static String weatherHubKey(String hubId) {
        if (hubId == null || hubId.isBlank()) {
            throw new IllegalArgumentException("hubId must not be blank");
        }
        return WEATHER_HUB_PREFIX + hubId.trim();
    }
}
