package com.diagnostic.agent.jvmti;

import com.diagnostic.agent.oom.EmergencyHeapDump;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;

public class HeapDumpNative {
    private static final Logger logger = LoggerFactory.getLogger(HeapDumpNative.class);
    private static boolean nativeLoaded = false;

    static {
        try {
            String libName = System.mapLibraryName("heapagent");
            String javaLibraryPath = System.getProperty("java.library.path");
            logger.debug("Attempting to load native library: {} from paths: {}", libName, javaLibraryPath);

            try {
                System.loadLibrary("heapagent");
                nativeLoaded = true;
                logger.info("Native library loaded successfully from system path");
            } catch (UnsatisfiedLinkError e) {
                logger.debug("Failed to load from system path, trying classpath...");
                try {
                    File nativeLib = extractNativeLibrary();
                    if (nativeLib != null && nativeLib.exists()) {
                        System.load(nativeLib.getAbsolutePath());
                        nativeLoaded = true;
                        logger.info("Native library loaded successfully from extracted path: {}", nativeLib.getAbsolutePath());
                    } else {
                        logger.warn("Native library not found, falling back to Java-only implementation");
                    }
                } catch (Exception ex) {
                    logger.warn("Failed to load native library from extracted path, falling back to Java-only implementation", ex);
                }
            }
        } catch (Exception e) {
            logger.warn("Native library initialization failed, using Java-only implementation", e);
        }
    }

    private static File extractNativeLibrary() {
        return null;
    }

    public static native void initialize(String outputDir);

    public static native String captureHeapDump(boolean liveOnly);

    public static native long getTotalHeapUsage();

    public static native long getUsedHeapMemory();

    public static native ClassHistogramEntry[] getObjectHistogram(boolean liveOnly);

    public static native void registerGcCallbackClass(Class<?> callbackClass);

    public static native String captureEmergencyHeapDump();

    public static native boolean checkAndClearEmergencyDump();

    public static native int getGcCount();

    public static native int getConsecutiveFullGcCount();

    @SuppressWarnings("unused")
    public static void onGcEvent(int gcType, long startTime, long endTime) {
        logger.debug("GC event: type={}, duration={}ms", gcType, endTime - startTime);
    }

    @SuppressWarnings("unused")
    public static void onGcThrashingDetected(int recentGcCount) {
        logger.warn("GC thrashing detected by JVMTI: {} GCs in window. Triggering emergency dump.", recentGcCount);
        EmergencyHeapDump.triggerEmergencyDump("gc-thrashing-detected-by-jvmti-count=" + recentGcCount);
    }

    public static String captureHeapDumpFallback(String outputDir, boolean liveOnly) {
        try {
            com.sun.management.HotSpotDiagnosticMXBean hotspotMBean =
                    ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);

            String filename = outputDir + "/heapdump_" + System.currentTimeMillis() + ".hprof";
            new File(outputDir).mkdirs();
            hotspotMBean.dumpHeap(filename, liveOnly);

            logger.info("Heap dump captured via HotSpot MXBean: {}", filename);
            return filename;
        } catch (Exception e) {
            logger.error("Failed to capture heap dump via fallback", e);
            return null;
        }
    }

    public static String captureEmergencyDumpFallback(String outputDir) {
        try {
            com.sun.management.HotSpotDiagnosticMXBean hotspotMBean =
                    ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);
            if (hotspotMBean != null) {
                String filename = outputDir + "/emergency_" + System.currentTimeMillis() + ".hprof";
                new File(outputDir).mkdirs();
                hotspotMBean.dumpHeap(filename, true);
                logger.warn("Emergency heap dump captured via HotSpot MXBean: {}", filename);
                return filename;
            }
        } catch (Throwable t) {
            logger.error("Emergency dump via HotSpotDiagnosticMXBean failed", t);
        }
        return null;
    }

    public static long getTotalHeapMemoryFallback() {
        MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heapUsage = memoryMXBean.getHeapMemoryUsage();
        return heapUsage.getMax();
    }

    public static long getUsedHeapMemoryFallback() {
        MemoryMXBean memoryMXBean = ManagementFactory.getMemoryMXBean();
        MemoryUsage heapUsage = memoryMXBean.getHeapMemoryUsage();
        return heapUsage.getUsed();
    }

    public static boolean isNativeLoaded() {
        return nativeLoaded;
    }
}
