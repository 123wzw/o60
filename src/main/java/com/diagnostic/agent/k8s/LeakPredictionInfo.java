package com.diagnostic.agent.k8s;

import java.util.List;

public class LeakPredictionInfo {
    private String className;
    private String severity;
    private String confidence;
    private double sizeGrowthRatePercentPerMin;
    private double instanceGrowthRatePercentPerMin;
    private long currentInstanceCount;
    private long currentTotalSizeBytes;
    private long estimatedTimeToOomMinutes;
    private double trendR2;
    private int consecutiveGrowthCount;
    private List<String> evidence;
    private List<String> gcTuningRecommendations;

    public String getClassName() { return className; }
    public void setClassName(String className) { this.className = className; }

    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }

    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }

    public double getSizeGrowthRatePercentPerMin() { return sizeGrowthRatePercentPerMin; }
    public void setSizeGrowthRatePercentPerMin(double v) { this.sizeGrowthRatePercentPerMin = v; }

    public double getInstanceGrowthRatePercentPerMin() { return instanceGrowthRatePercentPerMin; }
    public void setInstanceGrowthRatePercentPerMin(double v) { this.instanceGrowthRatePercentPerMin = v; }

    public long getCurrentInstanceCount() { return currentInstanceCount; }
    public void setCurrentInstanceCount(long v) { this.currentInstanceCount = v; }

    public long getCurrentTotalSizeBytes() { return currentTotalSizeBytes; }
    public void setCurrentTotalSizeBytes(long v) { this.currentTotalSizeBytes = v; }

    public long getEstimatedTimeToOomMinutes() { return estimatedTimeToOomMinutes; }
    public void setEstimatedTimeToOomMinutes(long v) { this.estimatedTimeToOomMinutes = v; }

    public double getTrendR2() { return trendR2; }
    public void setTrendR2(double v) { this.trendR2 = v; }

    public int getConsecutiveGrowthCount() { return consecutiveGrowthCount; }
    public void setConsecutiveGrowthCount(int v) { this.consecutiveGrowthCount = v; }

    public List<String> getEvidence() { return evidence; }
    public void setEvidence(List<String> evidence) { this.evidence = evidence; }

    public List<String> getGcTuningRecommendations() { return gcTuningRecommendations; }
    public void setGcTuningRecommendations(List<String> v) { this.gcTuningRecommendations = v; }
}
