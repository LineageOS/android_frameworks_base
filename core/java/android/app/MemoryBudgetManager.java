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

package android.app;

import static com.android.internal.annotations.VisibleForTesting.Visibility.PACKAGE;

import android.annotation.Hide;
import android.annotation.NonNull;
import android.os.RemoteException;

import com.android.internal.annotations.VisibleForTesting;

/**
 * This class is the client interface to memory budgets for applications and processes.  A memory
 * budget is a promise by the application or one of its processes that its memory requirements will
 * not exceed some limit.  The budget is not a hard limit: it can be exceeded but that will likely
 * cause processes to slow down as they try to release memory and drop below the budget limit.
 * <p>
 * A budget declaration is not a request for memory from the system, nor does the declaration
 * influence how the system allocates memory to a process.  Budgets allow an application to monitor
 * its own resource use.
 * <p>
 * There are two sets of limits on memory, in addition to the budgets managed through this
 * interface.  There are system limits and manifest budgets.  Budgets managed through this
 * interface may not exceed the system or manifest limits.  Any attempt to exceed the system or
 * manifest limits will result in an {@link IllegalArgumentException}.  However, the budget set
 * through this interface can be changed at any time, up or down, so long as the new value does
 * not exceed the system or manifest limits.
 * <p>
 * A budget must be positive; attempting to set a budget that is zero or negative will result in
 * an {@link IllegalArgumentException}.

 * <p>
 * A package (application) budget applies to all processes in the application, as a group.  A
 * process budget applies to a single process.  It is possible to set a large budget on a process
 * and a small budget on the package; the package budget dominates and the large process budget is
 * irrelevant.  This is not an error.
 */
@Hide
public final class MemoryBudgetManager {

    private final IMemoryBudgetService mService;

    @VisibleForTesting(visibility = PACKAGE)
    public MemoryBudgetManager(IMemoryBudgetService service) {
        mService = service;
    }

    /**
     * This value is returned by {@link #getPackageBudget()} and {@link #getProcessBudget()} if
     * there is no memory limit associated with the application or process, respectively.  This
     * value may not be passed to a function that sets a budget: use the clear functions instead.
     */
    public static final long LIMIT_IS_DISABLED = -1;

