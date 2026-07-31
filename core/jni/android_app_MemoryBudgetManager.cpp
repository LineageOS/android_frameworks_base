/*
 * Copyright (C) 2026 The Android Open Source Project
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

#define LOG_TAG "MemoryBudget"

#include <android-base/file.h>
#include <android/memory_budget_manager_private.h>
#include <android_runtime/AndroidRuntime.h>
#include <core_jni_helpers.h>
#include <nativehelper/JNIHelp.h>
#include <nativehelper/ScopedLocalRef.h>
#include <processgroup/processgroup.h>
#include <stdlib.h>
#include <unistd.h>
#include <utils/Looper.h>

#include <atomic>
#include <condition_variable>
#include <filesystem>
#include <mutex>
#include <string>
#include <unordered_map>

namespace android {

// Placeholder, until this method is connected to the native library.
// constexpr long STATUS_SUCCESS = 0;
/** Memory limit is disabled. */
constexpr long STATUS_LIMIT_IS_DISABLED = -1;
/** Invalid argument passed (e.g., negative budget value). */
// constexpr long STATUS_ERROR_INVALID_ARGUMENT = -2;
/** The caller does not have the required permissions to set the budget. */
constexpr long STATUS_ERROR_PERMISSION_DENIED = -3;
/** The requested budget exceeds either the manifest or physical system memory limit. */
// constexpr long STATUS_ERROR_EXCEEDS_LIMIT = -4;
/** Error reading the package or process budget. */
constexpr long STATUS_ERROR_READING_BUDGET = -5;

// Given a path to a cgroup file, return its contents.  This converts the string "max" to
// LIMIT_IS_DISABLED.
int64_t readCgroupFile(JNIEnv* env, std::string const& path) {
    std::error_code err;
    if (!std::filesystem::exists(path, err)) {
        // If the path does not exist it is likely because the uid supplied was for an isolated
        // process.  Report this as a security exception.
        jniThrowException(env, "java/lang/SecurityException", nullptr);
        return STATUS_ERROR_PERMISSION_DENIED;
    }

    std::string content;
    if (!android::base::ReadFileToString(path, &content, false)) {
        if (errno == EPERM) {
            jniThrowException(env, "java/lang/SecurityException", nullptr);
            return STATUS_ERROR_PERMISSION_DENIED;
        } else {
            jniThrowRuntimeException(env, "unable read cgroup file");
            return STATUS_ERROR_READING_BUDGET;
        }
    }

    if (strncmp(content.c_str(), "max", 3) == 0) {
        return STATUS_LIMIT_IS_DISABLED;
    } else {
        errno = 0;
        int64_t result = strtoll(content.c_str(), nullptr, 10);
        if (errno != 0) {
            jniThrowRuntimeException(env, "unable to parse cgroup content");
            return STATUS_ERROR_READING_BUDGET;
        }
        return result;
    }
}

// Read and return the current package budget.
jlong getPackageBudget(JNIEnv* env, jclass) {
    uint64_t budgetBytes = 0;
    int64_t budget = -1; // LIMIT_IS_DISABLED
    MemoryBudgetResult res = MemoryBudgetManager_getPackageBudgetBytes(&budgetBytes);
    if (res == MEMORY_BUDGET_RESULT_SUCCESS) {
        budget = static_cast<int64_t>(budgetBytes);
    }
    return static_cast<jlong>(budget);
}

// Read and return the current process budget.
jlong getProcessBudget(JNIEnv* env, jclass) {
    uint64_t budgetBytes = 0;
    int64_t budget = -1; // LIMIT_IS_DISABLED
    MemoryBudgetResult res = MemoryBudgetManager_getProcessBudgetBytes(&budgetBytes);
    if (res == MEMORY_BUDGET_RESULT_SUCCESS) {
        budget = static_cast<int64_t>(budgetBytes);
    }
    return static_cast<jlong>(budget);
}

struct NativeBudgetWatcher {
    uintptr_t id{0};
    JavaVM* vm;
    jobject javaWatcherGlobalRef;
    MemoryBudgetWatcher* watcher{nullptr};
    int32_t eventMask;
    std::atomic<int64_t> lastSeenHigh;
    sp<Looper> looper;

    int activeCallbacks{0};
    bool destroyed{false};
    bool deletePending{false};
    std::condition_variable cv;

    NativeBudgetWatcher(JavaVM* vm, jobject globalRef, int32_t mask, int64_t initialHigh)
          : vm(vm), javaWatcherGlobalRef(globalRef), eventMask(mask), lastSeenHigh(initialHigh) {}
};

static std::mutex gWatchersMutex;
static uintptr_t gNextWatcherId = 1;
static std::unordered_map<uintptr_t, NativeBudgetWatcher*> gActiveWatchers;

static struct {
    jmethodID onOverBudget;
} gOverBudgetInfo;

