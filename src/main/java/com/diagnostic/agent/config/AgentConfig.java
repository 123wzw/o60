package com.diagnostic.agent.config;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class AgentConfig {
    private String dumpDirectory = "/tmp/heap_dumps";
    private long dumpIntervalSeconds = TimeUnit.MINUTES.toSeconds(5);
    private boolean liveOnly = true;
    private boolean kubernetesEnabled = false;
    private String kubernetesNamespace;
    private String crdName = "heapdiagnostics.diagnostic.com";
    private boolean prometheusEnabled = true;
    private int prometheusPort = 9400;
    private int maxRetainedClasses = 10;
    private long minRetainedSizeThreshold = 10 * 1024 * 1024;
    private boolean retainHeapDumpFiles = false;
    private int maxDumpFiles = 5;
    private String podName;
    private String podNamespace;
    private String containerName;

    private boolean oomProtectionEnabled = true;
    private double memoryWarningThresholdPercent = 80.0;
    private double memoryCriticalThresholdPercent = 90.0;
    private double memoryEmergencyThresholdPercent = 95.0;
    private double gcOverheadWarningPercent = 10.0;
    private double gcOverheadCriticalPercent = 20.0;
    private double gcOverheadEmergencyPercent = 40.0;
    private long pressureCheckIntervalSeconds = 5;
    private boolean proactiveDumpOnCritical = true;
    private boolean registerOomErrorHandler = true;

    private boolean leakPredictionEnabled = true;
    private int leakMaxHistorySize = 20;
    private int leakMinSnapshotsForPrediction = 3;
    private double leakInstanceGrowthRateThreshold = 5.0;
    private double leakSizeGrowthRateThreshold = 10.0;
    private int leakConsecutiveGrowthThreshold = 3;
    private double leakTrendR2Threshold = 0.6;
    private int leakMaxPredictions = 10;
    private boolean leakGcTuningAdvice = true;

    public static AgentConfig parse(String agentArgs) {
        AgentConfig config = new AgentConfig();
        if (agentArgs == null || agentArgs.isEmpty()) {
            config.loadFromEnvironment();
            return config;
        }

        Map<String, String> args = parseArgs(agentArgs);

        if (args.containsKey("dumpDir")) {
            config.dumpDirectory = args.get("dumpDir");
        }
        if (args.containsKey("interval")) {
            config.dumpIntervalSeconds = Long.parseLong(args.get("interval"));
        }
        if (args.containsKey("liveOnly")) {
            config.liveOnly = Boolean.parseBoolean(args.get("liveOnly"));
        }
        if (args.containsKey("k8s.enabled")) {
            config.kubernetesEnabled = Boolean.parseBoolean(args.get("k8s.enabled"));
        }
        if (args.containsKey("k8s.namespace")) {
            config.kubernetesNamespace = args.get("k8s.namespace");
        }
        if (args.containsKey("crd.name")) {
            config.crdName = args.get("crd.name");
        }
        if (args.containsKey("prometheus.enabled")) {
            config.prometheusEnabled = Boolean.parseBoolean(args.get("prometheus.enabled"));
        }
        if (args.containsKey("prometheus.port")) {
            config.prometheusPort = Integer.parseInt(args.get("prometheus.port"));
        }
        if (args.containsKey("maxRetainedClasses")) {
            config.maxRetainedClasses = Integer.parseInt(args.get("maxRetainedClasses"));
        }
        if (args.containsKey("minRetainedSizeMB")) {
            config.minRetainedSizeThreshold = Long.parseLong(args.get("minRetainedSizeMB")) * 1024 * 1024;
        }
        if (args.containsKey("retainDumps")) {
            config.retainHeapDumpFiles = Boolean.parseBoolean(args.get("retainDumps"));
        }
        if (args.containsKey("maxDumpFiles")) {
            config.maxDumpFiles = Integer.parseInt(args.get("maxDumpFiles"));
        }
        if (args.containsKey("oomProtection.enabled")) {
            config.oomProtectionEnabled = Boolean.parseBoolean(args.get("oomProtection.enabled"));
        }
        if (args.containsKey("oomProtection.warningThreshold")) {
            config.memoryWarningThresholdPercent = Double.parseDouble(args.get("oomProtection.warningThreshold"));
        }
        if (args.containsKey("oomProtection.criticalThreshold")) {
            config.memoryCriticalThresholdPercent = Double.parseDouble(args.get("oomProtection.criticalThreshold"));
        }
        if (args.containsKey("oomProtection.emergencyThreshold")) {
            config.memoryEmergencyThresholdPercent = Double.parseDouble(args.get("oomProtection.emergencyThreshold"));
        }
        if (args.containsKey("oomProtection.gcOverheadWarning")) {
            config.gcOverheadWarningPercent = Double.parseDouble(args.get("oomProtection.gcOverheadWarning"));
        }
        if (args.containsKey("oomProtection.gcOverheadCritical")) {
            config.gcOverheadCriticalPercent = Double.parseDouble(args.get("oomProtection.gcOverheadCritical"));
        }
        if (args.containsKey("oomProtection.gcOverheadEmergency")) {
            config.gcOverheadEmergencyPercent = Double.parseDouble(args.get("oomProtection.gcOverheadEmergency"));
        }
        if (args.containsKey("oomProtection.checkInterval")) {
            config.pressureCheckIntervalSeconds = Long.parseLong(args.get("oomProtection.checkInterval"));
        }
        if (args.containsKey("oomProtection.proactiveDump")) {
            config.proactiveDumpOnCritical = Boolean.parseBoolean(args.get("oomProtection.proactiveDump"));
        }
        if (args.containsKey("oomProtection.registerHandler")) {
            config.registerOomErrorHandler = Boolean.parseBoolean(args.get("oomProtection.registerHandler"));
        }
        if (args.containsKey("leak.enabled")) {
            config.leakPredictionEnabled = Boolean.parseBoolean(args.get("leak.enabled"));
        }
        if (args.containsKey("leak.maxHistory")) {
            config.leakMaxHistorySize = Integer.parseInt(args.get("leak.maxHistory"));
        }
        if (args.containsKey("leak.minSnapshots")) {
            config.leakMinSnapshotsForPrediction = Integer.parseInt(args.get("leak.minSnapshots"));
        }
        if (args.containsKey("leak.instanceGrowthThreshold")) {
            config.leakInstanceGrowthRateThreshold = Double.parseDouble(args.get("leak.instanceGrowthThreshold"));
        }
        if (args.containsKey("leak.sizeGrowthThreshold")) {
            config.leakSizeGrowthRateThreshold = Double.parseDouble(args.get("leak.sizeGrowthThreshold"));
        }
        if (args.containsKey("leak.consecutiveGrowth")) {
            config.leakConsecutiveGrowthThreshold = Integer.parseInt(args.get("leak.consecutiveGrowth"));
        }
        if (args.containsKey("leak.trendR2")) {
            config.leakTrendR2Threshold = Double.parseDouble(args.get("leak.trendR2"));
        }
        if (args.containsKey("leak.maxPredictions")) {
            config.leakMaxPredictions = Integer.parseInt(args.get("leak.maxPredictions"));
        }
        if (args.containsKey("leak.gcTuning")) {
            config.leakGcTuningAdvice = Boolean.parseBoolean(args.get("leak.gcTuning"));
        }

        config.loadFromEnvironment();
        return config;
    }

    private static Map<String, String> parseArgs(String agentArgs) {
        Map<String, String> args = new HashMap<>();
        String[] parts = agentArgs.split(",");
        for (String part : parts) {
            String[] keyValue = part.split("=", 2);
            if (keyValue.length == 2) {
                args.put(keyValue[0].trim(), keyValue[1].trim());
            }
        }
        return args;
    }

    private void loadFromEnvironment() {
        if (System.getenv("HEAP_AGENT_DUMP_DIR") != null) {
            this.dumpDirectory = System.getenv("HEAP_AGENT_DUMP_DIR");
        }
        if (System.getenv("HEAP_AGENT_INTERVAL") != null) {
            this.dumpIntervalSeconds = Long.parseLong(System.getenv("HEAP_AGENT_INTERVAL"));
        }
        if (System.getenv("HEAP_AGENT_K8S_ENABLED") != null) {
            this.kubernetesEnabled = Boolean.parseBoolean(System.getenv("HEAP_AGENT_K8S_ENABLED"));
        }
        if (System.getenv("HEAP_AGENT_PROMETHEUS_ENABLED") != null) {
            this.prometheusEnabled = Boolean.parseBoolean(System.getenv("HEAP_AGENT_PROMETHEUS_ENABLED"));
        }
        if (System.getenv("HEAP_AGENT_PROMETHEUS_PORT") != null) {
            this.prometheusPort = Integer.parseInt(System.getenv("HEAP_AGENT_PROMETHEUS_PORT"));
        }
        if (System.getenv("HEAP_AGENT_OOM_PROTECTION") != null) {
            this.oomProtectionEnabled = Boolean.parseBoolean(System.getenv("HEAP_AGENT_OOM_PROTECTION"));
        }
        if (System.getenv("HEAP_AGENT_WARNING_THRESHOLD") != null) {
            this.memoryWarningThresholdPercent = Double.parseDouble(System.getenv("HEAP_AGENT_WARNING_THRESHOLD"));
        }
        if (System.getenv("HEAP_AGENT_CRITICAL_THRESHOLD") != null) {
            this.memoryCriticalThresholdPercent = Double.parseDouble(System.getenv("HEAP_AGENT_CRITICAL_THRESHOLD"));
        }
        if (System.getenv("HEAP_AGENT_EMERGENCY_THRESHOLD") != null) {
            this.memoryEmergencyThresholdPercent = Double.parseDouble(System.getenv("HEAP_AGENT_EMERGENCY_THRESHOLD"));
        }
        if (System.getenv("HEAP_AGENT_LEAK_PREDICTION") != null) {
            this.leakPredictionEnabled = Boolean.parseBoolean(System.getenv("HEAP_AGENT_LEAK_PREDICTION"));
        }
        if (System.getenv("HEAP_AGENT_LEAK_GROWTH_THRESHOLD") != null) {
            this.leakSizeGrowthRateThreshold = Double.parseDouble(System.getenv("HEAP_AGENT_LEAK_GROWTH_THRESHOLD"));
        }
        if (System.getenv("HEAP_AGENT_LEAK_CONSECUTIVE") != null) {
            this.leakConsecutiveGrowthThreshold = Integer.parseInt(System.getenv("HEAP_AGENT_LEAK_CONSECUTIVE"));
        }

        this.podName = System.getenv("POD_NAME");
        this.podNamespace = System.getenv("POD_NAMESPACE");
        this.containerName = System.getenv("CONTAINER_NAME");

        if (this.kubernetesNamespace == null && this.podNamespace != null) {
            this.kubernetesNamespace = this.podNamespace;
        }
    }

    public String getDumpDirectory() { return dumpDirectory; }
    public long getDumpIntervalSeconds() { return dumpIntervalSeconds; }
    public boolean isLiveOnly() { return liveOnly; }
    public boolean isKubernetesEnabled() { return kubernetesEnabled; }
    public String getKubernetesNamespace() { return kubernetesNamespace; }
    public String getCrdName() { return crdName; }
    public boolean isPrometheusEnabled() { return prometheusEnabled; }
    public int getPrometheusPort() { return prometheusPort; }
    public int getMaxRetainedClasses() { return maxRetainedClasses; }
    public long getMinRetainedSizeThreshold() { return minRetainedSizeThreshold; }
    public boolean isRetainHeapDumpFiles() { return retainHeapDumpFiles; }
    public int getMaxDumpFiles() { return maxDumpFiles; }
    public String getPodName() { return podName; }
    public String getPodNamespace() { return podNamespace; }
    public String getContainerName() { return containerName; }
    public boolean isOomProtectionEnabled() { return oomProtectionEnabled; }
    public double getMemoryWarningThresholdPercent() { return memoryWarningThresholdPercent; }
    public double getMemoryCriticalThresholdPercent() { return memoryCriticalThresholdPercent; }
    public double getMemoryEmergencyThresholdPercent() { return memoryEmergencyThresholdPercent; }
    public double getGcOverheadWarningPercent() { return gcOverheadWarningPercent; }
    public double getGcOverheadCriticalPercent() { return gcOverheadCriticalPercent; }
    public double getGcOverheadEmergencyPercent() { return gcOverheadEmergencyPercent; }
    public long getPressureCheckIntervalSeconds() { return pressureCheckIntervalSeconds; }
    public boolean isProactiveDumpOnCritical() { return proactiveDumpOnCritical; }
    public boolean isRegisterOomErrorHandler() { return registerOomErrorHandler; }
    public boolean isLeakPredictionEnabled() { return leakPredictionEnabled; }
    public int getLeakMaxHistorySize() { return leakMaxHistorySize; }
    public int getLeakMinSnapshotsForPrediction() { return leakMinSnapshotsForPrediction; }
    public double getLeakInstanceGrowthRateThreshold() { return leakInstanceGrowthRateThreshold; }
    public double getLeakSizeGrowthRateThreshold() { return leakSizeGrowthRateThreshold; }
    public int getLeakConsecutiveGrowthThreshold() { return leakConsecutiveGrowthThreshold; }
    public double getLeakTrendR2Threshold() { return leakTrendR2Threshold; }
    public int getLeakMaxPredictions() { return leakMaxPredictions; }
    public boolean isLeakGcTuningAdvice() { return leakGcTuningAdvice; }

    @Override
    public String toString() {
        return "AgentConfig{" +
                "dumpDirectory='" + dumpDirectory + '\'' +
                ", dumpIntervalSeconds=" + dumpIntervalSeconds +
                ", liveOnly=" + liveOnly +
                ", kubernetesEnabled=" + kubernetesEnabled +
                ", kubernetesNamespace='" + kubernetesNamespace + '\'' +
                ", prometheusEnabled=" + prometheusEnabled +
                ", prometheusPort=" + prometheusPort +
                ", maxRetainedClasses=" + maxRetainedClasses +
                ", oomProtectionEnabled=" + oomProtectionEnabled +
                ", memoryWarningThreshold=" + memoryWarningThresholdPercent + "%" +
                ", memoryCriticalThreshold=" + memoryCriticalThresholdPercent + "%" +
                ", memoryEmergencyThreshold=" + memoryEmergencyThresholdPercent + "%" +
                ", leakPredictionEnabled=" + leakPredictionEnabled +
                ", leakGrowthThreshold=" + leakSizeGrowthRateThreshold + "%/min" +
                ", podName='" + podName + '\'' +
                '}';
    }
}
