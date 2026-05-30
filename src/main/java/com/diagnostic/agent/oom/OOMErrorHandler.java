package com.diagnostic.agent.oom;

import com.diagnostic.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OOMErrorHandler implements Thread.UncaughtExceptionHandler {
    private static final Logger logger = LoggerFactory.getLogger(OOMErrorHandler.class);

    private static volatile OOMErrorHandler instance;
    private final AgentConfig config;
    private final Thread.UncaughtExceptionHandler originalHandler;
    private volatile int oomCount = 0;
    private volatile long firstOomTime = 0;
    private static final int MAX_OOM_DUMPS = 3;
    private static final long OOM_WINDOW_MS = 60_000;

    public OOMErrorHandler(AgentConfig config) {
        this.config = config;
        this.originalHandler = Thread.getDefaultUncaughtExceptionHandler();
    }

    public static synchronized void install(AgentConfig config) {
        if (instance != null) {
            logger.warn("OOMErrorHandler already installed");
            return;
        }

        instance = new OOMErrorHandler(config);
        Thread.setDefaultUncaughtExceptionHandler(instance);
        logger.info("OOMErrorHandler installed as default UncaughtExceptionHandler");
    }

    public static synchronized void uninstall() {
        if (instance != null) {
            Thread.setDefaultUncaughtExceptionHandler(instance.originalHandler);
            instance = null;
            logger.info("OOMErrorHandler uninstalled");
        }
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        if (isOutOfMemoryError(e)) {
            handleOOM(t, e);
        }

        if (originalHandler != null && originalHandler != this) {
            try {
                originalHandler.uncaughtException(t, e);
            } catch (Throwable ignored) {
            }
        }
    }

    private boolean isOutOfMemoryError(Throwable e) {
        if (e instanceof OutOfMemoryError) {
            return true;
        }
        if (e.getCause() != null && e.getCause() instanceof OutOfMemoryError) {
            return true;
        }
        for (Throwable suppressed : e.getSuppressed()) {
            if (suppressed instanceof OutOfMemoryError) {
                return true;
            }
        }
        return false;
    }

    private void handleOOM(Thread thread, Throwable oom) {
        oomCount++;
        long now = System.currentTimeMillis();

        if (firstOomTime == 0) {
            firstOomTime = now;
        }

        if (now - firstOomTime > OOM_WINDOW_MS) {
            oomCount = 1;
            firstOomTime = now;
        }

        if (oomCount > MAX_OOM_DUMPS) {
            System.err.println("[OOMErrorHandler] OOM count exceeded max (" + MAX_OOM_DUMPS +
                    ") in window, skipping emergency dump");
            return;
        }

        String reason = "OutOfMemoryError in thread [" + thread.getName() + "]: " + oom.getMessage();
        System.err.println("[OOMErrorHandler] OOM detected: " + reason);

        try {
            boolean triggered = EmergencyHeapDump.triggerEmergencyDump(reason);
            if (triggered) {
                System.err.println("[OOMErrorHandler] Emergency dump triggered successfully");
            } else {
                System.err.println("[OOMErrorHandler] Emergency dump could not be triggered (cooldown or in-progress)");
            }
        } catch (Throwable t) {
            System.err.println("[OOMErrorHandler] Failed to trigger emergency dump: " + t.getMessage());
        }
    }

    public static String buildOnOutOfMemoryErrorFlag(AgentConfig config) {
        String jarPath = getAgentJarPath();
        String dir = config.getDumpDirectory();
        String cmd = "java -jar " + jarPath + " --emergency-dump --dump-dir=" + dir;
        return "-XX:OnOutOfMemoryError=" + cmd;
    }

    private static String getAgentJarPath() {
        try {
            String path = OOMErrorHandler.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI().getPath();
            return path != null ? path : "heap-diagnostic-agent.jar";
        } catch (Exception e) {
            return "heap-diagnostic-agent.jar";
        }
    }

    public static void handleExternalOOMSignal(String dumpDir) {
        System.err.println("[OOMErrorHandler] External OOM signal received, performing emergency dump...");

        try {
            String path = dumpDir + "/oom_emergency_" + System.currentTimeMillis() + ".hprof";
            com.sun.management.HotSpotDiagnosticMXBean mBean =
                    java.lang.management.ManagementFactory.getPlatformMXBean(
                            com.sun.management.HotSpotDiagnosticMXBean.class);
            if (mBean != null) {
                mBean.dumpHeap(path, true);
                System.err.println("[OOMErrorHandler] OOM emergency heap dump saved to: " + path);
            }
        } catch (Throwable t) {
            System.err.println("[OOMErrorHandler] OOM emergency dump failed: " + t.getMessage());
            try {
                String fallbackPath = dumpDir + "/oom_memstate_" + System.currentTimeMillis() + ".txt";
                java.io.FileOutputStream fos = new java.io.FileOutputStream(fallbackPath);
                Runtime rt = Runtime.getRuntime();
                String state = "OOM at " + System.currentTimeMillis() +
                        "\nfree=" + rt.freeMemory() +
                        "\ntotal=" + rt.totalMemory() +
                        "\nmax=" + rt.maxMemory() + "\n";
                fos.write(state.getBytes("UTF-8"));
                fos.close();
                System.err.println("[OOMErrorHandler] OOM memory state saved to: " + fallbackPath);
            } catch (Throwable t2) {
                System.err.println("[OOMErrorHandler] All OOM dump methods failed");
            }
        }
    }

    public int getOomCount() {
        return oomCount;
    }

    public long getFirstOomTime() {
        return firstOomTime;
    }
}
