package com.utm.registry.airspace.domain.engine;

import java.util.AbstractList;
import java.util.Iterator;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.RandomAccess;

final class SpatialCellMap<V> {

    private static final SpatialCellMap<?> EMPTY = new SpatialCellMap<>(new long[0], new Object[0], 0);

    private final long[] keys;
    private final Object[] values;
    private final int mask;
    private final int size;

    private SpatialCellMap(long[] keys, Object[] values, int size) {
        this.keys = keys;
        this.values = values;
        this.mask = keys.length - 1;
        this.size = size;
    }

    @SuppressWarnings("unchecked")
    static <V> SpatialCellMap<V> empty() {
        return (SpatialCellMap<V>) EMPTY;
    }

    static <V> SpatialCellMap<V> from(Map<Long, V> source) {
        if (source.isEmpty()) {
            return empty();
        }
        int cap = 4;
        int target = source.size() * 2;
        while (cap < target && cap > 0) {
            cap <<= 1;
        }
        long[] keys = new long[cap];
        Object[] values = new Object[cap];
        int mask = cap - 1;
        for (Map.Entry<Long, V> entry : source.entrySet()) {
            long k = entry.getKey();
            int slot = mix(k) & mask;
            while (values[slot] != null) {
                slot = (slot + 1) & mask;
            }
            keys[slot] = k;
            values[slot] = entry.getValue();
        }
        return new SpatialCellMap<>(keys, values, source.size());
    }

    boolean isEmpty() {
        return size == 0;
    }

    int size() {
        return size;
    }

    @SuppressWarnings("unchecked")
    V get(long key) {
        if (size == 0) {
            return null;
        }
        int slot = mix(key) & mask;
        while (true) {
            Object val = values[slot];
            if (val == null) {
                return null;
            }
            if (keys[slot] == key) {
                return (V) val;
            }
            slot = (slot + 1) & mask;
        }
    }

    private static int mix(long k) {
        k ^= k >>> 33;
        k *= 0xff51afd7ed558ccdL;
        k ^= k >>> 33;
        return (int) k;
    }

    static final class ReadOnlyList<T> extends AbstractList<T> implements RandomAccess {
        static final ReadOnlyList<?> EMPTY = new ReadOnlyList<>(new Object[0]);
        final Object[] items;

        ReadOnlyList(Object[] items) {
            this.items = items;
        }

        @SuppressWarnings("unchecked")
        static <T> ReadOnlyList<T> empty() {
            return (ReadOnlyList<T>) EMPTY;
        }

        @Override
        @SuppressWarnings("unchecked")
        public T get(int index) {
            return (T) items[index];
        }

        @Override
        public int size() {
            return items.length;
        }

        @Override
        public Iterator<T> iterator() {
            return new ArrayItr<>(items);
        }

        private static final class ArrayItr<T> implements Iterator<T> {
            private final Object[] items;
            private int cursor;

            ArrayItr(Object[] items) {
                this.items = items;
            }

            @Override
            public boolean hasNext() {
                return cursor < items.length;
            }

            @Override
            @SuppressWarnings("unchecked")
            public T next() {
                if (cursor >= items.length) {
                    throw new NoSuchElementException();
                }
                return (T) items[cursor++];
            }
        }
    }
}
