package com.diagnostic.agent.k8s;

public class HeapDiagnosticSpec {
    private String podName;
    private String containerName;
    private String namespace;
    private int checkIntervalSeconds = 300;

    public String getPodName() {
        return podName;
    }

    public void setPodName(String podName) {
        this.podName = podName;
    }

    public String getContainerName() {
        return containerName;
    }

    public void setContainerName(String containerName) {
        this.containerName = containerName;
    }

    public String getNamespace() {
        return namespace;
    }

    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public int getCheckIntervalSeconds() {
        return checkIntervalSeconds;
    }

    public void setCheckIntervalSeconds(int checkIntervalSeconds) {
        this.checkIntervalSeconds = checkIntervalSeconds;
    }

    @Override
    public String toString() {
        return "HeapDiagnosticSpec{" +
                "podName='" + podName + '\'' +
                ", containerName='" + containerName + '\'' +
                ", namespace='" + namespace + '\'' +
                ", checkIntervalSeconds=" + checkIntervalSeconds +
                '}';
    }
}
