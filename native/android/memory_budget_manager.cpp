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

#define LOG_TAG "memorybudgetmanager"

#include <android-base/file.h>
#include <android-base/logging.h>
#include <android-base/stringprintf.h>
#include <android-base/unique_fd.h>
#include <android/memory_budget_manager.h>
#include <errno.h>
#include <fcntl.h>
#include <inttypes.h>
#include <limits.h>
#include <memory.h>
#include <processgroup/processgroup.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/types.h>
#include <unistd.h>
#include <utils/Log.h>

#include <chrono>
#include <condition_variable>
#include <mutex>
#include <string>
#include <unordered_map>

using android::base::ReadFdToString;
using android::base::StringPrintf;
using android::base::unique_fd;

static int getCgroupDirFd() {
    static int sCgroupDirFd = CgroupGetAttributePathFileDescriptor();
    LOG(DEBUG) << "getCgroupDirFd : " << sCgroupDirFd;
    return sCgroupDirFd;
}

static int64_t readBudgetValue(int fd) {
    std::string buffer;

    lseek(fd, 0, SEEK_SET);
    if (!ReadFdToString(fd, &buffer)) {
        return -EINVAL;
    }

    char* endptr;
    errno = 0;
    long long value = strtoll(buffer.c_str(), &endptr, 0);
    if (errno || endptr == buffer.c_str()) {
        return -EINVAL;
    }

    return (int64_t)value;
}

int64_t AMemoryBudgetManager_getPackageCurrentUsageBytes(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    int fd = openat(dirFd, "memory.current", O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return errno == ENOENT ? -ENOTSUP : -errno;
    }

    int64_t ret = readBudgetValue(fd);
    close(fd);
    return ret;
}

int64_t AMemoryBudgetManager_getProcessCurrentUsageBytes(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    std::string memcurrent_pid_path = StringPrintf("pid_%d/memory.current", getpid());
    int fd = openat(dirFd, memcurrent_pid_path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return errno == ENOENT ? -ENOTSUP : -errno;
    }

    int64_t ret = readBudgetValue(fd);
    close(fd);
    return ret;
}

int AMemoryBudgetManager_getPackageMemoryEventsFd(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    int fd = openat(dirFd, "memory.events", O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return errno == ENOENT ? -ENOTSUP : -errno;
    }
    return fd;
}

int AMemoryBudgetManager_getProcessMemoryEventsFd(void) {
    int dirFd = getCgroupDirFd();
    if (dirFd < 0) {
        return -EBADF;
    }

    std::string memevents_pid_path = StringPrintf("pid_%d/memory.events", getpid());
    int fd = openat(dirFd, memevents_pid_path.c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) {
        LOG(ERROR) << __func__ << " openat fails with " << strerror(errno);
        return errno == ENOENT ? -ENOTSUP : -errno;
    }

    return fd;
}

struct AMemoryBudgetWatcher {
    uintptr_t id;
    ALooper* looper;
    int fdMask;
    unsigned int debounceMillis;
    AMemoryBudgetWatcher_onEventsCallback userCallback;
    void* userData;
    unique_fd packageFd;
    unique_fd processFd;
    std::chrono::steady_clock::time_point packageLastTriggerTime;
    std::chrono::steady_clock::time_point processLastTriggerTime;

    // Synchronization state
    std::mutex mutex;
    std::condition_variable cv;
    int activeCallbacks{0};
    bool destroyed{false};
    bool deletePending{false};
};

// Global registry of active watchers to prevent dangling pointers.
static std::mutex gWatchersMutex;
static std::unordered_map<uintptr_t, AMemoryBudgetWatcher*> gActiveWatchers;
static uintptr_t gNextWatcherId = 1;

static void deleteWatcher(AMemoryBudgetWatcher* watcher) {
    ALooper_release(watcher->looper);
    delete watcher;
}

#define AMEMORY_BUDGET_MANAGER_EVENT_MASK \
    (AMEMORY_BUDGET_MANAGER_EVENT_PACKAGE | AMEMORY_BUDGET_MANAGER_EVENT_PROCESS)
