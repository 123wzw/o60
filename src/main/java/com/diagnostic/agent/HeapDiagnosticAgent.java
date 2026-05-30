package com.diagnostic.agent;

import com.diagnostic.agent.analysis.HeapAnalyzer;
import com.diagnostic.agent.config.AgentConfig;
import com.diagnostic.agent.jvmti.HeapDumpNative;
import com.diagnostic.agent.k8s.KubernetesClient;
import com.diagnostic.agent.monitor.PrometheusExporter;
import com.diagnostic.agent.oom.EmergencyHeapDump;
import com.diagnostic.agent.oom.MemoryPressureMonitor;
import com.diagnostic.agent.oom.OOMErrorHandler;
import com.diagnostic.agent.scheduler.DiagnosticScheduler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.instrument.Instrumentation;
import java.util.concurrent.atomic.AtomicBoolean;

public class HeapDiagnosticAgent {
    private static final Logger logger = LoggerFactory.getLogger(HeapDiagnosticAgent.class);
    private static final AtomicBoolean initialized = new AtomicBoolean(false);
    private static DiagnosticScheduler scheduler;
    private static KubernetesClient k8sClient;
    private static PrometheusExporter prometheusExporter;
    private static HeapAnalyzer heapAnalyzer;
    private static MemoryPressureMonitor pressureMonitor;

    public static void premain(String agentArgs, Instrumentation inst) {
        logger.info("Heap Diagnostic Agent starting via premain...");
        initialize(agentArgs, inst);
    }

    public static void agentmain(String agentArgs, Instrumentation inst) {
        logger.info("Heap Diagnostic Agent starting via agentmain (dynamic attach)...");
        initialize(agentArgs, inst);
    }

    private static synchronized void initialize(String agentArgs, Instrumentation inst) {
        if (initialized.get()) {
            logger.warn("Agent already initialized, skipping...");
            return;
        }

        try {
            AgentConfig config = AgentConfig.parse(agentArgs);
            logger.info("Agent configuration loaded: {}", config);

            if (config.isOomProtectionEnabled()) {
                EmergencyHeapDump.preallocate(config);
                logger.info("OOM protection: Emergency heap dump resources pre-allocated");
            }

            HeapDumpNative.initialize(config.getDumpDirectory());
            logger.info("JVM TI native library initialized");

            if (HeapDumpNative.isNativeLoaded()) {
                try {
                    HeapDumpNative.registerGcCallbackClass(HeapDumpNative.class);
                    logger.info("GC callback class registered with JVMTI");
                } catch (UnsatisfiedLinkError e) {
                    logger.debug("GC callback registration not available in fallback mode");
                }
            }

            heapAnalyzer = new HeapAnalyzer(config);
            logger.info("Heap analyzer initialized");

            if (config.isOomProtectionEnabled()) {
                EmergencyHeapDump.registerCallback((dumpPath, success, message) -> {
                    logger.warn("Emergency dump callback: path={}, success={}, msg={}", dumpPath, success, message);
                    if (prometheusExporter != null) {
                        try {
                            prometheusExporter.recordEmergencyDump(dumpPath, success);
                        } catch (Throwable ignored) {
                        }
                    }
                });
                logger.info("OOM protection: Emergency dump callback registered");
            }

            if (config.isKubernetesEnabled()) {
                k8sClient = new KubernetesClient(config);
                k8sClient.connect();
                logger.info("Kubernetes client connected");
            }

            if (config.isPrometheusEnabled()) {
                prometheusExporter = new PrometheusExporter(config);
                prometheusExporter.start();
                logger.info("Prometheus exporter started on port {}", config.getPrometheusPort());
            }

            if (config.isOomProtectionEnabled()) {
                pressureMonitor = new MemoryPressureMonitor(config);
                pressureMonitor.setHeapAnalyzer(heapAnalyzer);

                pressureMonitor.addCallback(new MemoryPressureMonitor.PressureCallback() {
                    @Override
                    public void onPressureChanged(MemoryPressureMonitor.PressureState previous,
                                                  MemoryPressureMonitor.PressureState current) {
                        if (prometheusExporter != null) {
                            prometheusExporter.updateMemoryPressure(current);
                        }
                    }

                    @Override
                    public void onThresholdBreached(MemoryPressureMonitor.PressureLevel level,
                                                    MemoryPressureMonitor.PressureState state) {
                        logger.warn("Memory pressure threshold breached: {} (heap: {})",
                                level, String.format("%.1f%%", state.getHeapUsagePercent()));
                    }
                });

                pressureMonitor.start();
                logger.info("OOM protection: Memory pressure monitor started");

                if (config.isRegisterOomErrorHandler()) {
                    OOMErrorHandler.install(config);
                    logger.info("OOM protection: OOM error handler installed");

                    String oomFlag = OOMErrorHandler.buildOnOutOfMemoryErrorFlag(config);
                    logger.info("OOM protection: Recommended JVM flag: {}", oomFlag);
                }
            }

            scheduler = new DiagnosticScheduler(config, heapAnalyzer, k8sClient, prometheusExporter);
            scheduler.start();
            logger.info("Diagnostic scheduler started with interval {} seconds", config.getDumpIntervalSeconds());

            initialized.set(true);
            logger.info("Heap Diagnostic Agent initialized successfully (OOM protection: {}, leak prediction: {})",
                    config.isOomProtectionEnabled(), config.isLeakPredictionEnabled());

            registerShutdownHook();

        } catch (Exception e) {
            logger.error("Failed to initialize Heap Diagnostic Agent", e);
            throw new RuntimeException("Agent initialization failed", e);
        }
    }

    private static void registerShutdownHook() {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger.info("Shutdown hook triggered, stopping agent...");
            shutdown();
        }, "heap-agent-shutdown-hook"));
    }

    public static synchronized void shutdown() {
        if (!initialized.get()) {
            return;
        }

        try {
            if (pressureMonitor != null) {
                pressureMonitor.stop();
                logger.info("Memory pressure monitor stopped");
            }

            if (scheduler != null) {
                scheduler.stop();
                logger.info("Diagnostic scheduler stopped");
            }

            if (prometheusExporter != null) {
                prometheusExporter.stop();
                logger.info("Prometheus exporter stopped");
            }

            if (k8sClient != null) {
                k8sClient.disconnect();
                logger.info("Kubernetes client disconnected");
            }

            OOMErrorHandler.uninstall();

            initialized.set(false);
            logger.info("Heap Diagnostic Agent shutdown complete");

        } catch (Exception e) {
            logger.error("Error during agent shutdown", e);
        }
    }

    public static boolean isInitialized() {
        return initialized.get();
    }

    public static HeapAnalyzer getHeapAnalyzer() {
        return heapAnalyzer;
    }

    public static KubernetesClient getKubernetesClient() {
        return k8sClient;
    }

    public static PrometheusExporter getPrometheusExporter() {
        return prometheusExporter;
    }

    public static DiagnosticScheduler getScheduler() {
        return scheduler;
    }

    public static MemoryPressureMonitor getPressureMonitor() {
        return pressureMonitor;
    }
}
