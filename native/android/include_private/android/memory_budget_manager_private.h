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

#ifndef ANDROID_MEMORY_BUDGET_MANAGER_PRIVATE_H
#define ANDROID_MEMORY_BUDGET_MANAGER_PRIVATE_H

#include <android/looper.h>
#include <stdint.h>
#include <sys/cdefs.h>

__BEGIN_DECLS

typedef enum __attribute__((flag_enum)) MemoryBudgetWatcherEventMask : int32_t {
    MEMORY_BUDGET_MANAGER_EVENT_PACKAGE = 1 << 0,
    MEMORY_BUDGET_MANAGER_EVENT_PROCESS = 1 << 1
} MemoryBudgetWatcherEventMask;

typedef struct MemoryBudgetEvent {
    int64_t low;
    int64_t high;
    int64_t max;
    int64_t oom;
    int64_t oom_kill;
    int64_t oom_group_kill;
} MemoryBudgetEvent;

typedef struct MemoryBudgetWatcher MemoryBudgetWatcher;

typedef void (*MemoryBudgetWatcher_onEventsCallback)(int32_t event_mask,
                                                     const MemoryBudgetEvent* _Nonnull event,
                                                     void* _Nullable userdata);

typedef enum MemoryBudgetResult : int32_t {
    MEMORY_BUDGET_RESULT_SUCCESS = 0,
    MEMORY_BUDGET_RESULT_LIMIT_IS_DISABLED = -1,
    MEMORY_BUDGET_RESULT_ERROR_INVALID_ARGUMENT = -2,
    MEMORY_BUDGET_RESULT_ERROR_PERMISSION_DENIED = -3,
    MEMORY_BUDGET_RESULT_ERROR_EXCEEDS_LIMIT = -4,
    MEMORY_BUDGET_RESULT_ERROR_READING_BUDGET = -5,
} MemoryBudgetResult;

int64_t MemoryBudgetManager_getPackageCurrentUsageBytes(void);

int64_t MemoryBudgetManager_getProcessCurrentUsageBytes(void);

int MemoryBudgetManager_getPackageMemoryEventsFd(void);

int MemoryBudgetManager_getProcessMemoryEventsFd(void);

MemoryBudgetWatcher* _Nullable MemoryBudgetWatcher_create(
        ALooper* _Nonnull looper, int32_t event_mask, uint32_t debounce_millis,
        MemoryBudgetWatcher_onEventsCallback _Nonnull callback, void* _Nullable userdata);

void MemoryBudgetWatcher_destroy(MemoryBudgetWatcher* _Nonnull watcher);

int MemoryBudgetEvent_parseEvents(int fd, MemoryBudgetEvent* _Nonnull out_event);

const char* _Nonnull MemoryBudgetManager_resultToString(MemoryBudgetResult result);

MemoryBudgetResult MemoryBudgetManager_setPackageBudgetBytes(uint64_t budget_bytes);

MemoryBudgetResult MemoryBudgetManager_setProcessBudgetBytes(uint64_t budget_bytes);

MemoryBudgetResult MemoryBudgetManager_getPackageBudgetBytes(uint64_t* _Nonnull budget_bytes);

MemoryBudgetResult MemoryBudgetManager_getProcessBudgetBytes(uint64_t* _Nonnull budget_bytes);

MemoryBudgetResult MemoryBudgetManager_clearPackageBudget(void);

MemoryBudgetResult MemoryBudgetManager_clearProcessBudget(void);

__END_DECLS

#endif // ANDROID_MEMORY_BUDGET_MANAGER_PRIVATE_H