static int memoryBudgetManagerLooperCallback(int fd, int events, void* data) {
    uintptr_t watcherId = (uintptr_t)data;
    AMemoryBudgetWatcher* watcher = nullptr;

    {
        std::lock_guard<std::mutex> lock(gWatchersMutex);
        auto it = gActiveWatchers.find(watcherId);
        if (it == gActiveWatchers.end()) {
            return 0;
        }
        watcher = it->second;
        watcher->activeCallbacks++;
    }

    int retval = 1;
    if ((events & ALOOPER_EVENT_HANGUP) ||
        ((events & ALOOPER_EVENT_ERROR) && !(events & ALOOPER_EVENT_INPUT))) {
        // we may have raced teardown
        LOG(INFO) << __func__ << " Looper callback error or hangup seen, events mask " << events;
        retval = 0;
        goto cleanup;
    }

    AMemoryBudgetEvent memevents;
    {
        int ret = AMemoryBudgetEvent_parseEvents(fd, &memevents);
        if (ret < 0) {
            LOG(ERROR) << __func__ << " Parse error " << strerror(-ret);
            retval = 1;
            goto cleanup;
        }
    }

    {
        std::chrono::steady_clock::time_point lastTriggerTime;
        int32_t fd_mask;
        if (fd == watcher->packageFd.get()) {
            fd_mask = AMEMORY_BUDGET_MANAGER_EVENT_PACKAGE;
            lastTriggerTime = watcher->packageLastTriggerTime;
        } else {
            fd_mask = AMEMORY_BUDGET_MANAGER_EVENT_PROCESS;
            lastTriggerTime = watcher->processLastTriggerTime;
        }

        bool shouldTrigger = true;
        if (watcher->debounceMillis > 0) {
            auto now = std::chrono::steady_clock::now();
            auto duration =
                    std::chrono::duration_cast<std::chrono::milliseconds>(now - lastTriggerTime)
                            .count();
            if (duration < watcher->debounceMillis) {
                shouldTrigger = false;
            } else {
                if (fd_mask == AMEMORY_BUDGET_MANAGER_EVENT_PACKAGE) {
                    watcher->packageLastTriggerTime = now;
                } else {
                    watcher->processLastTriggerTime = now;
                }
            }
        }

        if (shouldTrigger) {
            watcher->userCallback(fd_mask, &memevents, watcher->userData);
        }
    }

cleanup:
    std::unique_lock<std::mutex> lock(gWatchersMutex);
    auto it = gActiveWatchers.find(watcherId);
    if (it != gActiveWatchers.end()) {
        watcher->activeCallbacks--;
        if (watcher->deletePending && watcher->activeCallbacks == 0) {
            gActiveWatchers.erase(it);
            lock.unlock();
            deleteWatcher(watcher);
            return 0;
        }
        watcher->cv.notify_all();
    }
    return retval;
}

AMemoryBudgetWatcher* _Nullable AMemoryBudgetWatcher_create(
        ALooper* _Nonnull looper, int32_t event_mask, uint32_t debounce_millis,
        AMemoryBudgetWatcher_onEventsCallback _Nonnull callback, void* _Nullable userdata) {
    LOG_ALWAYS_FATAL_IF(looper == nullptr, "nullptr passed as looper argument");
    LOG_ALWAYS_FATAL_IF(callback == nullptr, "nullptr passed as callback argument");

    if (event_mask == 0 || event_mask & ~AMEMORY_BUDGET_MANAGER_EVENT_MASK) {
        LOG(ERROR) << __func__ << " invalid event mask " << event_mask;
        return nullptr;
    }

    auto watcher = std::make_unique<AMemoryBudgetWatcher>();
    if (watcher == nullptr) {
        LOG(ERROR) << __func__ << " malloc failure";
        return nullptr;
    }

    watcher->looper = looper;
    watcher->fdMask = event_mask;
    watcher->debounceMillis = debounce_millis;
    watcher->userCallback = callback;
    watcher->userData = userdata;
    watcher->packageLastTriggerTime = std::chrono::steady_clock::time_point();
    watcher->processLastTriggerTime = std::chrono::steady_clock::time_point();

    // 1. Open all file descriptors first.
    if (event_mask & AMEMORY_BUDGET_MANAGER_EVENT_PACKAGE) {
        int fd = AMemoryBudgetManager_getPackageMemoryEventsFd();
        if (fd < 0) {
            return nullptr;
        }
        watcher->packageFd.reset(fd);
    }

    if (event_mask & AMEMORY_BUDGET_MANAGER_EVENT_PROCESS) {
        int fd = AMemoryBudgetManager_getProcessMemoryEventsFd();
        if (fd < 0) {
            return nullptr;
        }
        watcher->processFd.reset(fd);
    }

    // 2. Publish the watcher in the active watchers registry.
    {
        std::lock_guard<std::mutex> lock(gWatchersMutex);
        watcher->id = gNextWatcherId++;
        gActiveWatchers[watcher->id] = watcher.get();
    }
    uintptr_t watcherId = watcher->id;

    // 3. Acquire looper reference before registering FDs.
    ALooper_acquire(looper);

    // 4. Register FDs with the looper. If registration fails, use destroy() to tear down safely.
    if (watcher->packageFd.ok()) {
        if (ALooper_addFd(looper, watcher->packageFd.get(), ALOOPER_POLL_CALLBACK,
                          ALOOPER_EVENT_INPUT, memoryBudgetManagerLooperCallback,
                          (void*)watcherId) != 1) {
            AMemoryBudgetWatcher_destroy(watcher.release());
            return nullptr;
        }
    }

    if (watcher->processFd.ok()) {
        if (ALooper_addFd(looper, watcher->processFd.get(), ALOOPER_POLL_CALLBACK,
                          ALOOPER_EVENT_INPUT, memoryBudgetManagerLooperCallback,
                          (void*)watcherId) != 1) {
            AMemoryBudgetWatcher_destroy(watcher.release());
            return nullptr;
        }
    }

    return watcher.release();
}

