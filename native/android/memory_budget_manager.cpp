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

#include <android/memory_budget_manager.h>
#include <android/memory_budget_manager_private.h>

int64_t AMemoryBudgetManager_getPackageCurrentUsageBytes(void) {
    return MemoryBudgetManager_getPackageCurrentUsageBytes();
}

int64_t AMemoryBudgetManager_getProcessCurrentUsageBytes(void) {
    return MemoryBudgetManager_getProcessCurrentUsageBytes();
}

int AMemoryBudgetManager_getPackageMemoryEventsFd(void) {
    return MemoryBudgetManager_getPackageMemoryEventsFd();
}

int AMemoryBudgetManager_getProcessMemoryEventsFd(void) {
    return MemoryBudgetManager_getProcessMemoryEventsFd();
}

AMemoryBudgetWatcher* AMemoryBudgetWatcher_create(ALooper* looper, int32_t event_mask,
                                                  uint32_t debounce_millis,
                                                  AMemoryBudgetWatcher_onEventsCallback callback,
                                                  void* userdata) {
    return reinterpret_cast<AMemoryBudgetWatcher*>(
            MemoryBudgetWatcher_create(looper, event_mask, debounce_millis,
                                       reinterpret_cast<MemoryBudgetWatcher_onEventsCallback>(
                                               callback),
                                       userdata));
}

void AMemoryBudgetWatcher_destroy(AMemoryBudgetWatcher* watcher) {
    MemoryBudgetWatcher_destroy(reinterpret_cast<MemoryBudgetWatcher*>(watcher));
}

int AMemoryBudgetEvent_parseEvents(int fd, AMemoryBudgetEvent* out_event) {
    return MemoryBudgetEvent_parseEvents(fd, reinterpret_cast<MemoryBudgetEvent*>(out_event));
}

const char* AMemoryBudgetManager_resultToString(AMemoryBudgetResult result) {
    return MemoryBudgetManager_resultToString(static_cast<MemoryBudgetResult>(result));
}

AMemoryBudgetResult AMemoryBudgetManager_setPackageBudgetBytes(uint64_t budget_bytes) {
    return static_cast<AMemoryBudgetResult>(
            MemoryBudgetManager_setPackageBudgetBytes(budget_bytes));
}

AMemoryBudgetResult AMemoryBudgetManager_setProcessBudgetBytes(uint64_t budget_bytes) {
    return static_cast<AMemoryBudgetResult>(
            MemoryBudgetManager_setProcessBudgetBytes(budget_bytes));
}

AMemoryBudgetResult AMemoryBudgetManager_getPackageBudgetBytes(uint64_t* budget_bytes) {
    return static_cast<AMemoryBudgetResult>(
            MemoryBudgetManager_getPackageBudgetBytes(budget_bytes));
}

AMemoryBudgetResult AMemoryBudgetManager_getProcessBudgetBytes(uint64_t* budget_bytes) {
    return static_cast<AMemoryBudgetResult>(
            MemoryBudgetManager_getProcessBudgetBytes(budget_bytes));
}

AMemoryBudgetResult AMemoryBudgetManager_clearPackageBudget(void) {
    return static_cast<AMemoryBudgetResult>(MemoryBudgetManager_clearPackageBudget());
}

AMemoryBudgetResult AMemoryBudgetManager_clearProcessBudget(void) {
    return static_cast<AMemoryBudgetResult>(MemoryBudgetManager_clearProcessBudget());
}
