package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.engine.SpatialCellMap.ReadOnlyList;
import com.utm.registry.airspace.domain.engine.SpatialGridBuilder.IndexedItem;
import com.utm.registry.airspace.domain.engine.SpatialGridBuilder.PremergeResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import static com.utm.registry.airspace.domain.engine.SpatialGridBuilder.FINE_PER_COARSE;
import static com.utm.registry.airspace.domain.engine.SpatialGridBuilder.LEVEL_COARSE;
import static com.utm.registry.airspace.domain.engine.SpatialGridBuilder.LEVEL_FINE;

public final class SpatialGrid<T> {

    private static final double INV_FINE_CELL_DEG = 20.0;
    private static final int MAX_QUERY_CELLS = 256;
    private static final double MAX_INDEXABLE_DEG = 1.0e7;

    private static final SpatialGrid<?> EMPTY_INSTANCE = new SpatialGrid<>(
            SpatialCellMap.empty(), SpatialCellMap.empty(), SpatialCellMap.empty(), SpatialCellMap.empty(),
            ReadOnlyList.empty(), true, 0);

    private final SpatialCellMap<ReadOnlyList<T>> fineCells;
    private final SpatialCellMap<ReadOnlyList<T>> coarseCells;
    private final SpatialCellMap<ReadOnlyList<T>> finePointCells;
    private final SpatialCellMap<ReadOnlyList<T>> coarsePointCells;
    private final ReadOnlyList<T> globalOverflow;
    private final boolean pointCellsPremerged;
    private final int orderCapacity;

    private SpatialGrid(
            SpatialCellMap<ReadOnlyList<T>> fineCells,
            SpatialCellMap<ReadOnlyList<T>> coarseCells,
            SpatialCellMap<ReadOnlyList<T>> finePointCells,
            SpatialCellMap<ReadOnlyList<T>> coarsePointCells,
            ReadOnlyList<T> globalOverflow,
            boolean pointCellsPremerged,
            int orderCapacity) {
        this.fineCells = fineCells;
        this.coarseCells = coarseCells;
        this.finePointCells = finePointCells;
        this.coarsePointCells = coarsePointCells;
        this.globalOverflow = globalOverflow;
        this.pointCellsPremerged = pointCellsPremerged;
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
        int n = items.size();
        List<IndexedItem<T>> indexed = new ArrayList<>(n);
        int maxOrder = -1;
        int prevOrder = Integer.MIN_VALUE;
        boolean sorted = true;
        for (int i = 0; i < n; i++) {
            T item = items.get(i);
            int ord = orderFn.applyAsInt(item);
            if (ord > maxOrder) {
                maxOrder = ord;
            }
            if (i > 0 && ord < prevOrder) {
                sorted = false;
            }
            prevOrder = ord;
            indexed.add(SpatialGridBuilder.classify(item, ord, i, bboxFn.apply(item)));
        }
        if (!sorted) {
            indexed.sort(Comparator.<IndexedItem<T>>comparingInt(IndexedItem::order)
                    .thenComparingInt(IndexedItem::inputIndex));
        }

        Map<Long, List<IndexedItem<T>>> fineMap = new HashMap<>();
        Map<Long, List<IndexedItem<T>>> coarseMap = new HashMap<>();
        List<IndexedItem<T>> overflowItems = new ArrayList<>();
        for (IndexedItem<T> entry : indexed) {
            if (entry.level() == LEVEL_FINE) {
                for (int r = entry.minFR(); r <= entry.maxFR(); r++) {
                    for (int c = entry.minFC(); c <= entry.maxFC(); c++) {
                        fineMap.computeIfAbsent(cellKey(r, c), k -> new ArrayList<>(2)).add(entry);
                    }
                }
            } else if (entry.level() == LEVEL_COARSE) {
                for (int r = entry.minCR(); r <= entry.maxCR(); r++) {
                    for (int c = entry.minCC(); c <= entry.maxCC(); c++) {
                        coarseMap.computeIfAbsent(cellKey(r, c), k -> new ArrayList<>(2)).add(entry);
                    }
                }
            } else {
                overflowItems.add(entry);
            }
        }

        SpatialCellMap<ReadOnlyList<T>> fineCells = SpatialGridBuilder.toCellMap(fineMap);
        SpatialCellMap<ReadOnlyList<T>> coarseCells = SpatialGridBuilder.toCellMap(coarseMap);
        ReadOnlyList<T> globalOverflow = overflowItems.isEmpty()
                ? ReadOnlyList.empty() : SpatialGridBuilder.toReadOnlyList(overflowItems);

        if (coarseMap.isEmpty() && overflowItems.isEmpty()) {
            return new SpatialGrid<>(fineCells, coarseCells, fineCells, SpatialCellMap.empty(),
                    globalOverflow, true, maxOrder + 1);
        }

        PremergeResult<T> premerged = SpatialGridBuilder.tryPremerge(
                fineMap, coarseMap, overflowItems, fineCells, coarseCells);
        return new SpatialGrid<>(
                fineCells, coarseCells, premerged.finePointCells(), premerged.coarsePointCells(),
                globalOverflow, premerged.enabled(), maxOrder + 1);
    }

