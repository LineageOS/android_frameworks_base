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

import static android.app.Flags.FLAG_MEMORY_BUDGETS_ENABLED;

import static com.android.internal.annotations.VisibleForTesting.Visibility.PACKAGE;

import android.annotation.FlaggedApi;
import android.annotation.Hide;
import android.annotation.IntRange;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.RemoteException;
import android.system.OsConstants;

import com.android.internal.annotations.VisibleForTesting;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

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
 * The memory usage tracked against these budgets includes:
 * <ul>
 * <li>Anonymous allocations, most commonly the Java heap and native heap.</li>
 * <li>File-backed pages (such as files mapped into memory or cached by the process).</li>
 * </ul>
 * In the case of memory shared between processes (e.g., shared memory segments), the usage is
 * charged to the first process that maps or allocates it.
 * <p>
 * The tracked memory usage does <em>not</em> include native graphics buffers or DMA-BUFs.
 * <p>
 * There are two sets of limits on memory, in addition to the budgets managed through this
 * interface.  There are system limits and manifest budgets (declared via {@code <memory-budget>}
 * in the manifest).  Budgets managed through this interface may not exceed the system or manifest
 * limits.  Any attempt to exceed the system or manifest limits will result in an
 * {@link IllegalArgumentException}.  However, the budget set through this interface can be
 * changed at any time, up or down, so long as the new value does not exceed the system or
 * manifest limits.
 * <p>
 * A budget must be positive; attempting to set a budget that is zero or negative will result in
 * an {@link IllegalArgumentException}.
 * <p>
 * A package (application) budget applies to all processes in the application as a group
 * (specifically, all processes running under the application's UID). If the application
 * shares a UID with other applications, the budget applies to the aggregate usage of all
 * processes running under that shared UID.
 * <p>
 * A process budget applies to a single process.  It is possible to set a large budget on a process
 * and a small budget on the package; the package budget dominates and the large process budget is
 * irrelevant.  This is not an error.
 * <p>
 * The primary interfaces provided by this class are:
 * <ul>
 * <li><b>Memory Budget Configuration:</b>
 * <ul>
 * <li>{@link #setPackageBudgetBytes(long)} / {@link #clearPackageBudget()} - Sets or
 * clears the memory budget for the application.</li>
 * <li>{@link #setProcessBudgetBytes(long)} / {@link #clearProcessBudget()} - Sets or
 * clears the memory budget for the calling process.</li>
 * </ul>
 * </li>
 * <li><b>Memory Budget Queries:</b>
 * <ul>
 * <li>{@link #getPackageBudgetBytes()} - Returns the current budget for the application.</li>
 * <li>{@link #getProcessBudgetBytes()} - Returns the current budget for the calling process.</li>
 * </ul>
 * </li>
 * <li><b>Memory Usage Queries:</b>
 * <ul>
 * <li>{@link #getPackageCurrentUsageBytes()} - Returns the aggregate memory
 * usage across all processes in the application package.</li>
 * <li>{@link #getProcessCurrentUsageBytes()} - Returns the memory usage for the
 * caller's specific process.</li>
 * </ul>
 * </li>
 * <li><b>Over-Budget Event Monitoring:</b>
 * <ul>
 * <li>{@link OnOverBudgetListener} - Callback interface notified when memory usage
 * exceeds a budget threshold.</li>
 * <li>{@link #registerPackageOverBudgetListener(Looper, OnOverBudgetListener)} /
 * {@link #unregisterPackageOverBudgetListener(OnOverBudgetListener)} - Registers or
 * unregisters listeners for package-level budget breaches.</li>
 * <li>{@link #registerProcessOverBudgetListener(Looper, OnOverBudgetListener)} /
 * {@link #unregisterProcessOverBudgetListener(OnOverBudgetListener)} - Registers or
 * unregisters listeners for process-level budget breaches.</li>
 * </ul>
 * </li>
 * </ul>
 */
@FlaggedApi(FLAG_MEMORY_BUDGETS_ENABLED)
public final class MemoryBudgetManager {

    private final IMemoryBudgetService mService;

    @VisibleForTesting(visibility = PACKAGE)
    @Hide
    public MemoryBudgetManager(IMemoryBudgetService service) {
        mService = service;
    }

    /**
     * This value is returned by {@link #getPackageBudgetBytes()} and
     * {@link #getProcessBudgetBytes()} if there is no memory limit associated with the application
     * or process, respectively.  This value may not be passed to a function that sets a budget: use
     * the clear functions instead.
     */
    public static final long LIMIT_IS_DISABLED = -1;

    /**
     * Sets the memory budget for the caller's application.  The budget applies to the cumulative
     * memory use by all processes within the application.  This does not affect any budgets for
     * processes within the application.
     *
     * @param budgetBytes declared budget, in bytes.
     * @throws IllegalArgumentException if the budget is invalid.
     * @throws SecurityException if the caller is not allowed to set budgets, such as from an
     * isolated process
     */
    public void setPackageBudgetBytes(@IntRange(from = 0) long budgetBytes) {
        int status;
        try {
            status = mService.setPackageBudget(budgetBytes);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (status != IMemoryBudgetService.STATUS_SUCCESS) {
            switch (status) {
                case IMemoryBudgetService.STATUS_ERROR_EXCEEDS_LIMIT:
                    throw new IllegalArgumentException(
                            "budgetBytes " + budgetBytes + " exceeds system or manifest limits");
                case IMemoryBudgetService.STATUS_ERROR_INVALID_ARGUMENT:
                    throw new IllegalArgumentException(
                            "invalid setPackageBudgetBytes argument: " + budgetBytes);
                case IMemoryBudgetService.STATUS_ERROR_PERMISSION_DENIED:
                    throw new SecurityException(
                            "setPackageBudgetBytes cannot be called from an isolated process");
                default:
                    break;
            }
        }
    }

    /**
     * Sets the memory budget for the caller's process.
     *
     * @param budgetBytes declared budget, in bytes.
     * @throws IllegalArgumentException if the budget is invalid.
     * @throws SecurityException if the caller is not allowed to set budgets, such as from an
     * isolated process
     */
    public void setProcessBudgetBytes(@IntRange(from = 0) long budgetBytes) {
        int status;
        try {
            status = mService.setProcessBudget(budgetBytes);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
        if (status != IMemoryBudgetService.STATUS_SUCCESS) {
            switch (status) {
                case IMemoryBudgetService.STATUS_ERROR_EXCEEDS_LIMIT:
                    throw new IllegalArgumentException(
                            "budgetBytes " + budgetBytes + " exceeds system or manifest limits");
                case IMemoryBudgetService.STATUS_ERROR_INVALID_ARGUMENT:
                    throw new IllegalArgumentException(
                            "invalid setProcessBudgetBytes argument: " + budgetBytes);
                case IMemoryBudgetService.STATUS_ERROR_PERMISSION_DENIED:
                    throw new SecurityException(
                            "setProcessBudgetBytes cannot be called from an isolated process");
                default:
                    break;
            }
        }
    }

    /**
     * Removes the package budget, if any, for the caller's application. Any manifest budget
     * or system limit that was masked by the package budget is resumed.
     *
     * @throws SecurityException if the caller is not allowed to set budgets, such as from an
     * isolated process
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
     * Removes the process budget, if any, for the caller's process. Any manifest budget
     * or system limit that was masked by the process budget is resumed.
     *
     * @throws SecurityException if the caller is not allowed to set budgets, such as from an
     * isolated process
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
     * set via {@link #setPackageBudgetBytes(long)}, if any, or the existing system or manifest
     * limit, if there is no package budget.
     *
     * @return memory limit for the caller's application in bytes; may return
     * {@code LIMIT_IS_DISABLED}
     */
    public long getPackageBudgetBytes() {
        return nativeGetPackageBudget();
    }

    /**
     * Returns the budget for the caller's process.  The value returned will be the last value set
     * via {@link #setProcessBudgetBytes(long)}, if any, or the existing system or manifest limit,
     * if there is no process budget.
     *
     * @return memory limit for the caller's process in bytes; may return
     * {@code LIMIT_IS_DISABLED}
     */
    public long getProcessBudgetBytes() {
        return nativeGetProcessBudget();
    }

    /**
     * Returns the aggregate memory usage across all processes running under the caller's
     * application UID.
     *
     * @return the current memory usage in bytes.
     *
     * @throws SecurityException             if the caller is an isolated process
     *                                       or access to the underlying memory
     *                                       tracking system is unavailable.
     * @throws NumberFormatException         if there is an error parsing the current usage
     *                                       value from the underlying memory tracking system.
     * @throws UnsupportedOperationException if memory budgets are not supported.
     */
    public long getPackageCurrentUsageBytes() {
        if (Process.isIsolated()) {
            throw new SecurityException("Isolated processes cannot query package memory usage.");
        }
        long budgetBytes = nativeGetPackageCurrentUsageBytes();
        if (budgetBytes >= 0) {
            return budgetBytes;
        } else {
            int errno = (int) (-1 * budgetBytes);
            if (errno == OsConstants.EINVAL) {
                throw new NumberFormatException("Error parsing underlying memory tracking data");
            } else if (errno == OsConstants.EBADF) {
                throw new SecurityException("Unable to access underlying memory tracking system.");
            } else {
                // catches -ENOTSUP
                throw new UnsupportedOperationException(
                        "Memory budgets are not supported on this device.");
            }
        }
    }

    /**
     * Returns the current memory usage for the caller's process.
     *
     * @return the current memory usage in bytes.
     *
     * @throws SecurityException             if access to the underlying memory
     *                                       tracking system is unavailable.
     * @throws NumberFormatException         if there is an error parsing the current usage
     *                                       value from the underlying memory tracking system.
     * @throws UnsupportedOperationException if memory budgets are not supported.
     */
    public long getProcessCurrentUsageBytes() {
        long budgetBytes = nativeGetProcessCurrentUsageBytes();
        if (budgetBytes >= 0) {
            return budgetBytes;
        } else {
            int errno = (int) (-1 * budgetBytes);
            if (errno == OsConstants.EINVAL) {
                throw new NumberFormatException("Error parsing underlying memory tracking data");
            } else if (errno == OsConstants.EBADF) {
                throw new SecurityException("Unable to access underlying memory tracking system.");
            } else {
                // catches -ENOTSUP
                throw new UnsupportedOperationException(
                        "Memory budgets are not supported on this device.");
            }
        }
    }

    /**
     * The callback that is notified when a budget is exceeded.
     */
    public interface OnOverBudgetListener {

        /**
         * Invoked when the application or process exceeds it budget.
         *
         * @param budget budget (in bytes) that was exceeded.
         */
        void onOverBudget(long budget);
    }

    private final Map<OnOverBudgetListener, Long> mPackageWatchers = new HashMap<>();
    private final Map<OnOverBudgetListener, Long> mProcessWatchers = new HashMap<>();
    /*
     * The following Maps help us avoid racing setup on a Looper with
     * teardown from another thread.
     */
    private final Map<OnOverBudgetListener, WeakReference<Looper>> mPackageWatcherLooper =
            new HashMap<>();
    private final Map<OnOverBudgetListener, WeakReference<Looper>> mProcessWatcherLooper =
            new HashMap<>();

    private void registerPackageOverBudgetListenerUnchecked(OnOverBudgetListener listener) {
        synchronized (mPackageWatchers) {
            if (mPackageWatchers.containsKey(listener)) {
                throw new IllegalStateException("Package listener is already registered.");
            }
            long ptr = nativeRegisterPackageBudgetWatcher(listener);
            if (ptr == 0) {
                throw new IllegalStateException("Failed to register package budget listener");
            } else {
                mPackageWatchers.put(listener, ptr);
            }
        }
    }

    /**
     * Registers to be notified if the caller's application exceeds its package
     * budget. The package budget is based on the aggregate memory usage of all processes
     * running under the same UID. An over-budget event can be triggered by memory allocations in
     * any of these processes.
     * <p>
     * An OnOverBudgetListener callback can only be registered once.
     *
     * @param looper   {@link OnOverBudgetListener} callbacks will be dispatched on
     *                 this Looper's thread. If {@code null}, the looper from
     *                 Looper.getMainLooper() will be used.
     *
     * @param listener callback to be notified of an over-budget event.
     *
     * @throws SecurityException        if the caller is an isolated process.
     * @throws IllegalArgumentException if a looper is not provided and one can't
     *                                  be found on the current thread.
     * @throws IllegalStateException    if registration fails
     */
    // Looper is required to listen to FD events.
    @SuppressLint("ExecutorRegistration")
    public void registerPackageOverBudgetListener(@Nullable Looper looper,
            @NonNull OnOverBudgetListener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");
        if (Process.isIsolated()) {
            throw new SecurityException(
                    "Isolated processes cannot receive package over-budget events.");
        }
        if (looper == null) {
            looper = Looper.getMainLooper();
        }
        synchronized (mPackageWatcherLooper) {
            mPackageWatcherLooper.put(listener, new WeakReference<>(looper));
        }
        if (looper.isCurrentThread()) {
            try {
                registerPackageOverBudgetListenerUnchecked(listener);
            } catch (Throwable t) {
                synchronized (mPackageWatcherLooper) {
                    mPackageWatcherLooper.remove(listener);
                }
                throw t;
            }
        } else {
            // Native registration captures the current thread's Looper,
            // so we must post the work to another thread.
            boolean posted = new Handler(looper).post(() -> {
                try {
                    registerPackageOverBudgetListenerUnchecked(listener);
                } catch (Throwable t) {
                    synchronized (mPackageWatcherLooper) {
                        mPackageWatcherLooper.remove(listener);
                    }
                    throw t;
                }
            });
            if (!posted) {
                synchronized (mPackageWatcherLooper) {
                    mPackageWatcherLooper.remove(listener);
                }
                throw new IllegalStateException(
                        "Failed to post package budget listener registration to looper.");
            }
        }
    }

    private void registerProcessOverBudgetListenerUnchecked(OnOverBudgetListener listener) {
        synchronized (mProcessWatchers) {
            if (mProcessWatchers.containsKey(listener)) {
                throw new IllegalStateException("Process listener is already registered.");
            }
            long ptr = nativeRegisterProcessBudgetWatcher(listener);
            if (ptr == 0) {
                throw new IllegalStateException("Failed to register process budget listener");
            } else {
                mProcessWatchers.put(listener, ptr);
            }
        }
    }

    /**
     * Registers to be notified if the caller's process exceeds its process budget.
     * This listener will only be notified of breaches due to memory allocations within the
     * calling process.
     * <p>
     * An OnOverBudgetListener callback can only be registered once.
     *
     * @param looper   {@link OnOverBudgetListener} callbacks will be dispatched on
     *                 this Looper's thread. If {@code null}, the looper from
     *                 Looper.getMainLooper() will be used.
     *
     * @param listener callback to be notified of an over-budget event.
     *
     * @throws IllegalArgumentException if a looper is not provided and one can't
     *                                  be found on the current thread.
     * @throws IllegalStateException    if registration fails
     */
    // Looper is required to listen to FD events.
    @SuppressLint("ExecutorRegistration")
    public void registerProcessOverBudgetListener(@Nullable Looper looper,
            @NonNull OnOverBudgetListener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");
        if (looper == null) {
            looper = Looper.getMainLooper();
        }
        synchronized (mProcessWatcherLooper) {
            mProcessWatcherLooper.put(listener, new WeakReference<>(looper));
        }
        if (looper.isCurrentThread()) {
            try {
                registerProcessOverBudgetListenerUnchecked(listener);
            } catch (Throwable t) {
                synchronized (mProcessWatcherLooper) {
                    mProcessWatcherLooper.remove(listener);
                }
                throw t;
            }
        } else {
            boolean posted = new Handler(looper).post(() -> {
                try {
                    registerProcessOverBudgetListenerUnchecked(listener);
                } catch (Throwable t) {
                    synchronized (mProcessWatcherLooper) {
                        mProcessWatcherLooper.remove(listener);
                    }
                    throw t;
                }
            });
            if (!posted) {
                synchronized (mProcessWatcherLooper) {
                    mProcessWatcherLooper.remove(listener);
                }
                throw new IllegalStateException(
                        "Failed to post process budget listener registration to looper.");
            }
        }
    }

    private void unregisterPackageOverBudgetListenerUnchecked(OnOverBudgetListener listener) {
        synchronized (mPackageWatchers) {
            Long ptr = mPackageWatchers.remove(listener);
            if (ptr != null) {
                nativeUnregisterBudgetWatcher(ptr);
            } else {
                throw new IllegalStateException("Package listener was not registered.");
            }
        }
    }

    /**
     * Unregisters a package budget listener.
     *
     * @param listener The callback to be notified of an over-budget event.
     *
     * @throws IllegalStateException if the listener was not registered.
     */
    public void unregisterPackageOverBudgetListener(@NonNull OnOverBudgetListener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");

        Looper looper;
        synchronized (mPackageWatcherLooper) {
            WeakReference<Looper> ref = mPackageWatcherLooper.remove(listener);
            if (ref == null) {
                throw new IllegalStateException("Package listener was not registered.");
            }
            looper = ref.get();

            if (looper == null || looper.isCurrentThread()) {
                unregisterPackageOverBudgetListenerUnchecked(listener);
            } else {
                new Handler(looper).post(
                        () -> unregisterPackageOverBudgetListenerUnchecked(listener));
            }
        }
    }

    private void unregisterProcessOverBudgetListenerUnchecked(OnOverBudgetListener listener) {
        synchronized (mProcessWatchers) {
            Long ptr = mProcessWatchers.remove(listener);
            if (ptr != null) {
                nativeUnregisterBudgetWatcher(ptr);
            } else {
                throw new IllegalStateException("Process listener was not registered.");
            }
        }
    }

    /**
     * Unregisters a process budget listener.
     *
     * @param listener The callback to be notified of an over-budget event.
     *
     * @throws IllegalStateException if the listener was not registered.
     */
    public void unregisterProcessOverBudgetListener(@NonNull OnOverBudgetListener listener) {
        Objects.requireNonNull(listener, "listener cannot be null");

        Looper looper;
        synchronized (mProcessWatcherLooper) {
            WeakReference<Looper> ref = mProcessWatcherLooper.remove(listener);
            if (ref == null) {
                throw new IllegalStateException("Process listener was not registered.");
            }
            looper = ref.get();

            if (looper == null || looper.isCurrentThread()) {
                unregisterProcessOverBudgetListenerUnchecked(listener);
            } else {
                new Handler(looper).post(
                        () -> unregisterProcessOverBudgetListenerUnchecked(listener));
            }
        }
    }

    // Native methods

    // Return the budget for the current process.
    private static native long nativeGetProcessBudget();

    // Return the budget for the current application.
    private static native long nativeGetPackageBudget();

    private static native long nativeGetPackageCurrentUsageBytes();

    private static native long nativeGetProcessCurrentUsageBytes();

    private static native long nativeRegisterPackageBudgetWatcher(OnOverBudgetListener listener);

    private static native long nativeRegisterProcessBudgetWatcher(OnOverBudgetListener listener);

    private static native void nativeUnregisterBudgetWatcher(long ptr);
}
