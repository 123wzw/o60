package com.diagnostic.agent.scheduler;

import com.diagnostic.agent.analysis.HeapAnalyzer;
import com.diagnostic.agent.analysis.HeapDiagnosticResult;
import com.diagnostic.agent.config.AgentConfig;
import com.diagnostic.agent.k8s.KubernetesClient;
import com.diagnostic.agent.leak.LeakPrediction;
import com.diagnostic.agent.leak.LeakPredictionResult;
import com.diagnostic.agent.monitor.PrometheusExporter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class DiagnosticScheduler {
    private static final Logger logger = LoggerFactory.getLogger(DiagnosticScheduler.class);

    private final AgentConfig config;
    private final HeapAnalyzer heapAnalyzer;
    private final KubernetesClient k8sClient;
    private final PrometheusExporter prometheusExporter;

    private final ScheduledExecutorService scheduler;
    private ScheduledFuture<?> scheduledTask;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public DiagnosticScheduler(AgentConfig config, HeapAnalyzer heapAnalyzer,
                               KubernetesClient k8sClient, PrometheusExporter prometheusExporter) {
        this.config = config;
        this.heapAnalyzer = heapAnalyzer;
        this.k8sClient = k8sClient;
        this.prometheusExporter = prometheusExporter;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "heap-diagnostic-scheduler");
            t.setDaemon(true);
            return t;
        });
    }

    public void start() {
        if (running.compareAndSet(false, true)) {
            logger.info("Starting diagnostic scheduler with interval of {} seconds", config.getDumpIntervalSeconds());

            long initialDelay = Math.min(30, config.getDumpIntervalSeconds() / 2);
            scheduledTask = scheduler.scheduleAtFixedRate(
                    this::runDiagnosticTask,
                    initialDelay,
                    config.getDumpIntervalSeconds(),
                    TimeUnit.SECONDS
            );

            logger.info("Diagnostic scheduler started successfully");
        } else {
            logger.warn("Scheduler already running");
        }
    }

    public void stop() {
        if (running.compareAndSet(true, false)) {
            logger.info("Stopping diagnostic scheduler...");

            if (scheduledTask != null) {
                scheduledTask.cancel(false);
            }

            scheduler.shutdown();
            try {
                if (!scheduler.awaitTermination(10, TimeUnit.SECONDS)) {
                    scheduler.shutdownNow();
                }
            } catch (InterruptedException e) {
                scheduler.shutdownNow();
                Thread.currentThread().interrupt();
            }

            logger.info("Diagnostic scheduler stopped");
        }
    }

    private void runDiagnosticTask() {
        if (!running.get()) {
            return;
        }

        try {
            logger.debug("Running diagnostic task...");

            HeapDiagnosticResult result = heapAnalyzer.performFullAnalysis();

            if (result.isSuccess()) {
                if (prometheusExporter != null) {
                    prometheusExporter.updateMetrics(result);
                }

                if (result.getLeakPredictions() != null && !result.getLeakPredictions().isEmpty()) {
                    LeakPredictionResult leakResult = heapAnalyzer.getLatestLeakPrediction();
                    if (leakResult != null && prometheusExporter != null) {
                        prometheusExporter.updateLeakPredictions(leakResult);
                    }

                    for (LeakPrediction prediction : result.getLeakPredictions()) {
                        logger.warn("LEAK PREDICTION: {} [severity={}, confidence={}] growth={}/min, tteOom={}m",
                                prediction.getClassName(), prediction.getSeverity(), prediction.getConfidence(),
                                String.format("%.1f%%", prediction.getSizeGrowthRate()),
                                prediction.getEstimatedTimeToOomMinutes());

                        if (!prediction.getGcTuningRecommendations().isEmpty()) {
                            logger.info("GC tuning recommendations for {}:", prediction.getClassName());
                            for (String rec : prediction.getGcTuningRecommendations()) {
                                logger.info("  -> {}", rec);
                            }
                        }
                    }
                }

                if (k8sClient != null && config.isKubernetesEnabled()) {
                    k8sClient.updateDiagnosticCRD(result);
                }
            } else {
                logger.warn("Diagnostic task failed: {}", result.getErrorMessage());
            }

        } catch (Throwable t) {
            logger.error("Unexpected error in diagnostic task", t);
        }
    }

    public HeapDiagnosticResult runImmediateAnalysis() {
        logger.info("Running immediate heap analysis...");
        return heapAnalyzer.performFullAnalysis();
    }

    public boolean isRunning() {
        return running.get();
    }
}