    public List<T> queryPoint(double lat, double lon, ToIntFunction<T> orderFn) {
        if (!isIndexable(lat) || !isIndexable(lon)) {
            return globalOverflow;
        }
        int fr = toFineCell(lat);
        int fc = toFineCell(lon);
        ReadOnlyList<T> fine = finePointCells.get(cellKey(fr, fc));
        if (pointCellsPremerged) {
            if (fine != null) {
                return fine;
            }
            if (!coarsePointCells.isEmpty()) {
                ReadOnlyList<T> coarse = coarsePointCells.get(
                        cellKey(Math.floorDiv(fr, FINE_PER_COARSE), Math.floorDiv(fc, FINE_PER_COARSE)));
                if (coarse != null) {
                    return coarse;
                }
            }
            return globalOverflow;
        }
        ReadOnlyList<T> coarse = coarseCells.isEmpty() ? null : coarseCells.get(
                cellKey(Math.floorDiv(fr, FINE_PER_COARSE), Math.floorDiv(fc, FINE_PER_COARSE)));
        return mergePointCandidates(fine, coarse, globalOverflow, orderFn);
    }

    public List<T> queryBbox(
            double minLat, double maxLat, double minLon, double maxLon,
            List<T> allItems, ToIntFunction<T> orderFn) {
        if (!isIndexable(minLat) || !isIndexable(maxLat) || !isIndexable(minLon) || !isIndexable(maxLon)) {
            return allItems;
        }
        int minFR = toFineCell(minLat);
        int maxFR = toFineCell(maxLat);
        int minFC = toFineCell(minLon);
        int maxFC = toFineCell(maxLon);
        long fineCount = (long) (maxFR - minFR + 1) * (long) (maxFC - minFC + 1);
        if (fineCount <= 0) {
            return allItems;
        }
        if (fineCount == 1) {
            return queryPoint(minLat, minLon, orderFn);
        }
        int minCR = Math.floorDiv(minFR, FINE_PER_COARSE);
        int maxCR = Math.floorDiv(maxFR, FINE_PER_COARSE);
        int minCC = Math.floorDiv(minFC, FINE_PER_COARSE);
        int maxCC = Math.floorDiv(maxFC, FINE_PER_COARSE);
        long coarseCount = (long) (maxCR - minCR + 1) * (long) (maxCC - minCC + 1);
        if (fineCount > MAX_QUERY_CELLS) {
            if (!fineCells.isEmpty() || coarseCount <= 0 || coarseCount > MAX_QUERY_CELLS) {
                return allItems;
            }
        }
        if (coarseCount <= 0 || coarseCount > MAX_QUERY_CELLS) {
            return allItems;
        }

        BboxCollector<T> collector = new BboxCollector<>(Math.max(orderCapacity, allItems.size()));
        if (!fineCells.isEmpty()) {
            for (int r = minFR; r <= maxFR; r++) {
                for (int c = minFC; c <= maxFC; c++) {
                    ReadOnlyList<T> bucket = fineCells.get(cellKey(r, c));
                    if (bucket != null) {
                        collector.addBucket(bucket, orderFn);
                    }
                }
            }
        }
        if (!coarseCells.isEmpty()) {
            for (int r = minCR; r <= maxCR; r++) {
                for (int c = minCC; c <= maxCC; c++) {
                    ReadOnlyList<T> bucket = coarseCells.get(cellKey(r, c));
                    if (bucket != null) {
                        collector.addBucket(bucket, orderFn);
                    }
                }
            }
        }
        if (!globalOverflow.isEmpty()) {
            collector.addBucket(globalOverflow, orderFn);
        }
        return collector.finish(orderFn);
    }

