package com.diagnostic.agent.leak;

import com.diagnostic.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryUsage;
import java.util.ArrayList;
import java.util.List;

public class GcTuningAdvisor {
    private static final Logger logger = LoggerFactory.getLogger(GcTuningAdvisor.class);

    private final AgentConfig config;

    public GcTuningAdvisor(AgentConfig config) {
        this.config = config;
    }

    public List<String> generateRecommendations(LeakPredictionResult predictionResult) {
        List<String> recommendations = new ArrayList<>();

        if (predictionResult == null || !predictionResult.hasLeaks()) {
            return recommendations;
        }

        GcProfile gcProfile = profileCurrentGc();

        for (LeakPrediction prediction : predictionResult.getPredictions()) {
            List<String> classRecommendations = generateClassRecommendations(prediction, gcProfile);
            prediction.getGcTuningRecommendations();
            for (String rec : classRecommendations) {
                prediction.addGcTuningRecommendation(rec);
            }
            recommendations.addAll(classRecommendations);
        }

        List<String> generalRecommendations = generateGeneralRecommendations(predictionResult, gcProfile);
        recommendations.addAll(generalRecommendations);

        return recommendations;
    }

    private List<String> generateClassRecommendations(LeakPrediction prediction, GcProfile gcProfile) {
        List<String> recs = new ArrayList<>();
        String className = prediction.getClassName().toLowerCase();
        LeakPrediction.LeakSeverity severity = prediction.getSeverity();
        long tteOom = prediction.getEstimatedTimeToOomMinutes();

        if (className.contains("thread") || className.contains("runnable") || className.contains("executor")) {
            recs.add("Consider reducing thread pool size or adding thread timeout");
            recs.add("-Djava.util.concurrent.ForkJoinPool.common.parallelism=<lower_value>");
            if (severity.ordinal() >= LeakPrediction.LeakSeverity.HIGH.ordinal()) {
                recs.add("Investigate unbounded thread creation - add thread pool bounds");
            }
        }

        if (className.contains("cache") || className.contains("map") || className.contains("hashmap")
                || className.contains("concurrenthashmap")) {
            recs.add("Implement cache eviction policy (LRU/LFU/TTL-based)");
            recs.add("Consider using Caffeine or Guava Cache with size bounds");
            recs.add("-Djdk.cache.size=<max_entries>");
            if (severity.ordinal() >= LeakPrediction.LeakSeverity.HIGH.ordinal()) {
                recs.add("Set maximum cache size and enable weak/soft reference keys");
            }
        }

        if (className.contains("connection") || className.contains("stream")
                || className.contains("socket") || className.contains("channel")) {
            recs.add("Ensure connections are closed in finally blocks or try-with-resources");
            recs.add("Add connection pool max-size limits");
            recs.add("Check for missing close() calls on resources");
        }

        if (className.contains("listener") || className.contains("handler")
                || className.contains("callback") || className.contains("observer")) {
            recs.add("Ensure event listeners are properly unregistered");
            recs.add("Use WeakHashMap or WeakReference for listener storage");
            recs.add("Audit lifecycle management for subscriber registration");
        }

        if (className.contains("string") || className.contains("byte[]")
                || className.contains("char[]")) {
            recs.add("Check for large string concatenation - use StringBuilder");
            recs.add("Avoid String.substring() keeping references to large char arrays");
            recs.add("Consider -XX:+UseStringDeduplication for G1GC");
        }

        if (className.contains("class") || className.contains("loader")) {
            recs.add("Potential classloader leak - check for dynamic class unloading issues");
            recs.add("Review web application classloader isolation");
        }

        if (tteOom < 60) {
            recs.add("URGENT: OOM imminent - consider immediate heap increase or restart");
        }

        return recs;
    }

    private List<String> generateGeneralRecommendations(LeakPredictionResult predictionResult,
                                                         GcProfile gcProfile) {
        List<String> recs = new ArrayList<>();

        if (gcProfile.isG1) {
            recs.addAll(generateG1Recommendations(predictionResult, gcProfile));
        } else if (gcProfile.isCMS) {
            recs.addAll(generateCMSRecommendations(predictionResult, gcProfile));
        } else if (gcProfile.isParallel) {
            recs.addAll(generateParallelRecommendations(predictionResult, gcProfile));
        } else if (gcProfile.isZGC) {
            recs.addAll(generateZGCRecommendations(predictionResult, gcProfile));
        }

        if (predictionResult.hasCriticalLeaks()) {
            recs.add("CRITICAL: Multiple severe leak predictions detected");
            recs.add("Consider enabling -XX:+HeapDumpBeforeFullGC for automatic dump on GC");
        }

        if (gcProfile.oldGenUsagePercent > 70) {
            recs.add(String.format("Old Gen usage is %.1f%% - consider increasing old gen size",
                    gcProfile.oldGenUsagePercent));
        }

        if (gcProfile.gcOverheadPercent > 15) {
            recs.add(String.format("GC overhead is %.1f%% - tune GC to reduce pause times",
                    gcProfile.gcOverheadPercent));
        }

        return recs;
    }

