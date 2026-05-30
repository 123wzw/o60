package com.diagnostic.agent.k8s;

import java.util.List;

public class HeapDiagnosticStatus {
    private String lastUpdated;
    private boolean success;
    private long totalHeapBytes;
    private long usedHeapBytes;
    private double heapUsagePercent;
    private long analysisDurationMs;
    private String errorMessage;
    private List<RetainedSetInfo> topRetainedSets;
    private List<LeakPredictionInfo> leakPredictions;
    private List<String> gcTuningRecommendations;

    public String getLastUpdated() {
        return lastUpdated;
    }

    public void setLastUpdated(String lastUpdated) {
        this.lastUpdated = lastUpdated;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public long getTotalHeapBytes() {
        return totalHeapBytes;
    }

    public void setTotalHeapBytes(long totalHeapBytes) {
        this.totalHeapBytes = totalHeapBytes;
    }

    public long getUsedHeapBytes() {
        return usedHeapBytes;
    }

    public void setUsedHeapBytes(long usedHeapBytes) {
        this.usedHeapBytes = usedHeapBytes;
    }

    public double getHeapUsagePercent() {
        return heapUsagePercent;
    }

    public void setHeapUsagePercent(double heapUsagePercent) {
        this.heapUsagePercent = heapUsagePercent;
    }

    public long getAnalysisDurationMs() {
        return analysisDurationMs;
    }

    public void setAnalysisDurationMs(long analysisDurationMs) {
        this.analysisDurationMs = analysisDurationMs;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public List<RetainedSetInfo> getTopRetainedSets() {
        return topRetainedSets;
    }

    public void setTopRetainedSets(List<RetainedSetInfo> topRetainedSets) {
        this.topRetainedSets = topRetainedSets;
    }

    public List<LeakPredictionInfo> getLeakPredictions() {
        return leakPredictions;
    }

    public void setLeakPredictions(List<LeakPredictionInfo> leakPredictions) {
        this.leakPredictions = leakPredictions;
    }

    public List<String> getGcTuningRecommendations() {
        return gcTuningRecommendations;
    }

    public void setGcTuningRecommendations(List<String> gcTuningRecommendations) {
        this.gcTuningRecommendations = gcTuningRecommendations;
    }

    @Override
    public String toString() {
        return "HeapDiagnosticStatus{" +
                "lastUpdated='" + lastUpdated + '\'' +
                ", success=" + success +
                ", totalHeapBytes=" + totalHeapBytes +
                ", usedHeapBytes=" + usedHeapBytes +
                ", heapUsagePercent=" + heapUsagePercent +
                ", topRetainedSets=" + (topRetainedSets != null ? topRetainedSets.size() : 0) +
                ", leakPredictions=" + (leakPredictions != null ? leakPredictions.size() : 0) +
                '}';
    }
}