    int fineCellCount() {
        return fineCells.size();
    }

    int coarseCellCount() {
        return coarseCells.size();
    }

    int globalOverflowSize() {
        return globalOverflow.size();
    }

    private static <T> List<T> mergePointCandidates(
            List<T> a, List<T> b, List<T> c, ToIntFunction<T> orderFn) {
        boolean hasA = a != null && !a.isEmpty();
        boolean hasB = b != null && !b.isEmpty();
        boolean hasC = c != null && !c.isEmpty();
        int count = (hasA ? 1 : 0) + (hasB ? 1 : 0) + (hasC ? 1 : 0);
        if (count == 0) {
            return ReadOnlyList.empty();
        }
        if (count == 1) {
            return hasA ? a : (hasB ? b : c);
        }
        List<T> first = hasA ? a : b;
        List<T> second = hasA ? (hasB ? b : c) : c;
        ReadOnlyList<T> merged = mergeTwo(first, second, orderFn);
        return count == 2 ? merged : mergeTwo(merged, c, orderFn);
    }

    private static <T> ReadOnlyList<T> mergeTwo(List<T> a, List<T> b, ToIntFunction<T> orderFn) {
        Object[] out = new Object[a.size() + b.size()];
        int i = 0;
        int j = 0;
        int k = 0;
        while (i < a.size() && j < b.size()) {
            T va = a.get(i);
            T vb = b.get(j);
            if (orderFn.applyAsInt(va) <= orderFn.applyAsInt(vb)) {
                out[k++] = va;
                i++;
            } else {
                out[k++] = vb;
                j++;
            }
        }
        while (i < a.size()) {
            out[k++] = a.get(i++);
        }
        while (j < b.size()) {
            out[k++] = b.get(j++);
        }
        return new ReadOnlyList<>(out);
    }

    static boolean isIndexable(double deg) {
        return Double.isFinite(deg) && Math.abs(deg) <= MAX_INDEXABLE_DEG;
    }

    static int toFineCell(double deg) {
        return (int) Math.floor(deg * INV_FINE_CELL_DEG);
    }

    static long cellKey(int latCell, int lonCell) {
        return (((long) latCell) << 32) | (lonCell & 0xFFFFFFFFL);
    }

    private static final class BboxCollector<T> {
        private final int capacity;
        private ReadOnlyList<T> single;
        private ArrayList<T> multi;
        private long seenLow;
        private long[] seenBits;

        BboxCollector(int capacity) {
            this.capacity = Math.max(0, capacity);
        }

        void addBucket(ReadOnlyList<T> bucket, ToIntFunction<T> orderFn) {
            if (multi == null) {
                if (single == null) {
                    single = bucket;
                    return;
                }
                multi = new ArrayList<>(single.size() + bucket.size());
                if (capacity > 64) {
                    seenBits = new long[(capacity + 63) >>> 6];
                }
                addItems(single.items, orderFn);
                single = null;
            }
            addItems(bucket.items, orderFn);
        }

        @SuppressWarnings("unchecked")
        private void addItems(Object[] items, ToIntFunction<T> orderFn) {
            for (Object raw : items) {
                T item = (T) raw;
                int idx = orderFn.applyAsInt(item);
                if (idx < 0 || idx >= capacity) {
                    continue;
                }
                if (seenBits == null) {
                    long bit = 1L << idx;
                    if ((seenLow & bit) == 0L) {
                        seenLow |= bit;
                        multi.add(item);
                    }
                } else {
                    int word = idx >>> 6;
                    long bit = 1L << (idx & 63);
                    if ((seenBits[word] & bit) == 0L) {
                        seenBits[word] |= bit;
                        multi.add(item);
                    }
                }
            }
        }

        List<T> finish(ToIntFunction<T> orderFn) {
            if (multi == null) {
                return single != null ? single : ReadOnlyList.empty();
            }
            int size = multi.size();
            if (size <= 32) {
                for (int i = 1; i < size; i++) {
                    T cur = multi.get(i);
                    int curOrd = orderFn.applyAsInt(cur);
                    int j = i - 1;
                    while (j >= 0 && orderFn.applyAsInt(multi.get(j)) > curOrd) {
                        multi.set(j + 1, multi.get(j));
                        j--;
                    }
                    multi.set(j + 1, cur);
                }
            } else {
                multi.sort(Comparator.comparingInt(orderFn));
            }
            return multi;
        }
    }
}
