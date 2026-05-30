package com.diagnostic.agent.analysis;

import com.diagnostic.agent.config.AgentConfig;
import com.diagnostic.agent.jvmti.ClassHistogramEntry;
import com.diagnostic.agent.jvmti.HeapDumpNative;
import com.diagnostic.agent.leak.GcTuningAdvisor;
import com.diagnostic.agent.leak.LeakPrediction;
import com.diagnostic.agent.leak.LeakPredictionResult;
import com.diagnostic.agent.leak.LeakTrendPredictor;
import org.openjdk.jol.info.GraphLayout;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.*;
import java.util.stream.Collectors;

public class HeapAnalyzer {
    private static final Logger logger = LoggerFactory.getLogger(HeapAnalyzer.class);

    private final AgentConfig config;
    private final List<String> dumpFileHistory = new LinkedList<>();
    private volatile boolean inEmergencyMode = false;
    private final LeakTrendPredictor leakTrendPredictor;
    private final GcTuningAdvisor gcTuningAdvisor;

    public HeapAnalyzer(AgentConfig config) {
        this.config = config;
        new File(config.getDumpDirectory()).mkdirs();
        this.leakTrendPredictor = config.isLeakPredictionEnabled() ? new LeakTrendPredictor(config) : null;
        this.gcTuningAdvisor = config.isLeakGcTuningAdvice() ? new GcTuningAdvisor(config) : null;
    }

    public HeapDiagnosticResult performFullAnalysis() {
        logger.info("Starting full heap analysis...");
        long startTime = System.currentTimeMillis();

        HeapDiagnosticResult result = new HeapDiagnosticResult();
        result.setTimestamp(new Date());
        result.setAnalysisType("FULL");

        try {
            result.setTotalHeapMemory(getTotalHeapMemory());
            result.setUsedHeapMemory(getUsedHeapMemory());
            result.setHeapUsagePercent(calculateHeapUsagePercent(result));

            String dumpFile = captureHeapDump();
            result.setHeapDumpFile(dumpFile);
            manageDumpFileHistory(dumpFile);

            List<ClassHistogramEntry> histogram = getObjectHistogram();
            result.setClassHistogram(histogram);

            List<RetainedSetResult> topRetainedSets = calculateTopRetainedSets(histogram);
            result.setTopRetainedSets(topRetainedSets);

            if (leakTrendPredictor != null && histogram != null && !histogram.isEmpty()) {
                leakTrendPredictor.recordSnapshot(histogram, result.getUsedHeapMemory(), result.getTotalHeapMemory());

                LeakPredictionResult leakResult = leakTrendPredictor.predictLeaks();
                result.setLeakPredictions(leakResult != null ? leakResult.getPredictions() : null);

                if (leakResult != null && leakResult.hasLeaks() && gcTuningAdvisor != null) {
                    gcTuningAdvisor.generateRecommendations(leakResult);
                    result.setGcTuningRecommendations(extractGcRecommendations(leakResult));
                }

                if (leakResult != null && leakResult.hasCriticalLeaks()) {
                    logger.error("CRITICAL LEAK DETECTED: {} classes with suspected memory leaks", leakResult.getLeakClassCount());
                }
            }

            long duration = System.currentTimeMillis() - startTime;
            result.setAnalysisDurationMs(duration);
            result.setSuccess(true);

            logger.info("Full heap analysis completed in {} ms", duration);
            logTopRetainedSets(topRetainedSets);

        } catch (Exception e) {
            result.setSuccess(false);
            result.setErrorMessage(e.getMessage());
            logger.error("Heap analysis failed", e);
        }

        return result;
    }