    private List<String> generateG1Recommendations(LeakPredictionResult result, GcProfile profile) {
        List<String> recs = new ArrayList<>();
        long heapMax = Runtime.getRuntime().maxMemory();

        if (result.hasHighSeverityLeaks()) {
            recs.add("-XX:InitiatingHeapOccupancyPercent=35 (lower from default 45 for earlier GC)");
        }

        if (profile.gcOverheadPercent > 10) {
            recs.add("-XX:MaxGCPauseMillis=100 (reduce target pause if currently higher)");
            recs.add("-XX:G1HeapRegionSize=" + suggestRegionSize(heapMax));
        }

        recs.add("-XX:+UseStringDeduplication (reduces String memory overhead)");
        recs.add("-XX:MaxGCPauseMillis=200");

        if (result.hasCriticalLeaks()) {
            recs.add("-XX:+HeapDumpBeforeFullGC - capture dump automatically before Full GC");
            recs.add("-XX:InitiatingHeapOccupancyPercent=30");
        }

        return recs;
    }

    private List<String> generateCMSRecommendations(LeakPredictionResult result, GcProfile profile) {
        List<String> recs = new ArrayList<>();

        recs.add("Consider migrating to G1GC or ZGC for better large-heap handling");

        if (result.hasHighSeverityLeaks()) {
            recs.add("-XX:CMSInitiatingOccupancyFraction=60 (trigger CMS earlier)");
            recs.add("-XX:+UseCMSInitiatingOccupancyOnly");
        }

        recs.add("-XX:+CMSScavengeBeforeRemark");
        recs.add("-XX:+CMSParallelRemarkEnabled");

        return recs;
    }

    private List<String> generateParallelRecommendations(LeakPredictionResult result, GcProfile profile) {
        List<String> recs = new ArrayList<>();

        recs.add("Consider switching to G1GC for better memory management");
        recs.add("Add -XX:+UseG1GC to JVM flags");

        if (result.hasHighSeverityLeaks()) {
            recs.add("-XX:NewRatio=2 (increase young gen size)");
        }

        recs.add("-XX:SurvivorRatio=8");
        recs.add("-XX:+UseAdaptiveSizePolicy");

        return recs;
    }

    private List<String> generateZGCRecommendations(LeakPredictionResult result, GcProfile profile) {
        List<String> recs = new ArrayList<>();

        recs.add("ZGC is well-suited for this scenario - focus on application-level fixes");

        if (result.hasCriticalLeaks()) {
            recs.add("-XX:ZCollectionInterval=30 (more frequent collections)");
            recs.add("-XX:+ZUncommit (return unused memory to OS)");
        }

        return recs;
    }

    private String suggestRegionSize(long heapMax) {
        long heapGB = heapMax / (1024 * 1024 * 1024);
        if (heapGB >= 32) return "32m";
        if (heapGB >= 16) return "16m";
        if (heapGB >= 8) return "8m";
        if (heapGB >= 4) return "4m";
        return "2m";
    }

    private GcProfile profileCurrentGc() {
        GcProfile profile = new GcProfile();

        for (GarbageCollectorMXBean gcBean : ManagementFactory.getGarbageCollectorMXBeans()) {
            String name = gcBean.getName().toLowerCase();
            if (name.contains("g1")) {
                profile.isG1 = true;
            } else if (name.contains("cms") || name.contains("marksweep")) {
                profile.isCMS = true;
            } else if (name.contains("parallel") || name.contains("scavenge") || name.contains("ps")) {
                profile.isParallel = true;
            } else if (name.contains("zgc") || name.contains("z")) {
                profile.isZGC = true;
            }

            profile.gcCount += gcBean.getCollectionCount();
            profile.gcTimeMs += gcBean.getCollectionTime();
        }

        long uptime = ManagementFactory.getRuntimeMXBean().getUptime();
        if (uptime > 0) {
            profile.gcOverheadPercent = (double) profile.gcTimeMs / uptime * 100;
        }

        for (MemoryPoolMXBean poolBean : ManagementFactory.getMemoryPoolMXBeans()) {
            String name = poolBean.getName().toLowerCase();
            if (name.contains("old") || name.contains("tenured")) {
                MemoryUsage usage = poolBean.getUsage();
                if (usage != null && usage.getMax() > 0) {
                    profile.oldGenUsagePercent = (double) usage.getUsed() / usage.getMax() * 100;
                }
            }
        }

        return profile;
    }

    private static class GcProfile {
        boolean isG1 = false;
        boolean isCMS = false;
        boolean isParallel = false;
        boolean isZGC = false;
        long gcCount = 0;
        long gcTimeMs = 0;
        double gcOverheadPercent = 0;
        double oldGenUsagePercent = 0;
    }
}
