#include <jni.h>
#include <jvmti.h>
#include <iostream>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>
#include <map>
#include <set>
#include <cstring>
#include <ctime>
#include <sys/stat.h>
#include <atomic>

#define CHECK_JVMTI_ERROR(err, msg) if (err != JVMTI_ERROR_NONE) { std::cerr << msg << ": " << err << std::endl; }

static jvmtiEnv* jvmti = nullptr;
static JavaVM* jvm = nullptr;
static std::string dumpDirectory = "/tmp/heap_dumps";

struct ObjectInfo {
    jlong tag;
    jlong size;
    jclass klass;
    std::string className;
    jlong retainedSize;
    std::set<jlong> references;
};

static std::map<jlong, ObjectInfo> objectMap;
static jlong nextTag = 1;

static std::atomic<bool> gcEmergencyDumpPending{false};
static std::atomic<int> gcCount{0};
static std::atomic<jlong> lastGcFinishTime{0};
static std::atomic<jlong> totalGcDuration{0};
static std::atomic<int> consecutiveFullGcCount{0};
static std::atomic<jlong> lastFullGcTime{0};

static const int GC_THRASH_THRESHOLD = 5;
static const jlong GC_THRASH_WINDOW_MS = 10000;
static const double MEMORY_PRESSURE_CRITICAL = 0.90;
static const double MEMORY_PRESSURE_EMERGENCY = 0.95;

struct GcEvent {
    jlong timestamp;
    jlong duration;
    bool isFull;
};

static const int GC_HISTORY_SIZE = 20;
static GcEvent gcHistory[GC_HISTORY_SIZE];
static int gcHistoryIndex = 0;

static jclass gcCallbackClass = nullptr;
static jmethodID onGcEventMethod = nullptr;
static jmethodID onGcThrashingMethod = nullptr;

static void JNICALL
gcStartCallback(jvmtiEnv* jvmti_env) {
    gcCount.fetch_add(1);
}

static void JNICALL
gcFinishCallback(jvmtiEnv* jvmti_env) {
    jlong now = 0;
    jvmti_env->GetCurrentThreadCpuTime(&now);

    jlong finishTime = 0;
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    finishTime = (jlong)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;

    lastGcFinishTime.store(finishTime);

    jvmtiMemoryUsage memoryUsage;
    jvmtiError err = jvmti_env->GetAvailableMemory(&memoryUsage);
    if (err == JVMTI_ERROR_NONE) {
        jlong used = memoryUsage.used;
        jlong max = memoryUsage.max;
        if (max > 0) {
            double usageRatio = (double)used / (double)max;

            if (usageRatio >= MEMORY_PRESSURE_EMERGENCY) {
                std::cerr << "[HeapAgent] GC finished but memory still at EMERGENCY level ("
                          << (usageRatio * 100) << "%). Triggering emergency dump." << std::endl;
                gcEmergencyDumpPending.store(true);
            } else if (usageRatio >= MEMORY_PRESSURE_CRITICAL) {
                std::cerr << "[HeapAgent] GC finished but memory still at CRITICAL level ("
                          << (usageRatio * 100) << "%)." << std::endl;
            }
        }
    }

    checkGcThrashing(jvmti_env);
}

static void checkGcThrashing(jvmtiEnv* jvmti_env) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    jlong now = (jlong)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;

    GcEvent currentEvent;
    currentEvent.timestamp = now;
    currentEvent.duration = 0;
    currentEvent.isFull = true;

    gcHistory[gcHistoryIndex % GC_HISTORY_SIZE] = currentEvent;
    gcHistoryIndex++;

    int recentGcCount = 0;
    jlong windowStart = now - GC_THRASH_WINDOW_MS;

    for (int i = 0; i < gcHistoryIndex && i < GC_HISTORY_SIZE; i++) {
        if (gcHistory[i].timestamp >= windowStart && gcHistory[i].isFull) {
            recentGcCount++;
        }
    }

    if (recentGcCount >= GC_THRASH_THRESHOLD) {
        std::cerr << "[HeapAgent] GC THRASHING DETECTED: " << recentGcCount
                  << " GCs in " << GC_THRASH_WINDOW_MS << "ms" << std::endl;
        gcEmergencyDumpPending.store(true);
        consecutiveFullGcCount.fetch_add(1);

        notifyJavaGcThrashing(jvmti_env, recentGcCount);
    } else {
        consecutiveFullGcCount.store(0);
    }
}

