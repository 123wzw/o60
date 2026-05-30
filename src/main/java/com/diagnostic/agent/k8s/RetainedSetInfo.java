package com.diagnostic.agent.k8s;

public class RetainedSetInfo {
    private String className;
    private long instanceCount;
    private long shallowSizeBytes;
    private long retainedSizeBytes;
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

    public long getShallowSizeBytes() {
        return shallowSizeBytes;
    }

    public void setShallowSizeBytes(long shallowSizeBytes) {
        this.shallowSizeBytes = shallowSizeBytes;
    }

    public long getRetainedSizeBytes() {
        return retainedSizeBytes;
    }

    public void setRetainedSizeBytes(long retainedSizeBytes) {
        this.retainedSizeBytes = retainedSizeBytes;
    }

    public double getRetainedToShallowRatio() {
        return retainedToShallowRatio;
    }

    public void setRetainedToShallowRatio(double retainedToShallowRatio) {
        this.retainedToShallowRatio = retainedToShallowRatio;
    }

    @Override
    public String toString() {
        return "RetainedSetInfo{" +
                "className='" + className + '\'' +
                ", instanceCount=" + instanceCount +
                ", retainedSizeBytes=" + retainedSizeBytes +
                '}';
    }
}
