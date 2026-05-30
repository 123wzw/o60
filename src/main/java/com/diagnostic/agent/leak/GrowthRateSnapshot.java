package com.diagnostic.agent.leak;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public class GrowthRateSnapshot {
    private final long timestamp;
    private final Map<String, ClassGrowthRecord> classGrowthRecords;
    private final long totalHeapUsed;
    private final long totalHeapMax;

    public GrowthRateSnapshot(long timestamp, long totalHeapUsed, long totalHeapMax) {
        this.timestamp = timestamp;
        this.totalHeapUsed = totalHeapUsed;
        this.totalHeapMax = totalHeapMax;
        this.classGrowthRecords = new LinkedHashMap<>();
    }

    public void addClassRecord(String className, long instanceCount, long totalSize,
                                double instanceGrowthRate, double sizeGrowthRate,
                                long previousInstanceCount, long previousTotalSize) {
        classGrowthRecords.put(className, new ClassGrowthRecord(
                className, instanceCount, totalSize,
                instanceGrowthRate, sizeGrowthRate,
                previousInstanceCount, previousTotalSize
        ));
    }

    public long getTimestamp() {
        return timestamp;
    }

    public Map<String, ClassGrowthRecord> getClassGrowthRecords() {
        return Collections.unmodifiableMap(classGrowthRecords);
    }

    public long getTotalHeapUsed() {
        return totalHeapUsed;
    }

    public long getTotalHeapMax() {
        return totalHeapMax;
    }

    public static class ClassGrowthRecord {
        private final String className;
        private final long instanceCount;
        private final long totalSize;
        private final double instanceGrowthRate;
        private final double sizeGrowthRate;
        private final long previousInstanceCount;
        private final long previousTotalSize;

        public ClassGrowthRecord(String className, long instanceCount, long totalSize,
                                  double instanceGrowthRate, double sizeGrowthRate,
                                  long previousInstanceCount, long previousTotalSize) {
            this.className = className;
            this.instanceCount = instanceCount;
            this.totalSize = totalSize;
            this.instanceGrowthRate = instanceGrowthRate;
            this.sizeGrowthRate = sizeGrowthRate;
            this.previousInstanceCount = previousInstanceCount;
            this.previousTotalSize = previousTotalSize;
        }

        public String getClassName() { return className; }
        public long getInstanceCount() { return instanceCount; }
        public long getTotalSize() { return totalSize; }
        public double getInstanceGrowthRate() { return instanceGrowthRate; }
        public double getSizeGrowthRate() { return sizeGrowthRate; }
        public long getPreviousInstanceCount() { return previousInstanceCount; }
        public long getPreviousTotalSize() { return previousTotalSize; }

        @Override
        public String toString() {
            return String.format("%s: count=%d (%.1f%%/min), size=%d (%.1f%%/min)",
                    className, instanceCount, instanceGrowthRate, totalSize, sizeGrowthRate);
        }
    }
}
