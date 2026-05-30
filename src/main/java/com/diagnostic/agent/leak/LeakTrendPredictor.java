package com.diagnostic.agent.leak;

import com.diagnostic.agent.config.AgentConfig;
import com.diagnostic.agent.jvmti.ClassHistogramEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class LeakTrendPredictor {
    private static final Logger logger = LoggerFactory.getLogger(LeakTrendPredictor.class);

    private final AgentConfig config;
    private final int maxHistorySize;
    private final int minSnapshotsForPrediction;
    private final double instanceGrowthRateThreshold;
    private final double sizeGrowthRateThreshold;
    private final int consecutiveGrowthThreshold;
    private final double trendR2Threshold;

    private final LinkedList<HistogramSnapshot> snapshotHistory = new LinkedList<>();
    private final Map<String, Integer> consecutiveGrowthCounts = new ConcurrentHashMap<>();
    private final Map<String, Double> classGrowthRates = new ConcurrentHashMap<>();
    private final Map<String, List<Long>> classInstanceHistory = new ConcurrentHashMap<>();
    private final Map<String, List<Long>> classSizeHistory = new ConcurrentHashMap<>();
    private final Map<String, List<Long>> classTimestampHistory = new ConcurrentHashMap<>();

    private volatile LeakPredictionResult lastPredictionResult;

    public LeakTrendPredictor(AgentConfig config) {
        this.config = config;
        this.maxHistorySize = config.getLeakMaxHistorySize();
        this.minSnapshotsForPrediction = config.getLeakMinSnapshotsForPrediction();
        this.instanceGrowthRateThreshold = config.getLeakInstanceGrowthRateThreshold();
        this.sizeGrowthRateThreshold = config.getLeakSizeGrowthRateThreshold();
        this.consecutiveGrowthThreshold = config.getLeakConsecutiveGrowthThreshold();
        this.trendR2Threshold = config.getLeakTrendR2Threshold();
    }

    public synchronized GrowthRateSnapshot recordSnapshot(List<ClassHistogramEntry> histogram,
                                                          long totalHeapUsed, long totalHeapMax) {
        long now = System.currentTimeMillis();

        HistogramSnapshot currentSnapshot = new HistogramSnapshot(now, histogram, totalHeapUsed, totalHeapMax);

        GrowthRateSnapshot growthSnapshot = new GrowthRateSnapshot(now, totalHeapUsed, totalHeapMax);

        if (!snapshotHistory.isEmpty()) {
            HistogramSnapshot previous = snapshotHistory.getLast();
            double intervalMinutes = (now - previous.timestamp) / 60000.0;

            if (intervalMinutes > 0.001) {
                Map<String, ClassHistogramEntry> prevMap = previous.classMap;

                for (ClassHistogramEntry entry : histogram) {
                    String className = entry.getClassName();
                    ClassHistogramEntry prevEntry = prevMap.get(className);

                    if (prevEntry != null) {
                        double instanceGrowth = calculateGrowthRate(
                                prevEntry.getInstanceCount(), entry.getInstanceCount(), intervalMinutes);
                        double sizeGrowth = calculateGrowthRate(
                                prevEntry.getTotalSize(), entry.getTotalSize(), intervalMinutes);

                        growthSnapshot.addClassRecord(className,
                                entry.getInstanceCount(), entry.getTotalSize(),
                                instanceGrowth, sizeGrowth,
                                prevEntry.getInstanceCount(), prevEntry.getTotalSize());

                        updateClassHistory(className, entry.getInstanceCount(),
                                entry.getTotalSize(), now);

                        if (instanceGrowth > 0) {
                            int count = consecutiveGrowthCounts.merge(className, 1, (old, inc) -> old + inc);
                        } else {
                            consecutiveGrowthCounts.put(className, 0);
                        }

                        classGrowthRates.put(className, sizeGrowth);
                    } else {
                        growthSnapshot.addClassRecord(className,
                                entry.getInstanceCount(), entry.getTotalSize(),
                                Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                                0, 0);
                        updateClassHistory(className, entry.getInstanceCount(),
                                entry.getTotalSize(), now);
                        consecutiveGrowthCounts.put(className, 1);
                    }
                }

                for (Map.Entry<String, ClassHistogramEntry> prevEntry : prevMap.entrySet()) {
                    if (!currentSnapshot.classMap.containsKey(prevEntry.getKey())) {
                        consecutiveGrowthCounts.put(prevEntry.getKey(), 0);
                        classGrowthRates.remove(prevEntry.getKey());
                    }
                }
            }
        } else {
            for (ClassHistogramEntry entry : histogram) {
                growthSnapshot.addClassRecord(entry.getClassName(),
                        entry.getInstanceCount(), entry.getTotalSize(),
                        0, 0, 0, 0);
                updateClassHistory(entry.getClassName(), entry.getInstanceCount(),
                        entry.getTotalSize(), now);
            }
        }

        snapshotHistory.add(currentSnapshot);
        while (snapshotHistory.size() > maxHistorySize) {
            snapshotHistory.removeFirst();
        }

        trimClassHistories();

        return growthSnapshot;
    }

    public synchronized LeakPredictionResult predictLeaks() {
        List<LeakPrediction> predictions = new ArrayList<>();

        if (snapshotHistory.size() < minSnapshotsForPrediction) {
            logger.debug("Not enough snapshots for leak prediction ({}/{})",
                    snapshotHistory.size(), minSnapshotsForPrediction);
            lastPredictionResult = new LeakPredictionResult(predictions, snapshotHistory.size());
            return lastPredictionResult;
        }

        for (Map.Entry<String, List<Long>> entry : classInstanceHistory.entrySet()) {
            String className = entry.getKey();
            List<Long> instances = entry.getValue();

            if (instances.size() < minSnapshotsForPrediction) {
                continue;
            }

            Integer consecutiveCount = consecutiveGrowthCounts.get(className);
            if (consecutiveCount == null || consecutiveCount < consecutiveGrowthThreshold) {
                continue;
            }

            Double growthRate = classGrowthRates.get(className);
            if (growthRate == null) {
                continue;
            }

            LeakPrediction prediction = analyzeClassTrend(className);
            if (prediction != null) {
                predictions.add(prediction);
            }
        }

        for (Map.Entry<String, Double> entry : classGrowthRates.entrySet()) {
            String className = entry.getKey();
            double sizeRate = entry.getValue();

            if (sizeRate > sizeGrowthRateThreshold) {
                boolean alreadyPredicted = false;
                for (LeakPrediction p : predictions) {
                    if (p.getClassName().equals(className)) {
                        alreadyPredicted = true;
                        break;
                    }
                }

                if (!alreadyPredicted) {
                    LeakPrediction prediction = createPredictionFromGrowthRate(className, sizeRate);
                    if (prediction != null) {
                        predictions.add(prediction);
                    }
                }
            }
        }

        Collections.sort(predictions, (a, b) -> {
            int severityCompare = b.getSeverity().ordinal() - a.getSeverity().ordinal();
            if (severityCompare != 0) return severityCompare;
            return Double.compare(b.getSizeGrowthRate(), a.getSizeGrowthRate());
        });

        if (predictions.size() > config.getLeakMaxPredictions()) {
            predictions = predictions.subList(0, config.getLeakMaxPredictions());
        }

        LeakPredictionResult result = new LeakPredictionResult(predictions, snapshotHistory.size());
        lastPredictionResult = result;

        if (!predictions.isEmpty()) {
            logger.warn("Leak trend prediction detected {} suspected leak classes", predictions.size());
            for (LeakPrediction p : predictions) {
                logger.warn("  - {}: severity={}, confidence={}, growthRate={}, tteOom={}m",
                        p.getClassName(), p.getSeverity(), p.getConfidence(),
                        String.format("%.1f%%/min", p.getSizeGrowthRate()),
                        p.getEstimatedTimeToOomMinutes());
            }
        }

        return result;
    }

    private LeakPrediction analyzeClassTrend(String className) {
        List<Long> instances = classInstanceHistory.get(className);
        List<Long> sizes = classSizeHistory.get(className);
        List<Long> timestamps = classTimestampHistory.get(className);

        if (instances == null || sizes == null || timestamps == null) {
            return null;
        }

        if (instances.size() < minSnapshotsForPrediction) {
            return null;
        }

        double[] instanceTrend = linearRegression(timestamps, instances);
        double[] sizeTrend = linearRegression(timestamps, sizes);

        double instanceR2 = instanceTrend[2];
        double sizeR2 = sizeTrend[2];

        double instanceSlope = instanceTrend[0];
        double sizeSlope = sizeTrend[1];

        if (instanceSlope <= 0 && sizeSlope <= 0) {
            return null;
        }

        if (instanceR2 < trendR2Threshold && sizeR2 < trendR2Threshold) {
            return null;
        }

        LeakPrediction prediction = new LeakPrediction();
        prediction.setClassName(className);

        long lastSize = sizes.get(sizes.size() - 1);
        long lastCount = instances.get(instances.size() - 1);
        prediction.setCurrentInstanceCount(lastCount);
        prediction.setCurrentTotalSize(lastSize);

        double sizeGrowthRate = 0;
        if (lastSize > 0 && sizeSlope > 0) {
            sizeGrowthRate = (sizeSlope / lastSize) * 60000 * 100;
        }
        double instanceGrowthRate = 0;
        if (lastCount > 0 && instanceSlope > 0) {
            instanceGrowthRate = (instanceSlope / lastCount) * 60000 * 100;
        }

        prediction.setSizeGrowthRate(sizeGrowthRate);
        prediction.setInstanceGrowthRate(instanceGrowthRate);

        prediction.setTrendSlope(sizeSlope);
        prediction.setTrendR2(Math.max(instanceR2, sizeR2));

        Integer consecutiveCount = consecutiveGrowthCounts.get(className);
        prediction.setConsecutiveGrowthCount(consecutiveCount != null ? consecutiveCount : 0);

        if (sizeSlope > 0) {
            long totalHeapMax = Runtime.getRuntime().maxMemory();
            long totalHeapUsed = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            long remainingBytes = totalHeapMax - totalHeapUsed;
            long timeToOomMs = (long) (remainingBytes / sizeSlope);
            prediction.setEstimatedTimeToOomMinutes(timeToOomMs / 60000);
        } else {
            prediction.setEstimatedTimeToOomMinutes(Long.MAX_VALUE);
        }

        determineSeverity(prediction);
        determineConfidence(prediction);
        buildEvidence(prediction, instanceTrend, sizeTrend);

        return prediction;
    }

    private LeakPrediction createPredictionFromGrowthRate(String className, double sizeGrowthRate) {
        List<Long> sizes = classSizeHistory.get(className);
        List<Long> instances = classInstanceHistory.get(className);

        if (sizes == null || sizes.isEmpty()) {
            return null;
        }

        LeakPrediction prediction = new LeakPrediction();
        prediction.setClassName(className);

        long lastSize = sizes.get(sizes.size() - 1);
        long lastCount = instances != null && !instances.isEmpty() ? instances.get(instances.size() - 1) : 0;
        prediction.setCurrentInstanceCount(lastCount);
        prediction.setCurrentTotalSize(lastSize);
        prediction.setSizeGrowthRate(sizeGrowthRate);
        prediction.setInstanceGrowthRate(0);

        Integer consecutiveCount = consecutiveGrowthCounts.get(className);
        prediction.setConsecutiveGrowthCount(consecutiveCount != null ? consecutiveCount : 0);

        if (sizeGrowthRate > 0 && lastSize > 0) {
            long totalHeapMax = Runtime.getRuntime().maxMemory();
            long totalHeapUsed = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory();
            long remainingBytes = totalHeapMax - totalHeapUsed;
            long bytesPerMinute = (long) (lastSize * sizeGrowthRate / 100.0);
            if (bytesPerMinute > 0) {
                prediction.setEstimatedTimeToOomMinutes(remainingBytes / bytesPerMinute);
            } else {
                prediction.setEstimatedTimeToOomMinutes(Long.MAX_VALUE);
            }
        } else {
            prediction.setEstimatedTimeToOomMinutes(Long.MAX_VALUE);
        }

        prediction.setTrendR2(0);
        prediction.setTrendSlope(0);

        determineSeverity(prediction);
        determineConfidence(prediction);

        prediction.addEvidence(String.format("Size growth rate %.1f%%/min exceeds threshold %.1f%%/min",
                sizeGrowthRate, sizeGrowthRateThreshold));

        return prediction;
    }

    private void determineSeverity(LeakPrediction prediction) {
        long tteOom = prediction.getEstimatedTimeToOomMinutes();
        double growthRate = prediction.getSizeGrowthRate();
        long currentSize = prediction.getCurrentTotalSize();

        if (tteOom < 30 || (growthRate > 50 && currentSize > 100 * 1024 * 1024)) {
            prediction.setSeverity(LeakPrediction.LeakSeverity.CRITICAL);
        } else if (tteOom < 120 || (growthRate > 20 && currentSize > 50 * 1024 * 1024)) {
            prediction.setSeverity(LeakPrediction.LeakSeverity.HIGH);
        } else if (tteOom < 360 || growthRate > instanceGrowthRateThreshold * 2) {
            prediction.setSeverity(LeakPrediction.LeakSeverity.MEDIUM);
        } else {
            prediction.setSeverity(LeakPrediction.LeakSeverity.LOW);
        }
    }

    private void determineConfidence(LeakPrediction prediction) {
        double r2 = prediction.getTrendR2();
        int consecutive = prediction.getConsecutiveGrowthCount();

        int confidenceScore = 0;

        if (r2 >= 0.9) confidenceScore += 3;
        else if (r2 >= 0.7) confidenceScore += 2;
        else if (r2 >= trendR2Threshold) confidenceScore += 1;

        if (consecutive >= 5) confidenceScore += 3;
        else if (consecutive >= 4) confidenceScore += 2;
        else if (consecutive >= consecutiveGrowthThreshold) confidenceScore += 1;

        long snapshotCount = snapshotHistory.size();
        if (snapshotCount >= 8) confidenceScore += 2;
        else if (snapshotCount >= 5) confidenceScore += 1;

        if (confidenceScore >= 7) {
            prediction.setConfidence(LeakPrediction.LeakConfidence.CONFIRMED);
        } else if (confidenceScore >= 5) {
            prediction.setConfidence(LeakPrediction.LeakConfidence.VERY_LIKELY);
        } else if (confidenceScore >= 3) {
            prediction.setConfidence(LeakPrediction.LeakConfidence.LIKELY);
        } else {
            prediction.setConfidence(LeakPrediction.LeakConfidence.TENTATIVE);
        }
    }

    private void buildEvidence(LeakPrediction prediction, double[] instanceTrend, double[] sizeTrend) {
        prediction.addEvidence(String.format("Consecutive growth: %d snapshots",
                prediction.getConsecutiveGrowthCount()));

        prediction.addEvidence(String.format("Linear trend R2=%.3f (instance=%.3f, size=%.3f)",
                prediction.getTrendR2(), instanceTrend[2], sizeTrend[2]));

        prediction.addEvidence(String.format("Current: %d instances, %d bytes",
                prediction.getCurrentInstanceCount(), prediction.getCurrentTotalSize()));

        if (prediction.getEstimatedTimeToOomMinutes() < Long.MAX_VALUE) {
            prediction.addEvidence(String.format("Estimated time to OOM: %d minutes",
                    prediction.getEstimatedTimeToOomMinutes()));
        }

        String className = prediction.getClassName();
        if (className.contains("Thread") || className.contains("Runnable")) {
            prediction.addEvidence("Thread-related class: possible thread leak pattern");
        } else if (className.contains("Cache") || className.contains("Map")) {
            prediction.addEvidence("Cache/Map class: possible cache eviction failure");
        } else if (className.contains("Connection") || className.contains("Stream")) {
            prediction.addEvidence("Connection/Stream class: possible resource leak");
        } else if (className.contains("Listener") || className.contains("Handler") || className.contains("Callback")) {
            prediction.addEvidence("Listener/Handler class: possible unregistered listener leak");
        }
    }

    private double calculateGrowthRate(long oldValue, long newValue, double intervalMinutes) {
        if (oldValue == 0) {
            return newValue > 0 ? Double.POSITIVE_INFINITY : 0;
        }
        return ((double) (newValue - oldValue) / oldValue) / intervalMinutes * 100;
    }

    private double[] linearRegression(List<Long> xValues, List<Long> yValues) {
        int n = Math.min(xValues.size(), yValues.size());
        if (n < 2) {
            return new double[]{0, 0, 0};
        }

        double sumX = 0, sumY = 0, sumXY = 0, sumX2 = 0;
        double x0 = xValues.get(0);

        for (int i = 0; i < n; i++) {
            double x = xValues.get(i) - x0;
            double y = yValues.get(i);
            sumX += x;
            sumY += y;
            sumXY += x * y;
            sumX2 += x * x;
        }

        double denominator = n * sumX2 - sumX * sumX;
        if (denominator == 0) {
            return new double[]{0, sumY / n, 0};
        }

        double slope = (n * sumXY - sumX * sumY) / denominator;
        double intercept = (sumY - slope * sumX) / n;

        double meanY = sumY / n;
        double ssTot = 0, ssRes = 0;
        for (int i = 0; i < n; i++) {
            double x = xValues.get(i) - x0;
            double y = yValues.get(i);
            double predicted = slope * x + intercept;
            ssTot += (y - meanY) * (y - meanY);
            ssRes += (y - predicted) * (y - predicted);
        }

        double r2 = ssTot > 0 ? 1 - ssRes / ssTot : 0;

        return new double[]{slope, intercept, r2};
    }

    private void updateClassHistory(String className, long instanceCount, long totalSize, long timestamp) {
        List<Long> instList = classInstanceHistory.computeIfAbsent(className, k -> new ArrayList<>());
        List<Long> sizeList = classSizeHistory.computeIfAbsent(className, k -> new ArrayList<>());
        List<Long> timeList = classTimestampHistory.computeIfAbsent(className, k -> new ArrayList<>());

        synchronized (instList) {
            instList.add(instanceCount);
            sizeList.add(totalSize);
            timeList.add(timestamp);
        }
    }

    private void trimClassHistories() {
        if (snapshotHistory.size() <= maxHistorySize) {
            return;
        }

        Iterator<Map.Entry<String, List<Long>>> it = classInstanceHistory.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, List<Long>> entry = it.next();
            List<Long> list = entry.getValue();
            synchronized (list) {
                while (list.size() > maxHistorySize) {
                    list.remove(0);
                }
                if (list.isEmpty()) {
                    it.remove();
                    classSizeHistory.remove(entry.getKey());
                    classTimestampHistory.remove(entry.getKey());
                }
            }
        }

        for (List<Long> list : classSizeHistory.values()) {
            synchronized (list) {
                while (list.size() > maxHistorySize) {
                    list.remove(0);
                }
            }
        }
        for (List<Long> list : classTimestampHistory.values()) {
            synchronized (list) {
                while (list.size() > maxHistorySize) {
                    list.remove(0);
                }
            }
        }
    }

    public LeakPredictionResult getLastPredictionResult() {
        return lastPredictionResult;
    }

    public int getSnapshotCount() {
        return snapshotHistory.size();
    }

    public Map<String, Double> getClassGrowthRates() {
        return Collections.unmodifiableMap(classGrowthRates);
    }

    private static class HistogramSnapshot {
        final long timestamp;
        final Map<String, ClassHistogramEntry> classMap;
        final long totalHeapUsed;
        final long totalHeapMax;

        HistogramSnapshot(long timestamp, List<ClassHistogramEntry> histogram,
                          long totalHeapUsed, long totalHeapMax) {
            this.timestamp = timestamp;
            this.totalHeapUsed = totalHeapUsed;
            this.totalHeapMax = totalHeapMax;
            this.classMap = new LinkedHashMap<>();
            for (ClassHistogramEntry entry : histogram) {
                classMap.put(entry.getClassName(), entry);
            }
        }
    }
}
