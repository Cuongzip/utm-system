package com.utm.starter.benchmark;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.function.Supplier;

public final class ThreadAllocationMeter {

    private static final com.sun.management.ThreadMXBean SUN_MX_BEAN = resolveSunThreadMxBean();

    public record Measurement<T>(T value, long elapsedNanos, long allocatedBytes) {
        public double elapsedMicros() {
            return elapsedNanos / 1_000.0;
        }
    }

    private ThreadAllocationMeter() {
    }

    public static boolean isSupported() {
        return SUN_MX_BEAN != null && SUN_MX_BEAN.isThreadAllocatedMemorySupported();
    }

    public static long currentThreadAllocatedBytes() {
        if (!isSupported()) {
            return -1L;
        }
        return SUN_MX_BEAN.getCurrentThreadAllocatedBytes();
    }

    public static <T> Measurement<T> measure(Supplier<T> action) {
        long startBytes = currentThreadAllocatedBytes();
        long startNs = System.nanoTime();
        T result = action.get();
        long elapsedNs = System.nanoTime() - startNs;
        long endBytes = currentThreadAllocatedBytes();
        long allocated = (startBytes >= 0L && endBytes >= startBytes) ? (endBytes - startBytes) : -1L;
        return new Measurement<>(result, elapsedNs, allocated);
    }

    public static long measureAverageBytesPerOp(Runnable action, int warmupIterations, int measureIterations) {
        if (!isSupported() || measureIterations <= 0) {
            return -1L;
        }
        for (int i = 0; i < warmupIterations; i++) {
            action.run();
        }
        long before = currentThreadAllocatedBytes();
        for (int i = 0; i < measureIterations; i++) {
            action.run();
        }
        long after = currentThreadAllocatedBytes();
        return Math.max(0L, (after - before) / measureIterations);
    }

    private static com.sun.management.ThreadMXBean resolveSunThreadMxBean() {
        ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean sunBean && sunBean.isThreadAllocatedMemorySupported()) {
            if (!sunBean.isThreadAllocatedMemoryEnabled()) {
                sunBean.setThreadAllocatedMemoryEnabled(true);
            }
            return sunBean;
        }
        return null;
    }
}
