package com.diagnostic.agent.monitor;

import com.diagnostic.agent.analysis.HeapDiagnosticResult;
import com.diagnostic.agent.analysis.RetainedSetResult;
import com.diagnostic.agent.config.AgentConfig;
import com.diagnostic.agent.leak.LeakPrediction;
import com.diagnostic.agent.leak.LeakPredictionResult;
import com.diagnostic.agent.oom.MemoryPressureMonitor;
import io.prometheus.client.CollectorRegistry;
import io.prometheus.client.Gauge;
import io.prometheus.client.exporter.HTTPServer;
import io.prometheus.client.hotspot.DefaultExports;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.InetSocketAddress;

public class PrometheusExporter {
    private static final Logger logger = LoggerFactory.getLogger(PrometheusExporter.class);

    private final AgentConfig config;
    private final CollectorRegistry registry;
    private HTTPServer httpServer;
    private boolean started = false;

    private final Gauge totalHeapMemoryGauge;
    private final Gauge usedHeapMemoryGauge;
    private final Gauge heapUsagePercentGauge;
    private final Gauge analysisDurationGauge;
    private final Gauge retainedSizeGauge;
    private final Gauge instanceCountGauge;
    private final Gauge analysisSuccessGauge;
    private final Gauge memoryPressureLevelGauge;
    private final Gauge oldGenUsagePercentGauge;
    private final Gauge gcOverheadPercentGauge;
    private final Gauge emergencyDumpTriggeredGauge;
    private final Gauge leakPredictionCountGauge;
    private final Gauge leakClassGrowthRateGauge;
    private final Gauge leakTimeToOomGauge;
    private final Gauge leakSeverityGauge;

    public PrometheusExporter(AgentConfig config) {
        this.config = config;
        this.registry = new CollectorRegistry();

        totalHeapMemoryGauge = Gauge.build()
                .name("heap_diagnostic_total_heap_bytes")
                .help("Total heap memory in bytes")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        usedHeapMemoryGauge = Gauge.build()
                .name("heap_diagnostic_used_heap_bytes")
                .help("Used heap memory in bytes")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        heapUsagePercentGauge = Gauge.build()
                .name("heap_diagnostic_heap_usage_percent")
                .help("Heap usage percentage")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        analysisDurationGauge = Gauge.build()
                .name("heap_diagnostic_analysis_duration_ms")
                .help("Analysis duration in milliseconds")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        retainedSizeGauge = Gauge.build()
                .name("heap_diagnostic_class_retained_bytes")
                .help("Retained heap size by class")
                .labelNames("pod", "namespace", "container", "class_name")
                .register(registry);

        instanceCountGauge = Gauge.build()
                .name("heap_diagnostic_class_instance_count")
                .help("Instance count by class")
                .labelNames("pod", "namespace", "container", "class_name")
                .register(registry);

        analysisSuccessGauge = Gauge.build()
                .name("heap_diagnostic_analysis_success")
                .help("Whether the last analysis succeeded (1) or failed (0)")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        memoryPressureLevelGauge = Gauge.build()
                .name("heap_diagnostic_memory_pressure_level")
                .help("Current memory pressure level (0=NORMAL, 1=WARNING, 2=CRITICAL, 3=EMERGENCY)")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        oldGenUsagePercentGauge = Gauge.build()
                .name("heap_diagnostic_old_gen_usage_percent")
                .help("Old generation heap usage percentage")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        gcOverheadPercentGauge = Gauge.build()
                .name("heap_diagnostic_gc_overhead_percent")
                .help("GC overhead percentage (time spent in GC vs total time)")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        emergencyDumpTriggeredGauge = Gauge.build()
                .name("heap_diagnostic_emergency_dump_triggered")
                .help("Number of emergency dumps triggered")
                .labelNames("pod", "namespace", "container", "reason")
                .register(registry);

        leakPredictionCountGauge = Gauge.build()
                .name("heap_diagnostic_leak_prediction_count")
                .help("Number of suspected leak classes detected")
                .labelNames("pod", "namespace", "container")
                .register(registry);

        leakClassGrowthRateGauge = Gauge.build()
                .name("heap_diagnostic_leak_class_growth_rate_percent_per_min")
                .help("Size growth rate (percent per minute) for suspected leak classes")
                .labelNames("pod", "namespace", "container", "class_name")
                .register(registry);

        leakTimeToOomGauge = Gauge.build()
                .name("heap_diagnostic_leak_time_to_oom_minutes")
                .help("Estimated minutes to OOM for suspected leak classes")
                .labelNames("pod", "namespace", "container", "class_name")
                .register(registry);

        leakSeverityGauge = Gauge.build()
                .name("heap_diagnostic_leak_severity")
                .help("Leak severity level (1=LOW, 2=MEDIUM, 3=HIGH, 4=CRITICAL)")
                .labelNames("pod", "namespace", "container", "class_name")
                .register(registry);

        DefaultExports.register(registry);
    }

