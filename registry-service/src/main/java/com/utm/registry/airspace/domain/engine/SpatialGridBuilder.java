package com.utm.registry.airspace.domain.engine;

import com.utm.registry.airspace.domain.engine.SpatialCellMap.ReadOnlyList;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class SpatialGridBuilder {

    static final int FINE_PER_COARSE = 10;
    static final int MAX_CELLS_PER_ZONE = 64;
    static final int MAX_PREMERGE_REFS = 65_536;
    static final int LEVEL_FINE = 0;
    static final int LEVEL_COARSE = 1;
    static final int LEVEL_OVERFLOW = 2;

    private SpatialGridBuilder() {
    }

    record IndexedItem<T>(
            T item, int order, int inputIndex, boolean unbounded,
            int minFR, int maxFR, int minFC, int maxFC,
            int minCR, int maxCR, int minCC, int maxCC, int level) {
    }

    record PremergeResult<T>(
            SpatialCellMap<ReadOnlyList<T>> finePointCells,
            SpatialCellMap<ReadOnlyList<T>> coarsePointCells,
            boolean enabled) {
    }

    static <T> IndexedItem<T> classify(T item, int order, int inputIndex, double[] bbox) {
        if (bbox == null || bbox.length < 4 || !SpatialGrid.isIndexable(bbox[0]) || !SpatialGrid.isIndexable(bbox[1])
                || !SpatialGrid.isIndexable(bbox[2]) || !SpatialGrid.isIndexable(bbox[3])
                || bbox[0] > bbox[1] || bbox[2] > bbox[3]) {
            return new IndexedItem<>(item, order, inputIndex, true, 0, 0, 0, 0, 0, 0, 0, 0, LEVEL_OVERFLOW);
        }
        int minFR = SpatialGrid.toFineCell(bbox[0]);
        int maxFR = SpatialGrid.toFineCell(bbox[1]);
        int minFC = SpatialGrid.toFineCell(bbox[2]);
        int maxFC = SpatialGrid.toFineCell(bbox[3]);
        long fineSpan = (long) (maxFR - minFR + 1) * (long) (maxFC - minFC + 1);
        int minCR = Math.floorDiv(minFR, FINE_PER_COARSE);
        int maxCR = Math.floorDiv(maxFR, FINE_PER_COARSE);
        int minCC = Math.floorDiv(minFC, FINE_PER_COARSE);
        int maxCC = Math.floorDiv(maxFC, FINE_PER_COARSE);
        if (fineSpan > 0 && fineSpan <= MAX_CELLS_PER_ZONE) {
            return new IndexedItem<>(item, order, inputIndex, false,
                    minFR, maxFR, minFC, maxFC, minCR, maxCR, minCC, maxCC, LEVEL_FINE);
        }
        long coarseSpan = (long) (maxCR - minCR + 1) * (long) (maxCC - minCC + 1);
        int level = (coarseSpan > 0 && coarseSpan <= MAX_CELLS_PER_ZONE) ? LEVEL_COARSE : LEVEL_OVERFLOW;
        return new IndexedItem<>(item, order, inputIndex, false,
                minFR, maxFR, minFC, maxFC, minCR, maxCR, minCC, maxCC, level);
    }

    static <T> PremergeResult<T> tryPremerge(
            Map<Long, List<IndexedItem<T>>> fineMap,
            Map<Long, List<IndexedItem<T>>> coarseMap,
            List<IndexedItem<T>> overflowItems,
            SpatialCellMap<ReadOnlyList<T>> fineCells,
            SpatialCellMap<ReadOnlyList<T>> coarseCells) {
        int budget = MAX_PREMERGE_REFS;
        Map<Long, ReadOnlyList<T>> mergedCoarse = HashMap.newHashMap(coarseMap.size());
        List<IndexedItem<T>> scratch = new ArrayList<>(16);

        for (Map.Entry<Long, List<IndexedItem<T>>> e : coarseMap.entrySet()) {
            long key = e.getKey();
            ReadOnlyList<T> base = coarseCells.get(key);
            if (overflowItems.isEmpty()) {
                mergedCoarse.put(key, base);
                continue;
            }
            int cr = (int) (key >>> 32);
            int cc = (int) key;
            int rLo = cr * FINE_PER_COARSE;
            int rHi = rLo + FINE_PER_COARSE - 1;
            int cLo = cc * FINE_PER_COARSE;
            int cHi = cLo + FINE_PER_COARSE - 1;
            scratch.clear();
            for (IndexedItem<T> ov : overflowItems) {
                if (ov.unbounded || (ov.minFR <= rHi && ov.maxFR >= rLo && ov.minFC <= cHi && ov.maxFC >= cLo)) {
                    scratch.add(ov);
                }
            }
            if (scratch.isEmpty()) {
                mergedCoarse.put(key, base);
            } else {
                List<IndexedItem<T>> coarseList = e.getValue();
                budget -= coarseList.size() + scratch.size();
                if (budget < 0) {
                    return new PremergeResult<>(fineCells, coarseCells, false);
                }
                mergedCoarse.put(key, mergeIndexed(coarseList, scratch));
            }
        }

        Map<Long, ReadOnlyList<T>> mergedFine = HashMap.newHashMap(fineMap.size());
        for (Map.Entry<Long, List<IndexedItem<T>>> e : fineMap.entrySet()) {
            long key = e.getKey();
            int fr = (int) (key >>> 32);
            int fc = (int) key;
            List<IndexedItem<T>> coarseBucket = coarseMap.get(
                    SpatialGrid.cellKey(Math.floorDiv(fr, FINE_PER_COARSE), Math.floorDiv(fc, FINE_PER_COARSE)));
            scratch.clear();
            if (coarseBucket != null) {
                for (IndexedItem<T> ci : coarseBucket) {
                    if (ci.minFR <= fr && fr <= ci.maxFR && ci.minFC <= fc && fc <= ci.maxFC) {
                        scratch.add(ci);
                    }
                }
            }
            for (IndexedItem<T> ov : overflowItems) {
                if (ov.unbounded || (ov.minFR <= fr && fr <= ov.maxFR && ov.minFC <= fc && fc <= ov.maxFC)) {
                    scratch.add(ov);
                }
            }
            if (scratch.isEmpty()) {
                mergedFine.put(key, fineCells.get(key));
            } else {
                List<IndexedItem<T>> fineList = e.getValue();
                budget -= fineList.size() + scratch.size();
                if (budget < 0) {
                    return new PremergeResult<>(fineCells, coarseCells, false);
                }
                if (scratch.size() > 1) {
                    scratch.sort(Comparator.<IndexedItem<T>>comparingInt(IndexedItem::order)
                            .thenComparingInt(IndexedItem::inputIndex));
                }
                mergedFine.put(key, mergeIndexed(fineList, scratch));
            }
        }
        return new PremergeResult<>(SpatialCellMap.from(mergedFine), SpatialCellMap.from(mergedCoarse), true);
    }

    static <T> SpatialCellMap<ReadOnlyList<T>> toCellMap(Map<Long, List<IndexedItem<T>>> source) {
        if (source.isEmpty()) {
            return SpatialCellMap.empty();
        }
        Map<Long, ReadOnlyList<T>> frozen = HashMap.newHashMap(source.size());
        for (Map.Entry<Long, List<IndexedItem<T>>> e : source.entrySet()) {
            frozen.put(e.getKey(), toReadOnlyList(e.getValue()));
        }
        return SpatialCellMap.from(frozen);
    }

    static <T> ReadOnlyList<T> toReadOnlyList(List<IndexedItem<T>> items) {
        Object[] arr = new Object[items.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = items.get(i).item;
        }
        return new ReadOnlyList<>(arr);
    }

    private static <T> ReadOnlyList<T> mergeIndexed(List<IndexedItem<T>> a, List<IndexedItem<T>> b) {
        Object[] out = new Object[a.size() + b.size()];
        int i = 0;
        int j = 0;
        int k = 0;
        while (i < a.size() && j < b.size()) {
            IndexedItem<T> ia = a.get(i);
            IndexedItem<T> ib = b.get(j);
            if (ia.order < ib.order || (ia.order == ib.order && ia.inputIndex <= ib.inputIndex)) {
                out[k++] = ia.item;
                i++;
            } else {
                out[k++] = ib.item;
                j++;
            }
        }
        while (i < a.size()) {
            out[k++] = a.get(i++).item;
        }
        while (j < b.size()) {
            out[k++] = b.get(j++).item;
        }
        return new ReadOnlyList<>(out);
    }
}
