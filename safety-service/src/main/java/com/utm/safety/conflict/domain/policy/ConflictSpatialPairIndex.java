package com.utm.safety.conflict.domain.policy;

import com.utm.safety.conflict.domain.model.SeparationThresholds;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;

public final class ConflictSpatialPairIndex {

    private static final double LAT_EPSILON_DEG = 1e-5;
    private static final double AABB_EPSILON_DEG = 1e-6;
    private static final double POLAR_FALLBACK_LAT_DEG = 85.0;
    private static final long EMPTY_KEY = Long.MIN_VALUE;

    @FunctionalInterface
    public interface PairConsumer {
        void accept(int firstIndex, int secondIndex);
    }

    private ConflictSpatialPairIndex() {
    }

    public static double maxPairRangeMeters(SeparationThresholds thresholds) {
        return Math.max(
                Math.max(thresholds.horizontalThresholdM() + LiveSeparationEvaluator.MAX_SUM_HORIZ_PADDING_M,
                        thresholds.predictedMaxDistanceM()),
                Math.max(thresholds.criticalHorizontalM(), thresholds.acasRaMaxDistanceM()));
    }

    public static double conservativeGridRangeMeters(SeparationThresholds thresholds) {
        double clearBound = thresholds.horizontalThresholdM() + LiveSeparationEvaluator.MAX_SUM_HORIZ_PADDING_M + 50.0;
        return Math.max(maxPairRangeMeters(thresholds), clearBound);
    }

    public static double conservativeCellDegLat(double maxRangeM) {
        return (Math.max(1000.0, Math.max(0.0, maxRangeM)) / LiveSeparationEvaluator.METERS_PER_DEGREE_CONSERVATIVE)
                + LAT_EPSILON_DEG;
    }

    public static double conservativeLatPadDeg(double maxRangeM) {
        return (Math.max(0.0, maxRangeM) / LiveSeparationEvaluator.METERS_PER_DEGREE_CONSERVATIVE) + LAT_EPSILON_DEG;
    }

    public static double conservativeLonPadDeg(double lat, double maxRangeM) {
        double safeRange = Math.max(0.0, maxRangeM);
        double latPadDeg = conservativeLatPadDeg(safeRange);
        double worstAbsLat = Math.min(89.0, Math.abs(lat) + latPadDeg);
        double cosLat = Math.max(0.01, Math.cos(Math.toRadians(worstAbsLat)));
        return (safeRange / (LiveSeparationEvaluator.METERS_PER_DEGREE_CONSERVATIVE * cosLat)) + LAT_EPSILON_DEG;
    }

    public static boolean requiresGlobalFallback(double lat, double lon, double maxRangeM) {
        if (!Double.isFinite(lat) || !Double.isFinite(lon)) {
            return true;
        }
        double latPadDeg = conservativeLatPadDeg(maxRangeM);
        if (Math.abs(lat) + latPadDeg >= POLAR_FALLBACK_LAT_DEG) {
            return true;
        }
        double lonPadDeg = conservativeLonPadDeg(lat, maxRangeM);
        return !Double.isFinite(lonPadDeg) || lonPadDeg >= 180.0
                || lon - lonPadDeg < -180.0 || lon + lonPadDeg > 180.0;
    }

    public static long packCellKey(int gx, int gy) {
        return (((long) gx) << 32) | (gy & 0xFFFFFFFFL);
    }

    public static long packPair(int firstIndex, int secondIndex) {
        return (((long) firstIndex) << 32) | (secondIndex & 0xFFFFFFFFL);
    }

    public static int firstIndex(long packedPair) {
        return (int) (packedPair >>> 32);
    }

    public static int secondIndex(long packedPair) {
        return (int) packedPair;
    }

