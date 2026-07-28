/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package android.app;

/** @hide */
interface IMemoryBudgetService {

    // LINT.IfChange
    /** Operation completed successfully. */
    const int STATUS_SUCCESS = 0;

    /** Memory limit is disabled. */
    const int STATUS_LIMIT_IS_DISABLED = -1;

    /** Invalid argument passed (e.g., negative budget value). */
    const int STATUS_ERROR_INVALID_ARGUMENT = -2;

    /** The caller does not have the required permissions to set the budget. */
    const int STATUS_ERROR_PERMISSION_DENIED = -3;

    /** The requested budget exceeds either the manifest or physical system memory limit. */
    const int STATUS_ERROR_EXCEEDS_LIMIT = -4;

    /** Error reading the package or process budget. */
    const int STATUS_ERROR_READING_BUDGET = -5;
    // LINT.ThenChange(//frameworks/native/include/android/memory_budget_manager.h:AMemoryBudgetResult)

    int setPackageBudget(long budgetBytes);
    int setProcessBudget(long budgetBytes);
    int clearPackageBudget();
    int clearProcessBudget();
}