    public synchronized void start() throws IOException {
        if (started) {
            logger.warn("Prometheus exporter already started");
            return;
        }

        logger.info("Starting Prometheus exporter on port {}", config.getPrometheusPort());
        httpServer = new HTTPServer(
                new InetSocketAddress(config.getPrometheusPort()),
                registry,
                true
        );
        started = true;
        logger.info("Prometheus exporter started successfully on http://0.0.0.0:{}", config.getPrometheusPort());
    }

    public synchronized void stop() {
        if (!started) {
            return;
        }

        logger.info("Stopping Prometheus exporter...");
        if (httpServer != null) {
            httpServer.close();
            httpServer = null;
        }
        started = false;
        logger.info("Prometheus exporter stopped");
    }

    public void updateMetrics(HeapDiagnosticResult result) {
        if (!started) {
            return;
        }

        String pod = config.getPodName() != null ? config.getPodName() : "unknown";
        String namespace = config.getPodNamespace() != null ? config.getPodNamespace() : "unknown";
        String container = config.getContainerName() != null ? config.getContainerName() : "unknown";

        try {
            totalHeapMemoryGauge.labels(pod, namespace, container).set(result.getTotalHeapMemory());
            usedHeapMemoryGauge.labels(pod, namespace, container).set(result.getUsedHeapMemory());
            heapUsagePercentGauge.labels(pod, namespace, container).set(result.getHeapUsagePercent());
            analysisDurationGauge.labels(pod, namespace, container).set(result.getAnalysisDurationMs());
            analysisSuccessGauge.labels(pod, namespace, container).set(result.isSuccess() ? 1 : 0);

            if (result.getTopRetainedSets() != null) {
                for (RetainedSetResult rs : result.getTopRetainedSets()) {
                    String className = rs.getClassName();
                    retainedSizeGauge.labels(pod, namespace, container, className).set(rs.getRetainedSize());
                    instanceCountGauge.labels(pod, namespace, container, className).set(rs.getInstanceCount());
                }
            }

            logger.debug("Prometheus metrics updated successfully");

        } catch (Exception e) {
            logger.error("Failed to update Prometheus metrics", e);
        }
    }

    public boolean isStarted() {
        return started;
    }

    public int getPort() {
        return config.getPrometheusPort();
    }

    public void updateMemoryPressure(MemoryPressureMonitor.PressureState state) {
        if (!started || state == null) {
            return;
        }

        String pod = config.getPodName() != null ? config.getPodName() : "unknown";
        String namespace = config.getPodNamespace() != null ? config.getPodNamespace() : "unknown";
        String container = config.getContainerName() != null ? config.getContainerName() : "unknown";

        try {
            memoryPressureLevelGauge.labels(pod, namespace, container).set(state.getLevel().getLevel());

            if (state.getOldGenMaxBytes() > 0) {
                oldGenUsagePercentGauge.labels(pod, namespace, container)
                        .set((double) state.getOldGenUsedBytes() / state.getOldGenMaxBytes() * 100);
            }

            gcOverheadPercentGauge.labels(pod, namespace, container).set(state.getGcOverheadPercent());

        } catch (Exception e) {
            logger.debug("Failed to update memory pressure metrics", e);
        }
    }

    public void recordEmergencyDump(String dumpPath, boolean success) {
        if (!started) {
            return;
        }

        String pod = config.getPodName() != null ? config.getPodName() : "unknown";
        String namespace = config.getPodNamespace() != null ? config.getPodNamespace() : "unknown";
        String container = config.getContainerName() != null ? config.getContainerName() : "unknown";
        String reason = dumpPath != null && dumpPath.contains("gc-thrashing") ? "gc-thrashing" : "oom";

        try {
            emergencyDumpTriggeredGauge.labels(pod, namespace, container, reason).inc();
        } catch (Exception e) {
            logger.debug("Failed to record emergency dump metric", e);
        }
    }

    public void updateLeakPredictions(LeakPredictionResult result) {
        if (!started || result == null) {
            return;
        }

        String pod = config.getPodName() != null ? config.getPodName() : "unknown";
        String namespace = config.getPodNamespace() != null ? config.getPodNamespace() : "unknown";
        String container = config.getContainerName() != null ? config.getContainerName() : "unknown";

        try {
            leakPredictionCountGauge.labels(pod, namespace, container).set(result.getLeakClassCount());

            for (LeakPrediction prediction : result.getPredictions()) {
                String className = prediction.getClassName();

                leakClassGrowthRateGauge.labels(pod, namespace, container, className)
                        .set(prediction.getSizeGrowthRate());

                long tteOom = prediction.getEstimatedTimeToOomMinutes();
                if (tteOom < Long.MAX_VALUE) {
                    leakTimeToOomGauge.labels(pod, namespace, container, className).set(tteOom);
                } else {
                    leakTimeToOomGauge.labels(pod, namespace, container, className).set(-1);
                }

                leakSeverityGauge.labels(pod, namespace, container, className)
                        .set(prediction.getSeverity().ordinal() + 1);
            }

        } catch (Exception e) {
            logger.debug("Failed to update leak prediction metrics", e);
        }
    }
}