    public static void forEachCandidatePair(
            double[] lats,
            double[] lons,
            boolean[] excluded,
            int count,
            double maxRangeM,
            LiveSeparationEvaluator evaluator,
            PairConsumer consumer) {
        if (count < 2) {
            return;
        }
        double safeRange = Math.max(0.0, maxRangeM);
        int activeCount = 0;
        int fallbackCount = 0;
        double maxAbsLat = 0.0;
        boolean[] isFallback = null;
        for (int i = 0; i < count; i++) {
            if (excluded != null && excluded[i]) {
                continue;
            }
            activeCount++;
            if (requiresGlobalFallback(lats[i], lons[i], safeRange)) {
                if (isFallback == null) {
                    isFallback = new boolean[count];
                }
                isFallback[i] = true;
                fallbackCount++;
            } else {
                double absLat = Math.abs(lats[i]);
                if (absLat > maxAbsLat) {
                    maxAbsLat = absLat;
                }
            }
        }
        if (activeCount < 2) {
            return;
        }

        int gridCount = activeCount - fallbackCount;
        double aabbLatPadDeg = (safeRange / LiveSeparationEvaluator.METERS_PER_DEGREE_CONSERVATIVE) + AABB_EPSILON_DEG;
        if (gridCount >= 2) {
            double cellDegLat = conservativeCellDegLat(safeRange);
            double refAbsLat = Math.min(60.0, maxAbsLat);
            double cellDegLon = cellDegLat / Math.max(0.5, Math.cos(Math.toRadians(refAbsLat)));
            double latPadDeg = conservativeLatPadDeg(safeRange);
            int capacity = tableCapacity(gridCount);
            int mask = capacity - 1;
            long[] bucketKeys = new long[capacity];
            Arrays.fill(bucketKeys, EMPTY_KEY);
            int[] bucketHead = new int[capacity];
            Arrays.fill(bucketHead, -1);
            int[] next = new int[count];

            for (int i = 0; i < count; i++) {
                if ((excluded != null && excluded[i]) || (isFallback != null && isFallback[i])) {
                    continue;
                }
                long key = packCellKey((int) Math.floor(lons[i] / cellDegLon), (int) Math.floor(lats[i] / cellDegLat));
                int slot = mix(key) & mask;
                while (bucketKeys[slot] != EMPTY_KEY && bucketKeys[slot] != key) {
                    slot = (slot + 1) & mask;
                }
                if (bucketKeys[slot] == EMPTY_KEY) {
                    bucketKeys[slot] = key;
                }
                next[i] = bucketHead[slot];
                bucketHead[slot] = i;
            }

            for (int i = 0; i < count; i++) {
                if ((excluded != null && excluded[i]) || (isFallback != null && isFallback[i])) {
                    continue;
                }
                double lat = lats[i];
                double lon = lons[i];
                double lonPadDeg = conservativeLonPadDeg(lat, safeRange);
                int minGy = (int) Math.floor((lat - latPadDeg) / cellDegLat);
                int maxGy = (int) Math.floor((lat + latPadDeg) / cellDegLat);
                int minGx = (int) Math.floor((lon - lonPadDeg) / cellDegLon);
                int maxGx = (int) Math.floor((lon + lonPadDeg) / cellDegLon);
                long spanCells = (long) (maxGx - minGx + 1) * (long) (maxGy - minGy + 1);
                if (spanCells > gridCount) {
                    for (int j = i + 1; j < count; j++) {
                        if ((excluded != null && excluded[j]) || (isFallback != null && isFallback[j])) {
                            continue;
                        }
                        if (Math.abs(lat - lats[j]) <= aabbLatPadDeg
                                && evaluator.pointsWithinHorizontalAabb(lat, lon, lats[j], lons[j], safeRange)) {
                            consumer.accept(i, j);
                        }
                    }
                    continue;
                }
                for (int gx = minGx; gx <= maxGx; gx++) {
                    for (int gy = minGy; gy <= maxGy; gy++) {
                        long key = packCellKey(gx, gy);
                        int slot = mix(key) & mask;
                        while (true) {
                            long k = bucketKeys[slot];
                            if (k == EMPTY_KEY) {
                                break;
                            }
                            if (k == key) {
                                for (int j = bucketHead[slot]; j >= 0; j = next[j]) {
                                    if (j > i && Math.abs(lat - lats[j]) <= aabbLatPadDeg
                                            && evaluator.pointsWithinHorizontalAabb(lat, lon, lats[j], lons[j], safeRange)) {
                                        consumer.accept(i, j);
                                    }
                                }
                                break;
                            }
                            slot = (slot + 1) & mask;
                        }
                    }
                }
            }
        }

        if (fallbackCount > 0) {
            for (int i = 0; i < count; i++) {
                if (!isFallback[i]) {
                    continue;
                }
                double lat = lats[i];
                double lon = lons[i];
                for (int j = 0; j < count; j++) {
                    if (j == i || (excluded != null && excluded[j]) || (isFallback[j] && j < i)) {
                        continue;
                    }
                    if (evaluator.pointsWithinHorizontalAabb(lat, lon, lats[j], lons[j], safeRange)) {
                        consumer.accept(Math.min(i, j), Math.max(i, j));
                    }
                }
            }
        }
    }