static void notifyJavaGcThrashing(jvmtiEnv* jvmti_env, int gcCount) {
    if (gcCallbackClass == nullptr || onGcThrashingMethod == nullptr) {
        return;
    }

    JNIEnv* env = nullptr;
    bool shouldDetach = false;
    jint rc = jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_11);

    if (rc == JNI_EDETACHED) {
        JavaVMAttachArgs args;
        args.version = JNI_VERSION_11;
        args.name = const_cast<char*>("gc-thrashing-notifier");
        args.group = nullptr;

        if (jvm->AttachCurrentThread(reinterpret_cast<void**>(&env), &args) == JNI_OK) {
            shouldDetach = true;
        } else {
            return;
        }
    } else if (rc != JNI_OK) {
        return;
    }

    try {
        env->CallStaticVoidMethod(gcCallbackClass, onGcThrashingMethod, (jint)gcCount);
    } catch (...) {
    }

    if (shouldDetach) {
        jvm->DetachCurrentThread();
    }
}

static void performNativeEmergencyDump() {
    if (!gcEmergencyDumpPending.compare_exchange_strong(
            std::atomic<bool>::value_type(true), std::atomic<bool>::value_type(false))) {
        return;
    }

    std::cerr << "[HeapAgent] Performing NATIVE emergency heap dump..." << std::endl;

    std::stringstream filename;
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    struct tm* tm_info = localtime(&ts.tv_sec);
    char timeStr[64];
    strftime(timeStr, sizeof(timeStr), "%Y%m%d_%H%M%S", tm_info);
    filename << dumpDirectory << "/emergency_native_" << timeStr << ".hprof";

    std::string filenameStr = filename.str();

    jvmtiError err = jvmti->DumpHeap(filenameStr.c_str(), JVMTI_HEAP_DUMP_LIVE);
    if (err == JVMTI_ERROR_NONE) {
        std::cerr << "[HeapAgent] NATIVE emergency heap dump saved: " << filenameStr << std::endl;
    } else {
        std::cerr << "[HeapAgent] NATIVE emergency dump failed, writing memory state file (error=" << err << ")" << std::endl;

        std::string stateFile = dumpDirectory + "/emergency_memstate_" + timeStr + ".txt";
        std::ofstream out(stateFile);
        if (out.is_open()) {
            out << "=== Native Emergency Memory State ===" << std::endl;
            out << "Timestamp: " << timeStr << std::endl;
            out << "GC count: " << gcCount.load() << std::endl;
            out << "Consecutive Full GC: " << consecutiveFullGcCount.load() << std::endl;

            jvmtiMemoryUsage usage;
            err = jvmti->GetAvailableMemory(&usage);
            if (err == JVMTI_ERROR_NONE) {
                out << "Heap used: " << usage.used << std::endl;
                out << "Heap committed: " << usage.committed << std::endl;
                out << "Heap max: " << usage.max << std::endl;
            }
            out.close();
            std::cerr << "[HeapAgent] Memory state written to: " << stateFile << std::endl;
        }
    }
}

static void setupGcEventCallbacks(jvmtiEnv* jvmti_env) {
    jvmtiError err;

    jvmtiEventCallbacks callbacks;
    memset(&callbacks, 0, sizeof(callbacks));
    callbacks.GarbageCollectionStart = gcStartCallback;
    callbacks.GarbageCollectionFinish = gcFinishCallback;

    err = jvmti_env->SetEventCallbacks(&callbacks, sizeof(callbacks));
    CHECK_JVMTI_ERROR(err, "Failed to set GC event callbacks");

    err = jvmti_env->SetEventNotificationMode(JVMTI_ENABLE,
                                                JVMTI_EVENT_GARBAGE_COLLECTION_START, nullptr);
    CHECK_JVMTI_ERROR(err, "Failed to enable GC start event");

    err = jvmti_env->SetEventNotificationMode(JVMTI_ENABLE,
                                                JVMTI_EVENT_GARBAGE_COLLECTION_FINISH, nullptr);
    CHECK_JVMTI_ERROR(err, "Failed to enable GC finish event");

    std::cout << "[HeapAgent] GC event callbacks registered" << std::endl;
}

