package com.diagnostic.agent.analysis;

import com.diagnostic.agent.jvmti.ClassHistogramEntry;
import com.diagnostic.agent.leak.LeakPrediction;

import java.util.Date;
import java.util.List;

public class HeapDiagnosticResult {
    private Date timestamp;
    private boolean success;
    private String errorMessage;
    private long totalHeapMemory;
    private long usedHeapMemory;
    private double heapUsagePercent;
    private String heapDumpFile;
    private List<ClassHistogramEntry> classHistogram;
    private List<RetainedSetResult> topRetainedSets;
    private long analysisDurationMs;
    private String analysisType;
    private String triggerReason;
    private List<LeakPrediction> leakPredictions;
    private List<String> gcTuningRecommendations;

    public Date getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(Date timestamp) {
        this.timestamp = timestamp;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public long getTotalHeapMemory() {
        return totalHeapMemory;
    }

    public void setTotalHeapMemory(long totalHeapMemory) {
        this.totalHeapMemory = totalHeapMemory;
    }

    public long getUsedHeapMemory() {
        return usedHeapMemory;
    }

    public void setUsedHeapMemory(long usedHeapMemory) {
        this.usedHeapMemory = usedHeapMemory;
    }

    public double getHeapUsagePercent() {
        return heapUsagePercent;
    }

    public void setHeapUsagePercent(double heapUsagePercent) {
        this.heapUsagePercent = heapUsagePercent;
    }

    public String getHeapDumpFile() {
        return heapDumpFile;
    }

    public void setHeapDumpFile(String heapDumpFile) {
        this.heapDumpFile = heapDumpFile;
    }

    public List<ClassHistogramEntry> getClassHistogram() {
        return classHistogram;
    }

    public void setClassHistogram(List<ClassHistogramEntry> classHistogram) {
        this.classHistogram = classHistogram;
    }

    public List<RetainedSetResult> getTopRetainedSets() {
        return topRetainedSets;
    }

    public void setTopRetainedSets(List<RetainedSetResult> topRetainedSets) {
        this.topRetainedSets = topRetainedSets;
    }

    public long getAnalysisDurationMs() {
        return analysisDurationMs;
    }

    public void setAnalysisDurationMs(long analysisDurationMs) {
        this.analysisDurationMs = analysisDurationMs;
    }

    public String getAnalysisType() {
        return analysisType;
    }

    public void setAnalysisType(String analysisType) {
        this.analysisType = analysisType;
    }

    public String getTriggerReason() {
        return triggerReason;
    }

    public void setTriggerReason(String triggerReason) {
        this.triggerReason = triggerReason;
    }

    public List<LeakPrediction> getLeakPredictions() {
        return leakPredictions;
    }

    public void setLeakPredictions(List<LeakPrediction> leakPredictions) {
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
        return "HeapDiagnosticResult{" +
                "timestamp=" + timestamp +
                ", success=" + success +
                ", analysisType='" + analysisType + '\'' +
                ", triggerReason='" + triggerReason + '\'' +
                ", totalHeapMemory=" + totalHeapMemory +
                ", usedHeapMemory=" + usedHeapMemory +
                ", heapUsagePercent=" + String.format("%.2f", heapUsagePercent) + "%" +
                ", retainedSetsCount=" + (topRetainedSets != null ? topRetainedSets.size() : 0) +
                ", leakPredictionsCount=" + (leakPredictions != null ? leakPredictions.size() : 0) +
                ", gcTuningRecsCount=" + (gcTuningRecommendations != null ? gcTuningRecommendations.size() : 0) +
                ", durationMs=" + analysisDurationMs +
                '}';
    }
}
