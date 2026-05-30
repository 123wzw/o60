package com.diagnostic.agent.oom;

import com.diagnostic.agent.config.AgentConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.util.concurrent.atomic.AtomicBoolean;

public class EmergencyHeapDump {
    private static final Logger logger = LoggerFactory.getLogger(EmergencyHeapDump.class);

    private static final int PREALLOC_BUFFER_SIZE = 64 * 1024;
    private static final int PREALLOC_PATH_SIZE = 512;
    private static final int PREALLOC_MSG_SIZE = 2048;

    private static byte[] preallocBuffer;
    private static byte[] preallocPathBuffer;
    private static byte[] preallocMsgBuffer;
    private static String[] preallocDumpPathHolder;
    private static final AtomicBoolean emergencyInProgress = new AtomicBoolean(false);
    private static volatile EmergencyDumpCallback callback;
    private static volatile AgentConfig config;
    private static volatile long lastEmergencyDumpTime = 0;
    private static final long EMERGENCY_DUMP_COOLDOWN_MS = 30_000;

    private static Thread emergencyThread;
    private static final AtomicBoolean emergencyRequested = new AtomicBoolean(false);

    public interface EmergencyDumpCallback {
        void onEmergencyDumpCompleted(String dumpPath, boolean success, String message);
    }

    public static synchronized void preallocate(AgentConfig agentConfig) {
        config = agentConfig;
        try {
            preallocBuffer = new byte[PREALLOC_BUFFER_SIZE];
            preallocPathBuffer = new byte[PREALLOC_PATH_SIZE];
            preallocMsgBuffer = new byte[PREALLOC_MSG_SIZE];
            preallocDumpPathHolder = new String[1];

            emergencyThread = new Thread(EmergencyHeapDump::emergencyDumpLoop, "emergency-heap-dump");
            emergencyThread.setDaemon(true);
            emergencyThread.start();

            logger.info("Emergency heap dump resources pre-allocated: buffer={}KB, path={}B, msg={}B",
                    PREALLOC_BUFFER_SIZE / 1024, PREALLOC_PATH_SIZE, PREALLOC_MSG_SIZE);
        } catch (OutOfMemoryError oom) {
            logger.error("Failed to pre-allocate emergency buffers - system may already be under memory pressure", oom);
        }
    }

    public static void registerCallback(EmergencyDumpCallback cb) {
        callback = cb;
    }

    public static boolean triggerEmergencyDump(String reason) {
        long now = System.currentTimeMillis();
        if (now - lastEmergencyDumpTime < EMERGENCY_DUMP_COOLDOWN_MS) {
            logger.warn("Emergency dump cooldown active, skipping. Reason: {}", reason);
            return false;
        }

        if (emergencyInProgress.compareAndSet(false, true)) {
            try {
                writePreallocatedString(preallocMsgBuffer, 0, "EMERGENCY_DUMP_REQUESTED:");
                int offset = "EMERGENCY_DUMP_REQUESTED:".length();
                byte[] reasonBytes = reason.getBytes("UTF-8");
                int copyLen = Math.min(reasonBytes.length, preallocMsgBuffer.length - offset);
                System.arraycopy(reasonBytes, 0, preallocMsgBuffer, offset, copyLen);

                emergencyRequested.set(true);
                lastEmergencyDumpTime = now;
                logger.warn("Emergency heap dump triggered: {}", reason);
                return true;
            } catch (Throwable t) {
                emergencyInProgress.set(false);
                return false;
            }
        }
        return false;
    }

