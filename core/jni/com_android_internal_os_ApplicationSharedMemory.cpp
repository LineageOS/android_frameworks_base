/*
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

// See: ApplicationSharedMemory.md

#include <cutils/ashmem.h>
#include <errno.h>
#include <fcntl.h>
#include <nativehelper/JNIHelp.h>
#include <string.h>
#include <sys/mman.h>

#include <array>
#include <atomic>
#include <cstddef>
#include <new>

#include "android_app_PropertyInvalidatedCache.h"
#include "core_jni_helpers.h"

namespace {

using namespace android::app::PropertyInvalidatedCache;

class alignas(8) SystemFeaturesCache {
public:
    // We only need enough space to handle the official set of SDK-defined system features (~200).
    // TODO(b/326623529): Reuse the exact value defined by PackageManager.SDK_FEATURE_COUNT.
    static constexpr int32_t kMaxSystemFeatures = 512;

    void writeSystemFeatures(JNIEnv* env, jintArray jfeatures) {
        if (featuresLength.load(std::memory_order_seq_cst) > 0) {
            jniThrowExceptionFmt(env, "java/lang/IllegalStateException",
                                 "SystemFeaturesCache already written.");
            return;
        }

        int32_t jfeaturesLength = env->GetArrayLength(jfeatures);
        if (jfeaturesLength > kMaxSystemFeatures) {
            jniThrowExceptionFmt(env, "java/lang/IllegalArgumentException",
                                 "SystemFeaturesCache only supports %d elements (vs %d requested).",
                                 kMaxSystemFeatures, jfeaturesLength);
            return;
        }
        env->GetIntArrayRegion(jfeatures, 0, jfeaturesLength, features.data());
        featuresLength.store(jfeaturesLength, std::memory_order_seq_cst);
    }

    jintArray readSystemFeatures(JNIEnv* env) const {
        jint jfeaturesLength = static_cast<jint>(featuresLength.load(std::memory_order_seq_cst));
        jintArray jfeatures = env->NewIntArray(jfeaturesLength);
        if (env->ExceptionCheck()) {
            return nullptr;
        }

        env->SetIntArrayRegion(jfeatures, 0, jfeaturesLength, features.data());
        return jfeatures;
    }

private:
    // A fixed length array of feature versions, with |featuresLength| dictating the actual size
    // of features that have been written.
    std::array<int32_t, kMaxSystemFeatures> features = {};
    // The atomic acts as a barrier that precedes reads and follows writes, ensuring a
    // consistent view of |features| across processes. Note that r/w synchronization *within* a
    // process is handled at a higher level.
    std::atomic<int64_t> featuresLength = 0;
};

static_assert(sizeof(SystemFeaturesCache) ==
                      sizeof(int32_t) * SystemFeaturesCache::kMaxSystemFeatures + sizeof(int64_t),
              "Unexpected SystemFeaturesCache size");

// Atomics should be safe to use across processes if they are lock free.
static_assert(std::atomic<int64_t>::is_always_lock_free == true,
              "atomic<int64_t> is not always lock free");
// Atomics should be safe to use across processes if they are lock free.
static_assert(std::atomic<float>::is_always_lock_free == true,
              "atomic<float> is not always lock free");
// Atomics should be safe to use across processes if they are lock free.
static_assert(std::atomic<bool>::is_always_lock_free == true,
              "atomic<bool> is not always lock free");

// This is the data structure that is shared between processes.
//
// Tips for extending:
// - Atomics are safe for cross-process use as they are lock free, if they are accessed as
//   individual values.
// - Consider multi-ABI systems, e.g. devices that support launching both 64-bit and 32-bit
//   app processes. Use fixed-size types (e.g. `int64_t`) to ensure that the data structure is
//   the same size across all ABIs. Avoid implicit assumptions about struct packing/padding.
class alignas(8) SharedMemory { // Ensure that `sizeof(SharedMemory)` is the same across 32-bit and
                                // 64-bit systems.
private:
    volatile std::atomic<int64_t> latestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis;
    volatile std::atomic<float> currentAnimatorScale;
    volatile std::atomic<int32_t> isDeviceUpgrading;
    volatile std::atomic<uint32_t> configFlagsBank1;
    [[maybe_unused]] uint32_t padding1;

    // LINT.IfChange(invalid_network_time)
    static constexpr int64_t INVALID_NETWORK_TIME = -1;
    // LINT.ThenChange(frameworks/base/core/java/com/android/internal/os/ApplicationSharedMemory.java:invalid_network_time)

    // LINT.IfChange(pm_device_upgrading_unset)
    static constexpr int32_t PM_DEVICE_UPGRADING_UNSET = -1;
    // LINT.ThenChange(frameworks/base/core/java/com/android/internal/os/ApplicationSharedMemory.java:pm_device_upgrading_unset)

    // LINT.IfChange(pm_device_upgrading_false)
    static constexpr int32_t PM_DEVICE_UPGRADING_FALSE = 0;
    // LINT.ThenChange(frameworks/base/core/java/com/android/internal/os/ApplicationSharedMemory.java:pm_device_upgrading_false)

    // LINT.IfChange(pm_device_upgrading_true)
    static constexpr int32_t PM_DEVICE_UPGRADING_TRUE = 1;
    // LINT.ThenChange(frameworks/base/core/java/com/android/internal/os/ApplicationSharedMemory.java:pm_device_upgrading_true)

    // LINT.IfChange(max_flags)
    [[maybe_unused]] static constexpr uint32_t MAX_FLAGS = 32;
    // LINT.ThenChange(core/java/com/android/internal/os/ApplicationSharedMemory.java:max_flags)
    static constexpr size_t BITS_PER_BYTE = 8;

public:
    // Default constructor sets initial values
    SharedMemory()
          : latestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis(INVALID_NETWORK_TIME),
            currentAnimatorScale(1.f),
            isDeviceUpgrading(PM_DEVICE_UPGRADING_UNSET),
            configFlagsBank1(0),
            padding1(0) {}

    int64_t getLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis() const {
        return latestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis;
    }

    void setLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis(int64_t offset) {
        latestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis = offset;
    }

    void setCurrentAnimatorScale(float scale) {
        currentAnimatorScale = scale;
    }

    float getCurrentAnimatorScale() const {
        return currentAnimatorScale;
    }

    void setIsDeviceUpgrading(bool upgrading) {
        isDeviceUpgrading = upgrading ? PM_DEVICE_UPGRADING_TRUE : PM_DEVICE_UPGRADING_FALSE;
    }

    int getIsDeviceUpgrading() const {
        return isDeviceUpgrading;
    }

    void setBitFlag(uint32_t flagIndex, bool val) {
        if (flagIndex >= sizeof(configFlagsBank1) * BITS_PER_BYTE) {
            return;
        }
        uint32_t mask = 1U << flagIndex;
        if (val) {
            configFlagsBank1.fetch_or(mask, std::memory_order_seq_cst);
        } else {
            configFlagsBank1.fetch_and(~mask, std::memory_order_seq_cst);
        }
    }
    bool getBitFlag(uint32_t flagIndex) const {
        if (flagIndex >= sizeof(configFlagsBank1) * BITS_PER_BYTE) {
            return false;
        }
        uint32_t mask = 1U << flagIndex;
        return (configFlagsBank1.load(std::memory_order_seq_cst) & mask) != 0;
    }

    // The fixed size cache storage for SDK-defined system features.
    SystemFeaturesCache systemFeaturesCache;

    // The nonce storage for pic.  The sizing is suitable for the system server module.
    SystemCacheNonce systemPic;
};

// Update the expected values when modifying the members of SharedMemory.
// The goal of this assertion is to ensure that the data structure is the same size across 32-bit
// and 64-bit systems.
// TODO(b/396674280): Add an additional fixed size check for SystemCacheNonce after resolving
// ABI discrepancies.
// clang-format off
static_assert(sizeof(SharedMemory) ==
                      // latestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis
                      8 +
                      // currentAnimatorScale
                      4 +
                      // isDeviceUpgrading
                      4 +
                      // configFlagsBank1
                      4 +
                      // padding1
                      4 +
                      sizeof(SystemFeaturesCache) +
                      sizeof(SystemCacheNonce),
              "Unexpected SharedMemory size");
static_assert(offsetof(SharedMemory, systemFeaturesCache) ==
                      // latestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis
                      8 +
                      // currentAnimatorScale
                      4 +
                      // isDeviceUpgrading
                      4 +
                      // configFlagsBank1
                      4 +
                      // padding1
                      4,
              "Unexpected SystemFeaturesCache offset in SharedMemory");
static_assert(offsetof(SharedMemory, systemPic) ==
                      offsetof(SharedMemory, systemFeaturesCache) + sizeof(SystemFeaturesCache),
              "Unexpected SystemCachceNonce offset in SharedMemory");
// clang-format on

static jint nativeCreate(JNIEnv* env, jclass) {
    // Create anonymous shared memory region
    int fd = ashmem_create_region("ApplicationSharedMemory", sizeof(SharedMemory));
    if (fd < 0) {
        jniThrowExceptionFmt(env, "java/lang/RuntimeException", "Failed to create ashmem: %s",
                             strerror(errno));
    }
    return fd;
}

static jlong nativeMap(JNIEnv* env, jclass, jint fd, jboolean isMutable) {
    void* ptr = mmap(nullptr, sizeof(SharedMemory), isMutable ? PROT_READ | PROT_WRITE : PROT_READ,
                     MAP_SHARED, fd, 0);
    if (ptr == MAP_FAILED) {
        close(fd);
        jniThrowExceptionFmt(env, "java/lang/RuntimeException", "Failed to mmap shared memory: %s",
                             strerror(errno));
    }

    return reinterpret_cast<jlong>(ptr);
}

static void nativeInit(JNIEnv* env, jclass, jlong ptr) {
    new (reinterpret_cast<SharedMemory*>(ptr)) SharedMemory();
}

static void nativeUnmap(JNIEnv* env, jclass, jlong ptr) {
    if (munmap(reinterpret_cast<void*>(ptr), sizeof(SharedMemory)) == -1) {
        jniThrowExceptionFmt(env, "java/lang/RuntimeException",
                             "Failed to munmap shared memory: %s", strerror(errno));
    }
}

static jint nativeDupAsReadOnly(JNIEnv* env, jclass, jint fd) {
#ifdef __ANDROID__
    // Duplicate file descriptor
    fd = fcntl(fd, F_DUPFD_CLOEXEC, 0);
    if (fd < 0) {
        jniThrowExceptionFmt(env, "java/lang/RuntimeException", "Failed to dup fd: %s",
                             strerror(errno));
        return -1;
    }

    // Set new file descriptor to read-only
    if (ashmem_set_prot_region(fd, PROT_READ)) {
        close(fd);
        jniThrowExceptionFmt(env, "java/lang/RuntimeException",
                             "Failed to ashmem_set_prot_region: %s", strerror(errno));
        return -1;
    }

    return fd;
#else
    // On Ravenwood (host), we don't have a real ashmem driver to enforce read-only
    // protection on a duplicated FD. Instead, we reopen the FD via /proc/self/fd/
    // with O_RDONLY. This creates a new file description that is truly read-only,
    // causing subsequent mmap(..., PROT_WRITE, MAP_SHARED, ...) calls to fail with EACCES.
    char path[64];
    snprintf(path, sizeof(path), "/proc/self/fd/%d", fd);
    int readonlyFd = open(path, O_RDONLY | O_CLOEXEC);
    if (readonlyFd < 0) {
        jniThrowExceptionFmt(env, "java/lang/RuntimeException",
                             "Failed to reopen fd as read-only on host: %s", strerror(errno));
        return -1;
    }
    return readonlyFd;
#endif
}

static void nativeSetLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis(
        CRITICAL_JNI_PARAMS_COMMA jlong ptr, jlong offset) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    sharedMemory->setLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis(offset);
}

static jlong nativeGetLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis(
        CRITICAL_JNI_PARAMS_COMMA jlong ptr) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    return sharedMemory->getLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis();
}

// This is a FastNative method.  It takes the usual JNIEnv* and jclass* arguments.
static jlong nativeGetSystemNonceBlock(JNIEnv*, jclass*, jlong ptr) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    return reinterpret_cast<jlong>(&sharedMemory->systemPic);
}

static void nativeWriteSystemFeaturesCache(JNIEnv* env, jclass*, jlong ptr, jintArray jfeatures) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    sharedMemory->systemFeaturesCache.writeSystemFeatures(env, jfeatures);
}

static jintArray nativeReadSystemFeaturesCache(JNIEnv* env, jclass*, jlong ptr) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    return sharedMemory->systemFeaturesCache.readSystemFeatures(env);
}

static void nativeSetCurrentAnimatorScale(JNIEnv* env, jclass*, jlong ptr, jfloat scale) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    sharedMemory->setCurrentAnimatorScale(scale);
}

static jfloat nativeGetCurrentAnimatorScale(JNIEnv* env, jclass*, jlong ptr) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    return sharedMemory->getCurrentAnimatorScale();
}

static void nativeSetIsDeviceUpgrading(JNIEnv* env, jclass*, jlong ptr, jboolean upgrading) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    sharedMemory->setIsDeviceUpgrading(upgrading);
}

static jint nativeGetIsDeviceUpgrading(JNIEnv* env, jclass*, jlong ptr) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    return sharedMemory->getIsDeviceUpgrading();
}

static void nativeSetBitFlag(CRITICAL_JNI_PARAMS_COMMA jlong ptr, jint flagIndex, jboolean val) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    sharedMemory->setBitFlag(static_cast<uint32_t>(flagIndex), val);
}

static jboolean nativeGetBitFlag(CRITICAL_JNI_PARAMS_COMMA jlong ptr, jint flagIndex) {
    SharedMemory* sharedMemory = reinterpret_cast<SharedMemory*>(ptr);
    return sharedMemory->getBitFlag(static_cast<uint32_t>(flagIndex));
}

static const JNINativeMethod gMethods[] = {
        {"nativeCreate", "()I", (void*)nativeCreate},
        {"nativeMap", "(IZ)J", (void*)nativeMap},
        {"nativeInit", "(J)V", (void*)nativeInit},
        {"nativeUnmap", "(J)V", (void*)nativeUnmap},
        {"nativeDupAsReadOnly", "(I)I", (void*)nativeDupAsReadOnly},
        {"nativeSetLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis", "(JJ)V",
         (void*)nativeSetLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis},
        {"nativeGetLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis", "(J)J",
         (void*)nativeGetLatestNetworkTimeUnixEpochMillisAtZeroElapsedRealtimeMillis},
        {"nativeGetSystemNonceBlock", "(J)J", (void*)nativeGetSystemNonceBlock},
        {"nativeWriteSystemFeaturesCache", "(J[I)V", (void*)nativeWriteSystemFeaturesCache},
        {"nativeReadSystemFeaturesCache", "(J)[I", (void*)nativeReadSystemFeaturesCache},
        {"nativeSetCurrentAnimatorScale", "(JF)V", (void*)nativeSetCurrentAnimatorScale},
        {"nativeGetCurrentAnimatorScale", "(J)F", (void*)nativeGetCurrentAnimatorScale},
        {"nativeSetIsDeviceUpgrading", "(JZ)V", (void*)nativeSetIsDeviceUpgrading},
        {"nativeGetIsDeviceUpgrading", "(J)I", (void*)nativeGetIsDeviceUpgrading},
        {"nativeSetBitFlag", "(JIZ)V", (void*)nativeSetBitFlag},
        {"nativeGetBitFlag", "(JI)Z", (void*)nativeGetBitFlag},
};

static const char kApplicationSharedMemoryClassName[] =
        "com/android/internal/os/ApplicationSharedMemory";
static jclass gApplicationSharedMemoryClass;

} // anonymous namespace

namespace android {

int register_com_android_internal_os_ApplicationSharedMemory(JNIEnv* env) {
    gApplicationSharedMemoryClass =
            MakeGlobalRefOrDie(env, FindClassOrDie(env, kApplicationSharedMemoryClassName));
    RegisterMethodsOrDie(env, "com/android/internal/os/ApplicationSharedMemory", gMethods,
                         NELEM(gMethods));
    return JNI_OK;
}

} // namespace android