    /**
     * Sets the memory budget for the caller's application.  The budget applies to the cumulative
     * memory use by all processes within the application.  This does not affect any budgets for
     * processes within the application.
     *
     * @param budget declared budget, in bytes.
     * @throws IllegalArgumentException if the budget is invalid.
     * @throws SecurityException if the caller does not have the required permission
     */
    public void setPackageBudget(long budget) {
        int status;
        try {
            status = mService.setPackageBudget(budget);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (status != IMemoryBudgetService.STATUS_SUCCESS) {
            switch (status) {
                case IMemoryBudgetService.STATUS_ERROR_EXCEEDS_LIMIT:
                    // TODO: This isn't necessarily an error.
                    break;
                case IMemoryBudgetService.STATUS_ERROR_INVALID_ARGUMENT:
                    throw new IllegalArgumentException(
                            "invalid setPackageBudget argument: " + budget);
                case IMemoryBudgetService.STATUS_ERROR_PERMISSION_DENIED:
                    throw new SecurityException(
                            "setPackageBudget cannot be called from an isolated process");
                default:
                    break;
            }
        }
    }

    /**
     * Sets the memory budget for the caller's process.
     *
     * @param budget declared budget, in bytes.
     * @throws IllegalArgumentException if the budget is invalid.
     * @throws SecurityException if the caller does not have the required permission
     */
    public void setProcessBudget(long budget) {
        int status;
        try {
            status = mService.setProcessBudget(budget);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (status != IMemoryBudgetService.STATUS_SUCCESS) {
            switch (status) {
                case IMemoryBudgetService.STATUS_ERROR_EXCEEDS_LIMIT:
                    // TODO: This isn't necessarily an error.
                    break;
                case IMemoryBudgetService.STATUS_ERROR_INVALID_ARGUMENT:
                    throw new IllegalArgumentException(
                            "invalid setProcessBudget argument: " + budget);
                case IMemoryBudgetService.STATUS_ERROR_PERMISSION_DENIED:
                    throw new SecurityException(
                            "setProcessBudget cannot be called from an isolated process");
                default:
                    break;
            }
        }
    }

    /**
     * Removes the package budget, if any, for the caller's application.
     *
     * @throws SecurityException if the caller does not have the required permission
     */
    public void clearPackageBudget() {
        int status;
        try {
            status = mService.clearPackageBudget();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (status != IMemoryBudgetService.STATUS_SUCCESS) {
            switch (status) {
                case IMemoryBudgetService.STATUS_ERROR_PERMISSION_DENIED:
                    throw new SecurityException(
                            "clearPackageBudget cannot be called from an isolated process");
                default:
                    break;
            }
        }
    }

    /**
     * Removes the process budget, if any, for the caller's process.
     *
     * @throws SecurityException if the caller does not have the required permission
     */
    public void clearProcessBudget() {
        int status;
        try {
            status = mService.clearProcessBudget();
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (status != IMemoryBudgetService.STATUS_SUCCESS) {
            switch (status) {
                case IMemoryBudgetService.STATUS_ERROR_PERMISSION_DENIED:
                    throw new SecurityException(
                            "clearProcessBudget cannot be called from an isolated process");
                default:
                    break;
            }
        }
    }

    /**
     * Returns the budget for the caller's application.  The value returned will be the last value
     * set via {@link #setPackageBudget(long)}, if any, or the existing system or manifest limit, if
     * there is no package budget.
     *
     * @return memory limit for the caller's application; may return {@code LIMIT_IS_DISABLED}
     * @throws SecurityException if the caller does not have the required permission
     */
    public long getPackageBudget() {
        return nativeGetPackageBudget();
    }

    /**
     * Returns the budget for the caller's process.  The value returned will be the last value set
     * via {@link #setProcessBudget(long)}, if any, or the existing system or manifest limit, if
     * there is no process budget.
     *
     * @return memory limit for the caller's process; may return {@code LIMIT_IS_DISABLED}
     * @throws SecurityException if the caller does not have the required permission
     */
    public long getProcessBudget() {
        return nativeGetProcessBudget();
    }

    /**
     * The callback that is notified when a budget is exceeded.
     */
    public interface OverBudget {

        /**
         * This method is invoked when the application or process exceeds it budget.  This single
         * parameter is the budget that was exceeded.
         *
         * @param budget The budget (in bytes) that was exceeded.
         */
        void onOverBudget(long budget);
    }

    /**
     * Register to be notified if the caller's application exceeds its package budget.
     *
     * @param watcher The callback to be notified of an over-budget event.
     * @throws SecurityException if the caller is an isolated process.
     */
    public void registerPackageBudgetWatcher(@NonNull OverBudget watcher) {}

    /**
     * Register to notified if the caller's process exceeds its process budget.
     *
     * @param watcher The callback to be notified of an over-budget event.
     */
    public void registerProcessBudgetWatcher(@NonNull OverBudget watcher) {}

    /**
     * Unregister a package budget watcher.
     *
     * @param watcher The callback to be notified of an over-budget event.
     * @throws IllegalArgumentException if the callback is not registered.
     * @throws SecurityException if the caller is an isolated process.
     */
    public void unregisterPackageBudgetWatcher(@NonNull OverBudget watcher) {}

    /**
     * Unregister a process budget watcher.
     *
     * @param watcher The callback to be notified of an over-budget event.
     * @throws IllegalArgumentException if the callback is not registered.
     */
    public void unregisterProcessBudgetWatcher(@NonNull OverBudget watcher) {}

    // Native methods

    // Return the budget for the current process.
    private static native long nativeGetProcessBudget();

    // Return the budget for the current application.
    private static native long nativeGetPackageBudget();
}
