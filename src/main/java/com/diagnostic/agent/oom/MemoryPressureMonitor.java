package com.diagnostic.agent.oom;

import com.diagnostic.agent.analysis.HeapAnalyzer;
import com.diagnostic.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class MemoryPressureMonitor {
    private static final Logger logger = LoggerFactory.getLogger(MemoryPressureMonitor.class);

    public enum PressureLevel {
        NORMAL(0),
        WARNING(1),
        CRITICAL(2),
        EMERGENCY(3);

        private final int level;
        PressureLevel(int level) { this.level = level; }
        public int getLevel() { return level; }
    }

    public static class PressureState {
        private final PressureLevel level;
        private final double heapUsagePercent;
        private final long usedBytes;
        private final long maxBytes;
        private final long oldGenUsedBytes;
        private final long oldGenMaxBytes;
        private final double gcOverheadPercent;
        private final long timestamp;

        public PressureState(PressureLevel level, double heapUsagePercent, long usedBytes, long maxBytes,
                             long oldGenUsedBytes, long oldGenMaxBytes, double gcOverheadPercent) {
            this.level = level;
            this.heapUsagePercent = heapUsagePercent;
            this.usedBytes = usedBytes;
            this.maxBytes = maxBytes;
            this.oldGenUsedBytes = oldGenUsedBytes;
            this.oldGenMaxBytes = oldGenMaxBytes;
            this.gcOverheadPercent = gcOverheadPercent;
            this.timestamp = System.currentTimeMillis();
        }

        public PressureLevel getLevel() { return level; }
        public double getHeapUsagePercent() { return heapUsagePercent; }
        public long getUsedBytes() { return usedBytes; }
        public long getMaxBytes() { return maxBytes; }
        public long getOldGenUsedBytes() { return oldGenUsedBytes; }
        public long getOldGenMaxBytes() { return oldGenMaxBytes; }
        public double getGcOverheadPercent() { return gcOverheadPercent; }
        public long getTimestamp() { return timestamp; }
    }

    public interface PressureCallback {
        void onPressureChanged(PressureState previous, PressureState current);
        void onThresholdBreached(PressureLevel level, PressureState state);
    }

    private final AgentConfig config;
    private final List<PressureCallback> callbacks = new ArrayList<>();
    private final ScheduledExecutorService monitorExecutor;
    private ScheduledFuture<?> monitorTask;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicReference<PressureState> currentState = new AtomicReference<>();

    private final long[] gcTimeHistory = new long[10];
    private int gcHistoryIndex = 0;
    private long lastGcCheckTime = 0;

    private HeapAnalyzer heapAnalyzer;
    private long lastProactiveDumpTime = 0;

    public MemoryPressureMonitor(AgentConfig config) {
        this.config = config;
        this.monitorExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "memory-pressure-monitor");
            t.setDaemon(true);
            t.setPriority(Thread.MAX_PRIORITY - 1);
            return t;
        });
    }

    public void setHeapAnalyzer(HeapAnalyzer analyzer) {
        this.heapAnalyzer = analyzer;
    }

    public void addCallback(PressureCallback callback) {
        synchronized (callbacks) {
            callbacks.add(callback);
        }
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            logger.info("Starting memory pressure monitor (check interval: {}s, warning: {}%, critical: {}%, emergency: {}%)",
                    config.getPressureCheckIntervalSeconds(),
                    config.getMemoryWarningThresholdPercent(),
                    config.getMemoryCriticalThresholdPercent(),
                    config.getMemoryEmergencyThresholdPercent());

            lastGcCheckTime = System.currentTimeMillis();
            monitorTask = monitorExecutor.scheduleAtFixedRate(
                    this::checkMemoryPressure,
                    5,
                    config.getPressureCheckIntervalSeconds(),
                    TimeUnit.SECONDS
            );
        }
    }

    public void stop() {
        if (running.compareAndSet(true, false)) {
            if (monitorTask != null) {
                monitorTask.cancel(false);
            }
            monitorExecutor.shutdown();
            try {
                if (!monitorExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    monitorExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                monitorExecutor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }
    }

    private void checkMemoryPressure() {
        if (!running.get()) {
            return;
        }

        try {
            PressureState newState = measurePressureState();
            PressureState previous = currentState.getAndSet(newState);

            if (previous != null && newState.getLevel().getLevel() > previous.getLevel().getLevel()) {
                logger.warn("Memory pressure escalated: {} -> {} (heap usage: {:.1f}%)",
                        previous.getLevel(), newState.getLevel(), newState.getHeapUsagePercent());

                notifyThresholdBreached(newState.getLevel(), newState);

                handlePressureEscalation(previous, newState);
            }

            if (previous != null && newState.getLevel() != previous.getLevel()) {
                notifyPressureChanged(previous, newState);
            }

            if (newState.getLevel().getLevel() >= PressureLevel.CRITICAL.getLevel()) {
                logger.warn("Memory pressure: {} - heap: {}/{}MB ({:.1f}%), old gen: {}/{}MB ({:.1f}%), GC overhead: {:.1f}%",
                        newState.getLevel(),
                        newState.getUsedBytes() / (1024 * 1024),
                        newState.getMaxBytes() / (1024 * 1024),
                        newState.getHeapUsagePercent(),
                        newState.getOldGenUsedBytes() / (1024 * 1024),
                        newState.getOldGenMaxBytes() / (1024 * 1024),
                        newState.getOldGenMaxBytes() > 0 ?
                                (double) newState.getOldGenUsedBytes() / newState.getOldGenMaxBytes() * 100 : 0,
                        newState.getGcOverheadPercent());
            }

        } catch (Throwable t) {
            logger.error("Error in memory pressure check", t);
        }
    }

    private PressureState measurePressureState() {
        MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heapUsage = memBean.getHeapMemoryUsage();

        long used = heapUsage.getUsed();
        long max = heapUsage.getMax();
        double heapPercent = max > 0 ? (double) used / max * 100 : 0;

        long oldGenUsed = 0;
        long oldGenMax = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = pool.getName().toLowerCase();
            if (name.contains("old") || name.contains("tenured") || name.contains("old gen")) {
                MemoryUsage poolUsage = pool.getUsage();
                if (poolUsage != null) {
                    oldGenUsed = poolUsage.getUsed();
                    oldGenMax = poolUsage.getMax();
                }
            }
        }

        double gcOverhead = calculateGcOverhead();

        double oldGenPercent = oldGenMax > 0 ? (double) oldGenUsed / oldGenMax * 100 : 0;
        double effectivePressure = Math.max(heapPercent, oldGenPercent);

        PressureLevel level;
        if (effectivePressure >= config.getMemoryEmergencyThresholdPercent() || gcOverhead > config.getGcOverheadEmergencyPercent()) {
            level = PressureLevel.EMERGENCY;
        } else if (effectivePressure >= config.getMemoryCriticalThresholdPercent() || gcOverhead > config.getGcOverheadCriticalPercent()) {
            level = PressureLevel.CRITICAL;
        } else if (effectivePressure >= config.getMemoryWarningThresholdPercent() || gcOverhead > config.getGcOverheadWarningPercent()) {
            level = PressureLevel.WARNING;
        } else {
            level = PressureLevel.NORMAL;
        }

        return new PressureState(level, heapPercent, used, max, oldGenUsed, oldGenMax, gcOverhead);
    }

    private double calculateGcOverhead() {
        try {
            long totalGcTime = 0;
            for (java.lang.management.GarbageCollectorMXBean gcBean :
                    ManagementFactory.getGarbageCollectorMXBeans()) {
                totalGcTime += gcBean.getCollectionTime();
            }

            long now = System.currentTimeMillis();
            gcTimeHistory[gcHistoryIndex % gcTimeHistory.length] = totalGcTime;
            gcHistoryIndex++;

            if (gcHistoryIndex < 2) {
                lastGcCheckTime = now;
                return 0;
            }

            long elapsed = now - lastGcCheckTime;
            lastGcCheckTime = now;

            if (elapsed <= 0) return 0;

            int oldestIdx = Math.max(0, gcHistoryIndex - gcTimeHistory.length);
            long oldestGcTime = gcTimeHistory[oldestIdx % gcTimeHistory.length];
            long gcDelta = totalGcTime - oldestGcTime;

            return (double) gcDelta / elapsed * 100;
        } catch (Throwable t) {
            return 0;
        }
    }

    private void handlePressureEscalation(PressureState previous, PressureState current) {
        long now = System.currentTimeMillis();
        long minInterval = getMinDumpIntervalForLevel(current.getLevel());

        if (now - lastProactiveDumpTime < minInterval) {
            logger.debug("Proactive dump cooldown active for level {}", current.getLevel());
            return;
        }

        switch (current.getLevel()) {
            case WARNING:
                logger.info("Memory at WARNING level, will increase monitoring frequency");
                break;

            case CRITICAL:
                logger.warn("Memory at CRITICAL level, triggering proactive heap dump BEFORE OOM");
                triggerProactiveDump("memory-critical");
                break;

            case EMERGENCY:
                logger.error("Memory at EMERGENCY level, triggering emergency dump immediately");
                EmergencyHeapDump.triggerEmergencyDump("memory-emergency-pressure");
                break;
        }
    }

    private long getMinDumpIntervalForLevel(PressureLevel level) {
        switch (level) {
            case CRITICAL:
                return 60_000;
            case EMERGENCY:
                return 30_000;
            default:
                return 300_000;
        }
    }

    private void triggerProactiveDump(String reason) {
        if (heapAnalyzer == null) {
            logger.warn("HeapAnalyzer not set, cannot perform proactive dump");
            EmergencyHeapDump.triggerEmergencyDump(reason);
            return;
        }

        try {
            lastProactiveDumpTime = System.currentTimeMillis();
            logger.info("=== PROACTIVE HEAP DUMP TRIGGERED: {} ===", reason);
            heapAnalyzer.performProactiveDump(reason);
        } catch (Throwable t) {
            logger.error("Proactive dump failed, falling back to emergency dump", t);
            EmergencyHeapDump.triggerEmergencyDump(reason + "-fallback");
        }
    }

    private void notifyPressureChanged(PressureState previous, PressureState current) {
        synchronized (callbacks) {
            for (PressureCallback cb : callbacks) {
                try {
                    cb.onPressureChanged(previous, current);
                } catch (Throwable t) {
                    logger.warn("Pressure callback error", t);
                }
            }
        }
    }

    private void notifyThresholdBreached(PressureLevel level, PressureState state) {
        synchronized (callbacks) {
            for (PressureCallback cb : callbacks) {
                try {
                    cb.onThresholdBreached(level, state);
                } catch (Throwable t) {
                    logger.warn("Threshold callback error", t);
                }
            }
        }
    }

    public PressureState getCurrentState() {
        return currentState.get();
    }

    public boolean isRunning() {
        return running.get();
    }
}