    private static void emergencyDumpLoop() {
        while (true) {
            try {
                if (emergencyRequested.compareAndSet(true, false)) {
                    performEmergencyDump();
                }
                Thread.sleep(100);
            } catch (Throwable t) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    private static void performEmergencyDump() {
        String dumpPath = null;
        boolean success = false;
        String message = "";

        try {
            logger.warn("=== EMERGENCY HEAP DUMP STARTING ===");

            long usedMem = getUsedMemorySafe();
            long maxMem = getMaxMemorySafe();
            double usagePct = maxMem > 0 ? (double) usedMem / maxMem * 100 : -1;
            logger.warn("Memory state at emergency dump: used={}MB, max={}MB, usage={}%",
                    usedMem / (1024 * 1024), maxMem / (1024 * 1024),
                    String.format("%.1f", usagePct));

            String dir = config != null ? config.getDumpDirectory() : "/tmp/heap_dumps";
            dumpPath = buildDumpPathSafe(dir, "emergency");

            ensureDirectoryExistsSafe(dir);

            success = captureDumpSafe(dumpPath);

            if (success) {
                message = "Emergency heap dump captured: " + dumpPath;
                logger.warn("=== EMERGENCY HEAP DUMP COMPLETED: {} ===", dumpPath);
            } else {
                message = "Primary dump failed, attempting fallback...";
                logger.warn("Primary emergency dump failed, trying fallback...");
                String fallbackPath = buildDumpPathSafe(dir, "emergency_fallback");
                success = captureDumpFallbackSafe(fallbackPath);
                if (success) {
                    dumpPath = fallbackPath;
                    message = "Emergency heap dump (fallback) captured: " + dumpPath;
                    logger.warn("=== EMERGENCY HEAP DUMP (FALLBACK) COMPLETED: {} ===", dumpPath);
                } else {
                    message = "All emergency dump methods failed";
                    logger.error("=== EMERGENCY HEAP DUMP FAILED ===");
                }
            }

            if (preallocDumpPathHolder != null) {
                preallocDumpPathHolder[0] = dumpPath;
            }

        } catch (Throwable t) {
            message = "Emergency dump exception: " + t.getClass().getName();
            logger.error("Emergency heap dump threw exception", t);
        } finally {
            emergencyInProgress.set(false);
            if (callback != null) {
                try {
                    callback.onEmergencyDumpCompleted(dumpPath, success, message);
                } catch (Throwable t) {
                    System.err.println("[EmergencyHeapDump] Callback failed: " + t.getMessage());
                }
            }
        }
    }

    private static boolean captureDumpSafe(String path) {
        try {
            com.sun.management.HotSpotDiagnosticMXBean mBean =
                    ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);
            if (mBean != null) {
                mBean.dumpHeap(path, true);
                return new File(path).exists() && new File(path).length() > 0;
            }
        } catch (Throwable t) {
            System.err.println("[EmergencyHeapDump] HotSpotDiagnostic dump failed: " + t.getMessage());
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private static boolean captureDumpFallbackSafe(String path) {
        try {
            long timestamp = System.currentTimeMillis();
            String textPath = path.replace(".hprof", "_histogram_" + timestamp + ".txt");

            MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
            MemoryUsage heapUsage = memBean.getHeapMemoryUsage();

            writeMemoryStateFile(textPath, heapUsage, timestamp);
            return true;
        } catch (Throwable t) {
            System.err.println("[EmergencyHeapDump] Fallback dump also failed: " + t.getMessage());
        }
        return false;
    }

    private static void writeMemoryStateFile(String path, MemoryUsage heapUsage, long timestamp) {
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(path);
            StringBuilder sb = new StringBuilder(1024);
            sb.append("=== Emergency Memory State Report ===\n");
            sb.append("Timestamp: ").append(timestamp).append("\n");
            sb.append("Heap Used: ").append(heapUsage.getUsed()).append(" bytes\n");
            sb.append("Heap Committed: ").append(heapUsage.getCommitted()).append(" bytes\n");
            sb.append("Heap Max: ").append(heapUsage.getMax()).append(" bytes\n");
            sb.append("Usage: ").append(String.format("%.2f", (double) heapUsage.getUsed() / heapUsage.getMax() * 100)).append("%\n");
            sb.append("\n=== Memory Pools ===\n");

            for (java.lang.management.MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
                MemoryUsage poolUsage = pool.getUsage();
                if (poolUsage != null) {
                    sb.append(pool.getName()).append(": used=").append(poolUsage.getUsed())
                            .append(", max=").append(poolUsage.getMax())
                            .append(", committed=").append(poolUsage.getCommitted()).append("\n");
                }
            }

            sb.append("\n=== Runtime Info ===\n");
            Runtime rt = Runtime.getRuntime();
            sb.append("freeMemory: ").append(rt.freeMemory()).append("\n");
            sb.append("totalMemory: ").append(rt.totalMemory()).append("\n");
            sb.append("maxMemory: ").append(rt.maxMemory()).append("\n");

            byte[] data = sb.toString().getBytes("UTF-8");
            fos.write(data);
            fos.flush();
        } catch (Throwable t) {
            System.err.println("[EmergencyHeapDump] Failed to write memory state file: " + t.getMessage());
        } finally {
            if (fos != null) {
                try { fos.close(); } catch (IOException ignored) {}
            }
        }
    }

    private static String buildDumpPathSafe(String dir, String prefix) {
        try {
            long ts = System.currentTimeMillis();
            return dir + "/" + prefix + "_" + ts + ".hprof";
        } catch (Throwable t) {
            return dir + "/" + prefix + "_unknown.hprof";
        }
    }

    private static long getUsedMemorySafe() {
        try {
            MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
            return memBean.getHeapMemoryUsage().getUsed();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static long getMaxMemorySafe() {
        try {
            MemoryMXBean memBean = ManagementFactory.getMemoryMXBean();
            return memBean.getHeapMemoryUsage().getMax();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void ensureDirectoryExistsSafe(String dir) {
        try {
            File f = new File(dir);
            if (!f.exists()) {
                f.mkdirs();
            }
        } catch (Throwable t) {
            System.err.println("[EmergencyHeapDump] Failed to create directory: " + t.getMessage());
        }
    }

    private static void writePreallocatedString(byte[] buffer, int offset, String value) {
        try {
            byte[] bytes = value.getBytes("UTF-8");
            int len = Math.min(bytes.length, buffer.length - offset);
            System.arraycopy(bytes, 0, buffer, offset, len);
        } catch (Throwable t) {
            System.err.println("[EmergencyHeapDump] Failed to write pre-allocated string: " + t.getMessage());
        }
    }

    public static boolean isEmergencyInProgress() {
        return emergencyInProgress.get();
    }

    public static String getLastEmergencyDumpPath() {
        return preallocDumpPathHolder != null ? preallocDumpPathHolder[0] : null;
    }

    public static long getLastEmergencyDumpTime() {
        return lastEmergencyDumpTime;
    }
}