    public HeapDiagnosticResult performProactiveDump(String reason) {
        logger.warn("=== PROACTIVE HEAP DUMP: {} ===", reason);
        long startTime = System.currentTimeMillis();

        HeapDiagnosticResult result = new HeapDiagnosticResult();
        result.setTimestamp(new Date());
        result.setAnalysisType("PROACTIVE");
        result.setTriggerReason(reason);

        try {
            result.setTotalHeapMemory(getTotalHeapMemory());
            result.setUsedHeapMemory(getUsedHeapMemory());
            result.setHeapUsagePercent(calculateHeapUsagePercent(result));

            String dumpFile = captureHeapDump();
            result.setHeapDumpFile(dumpFile);
            if (dumpFile != null) {
                manageDumpFileHistory(dumpFile);
            }

            try {
                List<ClassHistogramEntry> histogram = getObjectHistogram();
                result.setClassHistogram(histogram);
                List<RetainedSetResult> topRetainedSets = calculateTopRetainedSets(histogram);
                result.setTopRetainedSets(topRetainedSets);
            } catch (OutOfMemoryError oom) {
                logger.warn("OOM during proactive analysis histogram, dump file still captured: {}", dumpFile);
                result.setErrorMessage("Histogram analysis skipped due to OOM, but heap dump was captured");
            }

            long duration = System.currentTimeMillis() - startTime;
            result.setAnalysisDurationMs(duration);
            result.setSuccess(result.getHeapDumpFile() != null);

            logger.warn("Proactive dump completed in {} ms, success={}", duration, result.isSuccess());

        } catch (Throwable t) {
            result.setSuccess(false);
            result.setErrorMessage("Proactive dump failed: " + t.getMessage());
            logger.error("Proactive dump failed", t);
        }

        return result;
    }

    public HeapDiagnosticResult performEmergencyAnalysis(String reason) {
        inEmergencyMode = true;
        logger.error("=== EMERGENCY HEAP ANALYSIS: {} ===", reason);
        long startTime = System.currentTimeMillis();

        HeapDiagnosticResult result = new HeapDiagnosticResult();
        result.setTimestamp(new Date());
        result.setAnalysisType("EMERGENCY");
        result.setTriggerReason(reason);

        try {
            result.setTotalHeapMemory(getTotalHeapMemorySafe());
            result.setUsedHeapMemory(getUsedHeapMemorySafe());
            result.setHeapUsagePercent(calculateHeapUsagePercent(result));

            String dumpFile = captureEmergencyHeapDump(reason);
            result.setHeapDumpFile(dumpFile);

            long duration = System.currentTimeMillis() - startTime;
            result.setAnalysisDurationMs(duration);
            result.setSuccess(dumpFile != null);

            logger.error("Emergency analysis completed in {} ms, success={}", duration, result.isSuccess());

        } catch (Throwable t) {
            result.setSuccess(false);
            result.setErrorMessage("Emergency analysis failed: " + t.getMessage());
            logger.error("Emergency analysis failed", t);
        } finally {
            inEmergencyMode = false;
        }

        return result;
    }

    private String captureEmergencyHeapDump(String reason) {
        logger.error("Attempting emergency heap dump capture...");

        if (HeapDumpNative.isNativeLoaded()) {
            try {
                String dumpFile = HeapDumpNative.captureEmergencyHeapDump();
                if (dumpFile != null) {
                    logger.error("Emergency heap dump captured via JVMTI: {}", dumpFile);
                    return dumpFile;
                }
            } catch (Throwable t) {
                logger.error("JVMTI emergency dump failed", t);
            }
        }

        try {
            String dumpFile = HeapDumpNative.captureEmergencyDumpFallback(config.getDumpDirectory());
            if (dumpFile != null) {
                logger.error("Emergency heap dump captured via HotSpot fallback: {}", dumpFile);
                return dumpFile;
            }
        } catch (Throwable t) {
            logger.error("HotSpot emergency dump failed", t);
        }

        logger.error("All emergency dump methods failed. Writing memory state file as last resort.");
        return writeMemoryStateFile(reason);
    }

    private String writeMemoryStateFile(String reason) {
        try {
            String path = config.getDumpDirectory() + "/emergency_memstate_" + System.currentTimeMillis() + ".txt";
            new File(config.getDumpDirectory()).mkdirs();

            StringBuilder sb = new StringBuilder(1024);
            sb.append("=== Emergency Memory State ===\n");
            sb.append("Reason: ").append(reason).append("\n");
            sb.append("Timestamp: ").append(System.currentTimeMillis()).append("\n");

            Runtime rt = Runtime.getRuntime();
            sb.append("freeMemory: ").append(rt.freeMemory()).append("\n");
            sb.append("totalMemory: ").append(rt.totalMemory()).append("\n");
            sb.append("maxMemory: ").append(rt.maxMemory()).append("\n");

            try {
                java.lang.management.MemoryMXBean memBean =
                        java.lang.management.ManagementFactory.getMemoryMXBean();
                java.lang.management.MemoryUsage heapUsage = memBean.getHeapMemoryUsage();
                sb.append("heapUsed: ").append(heapUsage.getUsed()).append("\n");
                sb.append("heapCommitted: ").append(heapUsage.getCommitted()).append("\n");
                sb.append("heapMax: ").append(heapUsage.getMax()).append("\n");
            } catch (Throwable ignored) {
            }

            java.io.FileOutputStream fos = new java.io.FileOutputStream(path);
            fos.write(sb.toString().getBytes("UTF-8"));
            fos.close();

            logger.error("Memory state written to: {}", path);
            return path;
        } catch (Throwable t) {
            logger.error("Even memory state file writing failed", t);
            return null;
        }
    }