static void deleteWatcher(JNIEnv* env, NativeBudgetWatcher* watcher) {
    if (!watcher) {
        return;
    }
    if (watcher->javaWatcherGlobalRef) {
        JNIEnv* targetEnv = env;
        bool isAttached = false;
        if (!targetEnv) {
            if (watcher->vm->GetEnv(reinterpret_cast<void**>(&targetEnv), JNI_VERSION_1_4) !=
                JNI_OK) {
                if (watcher->vm->AttachCurrentThread(&targetEnv, nullptr) == JNI_OK) {
                    isAttached = true;
                }
            }
        }
        if (targetEnv) {
            targetEnv->DeleteGlobalRef(watcher->javaWatcherGlobalRef);
            watcher->javaWatcherGlobalRef = nullptr;
        }
        if (isAttached) {
            watcher->vm->DetachCurrentThread();
        }
    }
    delete watcher;
}

static void onEventsCallback(int32_t event_mask, const MemoryBudgetEvent* event, void* userdata) {
    uintptr_t watcherId = reinterpret_cast<uintptr_t>(userdata);
    if (!watcherId || !event) {
        return;
    }

    NativeBudgetWatcher* watcher = nullptr;
    {
        std::unique_lock<std::mutex> lock(gWatchersMutex);
        auto it = gActiveWatchers.find(watcherId);
        if (it == gActiveWatchers.end()) {
            return;
        }
        watcher = it->second;
        if (watcher->destroyed) {
            return;
        }
        watcher->activeCallbacks++;
    }

    int64_t currentHigh = event->high;
    int64_t previousHigh = watcher->lastSeenHigh.load();

    if (currentHigh != previousHigh) {
        watcher->lastSeenHigh.store(currentHigh);

        uint64_t budgetBytes = 0;
        int64_t budget = -1; // LIMIT_IS_DISABLED
        MemoryBudgetResult res;
        if (watcher->eventMask == MEMORY_BUDGET_MANAGER_EVENT_PACKAGE) {
            res = MemoryBudgetManager_getPackageBudgetBytes(&budgetBytes);
        } else {
            res = MemoryBudgetManager_getProcessBudgetBytes(&budgetBytes);
        }
        if (res == MEMORY_BUDGET_RESULT_SUCCESS) {
            budget = static_cast<int64_t>(budgetBytes);
        }

        JNIEnv* env = nullptr;
        bool isAttached = false;
        if (watcher->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_4) != JNI_OK) {
            if (watcher->vm->AttachCurrentThread(&env, nullptr) == JNI_OK) {
                isAttached = true;
            }
        }

        if (env && watcher->javaWatcherGlobalRef) {
            env->CallVoidMethod(watcher->javaWatcherGlobalRef, gOverBudgetInfo.onOverBudget,
                                budget);
            if (isAttached) {
                watcher->vm->DetachCurrentThread();
            }
        }
    }

    std::unique_lock<std::mutex> lock(gWatchersMutex);
    auto it = gActiveWatchers.find(watcherId);
    if (it != gActiveWatchers.end()) {
        watcher->activeCallbacks--;
        if (watcher->deletePending && watcher->activeCallbacks == 0) {
            gActiveWatchers.erase(it);
            lock.unlock();
            deleteWatcher(nullptr, watcher);
            return;
        }
        watcher->cv.notify_all();
    }
}

static int64_t sampleInitialHigh(int32_t eventMask) {
    int fd = -1;
    if (eventMask == MEMORY_BUDGET_MANAGER_EVENT_PACKAGE) {
        fd = MemoryBudgetManager_getPackageMemoryEventsFd();
    } else if (eventMask == MEMORY_BUDGET_MANAGER_EVENT_PROCESS) {
        fd = MemoryBudgetManager_getProcessMemoryEventsFd();
    }

    int64_t initialHigh = 0;
    if (fd >= 0) {
        MemoryBudgetEvent initialEvent{};
        if (MemoryBudgetEvent_parseEvents(fd, &initialEvent) == 0) {
            initialHigh = initialEvent.high;
        }
        close(fd);
    }
    return initialHigh;
}

static jlong doRegisterWatcher(JNIEnv* env, jobject watcherObj, int32_t eventMask) {
    if (!watcherObj) {
        return 0;
    }

    int64_t initialHigh = sampleInitialHigh(eventMask);

    sp<Looper> looper = Looper::getForThread();
    if (!looper) {
        return 0;
    }

    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    jobject globalRef = env->NewGlobalRef(watcherObj);

    auto nativeWatcher =
            std::make_unique<NativeBudgetWatcher>(vm, globalRef, eventMask, initialHigh);
    nativeWatcher->looper = looper;

    uintptr_t watcherId = 0;
    {
        std::lock_guard<std::mutex> lock(gWatchersMutex);
        watcherId = gNextWatcherId++;
        nativeWatcher->id = watcherId;
        gActiveWatchers[watcherId] = nativeWatcher.get();
    }

    MemoryBudgetWatcher* watcher =
            MemoryBudgetWatcher_create(reinterpret_cast<ALooper*>(looper.get()), eventMask,
                                       /* debounce_millis */ 0, onEventsCallback,
                                       reinterpret_cast<void*>(watcherId));

    if (!watcher) {
        {
            std::lock_guard<std::mutex> lock(gWatchersMutex);
            gActiveWatchers.erase(watcherId);
        }
        deleteWatcher(env, nativeWatcher.release());
        return 0;
    }

    nativeWatcher->watcher = watcher;
    nativeWatcher.release();
    return static_cast<jlong>(watcherId);
}

