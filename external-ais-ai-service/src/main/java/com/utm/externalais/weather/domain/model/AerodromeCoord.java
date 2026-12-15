package com.utm.externalais.weather.domain.model;

import java.util.Comparator;
import java.util.List;

public record AerodromeCoord(String icao, String name, double lat, double lon) {

    private static final double EARTH_RADIUS_KM = 6371.0;

    public static final List<AerodromeCoord> DEFAULT_AERODROMES = List.of(
            new AerodromeCoord("VVTS", "Tan Son Nhat International Airport", 10.8188, 106.6519),
            new AerodromeCoord("VVNB", "Noi Bai International Airport", 21.2212, 105.8072),
            new AerodromeCoord("VVDN", "Da Nang International Airport", 16.0439, 108.1994),
            new AerodromeCoord("VVCR", "Cam Ranh International Airport", 11.9982, 109.2194),
            new AerodromeCoord("VVPQ", "Phu Quoc International Airport", 10.1698, 103.9931),
            new AerodromeCoord("VVCI", "Cat Bi International Airport", 20.8194, 106.7250),
            new AerodromeCoord("VVPB", "Phu Bai International Airport", 16.4015, 107.7026),
            new AerodromeCoord("VVCT", "Can Tho International Airport", 10.0851, 105.7119)
    );

    public static AerodromeCoord findNearest(double lat, double lon) {
        return DEFAULT_AERODROMES.stream()
                .min(Comparator.comparingDouble(a -> haversineKm(lat, lon, a.lat(), a.lon())))
                .orElse(DEFAULT_AERODROMES.getFirst());
    }

    public static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return EARTH_RADIUS_KM * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    public static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }
}