    public String captureHeapDump() {
        String dumpFile;

        if (HeapDumpNative.isNativeLoaded()) {
            try {
                dumpFile = HeapDumpNative.captureHeapDump(config.isLiveOnly());
                if (dumpFile != null) {
                    return dumpFile;
                }
            } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
                logger.warn("Native heap dump failed, using fallback");
            } catch (OutOfMemoryError oom) {
                logger.error("OOM during heap dump capture, switching to emergency mode");
                return captureEmergencyHeapDump("oom-during-capture");
            }
        }

        try {
            dumpFile = HeapDumpNative.captureHeapDumpFallback(config.getDumpDirectory(), config.isLiveOnly());
            return dumpFile;
        } catch (OutOfMemoryError oom) {
            logger.error("OOM during fallback heap dump, using emergency path");
            return writeMemoryStateFile("oom-during-fallback-capture");
        }
    }

    public long getTotalHeapMemory() {
        if (HeapDumpNative.isNativeLoaded()) {
            try {
                return HeapDumpNative.getTotalHeapUsage();
            } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
                return HeapDumpNative.getTotalHeapMemoryFallback();
            }
        }
        return HeapDumpNative.getTotalHeapMemoryFallback();
    }

    public long getUsedHeapMemory() {
        if (HeapDumpNative.isNativeLoaded()) {
            try {
                return HeapDumpNative.getUsedHeapMemory();
            } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
                return HeapDumpNative.getUsedHeapMemoryFallback();
            }
        }
        return HeapDumpNative.getUsedHeapMemoryFallback();
    }

    private long getTotalHeapMemorySafe() {
        try {
            return getTotalHeapMemory();
        } catch (Throwable t) {
            return Runtime.getRuntime().maxMemory();
        }
    }

    private long getUsedHeapMemorySafe() {
        try {
            return getUsedHeapMemory();
        } catch (Throwable t) {
            return Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
        }
    }

    private double calculateHeapUsagePercent(HeapDiagnosticResult result) {
        if (result.getTotalHeapMemory() > 0) {
            return (double) result.getUsedHeapMemory() / result.getTotalHeapMemory() * 100;
        }
        return 0;
    }

    public List<ClassHistogramEntry> getObjectHistogram() {
        if (inEmergencyMode) {
            logger.warn("Skipping histogram in emergency mode");
            return Collections.emptyList();
        }

        if (HeapDumpNative.isNativeLoaded()) {
            try {
                ClassHistogramEntry[] entries = HeapDumpNative.getObjectHistogram(config.isLiveOnly());
                if (entries != null && entries.length > 0) {
                    return Arrays.asList(entries);
                }
            } catch (UnsatisfiedLinkError | NoClassDefFoundError e) {
                logger.debug("Native histogram failed, using JOL fallback");
            } catch (OutOfMemoryError oom) {
                logger.warn("OOM during histogram collection, returning empty result");
                return Collections.emptyList();
            }
        }

        return getObjectHistogramUsingJOL();
    }

    private List<ClassHistogramEntry> getObjectHistogramUsingJOL() {
        Map<String, long[]> classStats = new HashMap<>();

        try {
            GraphLayout graph = GraphLayout.parseInstance(Runtime.getRuntime());
            String printable = graph.toPrintable();
            for (String line : printable.split("\n")) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("=")) continue;
                String[] parts = line.split("\\s+");
                if (parts.length >= 3) {
                    try {
                        long size = Long.parseLong(parts[0].replace(",", ""));
                        String className = parts[parts.length - 1];
                        long[] stats = classStats.computeIfAbsent(className, k -> new long[2]);
                        stats[0]++;
                        stats[1] += size;
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        } catch (Exception e) {
            logger.warn("JOL graph parsing failed, using limited histogram", e);
        }

        return classStats.entrySet().stream()
                .map(e -> new ClassHistogramEntry(e.getKey(), e.getValue()[0], e.getValue()[1]))
                .sorted((a, b) -> Long.compare(b.getTotalSize(), a.getTotalSize()))
                .collect(Collectors.toList());
    }

    public List<RetainedSetResult> calculateTopRetainedSets(List<ClassHistogramEntry> histogram) {
        if (inEmergencyMode || histogram == null || histogram.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, RetainedSetResult> retainedMap = new HashMap<>();

        for (ClassHistogramEntry entry : histogram) {
            try {
                String className = entry.getClassName();
                long estimatedRetained = estimateRetainedSize(entry, histogram);

                if (estimatedRetained >= config.getMinRetainedSizeThreshold()) {
                    RetainedSetResult result = new RetainedSetResult();
                    result.setClassName(className);
                    result.setInstanceCount(entry.getInstanceCount());
                    result.setShallowSize(entry.getTotalSize());
                    result.setRetainedSize(estimatedRetained);
                    result.setRetainedToShallowRatio((double) estimatedRetained / entry.getTotalSize());

                    retainedMap.put(className, result);
                }
            } catch (OutOfMemoryError oom) {
                logger.warn("OOM during retained set calculation, returning partial results");
                break;
            }
        }

        return retainedMap.values().stream()
                .sorted((a, b) -> Long.compare(b.getRetainedSize(), a.getRetainedSize()))
                .limit(config.getMaxRetainedClasses())
                .collect(Collectors.toList());
    }

    private long estimateRetainedSize(ClassHistogramEntry entry, List<ClassHistogramEntry> histogram) {
        String className = entry.getClassName();
        long shallowSize = entry.getTotalSize();

        long estimatedRetained = shallowSize;

        if (className.contains("Collection") || className.contains("Map") || className.contains("List")
                || className.contains("Set") || className.endsWith("[]")) {
            estimatedRetained = shallowSize * 3;
        }

        if (className.contains("Cache")) {
            estimatedRetained = shallowSize * 5;
        }

        if (className.contains("HashMap") || className.contains("ConcurrentHashMap")) {
            estimatedRetained = shallowSize * 4;
        }

        long totalHeap = getUsedHeapMemorySafe();
        if (shallowSize > totalHeap * 0.1) {
            estimatedRetained = shallowSize * 2;
        }

        return estimatedRetained;
    }

    private void manageDumpFileHistory(String dumpFile) {
        if (dumpFile == null) return;

        if (!config.isRetainHeapDumpFiles()) {
            if (dumpFile.endsWith(".hprof")) {
                return;
            }
            new File(dumpFile).delete();
            logger.debug("Deleted non-hprof dump file: {}", dumpFile);
            return;
        }

        synchronized (dumpFileHistory) {
            dumpFileHistory.add(dumpFile);
            while (dumpFileHistory.size() > config.getMaxDumpFiles()) {
                String oldest = dumpFileHistory.remove(0);
                if (oldest != null) {
                    new File(oldest).delete();
                    logger.debug("Deleted old heap dump file: {}", oldest);
                }
            }
        }
    }

    private void logTopRetainedSets(List<RetainedSetResult> topRetainedSets) {
        logger.info("Top {} retained classes found:", topRetainedSets.size());
        for (int i = 0; i < Math.min(5, topRetainedSets.size()); i++) {
            RetainedSetResult rs = topRetainedSets.get(i);
            logger.info("  {}. {}: {} bytes ({} instances)",
                    i + 1, rs.getClassName(), formatSize(rs.getRetainedSize()), rs.getInstanceCount());
        }
    }

    private String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.2f KB", bytes / 1024.0);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.2f MB", bytes / (1024.0 * 1024));
        return String.format("%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    public List<String> getDumpFileHistory() {
        synchronized (dumpFileHistory) {
            return new ArrayList<>(dumpFileHistory);
        }
    }

    public boolean isInEmergencyMode() {
        return inEmergencyMode;
    }

    public LeakTrendPredictor getLeakTrendPredictor() {
        return leakTrendPredictor;
    }

    public LeakPredictionResult getLatestLeakPrediction() {
        return leakTrendPredictor != null ? leakTrendPredictor.getLastPredictionResult() : null;
    }

    private List<String> extractGcRecommendations(LeakPredictionResult result) {
        List<String> allRecs = new ArrayList<>();
        for (LeakPrediction prediction : result.getPredictions()) {
            allRecs.addAll(prediction.getGcTuningRecommendations());
        }
        return allRecs;
    }
}