static jlong android_app_MemoryBudgetManager_nativeGetPackageCurrentUsageBytes(JNIEnv* env,
                                                                               jobject clazz) {
    return static_cast<jlong>(MemoryBudgetManager_getPackageCurrentUsageBytes());
}

static jlong android_app_MemoryBudgetManager_nativeGetProcessCurrentUsageBytes(JNIEnv* env,
                                                                               jobject clazz) {
    return static_cast<jlong>(MemoryBudgetManager_getProcessCurrentUsageBytes());
}

static jlong android_app_MemoryBudgetManager_nativeRegisterPackageBudgetWatcher(JNIEnv* env,
                                                                                jobject clazz,
                                                                                jobject watcher) {
    return doRegisterWatcher(env, watcher, MEMORY_BUDGET_MANAGER_EVENT_PACKAGE);
}

static jlong android_app_MemoryBudgetManager_nativeRegisterProcessBudgetWatcher(JNIEnv* env,
                                                                                jobject clazz,
                                                                                jobject watcher) {
    return doRegisterWatcher(env, watcher, MEMORY_BUDGET_MANAGER_EVENT_PROCESS);
}

static void android_app_MemoryBudgetManager_nativeUnregisterBudgetWatcher(JNIEnv* env,
                                                                          jobject clazz,
                                                                          jlong ptr) {
    uintptr_t watcherId = static_cast<uintptr_t>(ptr);
    if (!watcherId) {
        return;
    }

    NativeBudgetWatcher* watcher = nullptr;
    MemoryBudgetWatcher* targetWatcher = nullptr;
    {
        std::unique_lock<std::mutex> lock(gWatchersMutex);
        auto it = gActiveWatchers.find(watcherId);
        if (it == gActiveWatchers.end()) {
            return;
        }
        watcher = it->second;
        if (watcher->destroyed) {
            return;
        }
        watcher->destroyed = true;
        targetWatcher = watcher->watcher;
        watcher->watcher = nullptr;
    }

    if (targetWatcher) {
        MemoryBudgetWatcher_destroy(targetWatcher);
    }

    bool isLooperThread = (watcher->looper && Looper::getForThread() == watcher->looper);
    bool shouldDelete = false;

    {
        std::unique_lock<std::mutex> lock(gWatchersMutex);
        if (watcher->activeCallbacks > 0) {
            if (isLooperThread) {
                watcher->deletePending = true;
            } else {
                watcher->cv.wait(lock, [&] { return watcher->activeCallbacks == 0; });
                shouldDelete = true;
                gActiveWatchers.erase(watcherId);
            }
        } else {
            shouldDelete = true;
            gActiveWatchers.erase(watcherId);
        }
    }

    if (shouldDelete) {
        deleteWatcher(env, watcher);
    }
}

static const JNINativeMethod gMethods[] = {
        {"nativeGetPackageCurrentUsageBytes", "()J",
         (void*)android_app_MemoryBudgetManager_nativeGetPackageCurrentUsageBytes},
        {"nativeGetProcessCurrentUsageBytes", "()J",
         (void*)android_app_MemoryBudgetManager_nativeGetProcessCurrentUsageBytes},
        {"nativeRegisterPackageBudgetWatcher",
         "(Landroid/app/MemoryBudgetManager$OnOverBudgetListener;)J",
         (void*)android_app_MemoryBudgetManager_nativeRegisterPackageBudgetWatcher},
        {"nativeRegisterProcessBudgetWatcher",
         "(Landroid/app/MemoryBudgetManager$OnOverBudgetListener;)J",
         (void*)android_app_MemoryBudgetManager_nativeRegisterProcessBudgetWatcher},
        {"nativeUnregisterBudgetWatcher", "(J)V",
         (void*)android_app_MemoryBudgetManager_nativeUnregisterBudgetWatcher},
        {"nativeGetPackageBudget", "()J", (void*)getPackageBudget},
        {"nativeGetProcessBudget", "()J", (void*)getProcessBudget},
};

static const char* kClassName = "android/app/MemoryBudgetManager";

int register_android_app_MemoryBudgetManager(JNIEnv* env) {
    jclass onOverBudgetListenerClazz =
            FindClassOrDie(env, "android/app/MemoryBudgetManager$OnOverBudgetListener");
    gOverBudgetInfo.onOverBudget =
            GetMethodIDOrDie(env, onOverBudgetListenerClazz, "onOverBudget", "(J)V");

    return RegisterMethodsOrDie(env, kClassName, gMethods, NELEM(gMethods));
}

} // namespace android
