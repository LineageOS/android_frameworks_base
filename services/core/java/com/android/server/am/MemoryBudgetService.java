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

package com.android.server.am;

import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.PermissionManuallyEnforced;
import android.app.IMemoryBudgetService;
import android.os.Binder;
import android.os.Process;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * System binder service implementation for managing application dynamic memory budgets.
 *
 * <p>Exposes IPC methods to allow client applications to configure or clear memory limits
 * on a per-package or per-process basis. Delegates budget operations to {@link MemoryLimiter}
 * after validating caller privileges (e.g., prohibiting calls originating from isolated processes)
 * and managing binder identity resets.
 */
@android.annotation.Hide
public class MemoryBudgetService extends IMemoryBudgetService.Stub {

    // LINT.IfChange(MemoryBudgetStatus)
    /** Operation completed successfully. */
    public static final int STATUS_SUCCESS = 0;

    /** Memory limit is disabled. */
    public static final int STATUS_LIMIT_IS_DISABLED = -1;

    /** Invalid argument passed (e.g., negative budget value). */
    public static final int STATUS_ERROR_INVALID_ARGUMENT = -2;

    /** The caller does not have the required permissions to set the budget. */
    public static final int STATUS_ERROR_PERMISSION_DENIED = -3;

    /** The requested budget exceeds either the manifest or physical system memory limit. */
    public static final int STATUS_ERROR_EXCEEDS_LIMIT = -4;

    /** Error reading the package or process budget. */
    public static final int STATUS_ERROR_READING_BUDGET = -5;

    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = { "STATUS_" }, value = {
        STATUS_SUCCESS,
        STATUS_LIMIT_IS_DISABLED,
        STATUS_ERROR_INVALID_ARGUMENT,
        STATUS_ERROR_PERMISSION_DENIED,
        STATUS_ERROR_EXCEEDS_LIMIT,
        STATUS_ERROR_READING_BUDGET,
    })
    public @interface MemoryBudgetStatus {}
    // LINT.ThenChange(
    // //frameworks/native/include/android/memory_budget_manager.h:AMemoryBudgetResult)

    MemoryLimiter mMemoryLimiter;

    MemoryBudgetService(@NonNull MemoryLimiter limiter) {
        mMemoryLimiter = limiter;
    }

    @Override
    @PermissionManuallyEnforced
    public int setPackageBudget(long budgetBytes) {
        final int callingUid = Binder.getCallingUid();

        if (Process.isIsolatedUid(callingUid)) {
            return STATUS_ERROR_PERMISSION_DENIED;
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            mMemoryLimiter.setPackageBudget(callingUid, budgetBytes);
        } catch (MemoryLimiter.InvalidLimitsException e) {
            return STATUS_ERROR_EXCEEDS_LIMIT;
        } catch (IllegalArgumentException e) {
            return STATUS_ERROR_INVALID_ARGUMENT;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return STATUS_SUCCESS;
    }

    @Override
    @PermissionManuallyEnforced
    public int setProcessBudget(long budgetBytes) {
        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();

        if (Process.isIsolatedUid(callingUid)) {
            return STATUS_ERROR_PERMISSION_DENIED;
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            mMemoryLimiter.setProcessBudget(callingPid, callingUid, budgetBytes);
        } catch (MemoryLimiter.InvalidLimitsException e) {
            return STATUS_ERROR_EXCEEDS_LIMIT;
        } catch (IllegalArgumentException e) {
            return STATUS_ERROR_INVALID_ARGUMENT;
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return STATUS_SUCCESS;
    }

    @Override
    @PermissionManuallyEnforced
    public int clearPackageBudget() {
        final int callingUid = Binder.getCallingUid();

        if (Process.isIsolatedUid(callingUid)) {
            return STATUS_ERROR_PERMISSION_DENIED;
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            mMemoryLimiter.clearPackageBudget(callingUid);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return STATUS_SUCCESS;
    }

    @Override
    @PermissionManuallyEnforced
    public int clearProcessBudget() {
        final int callingPid = Binder.getCallingPid();
        final int callingUid = Binder.getCallingUid();

        if (Process.isIsolatedUid(callingUid)) {
            return STATUS_ERROR_PERMISSION_DENIED;
        }

        final long identity = Binder.clearCallingIdentity();
        try {
            mMemoryLimiter.clearProcessBudget(callingPid, callingUid);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return STATUS_SUCCESS;
    }
}