extern "C" JNIEXPORT void JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_initialize(JNIEnv* env, jclass clazz, jstring outputDir) {
    if (outputDir != nullptr) {
        const char* dir = env->GetStringUTFChars(outputDir, nullptr);
        dumpDirectory = dir;
        env->ReleaseStringUTFChars(outputDir, dir);
    }

    mkdir(dumpDirectory.c_str(), 0755);
    std::cout << "[HeapAgent] Initialized with dump directory: " << dumpDirectory << std::endl;

    setupGcEventCallbacks(jvmti);
}

extern "C" JNIEXPORT void JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_registerGcCallbackClass(JNIEnv* env, jclass clazz, jclass callbackClass) {
    if (callbackClass != nullptr) {
        gcCallbackClass = (jclass)env->NewGlobalRef(callbackClass);
        onGcEventMethod = env->GetStaticMethodID(callbackClass, "onGcEvent", "(IJJ)V");
        onGcThrashingMethod = env->GetStaticMethodID(callbackClass, "onGcThrashingDetected", "(I)V");

        if (onGcEventMethod == nullptr) {
            std::cerr << "[HeapAgent] Warning: onGcEvent method not found" << std::endl;
        }
        if (onGcThrashingMethod == nullptr) {
            std::cerr << "[HeapAgent] Warning: onGcThrashingDetected method not found" << std::endl;
        }
        std::cout << "[HeapAgent] GC callback class registered" << std::endl;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_checkAndClearEmergencyDump(JNIEnv* env, jclass clazz) {
    if (gcEmergencyDumpPending.load()) {
        performNativeEmergencyDump();
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_getGcCount(JNIEnv* env, jclass clazz) {
    return gcCount.load();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_getConsecutiveFullGcCount(JNIEnv* env, jclass clazz) {
    return consecutiveFullGcCount.load();
}

static jlong getObjectTag(jobject obj) {
    jlong tag = 0;
    jvmtiError err = jvmti->GetTag(obj, &tag);
    if (err == JVMTI_ERROR_NONE && tag == 0) {
        tag = nextTag++;
        err = jvmti->SetTag(obj, tag);
        CHECK_JVMTI_ERROR(err, "Failed to set tag");
    }
    return tag;
}

static jvmtiIterationControl JNICALL
heapObjectCallback(jlong class_tag, jlong size, jlong* tag_ptr,
                   jint length, void* user_data) {
    if (*tag_ptr == 0) {
        *tag_ptr = nextTag++;
    }
    return JVMTI_ITERATION_CONTINUE;
}

static jvmtiIterationControl JNICALL
objectReferenceCallback(jlong class_tag, jlong object_class_tag,
                        jlong* object_tag_ptr, jvalue value,
                        jvmtiPrimitiveType value_type, void* user_data) {
    if (value_type == JVMTI_PRIMITIVE_TYPE_OBJECT && value.l != nullptr) {
        jlong refTag = getObjectTag(value.l);
        if (*object_tag_ptr != 0 && refTag != 0) {
            objectMap[*object_tag_ptr].references.insert(refTag);
        }
    }
    return JVMTI_ITERATION_CONTINUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_captureHeapDump(JNIEnv* env, jclass clazz, jboolean liveOnly) {
    jvmtiError err;

    objectMap.clear();
    nextTag = 1;

    err = jvmti->IterateThroughHeap(
        liveOnly ? JVMTI_HEAP_OBJECT_ITERATE_GC_ROOTS : 0,
        nullptr,
        heapObjectCallback,
        nullptr
    );
    CHECK_JVMTI_ERROR(err, "Failed to iterate through heap");

    std::stringstream filename;
    time_t now = time(nullptr);
    char timeStr[64];
    strftime(timeStr, sizeof(timeStr), "%Y%m%d_%H%M%S", localtime(&now));
    filename << dumpDirectory << "/heapdump_" << timeStr << ".hprof";

    std::string filenameStr = filename.str();
    err = jvmti->DumpHeap(filenameStr.c_str(), liveOnly ? JVMTI_HEAP_DUMP_LIVE : 0);
    CHECK_JVMTI_ERROR(err, "Failed to dump heap");

    std::cout << "[HeapAgent] Heap dump captured: " << filenameStr << std::endl;

    return env->NewStringUTF(filenameStr.c_str());
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_captureEmergencyHeapDump(JNIEnv* env, jclass clazz) {
    std::cerr << "[HeapAgent] Capturing EMERGENCY heap dump via JVMTI..." << std::endl;

    std::stringstream filename;
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    struct tm* tm_info = localtime(&ts.tv_sec);
    char timeStr[64];
    strftime(timeStr, sizeof(timeStr), "%Y%m%d_%H%M%S", tm_info);
    filename << dumpDirectory << "/emergency_" << timeStr << ".hprof";

    std::string filenameStr = filename.str();

    jvmtiError err = jvmti->DumpHeap(filenameStr.c_str(), JVMTI_HEAP_DUMP_LIVE);
    if (err != JVMTI_ERROR_NONE) {
        std::cerr << "[HeapAgent] Emergency JVMTI dump failed: " << err << std::endl;

        std::string stateFile = dumpDirectory + "/emergency_state_" + timeStr + ".txt";
        std::ofstream out(stateFile);
        if (out.is_open()) {
            out << "Emergency dump at " << timeStr << std::endl;
            out << "JVMTI error: " << err << std::endl;
            jvmtiMemoryUsage usage;
            if (jvmti->GetAvailableMemory(&usage) == JVMTI_ERROR_NONE) {
                out << "used=" << usage.used << " max=" << usage.max << std::endl;
            }
            out.close();
        }
        return env->NewStringUTF(stateFile.c_str());
    }

    std::cerr << "[HeapAgent] Emergency heap dump captured: " << filenameStr << std::endl;
    return env->NewStringUTF(filenameStr.c_str());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_getTotalHeapUsage(JNIEnv* env, jclass clazz) {
    jvmtiError err;
    jlong totalMemory = 0;

    err = jvmti->GetTotalHeapMemory(&totalMemory);
    CHECK_JVMTI_ERROR(err, "Failed to get total heap memory");

    return totalMemory;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_getUsedHeapMemory(JNIEnv* env, jclass clazz) {
    jvmtiError err;
    jlong usedMemory = 0;

    err = jvmti->GetUsedHeapMemory(&usedMemory);
    CHECK_JVMTI_ERROR(err, "Failed to get used heap memory");

    return usedMemory;
}

struct ClassHistogramEntry {
    std::string className;
    jlong instanceCount;
    jlong totalSize;
};

static std::map<std::string, ClassHistogramEntry> classHistogram;

static jvmtiIterationControl JNICALL
histogramCallback(jlong class_tag, jlong size, jlong* tag_ptr,
                  jint length, void* user_data) {
    jvmtiEnv* jvmti_local = static_cast<jvmtiEnv*>(user_data);

    jclass klass = nullptr;
    jvmtiError err = jvmti_local->GetClass(class_tag, &klass);
    if (err == JVMTI_ERROR_NONE && klass != nullptr) {
        char* classSig = nullptr;
        char* genericSig = nullptr;
        err = jvmti_local->GetClassSignature(klass, &classSig, &genericSig);
        if (err == JVMTI_ERROR_NONE && classSig != nullptr) {
            std::string className = classSig;
            if (!className.empty() && className[0] == 'L') {
                className = className.substr(1, className.length() - 2);
                std::replace(className.begin(), className.end(), '/', '.');
            }

            classHistogram[className].className = className;
            classHistogram[className].instanceCount++;
            classHistogram[className].totalSize += size;
        }
        if (classSig) jvmti_local->Deallocate(reinterpret_cast<unsigned char*>(classSig));
        if (genericSig) jvmti_local->Deallocate(reinterpret_cast<unsigned char*>(genericSig));
    }

    return JVMTI_ITERATION_CONTINUE;
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_diagnostic_agent_jvmti_HeapDumpNative_getObjectHistogram(JNIEnv* env, jclass clazz, jboolean liveOnly) {
    jvmtiError err;
    classHistogram.clear();

    err = jvmti->IterateThroughHeap(
        liveOnly ? JVMTI_HEAP_OBJECT_ITERATE_GC_ROOTS : 0,
        nullptr,
        histogramCallback,
        jvmti
    );
    CHECK_JVMTI_ERROR(err, "Failed to iterate heap for histogram");

    jclass entryClass = env->FindClass("com/diagnostic/agent/jvmti/ClassHistogramEntry");
    if (entryClass == nullptr) {
        return nullptr;
    }

    jmethodID constructor = env->GetMethodID(entryClass, "<init>", "(Ljava/lang/String;JJ)V");
    if (constructor == nullptr) {
        return nullptr;
    }

    jobjectArray result = env->NewObjectArray(classHistogram.size(), entryClass, nullptr);
    if (result == nullptr) {
        return nullptr;
    }

    jint index = 0;
    for (const auto& pair : classHistogram) {
        const ClassHistogramEntry& entry = pair.second;
        jstring className = env->NewStringUTF(entry.className.c_str());
        jobject entryObj = env->NewObject(entryClass, constructor, className, entry.instanceCount, entry.totalSize);
        env->SetObjectArrayElement(result, index++, entryObj);
        env->DeleteLocalRef(entryObj);
        env->DeleteLocalRef(className);
    }

    return result;
}

extern "C" JNIEXPORT void JNICALL
Agent_OnUnload(JavaVM* vm) {
    if (jvmti != nullptr) {
        jvmti->SetEventNotificationMode(JVMTI_DISABLE,
                                         JVMTI_EVENT_GARBAGE_COLLECTION_START, nullptr);
        jvmti->SetEventNotificationMode(JVMTI_DISABLE,
                                         JVMTI_EVENT_GARBAGE_COLLECTION_FINISH, nullptr);
    }
    std::cout << "[HeapAgent] Agent unloaded" << std::endl;
}

extern "C" JNIEXPORT jint JNICALL
Agent_OnAttach(JavaVM* vm, char* options, void* reserved) {
    return Agent_OnLoad(vm, options, reserved);
}

extern "C" JNIEXPORT jint JNICALL
Agent_OnLoad(JavaVM* vm, char* options, void* reserved) {
    jvm = vm;
    jvmtiError err;

    jint result = vm->GetEnv(reinterpret_cast<void**>(&jvmti), JVMTI_VERSION_11);
    if (result != JNI_OK) {
        std::cerr << "[HeapAgent] Failed to get JVMTI environment" << std::endl;
        return JNI_ERR;
    }

    jvmtiCapabilities capabilities;
    memset(&capabilities, 0, sizeof(capabilities));
    capabilities.can_tag_objects = 1;
    capabilities.can_get_object_size = 1;
    capabilities.can_iterate_over_heap = 1;
    capabilities.can_iterate_over_reachable_objects = 1;
    capabilities.can_get_owned_monitor_info = 1;
    capabilities.can_generate_garbage_collection_events = 1;

    err = jvmti->AddCapabilities(&capabilities);
    CHECK_JVMTI_ERROR(err, "Failed to add capabilities");

    if (options != nullptr) {
        std::string opts(options);
        size_t pos = opts.find("dumpDir=");
        if (pos != std::string::npos) {
            dumpDirectory = opts.substr(pos + 8);
            size_t endPos = dumpDirectory.find(',');
            if (endPos != std::string::npos) {
                dumpDirectory = dumpDirectory.substr(0, endPos);
            }
        }
    }

    mkdir(dumpDirectory.c_str(), 0755);
    std::cout << "[HeapAgent] Loaded successfully. Dump directory: " << dumpDirectory << std::endl;

    return JNI_OK;
}
