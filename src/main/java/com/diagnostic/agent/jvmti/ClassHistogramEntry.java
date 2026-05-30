package com.diagnostic.agent.jvmti;

public class ClassHistogramEntry {
    private final String className;
    private final long instanceCount;
    private final long totalSize;
    private long retainedSize;

    public ClassHistogramEntry(String className, long instanceCount, long totalSize) {
        this.className = className;
        this.instanceCount = instanceCount;
        this.totalSize = totalSize;
        this.retainedSize = 0;
    }

    public String getClassName() {
        return className;
    }

    public long getInstanceCount() {
        return instanceCount;
    }

    public long getTotalSize() {
        return totalSize;
    }

    public long getRetainedSize() {
        return retainedSize;
    }

    public void setRetainedSize(long retainedSize) {
        this.retainedSize = retainedSize;
    }

    @Override
    public String toString() {
        return String.format("%s: count=%d, shallow=%d bytes, retained=%d bytes",
                className, instanceCount, totalSize, retainedSize);
    }
}
