package com.diagnostic.agent.analysis;

public class RetainedSetResult {
    private String className;
    private long instanceCount;
    private long shallowSize;
    private long retainedSize;
    private double retainedToShallowRatio;

    public String getClassName() {
        return className;
    }

    public void setClassName(String className) {
        this.className = className;
    }

    public long getInstanceCount() {
        return instanceCount;
    }

    public void setInstanceCount(long instanceCount) {
        this.instanceCount = instanceCount;
    }

    public long getShallowSize() {
        return shallowSize;
    }

    public void setShallowSize(long shallowSize) {
        this.shallowSize = shallowSize;
    }

    public long getRetainedSize() {
        return retainedSize;
    }

    public void setRetainedSize(long retainedSize) {
        this.retainedSize = retainedSize;
    }

    public double getRetainedToShallowRatio() {
        return retainedToShallowRatio;
    }

    public void setRetainedToShallowRatio(double retainedToShallowRatio) {
        this.retainedToShallowRatio = retainedToShallowRatio;
    }

    @Override
    public String toString() {
        return String.format("%s: %d instances, shallow=%d bytes, retained=%d bytes (ratio=%.2f)",
                className, instanceCount, shallowSize, retainedSize, retainedToShallowRatio);
    }
}
