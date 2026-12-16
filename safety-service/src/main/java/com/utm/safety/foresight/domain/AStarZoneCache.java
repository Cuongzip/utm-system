package com.utm.safety.foresight.domain;

import com.utm.safety.foresight.domain.AStarGeometryOps.EnuPolygon;
import com.utm.safety.foresight.domain.AStarGeometryOps.EnuRing;
import com.utm.safety.foresight.domain.Wgs84PolygonGeometry.FlattenedPolygon;
import com.utm.safety.foresight.domain.Wgs84PolygonGeometry.FlattenedRing;
import com.utm.safety.foresight.domain.model.ForesightDomainModels.RestrictedZone;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.ReentrantLock;

final class AStarZoneCache {

    private static final double ALTITUDE_TOLERANCE_M = 10.0;
    private static final int MAX_ENU_CACHE_ENTRIES = 16;
    private static final EnuPolygon EMPTY_SENTINEL = new EnuPolygon(null, new EnuRing[0], 0, 0, 0, 0);
    private static final Set<String> RESTRICTED_TYPES = Set.of(
            "no_fly_zone",
            "prohibited",
            "restricted",
            "emergency_exclusion",
            "temporary_restriction");

    private record CompiledZone(FlattenedPolygon polygon, double floor, double ceiling) {}

    private record CompiledSnapshot(
            List<RestrictedZone> source, RestrictedZone[] refs, CompiledZone[] zones) {
        boolean matches(List<RestrictedZone> candidate) {
            if (source != candidate || refs.length != candidate.size()) return false;
            for (int i = 0; i < refs.length; i++) {
                if (refs[i] != candidate.get(i)) return false;
            }
            return true;
        }
    }

    private record EnuKey(CompiledSnapshot snapshot, long refLatBits, long refLonBits) {}

    private record EnuEntry(EnuKey key, AtomicReferenceArray<EnuPolygon> projected) {}

    private record PreparedQuery(
            CompiledSnapshot snapshot, long refLatBits, long refLonBits, long altBits,
            long minXBits, long maxXBits, long minYBits, long maxYBits,
            List<EnuPolygon> result) {
        boolean matches(
                CompiledSnapshot snap, long rLat, long rLon, long alt,
                long mnX, long mxX, long mnY, long mxY) {
            return snapshot == snap && refLatBits == rLat && refLonBits == rLon && altBits == alt
                    && minXBits == mnX && maxXBits == mxX && minYBits == mnY && maxYBits == mxY;
        }
    }