void AMemoryBudgetWatcher_destroy(AMemoryBudgetWatcher* _Nonnull watcher) {
    LOG_ALWAYS_FATAL_IF(watcher == nullptr, "nullptr passed as watcher argument");

    // Unregister FDs from the looper immediately to prevent any future callback dispatches.
    if (watcher->packageFd.ok()) {
        ALooper_removeFd(watcher->looper, watcher->packageFd.get());
    }
    if (watcher->processFd.ok()) {
        ALooper_removeFd(watcher->looper, watcher->processFd.get());
    }

    uintptr_t watcherId = watcher->id;
    bool isLooperThread = (ALooper_forThread() == watcher->looper);
    bool shouldDelete = false;

    {
        std::unique_lock<std::mutex> lock(gWatchersMutex);
        watcher->destroyed = true;

        if (watcher->activeCallbacks > 0) {
            if (isLooperThread) {
                // Reentrant destruction: destroy is called from inside the callback itself.
                // Deleting the watcher immediately would crash the callback on return,
                // so we defer deletion until the callback exits.
                watcher->deletePending = true;
            } else {
                // Multi-threaded destruction: destroy is called from another thread while the
                // callback is currently running on the looper thread. Wait until it finishes.
                watcher->cv.wait(lock, [&] { return watcher->activeCallbacks == 0; });
                shouldDelete = true;
                gActiveWatchers.erase(watcherId);
            }
        } else {
            // Callback is not running; safe to delete the watcher immediately.
            shouldDelete = true;
            gActiveWatchers.erase(watcherId);
        }
    }

    if (shouldDelete) {
        deleteWatcher(watcher);
    }
}

int AMemoryBudgetEvent_parseEvents(int fd, AMemoryBudgetEvent* _Nonnull out_event) {
    LOG_ALWAYS_FATAL_IF(out_event == nullptr, "nullptr passed as out_event argument");

    out_event->low = 0;
    out_event->high = 0;
    out_event->max = 0;
    out_event->oom = 0;
    out_event->oom_kill = 0;
    out_event->oom_group_kill = 0;

    std::string buffer;

    lseek(fd, 0, SEEK_SET);
    if (!ReadFdToString(fd, &buffer)) {
        return -EBADF;
    }

    errno = 0;
    int ret = sscanf(buffer.c_str(),
                     "low %" SCNu64 " high %" SCNu64 " max %" SCNu64 " oom %" SCNu64
                     " oom_kill %" SCNu64 " oom_group_kill %" SCNu64,
                     &out_event->low, &out_event->high, &out_event->max, &out_event->oom,
                     &out_event->oom_kill, &out_event->oom_group_kill);
    if (ret != 6) {
        LOG(ERROR) << __func__ << " parse of memory.events fails with only " << ret
                   << " events instead of 6";
        return -EINVAL;
    } else if (errno != 0) {
        LOG(ERROR) << __func__ << " parse of memory.events fails with " << strerror(errno);
        return -errno;
    }
    return 0;
}
