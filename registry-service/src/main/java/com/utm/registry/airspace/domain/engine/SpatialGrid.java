package com.utm.registry.airspace.domain.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

public final class SpatialGrid<T> {

    private static final double SPATIAL_GRID_CELL_DEG = 0.05;
    private static final int SPATIAL_GRID_MAX_CELLS_PER_ZONE = 64;
    private static final int SPATIAL_GRID_MAX_QUERY_CELLS = 256;
    private static final SpatialGrid<?> EMPTY_INSTANCE = new SpatialGrid<>(Map.of(), List.of(), 0);

    private final Map<Long, List<T>> cells;
    private final List<T> overflow;
    private final int orderCapacity;

    private SpatialGrid(Map<Long, List<T>> cells, List<T> overflow, int orderCapacity) {
        this.cells = cells;
        this.overflow = overflow;
        this.orderCapacity = orderCapacity;
    }

    @SuppressWarnings("unchecked")
    public static <T> SpatialGrid<T> empty() {
        return (SpatialGrid<T>) EMPTY_INSTANCE;
    }

    public static <T> SpatialGrid<T> build(
            List<T> items,
            Function<T, double[]> bboxFn,
            ToIntFunction<T> orderFn) {
        if (items == null || items.isEmpty()) {
            return empty();
        }
        Map<Long, List<T>> mutableCells = new HashMap<>();
        List<T> overflow = new ArrayList<>();
        int maxOrder = -1;
        for (T item : items) {
            int ord = orderFn.applyAsInt(item);
            if (ord > maxOrder) {
                maxOrder = ord;
            }
            double[] bbox = bboxFn.apply(item);
            if (bbox == null) {
                overflow.add(item);
                continue;
            }
            int minLatCell = toCell(bbox[0]);
            int maxLatCell = toCell(bbox[1]);
            int minLonCell = toCell(bbox[2]);
            int maxLonCell = toCell(bbox[3]);
            long span = (long) (maxLatCell - minLatCell + 1) * (long) (maxLonCell - minLonCell + 1);
            if (span <= 0 || span > SPATIAL_GRID_MAX_CELLS_PER_ZONE) {
                overflow.add(item);
                continue;
            }
            for (int r = minLatCell; r <= maxLatCell; r++) {
                for (int c = minLonCell; c <= maxLonCell; c++) {
                    mutableCells.computeIfAbsent(cellKey(r, c), k -> new ArrayList<>(2)).add(item);
                }
            }
        }
        return new SpatialGrid<>(mutableCells, overflow.isEmpty() ? List.of() : List.copyOf(overflow), maxOrder + 1);
    }

    public List<T> queryPoint(double lat, double lon, ToIntFunction<T> orderFn) {
        List<T> cellItems = cells.get(cellKey(toCell(lat), toCell(lon)));
        if (overflow.isEmpty()) {
            return cellItems != null ? cellItems : List.of();
        }
        if (cellItems == null || cellItems.isEmpty()) {
            return overflow;
        }
        List<T> merged = new ArrayList<>(cellItems.size() + overflow.size());
        int i = 0;
        int j = 0;
        while (i < cellItems.size() && j < overflow.size()) {
            T a = cellItems.get(i);
            T b = overflow.get(j);
            if (orderFn.applyAsInt(a) <= orderFn.applyAsInt(b)) {
                merged.add(a);
                i++;
            } else {
                merged.add(b);
                j++;
            }
        }
        while (i < cellItems.size()) {
            merged.add(cellItems.get(i++));
        }
        while (j < overflow.size()) {
            merged.add(overflow.get(j++));
        }
        return merged;
    }

    public List<T> queryBbox(
            double minLat,
            double maxLat,
            double minLon,
            double maxLon,
            List<T> allItems,
            ToIntFunction<T> orderFn) {
        int minLatCell = toCell(minLat);
        int maxLatCell = toCell(maxLat);
        int minLonCell = toCell(minLon);
        int maxLonCell = toCell(maxLon);
        long cellCount = (long) (maxLatCell - minLatCell + 1) * (long) (maxLonCell - minLonCell + 1);
        if (cellCount <= 0 || cellCount > SPATIAL_GRID_MAX_QUERY_CELLS) {
            return allItems;
        }
        if (cellCount == 1) {
            return queryPoint(minLat, minLon, orderFn);
        }
        boolean[] seen = null;
        List<T> result = null;
        for (int r = minLatCell; r <= maxLatCell; r++) {
            for (int c = minLonCell; c <= maxLonCell; c++) {
                List<T> cellItems = cells.get(cellKey(r, c));
                if (cellItems == null) {
                    continue;
                }
                if (seen == null) {
                    seen = new boolean[Math.max(orderCapacity, allItems.size())];
                    result = new ArrayList<>(cellItems.size() + overflow.size());
                }
                for (T item : cellItems) {
                    int idx = orderFn.applyAsInt(item);
                    if (idx >= 0 && idx < seen.length && !seen[idx]) {
                        seen[idx] = true;
                        result.add(item);
                    }
                }
            }
        }
        if (overflow.isEmpty()) {
            if (result == null) {
                return List.of();
            }
            if (result.size() > 1) {
                result.sort(Comparator.comparingInt(orderFn));
            }
            return result;
        }
        if (result == null) {
            return overflow;
        }
        for (T item : overflow) {
            int idx = orderFn.applyAsInt(item);
            if (idx >= 0 && idx < seen.length && !seen[idx]) {
                seen[idx] = true;
                result.add(item);
            }
        }
        if (result.size() > 1) {
            result.sort(Comparator.comparingInt(orderFn));
        }
        return result;
    }

    private static int toCell(double deg) {
        return (int) Math.floor(deg / SPATIAL_GRID_CELL_DEG);
    }

    private static long cellKey(int latCell, int lonCell) {
        return (((long) latCell) << 32) | (lonCell & 0xFFFFFFFFL);
    }
}