    private final double nfzBufferM;
    private final ReentrantLock lruLock = new ReentrantLock();
    private final Map<EnuKey, EnuEntry> enuLru = new LinkedHashMap<>(MAX_ENU_CACHE_ENTRIES * 2, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<EnuKey, EnuEntry> eldest) {
            return size() > MAX_ENU_CACHE_ENTRIES;
        }
    };
    private volatile CompiledSnapshot lastSnapshot;
    private volatile EnuEntry lastEnuEntry;
    private volatile PreparedQuery lastQuery;

    AStarZoneCache(double nfzBufferM) {
        this.nfzBufferM = nfzBufferM;
    }

    List<EnuPolygon> extractRelevant(
            List<RestrictedZone> activeZones,
            double altitudeM, double refLat, double refLon, double cosRef,
            double searchMinX, double searchMaxX, double searchMinY, double searchMaxY) {
        CompiledSnapshot snap = getOrCompile(activeZones);
        if (snap.zones.length == 0) return List.of();
        long rLatBits = Double.doubleToLongBits(refLat);
        long rLonBits = Double.doubleToLongBits(refLon);
        long altBits = Double.doubleToLongBits(altitudeM);
        long mnXBits = Double.doubleToLongBits(searchMinX);
        long mxXBits = Double.doubleToLongBits(searchMaxX);
        long mnYBits = Double.doubleToLongBits(searchMinY);
        long mxYBits = Double.doubleToLongBits(searchMaxY);

        PreparedQuery pq = lastQuery;
        if (pq != null && pq.matches(snap, rLatBits, rLonBits, altBits, mnXBits, mxXBits, mnYBits, mxYBits)) {
            return pq.result;
        }

        AtomicReferenceArray<EnuPolygon> projected = getOrCreateEnuEntry(snap, rLatBits, rLonBits).projected;
        CompiledZone[] zones = snap.zones;
        double lonScale = 111320.0 * cosRef;
        List<EnuPolygon> result = null;
        for (int i = 0; i < zones.length; i++) {
            CompiledZone z = zones[i];
            if (altitudeM < z.floor - ALTITUDE_TOLERANCE_M || altitudeM > z.ceiling + ALTITUDE_TOLERANCE_M) {
                continue;
            }
            FlattenedRing ext = z.polygon.exterior();
            double approxMinX = (ext.minLon() - refLon) * lonScale;
            double approxMaxX = (ext.maxLon() - refLon) * lonScale;
            double approxMinY = (ext.minLat() - refLat) * 111320.0;
            double approxMaxY = (ext.maxLat() - refLat) * 111320.0;
            if (approxMaxX + nfzBufferM < searchMinX - 1e-6 || approxMinX - nfzBufferM > searchMaxX + 1e-6
                    || approxMaxY + nfzBufferM < searchMinY - 1e-6 || approxMinY - nfzBufferM > searchMaxY + 1e-6) {
                continue;
            }
            EnuPolygon poly = projected.get(i);
            if (poly == null) {
                EnuPolygon built = projectPolygon(z.polygon, refLat, refLon, cosRef);
                poly = built != null ? built : EMPTY_SENTINEL;
                projected.compareAndSet(i, null, poly);
            }
            if (poly == EMPTY_SENTINEL) continue;
            if (poly.maxX() + nfzBufferM < searchMinX || poly.minX() - nfzBufferM > searchMaxX
                    || poly.maxY() + nfzBufferM < searchMinY || poly.minY() - nfzBufferM > searchMaxY) {
                continue;
            }
            if (result == null) result = new ArrayList<>();
            result.add(poly);
        }
        List<EnuPolygon> immutable = result == null ? List.of() : List.copyOf(result);
        lastQuery = new PreparedQuery(snap, rLatBits, rLonBits, altBits, mnXBits, mxXBits, mnYBits, mxYBits, immutable);
        return immutable;
    }

    private CompiledSnapshot getOrCompile(List<RestrictedZone> activeZones) {
        CompiledSnapshot cached = lastSnapshot;
        if (cached != null && cached.matches(activeZones)) return cached;
        List<CompiledZone> compiled = new ArrayList<>(activeZones.size());
        for (RestrictedZone zone : activeZones) {
            if (zone == null || zone.rings() == null || zone.rings().isEmpty()) continue;
            if (zone.status() != null && !"active".equalsIgnoreCase(zone.status().trim())) continue;
            String zoneType = zone.zoneType() != null ? zone.zoneType().trim().toLowerCase(Locale.ROOT) : "";
            if (!RESTRICTED_TYPES.contains(zoneType)) continue;
            FlattenedPolygon poly = Wgs84PolygonGeometry.flattenPolygon(zone.rings());
            if (poly == null) continue;
            double floor = zone.altitudeFloor() != null ? zone.altitudeFloor() : 0.0;
            double ceiling = zone.altitudeCeiling() != null ? zone.altitudeCeiling() : Double.MAX_VALUE;
            compiled.add(new CompiledZone(poly, floor, ceiling));
        }
        CompiledSnapshot built = new CompiledSnapshot(
                activeZones, activeZones.toArray(RestrictedZone[]::new), compiled.toArray(CompiledZone[]::new));
        lastSnapshot = built;
        return built;
    }

    private EnuEntry getOrCreateEnuEntry(CompiledSnapshot snap, long rLatBits, long rLonBits) {
        EnuEntry cached = lastEnuEntry;
        if (cached != null && cached.key.snapshot == snap
                && cached.key.refLatBits == rLatBits && cached.key.refLonBits == rLonBits) {
            return cached;
        }
        EnuKey key = new EnuKey(snap, rLatBits, rLonBits);
        lruLock.lock();
        try {
            EnuEntry existing = enuLru.get(key);
            if (existing == null) {
                existing = new EnuEntry(key, new AtomicReferenceArray<>(snap.zones.length));
                enuLru.put(key, existing);
            }
            lastEnuEntry = existing;
            return existing;
        } finally {
            lruLock.unlock();
        }
    }

    private static EnuPolygon projectPolygon(FlattenedPolygon poly, double refLat, double refLon, double cosRef) {
        EnuRing exterior = projectRing(poly.exterior(), refLat, refLon, cosRef);
        if (exterior == null) return null;
        FlattenedRing[] srcHoles = poly.holes();
        EnuRing[] holes;
        if (srcHoles.length == 0) {
            holes = new EnuRing[0];
        } else {
            List<EnuRing> holeList = new ArrayList<>(srcHoles.length);
            for (FlattenedRing srcHole : srcHoles) {
                EnuRing hole = projectRing(srcHole, refLat, refLon, cosRef);
                if (hole != null) holeList.add(hole);
            }
            holes = holeList.toArray(EnuRing[]::new);
        }
        return new EnuPolygon(exterior, holes, exterior.minX(), exterior.maxX(), exterior.minY(), exterior.maxY());
    }

    private static EnuRing projectRing(FlattenedRing ring, double refLat, double refLon, double cosRef) {
        double[] lons = ring.lons();
        double[] lats = ring.lats();
        int len = lons.length;
        if (len < 3) return null;
        double[] tmpX = new double[len];
        double[] tmpY = new double[len];
        int n = 0;
        double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < len; i++) {
            double x = (lons[i] - refLon) * 111320.0 * cosRef;
            double y = (lats[i] - refLat) * 111320.0;
            if (n > 0 && Math.abs(x - tmpX[n - 1]) <= 1e-6 && Math.abs(y - tmpY[n - 1]) <= 1e-6) continue;
            tmpX[n] = x;
            tmpY[n] = y;
            if (x < minX) minX = x;
            if (x > maxX) maxX = x;
            if (y < minY) minY = y;
            if (y > maxY) maxY = y;
            n++;
        }
        if (n > 1 && Math.abs(tmpX[n - 1] - tmpX[0]) <= 1e-6 && Math.abs(tmpY[n - 1] - tmpY[0]) <= 1e-6) n--;
        if (n < 3) return null;
        return new EnuRing(
                n == len ? tmpX : Arrays.copyOf(tmpX, n),
                n == len ? tmpY : Arrays.copyOf(tmpY, n),
                minX, maxX, minY, maxY);
    }
}
