package com.diagnostic.agent.leak;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class LeakPrediction {
    public enum LeakSeverity {
        LOW("LOW"),
        MEDIUM("MEDIUM"),
        HIGH("HIGH"),
        CRITICAL("CRITICAL");

        private final String value;

        LeakSeverity(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public enum LeakConfidence {
        TENTATIVE("TENTATIVE"),
        LIKELY("LIKELY"),
        VERY_LIKELY("VERY_LIKELY"),
        CONFIRMED("CONFIRMED");

        private final String value;

        LeakConfidence(String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    private String className;
    private LeakSeverity severity;
    private LeakConfidence confidence;
    private double instanceGrowthRate;
    private double sizeGrowthRate;
    private long currentInstanceCount;
    private long currentTotalSize;
    private long estimatedTimeToOomMinutes;
    private double trendSlope;
    private double trendR2;
    private int consecutiveGrowthCount;
    private List<String> evidence;
    private List<String> gcTuningRecommendations;

    public LeakPrediction() {
        this.evidence = new ArrayList<>();
        this.gcTuningRecommendations = new ArrayList<>();
    }

    public void addEvidence(String ev) {
        evidence.add(ev);
    }

    public void addGcTuningRecommendation(String rec) {
        gcTuningRecommendations.add(rec);
    }

    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }

    public LeakSeverity getSeverity() { return severity; }
    public void setSeverity(LeakSeverity severity) { this.severity = severity; }

    public LeakConfidence getConfidence() { return confidence; }
    public void setConfidence(LeakConfidence confidence) { this.confidence = confidence; }

    public double getInstanceGrowthRate() { return instanceGrowthRate; }
    public void setInstanceGrowthRate(double instanceGrowthRate) { this.instanceGrowthRate = instanceGrowthRate; }

    public double getSizeGrowthRate() { return sizeGrowthRate; }
    public void setSizeGrowthRate(double sizeGrowthRate) { this.sizeGrowthRate = sizeGrowthRate; }

    public long getCurrentInstanceCount() { return currentInstanceCount; }
    public void setCurrentInstanceCount(long currentInstanceCount) { this.currentInstanceCount = currentInstanceCount; }

    public long getCurrentTotalSize() { return currentTotalSize; }
    public void setCurrentTotalSize(long currentTotalSize) { this.currentTotalSize = currentTotalSize; }

    public long getEstimatedTimeToOomMinutes() { return estimatedTimeToOomMinutes; }
    public void setEstimatedTimeToOomMinutes(long estimatedTimeToOomMinutes) { this.estimatedTimeToOomMinutes = estimatedTimeToOomMinutes; }

    public double getTrendSlope() { return trendSlope; }
    public void setTrendSlope(double trendSlope) { this.trendSlope = trendSlope; }

    public double getTrendR2() { return trendR2; }
    public void setTrendR2(double trendR2) { this.trendR2 = trendR2; }

    public int getConsecutiveGrowthCount() { return consecutiveGrowthCount; }
    public void setConsecutiveGrowthCount(int consecutiveGrowthCount) { this.consecutiveGrowthCount = consecutiveGrowthCount; }

    public List<String> getEvidence() { return Collections.unmodifiableList(evidence); }

    public List<String> getGcTuningRecommendations() { return Collections.unmodifiableList(gcTuningRecommendations); }

    @Override
    public String toString() {
        return String.format("LeakPrediction{class=%s, severity=%s, confidence=%s, " +
                        "instanceGrowth=%.1f%%/min, sizeGrowth=%.1f%%/min, tteOom=%dm, " +
                        "trendSlope=%.2f, R2=%.3f, consecutiveGrowth=%d}",
                className, severity, confidence,
                instanceGrowthRate, sizeGrowthRate, estimatedTimeToOomMinutes,
                trendSlope, trendR2, consecutiveGrowthCount);
    }
}