    public static long[] collectSortedCandidatePairs(
            double[] lats,
            double[] lons,
            boolean[] excluded,
            int count,
            double maxRangeM,
            LiveSeparationEvaluator evaluator,
            Map<String, Integer> indexByTrimmedId,
            Set<String> activePairKeys,
            Set<String> trackedPersistenceKeys) {
        if (count < 2) {
            return new long[0];
        }
        PairBuffer buffer = new PairBuffer(Math.max(16, count * 2));
        forEachCandidatePair(lats, lons, excluded, count, maxRangeM, evaluator, buffer::add);
        if (indexByTrimmedId != null && !indexByTrimmedId.isEmpty()) {
            addPairKeys(buffer, indexByTrimmedId, activePairKeys);
            addPairKeys(buffer, indexByTrimmedId, trackedPersistenceKeys);
        }
        return buffer.toSortedUniqueArray();
    }

    private static void addPairKeys(PairBuffer buffer, Map<String, Integer> indexByTrimmedId, Set<String> pairKeys) {
        if (pairKeys == null || pairKeys.isEmpty()) {
            return;
        }
        for (String pairKey : pairKeys) {
            if (pairKey == null) {
                continue;
            }
            int sep = pairKey.indexOf("::");
            if (sep <= 0 || sep + 2 >= pairKey.length()) {
                continue;
            }
            Integer a = indexByTrimmedId.get(pairKey.substring(0, sep));
            Integer b = indexByTrimmedId.get(pairKey.substring(sep + 2));
            if (a != null && b != null && !a.equals(b)) {
                buffer.add(Math.min(a, b), Math.max(a, b));
            }
        }
    }

    private static int tableCapacity(int elementCount) {
        int needed = Math.max(4, elementCount * 2);
        return Integer.highestOneBit(needed - 1) << 1;
    }

    private static int mix(long key) {
        long z = key ^ (key >>> 33);
        z *= 0xff51afd7ed558ccdL;
        z ^= z >>> 33;
        return (int) z;
    }

    private static final class PairBuffer {
        private long[] data;
        private int size;

        private PairBuffer(int initialCapacity) {
            this.data = new long[initialCapacity];
        }

        private void add(int first, int second) {
            if (size == data.length) {
                data = Arrays.copyOf(data, data.length << 1);
            }
            data[size++] = packPair(first, second);
        }

        private long[] toSortedUniqueArray() {
            if (size == 0) {
                return new long[0];
            }
            if (size == 1) {
                return new long[]{data[0]};
            }
            Arrays.sort(data, 0, size);
            int write = 1;
            for (int read = 1; read < size; read++) {
                if (data[read] != data[write - 1]) {
                    data[write++] = data[read];
                }
            }
            return Arrays.copyOf(data, write);
        }
    }
}
