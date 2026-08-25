/*
 * Copyright (C) 2025 The Android Open Source Project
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

import static android.app.ActivityManager.PROCESS_STATE_TOP;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.ActivityManager.ProcessState;
import android.app.AppLockInternal;
import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.supervision.SupervisionManagerInternal;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.SystemClock;
import android.os.Trace;
import android.os.UserHandle;
import android.security.applock.IPackageLockedStateListener;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.content.PackageMonitor;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;
import com.android.server.wm.ActivityTaskManagerInternal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Service that manages the locked state of applications for the App Lock feature.
 *
 * <p>This service is responsible for determining whether an app should be considered locked or
 * unlocked based on its visibility and recent user authentications. It listens to UID process state
 * changes to decide when to lock an application. To prevent an abrupt user experience when
 * switching apps, a grace period is provided before an app is actually locked after it moves to the
 * background. If the app returns to the foreground within this grace period, the pending lock is
 * canceled.
 *
 * <p>The locked state changes are communicated to registered listeners via
 * {@link PackageLockedStateListener}.
 *
 * <p>This class deals with two locks: the {@link ActivityManagerService} (AMS) lock and one
 * specific to this class. To avoid deadlocks, the AMS lock should always be the outer lock, and
 * should never be acquired while holding onto the AppLockLocalService lock.
 *
 * <p>To prevent deadlocks and avoid blocking critical system execution paths, state change updates
 * are dispatched asynchronously on a dedicated handler thread. These updates are always sent
 * without holding {@link #mLock}, ensuring that any other code can safely call back into this
 * service if needed.
 */
// TODO(b/465408530): Move class its own directory
// TODO(b/532193753): Unify for-loops to be more performant
public final class AppLockLocalService implements AppLockInternal,
        KeyguardManager.DeviceLockedStateListener {
    private static final String TAG = "AppLockLocalService";
    private static final boolean DEBUG = Build.isDebuggable() && Log.isLoggable(TAG, Log.DEBUG);

    private volatile long mAppLockGracePeriodMs;
    private volatile Boolean mIsAppLockSupportedForDevice = null;

    private final Object mLock = new Object();
    // Array where indices are userId and values are (map of package name -> AppLockLockedState)
    //
    // To keep this up to date and remove obsolete entries, the following events will be monitored:
    // - User removal
    // - Package removal
    // - Package App Lock enablement status
    @GuardedBy("mLock")
    private final SparseArray<ArrayMap<String, AppLockLockedState>> mAppLockLockedStatesForUser =
            new SparseArray<>();

    private final RemoteCallbackList<IPackageLockedStateListener>
            mRemotePackageLockedStateListeners = new RemoteCallbackList<>();

    @GuardedBy("mLock")
    private final ArrayList<PackageLockedStateListener> mPackageLockedStateListeners =
            new ArrayList<>();
    private final Context mContext;
    private final ActivityTaskManagerInternal mAtmInternal;
    private final Injector mInjector;
    @VisibleForTesting final ActivityManagerService mAmService;
    @VisibleForTesting
    final PackageMonitor mPackageMonitor = new AppLockPackageMonitor(this);
    // Note: PackageManagerInternal is not available at the time of construction. Use
    // getPackageManagerInternal() to access it.
    private PackageManagerInternal mPmInternal;

    AppLockLocalService(final ActivityManagerService service) {
        this(service, new InjectorImpl(service));
    }

    @VisibleForTesting
    AppLockLocalService(final ActivityManagerService service, Injector injector) {
        mAmService = service;
        mContext = service.mContext;
        mAtmInternal = service.mAtmInternal;
        mInjector = injector;
    }

    /**
     * Called by the {@link ActivityManagerService} once the system services are ready.
     */
    public void systemServicesReady() {
        Trace.beginSection(TAG + ".systemServicesReady");
        try {
            initAppLockLockedStates();

            mAppLockGracePeriodMs = mInjector.getAppLockGracePeriodMs(mContext);
            if (mAppLockGracePeriodMs < 0) {
                Slog.w(TAG, "systemServicesReady: App Lock grace period is negative, setting it"
                        + " to 0: " + mAppLockGracePeriodMs + " ms");
                mAppLockGracePeriodMs = 0;
            }
            if (DEBUG) {
                Slog.d(TAG, "systemServicesReady: active App Lock grace period: "
                        + mAppLockGracePeriodMs + " ms");
            }

            mPackageMonitor.register(mContext, UserHandle.ALL, BackgroundThread.getHandler());
            final KeyguardManager keyguardManager = mContext.getSystemService(
                    KeyguardManager.class);
            keyguardManager.addDeviceLockedStateListener(BackgroundThread.getExecutor(),
                    /* listener= */ this);
        } finally {
            Trace.endSection();
        }
    }

    /**
     * Initializes {@link #mAppLockLockedStatesForUser} by querying all installed applications for
     * all full users and populating the map with packages that have App Lock enabled.
     */
    private void initAppLockLockedStates() {
        Trace.beginSection(TAG + ".initAppLockLockedStates");
        try {
            final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
            if (umi == null) {
                Slog.w(TAG, "Unable to retrieve UserManagerInternal");
                return;
            }
            final List<UserInfo> allUsers = umi.getUsers(
                    UserManagerInternal.USER_FILTER_WITH_ALL_COMPLETE_USERS);

            for (UserInfo userInfo : allUsers) {
                if (!userInfo.isFull()) {
                    continue;
                }

                final int userId = userInfo.id;
                final List<String> appLockEnabledPackages =
                        getPackageManagerInternal().getAppLockEnabledPackagesForUser(userId);
                synchronized (mLock) {
                    ArrayMap<String, AppLockLockedState> map = mAppLockLockedStatesForUser.get(
                            userId);

                    for (int i = appLockEnabledPackages.size() - 1; i >= 0; i--) {
                        if (map == null) {
                            map = new ArrayMap<>();
                            mAppLockLockedStatesForUser.put(userId, map);
                        }
                        map.put(appLockEnabledPackages.get(i), new AppLockLockedState());
                    }
                }
            }
        } finally {
            Trace.endSection();
        }
    }

    private PackageManagerInternal getPackageManagerInternal() {
        if (mPmInternal == null) {
            mPmInternal = mAmService.getPackageManagerInternal();
        }
        return mPmInternal;
    }

    @Override
    public @NonNull SparseArray<Set<String>> getAppLockEnabledPackages() {
        final SparseArray<Set<String>> appLockEnabledPackages = new SparseArray<>();
        synchronized (mLock) {
            for (int i = 0; i < mAppLockLockedStatesForUser.size(); i++) {
                final int userId = mAppLockLockedStatesForUser.keyAt(i);
                final ArrayMap<String, AppLockLockedState> userPackages =
                        mAppLockLockedStatesForUser.valueAt(i);

                if (userPackages != null && !userPackages.isEmpty()) {
                    // Packages that are currently locked must have App Lock enabled.
                    appLockEnabledPackages.put(userId, new ArraySet<>(userPackages.keySet()));
                }
            }
        }
        return appLockEnabledPackages;
    }

    @Override
    public @NonNull Set<String> getAppLockEnabledPackagesForUser(int userId) {
        synchronized (mLock) {
            if (!mAppLockLockedStatesForUser.contains(userId)) {
                return new ArraySet<>();
            }
            return new ArraySet<>(mAppLockLockedStatesForUser.get(userId).keySet());
        }
    }

    /**
     * Registers a remote listener to be notified of changes to the locked state of packages.
     *
     * <p>This is intended for listeners that communicate across process boundaries.
     *
     * @param listener The listener to register.
     */
    public void registerPackageLockedStateListener(
            @NonNull IPackageLockedStateListener listener) {
        Objects.requireNonNull(listener);
        mRemotePackageLockedStateListeners.register(listener);
    }

    /**
     * Unregisters a previously registered remote listener.
     *
     * @param listener The listener to unregister.
     */
    public void unregisterPackageLockedStateListener(
            @NonNull IPackageLockedStateListener listener) {
        Objects.requireNonNull(listener);
        mRemotePackageLockedStateListeners.unregister(listener);
    }

    @Override
    public void registerPackageLockedStateListener(@NonNull PackageLockedStateListener listener) {
        Objects.requireNonNull(listener);

        synchronized (mLock) {
            mPackageLockedStateListeners.add(listener);
        }
    }

    @Override
    public void unregisterPackageLockedStateListener(@NonNull PackageLockedStateListener listener) {
        Objects.requireNonNull(listener);

        synchronized (mLock) {
            mPackageLockedStateListeners.remove(listener);
        }
    }

    @Override
    public boolean isPackageAppLockEnabled(@NonNull String packageName, int userId) {
        Objects.requireNonNull(packageName);

        synchronized (mLock) {
            return isPackageAppLockEnabledLocked(packageName, userId);
        }
    }

    @GuardedBy("mLock")
    private boolean isPackageAppLockEnabledLocked(@NonNull String packageName, int userId) {
        Objects.requireNonNull(packageName);

        return mAppLockLockedStatesForUser.contains(userId) && mAppLockLockedStatesForUser.get(
                userId).containsKey(packageName);
    }

    // NOTE: This method will hold the ActivityManagerService lock. Callers should be mindful of not
    // causing a deadlock.
    @Override
    public boolean isPackageLocked(@NonNull String packageName, int userId) {
        return isPackageLocked(packageName, userId, /* respectGracePeriod= */ true);
    }

    @VisibleForTesting
    boolean isPackageLocked(@NonNull String packageName, int userId, boolean respectGracePeriod) {
        Trace.beginSection(TAG + ".isPackageLocked");
        if (DEBUG) {
            Slog.d(TAG, "isPackageLocked for " + packageName + " and user: " + userId
                    + ", respectGracePeriod: " + respectGracePeriod);
        }
        try {
            Objects.requireNonNull(packageName);

            // 1. Check if App Lock is enabled.
            if (!isPackageAppLockEnabled(packageName, userId)) {
                if (DEBUG) {
                    Slog.d(TAG, "isPackageLocked: App Lock is disabled, returning false");
                }
                return false;
            }

            // 2. Check if the last successful authentication is within the grace period. Note that
            //    the grace period associated with the package's last visibility in the foreground
            //    is checked below with pending locked jobs.
            if (respectGracePeriod && isLastAuthWithinGracePeriod(packageName, userId)) {
                if (DEBUG) {
                    Slog.d(TAG, "isPackageLocked: last successful auth is within grace period,"
                            + " returning false");
                }
                return false;
            }

            // 3. Check pending jobs. If there is a pending job to lock the package, the package
            //    is currently in a grace period and is thus technically unlocked.
            if (respectGracePeriod && packageHasQueuedAppLockedJob(userId, packageName)) {
                if (DEBUG) {
                    Slog.d(TAG, "isPackageLocked: there is a pending job to lock the package,"
                            + " returning false");
                }
                return false;
            }

            // 4. Determine if the package is locked based on visible tasks containing an activity
            //    belonging to that package:
            //    - APP_LOCK_TASK_VISIBILITY_UNLOCKED: Sensitive content is visible without an
            //      overlay, so the package is considered unlocked.
            //    - APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY: All visible tasks are
            //      covered by an authentication overlay, so the package is considered locked.
            //    - APP_LOCK_TASK_VISIBILITY_ONLY_TASKS_WITH_INTERMEDIATE_ACTIVITIES: There are
            //      visible tasks that contain activities belonging to the package, but they are
            //      neither the owning package, nor the package of the top activity. We should not
            //      lock these packages if they are already unlocked, nor should we unlock them
            //      until they become visible (on top), so we respect the last sent locked state.
            //    - APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED: Only activities
            //      exempt from App Lock (e.g., showWhenLocked=true) are visible. These do not
            //      trigger state changes, so we respect the last sent locked state.
            //    - APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS: No tasks for this package are visible
            //      so proceed to check the package's process state.
            switch (mAtmInternal.getAppLockTaskVisibilityState(packageName, userId)) {
                case ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_UNLOCKED -> {
                    return false;
                }
                case ActivityTaskManagerInternal
                             .APP_LOCK_TASK_VISIBILITY_ALL_HAVE_APP_LOCK_OVERLAY -> {
                    return true;
                }
                case ActivityTaskManagerInternal
                             .APP_LOCK_TASK_VISIBILITY_ONLY_TASKS_WITH_INTERMEDIATE_ACTIVITIES,
                     ActivityTaskManagerInternal
                             .APP_LOCK_TASK_VISIBILITY_ALL_NON_OVERLAY_CAN_SHOW_WHEN_LOCKED -> {
                    synchronized (mLock) {
                        Boolean lastSentLockedState = getOrCreateAppLockLockedStateLocked(
                                packageName, userId).mLastSentLockedState;
                        // lastSentLockedState will only be null if an update was never sent for
                        // this package. Since App Lock is enabled for the package (checked at step
                        // 1), it defaults to locked (true).
                        return lastSentLockedState == null || lastSentLockedState;
                    }
                }
                case ActivityTaskManagerInternal.APP_LOCK_TASK_VISIBILITY_NO_VISIBLE_TASKS -> {
                    // No visible tasks, go to the next condition
                }
                default -> Slog.w(TAG, "Unhandled AppLockTaskVisibility state");
            }

            if (Thread.holdsLock(mLock)) {
                Slog.wtf(TAG, "isPackageLocked: Attempting to acquire AMS lock while holding"
                        + " AppLockLocalService lock!");
            }

            // 5. Check if the package is in the foreground: at least one process belonging to the
            //    package should have a PROCESS_STATE_TOP state (includes the notification shade
            //    being pulled down while the app is in the foreground).
            //    Note: If the package is currently locked, having a process in the foreground does
            //    not unlock it; user authentication is required.
            synchronized (mLock) {
                final Boolean lastSentLockedState = getOrCreateAppLockLockedStateLocked(
                        packageName, userId).mLastSentLockedState;
                if (lastSentLockedState == null || lastSentLockedState) {
                    if (DEBUG) {
                        Slog.d(TAG, "isPackageLocked: package has no visible tasks and is currently"
                                + " locked, returning true");
                    }
                    return true;
                }
            }

            final boolean isPackageInBackground;
            final int uid = getPackageManagerInternal().getPackageUid(packageName, /* flags= */ 0,
                    userId);
            synchronized (mAmService) {
                isPackageInBackground = !anyProcessInPackageIsInForegroundLocked(packageName, uid);
            }
            if (DEBUG) {
                Slog.d(TAG, "isPackageLocked: returning isPackageInBackground="
                        + isPackageInBackground);
            }
            return isPackageInBackground;
        } finally {
            Trace.endSection();
        }
    }

    private boolean isLastAuthWithinGracePeriod(String packageName, int userId) {
        final long lastSuccessfulAuth = getLastSuccessfulAuthTimeForLockedPackage(packageName,
                userId);
        return lastSuccessfulAuth + mAppLockGracePeriodMs > SystemClock.elapsedRealtime()
                && lastSuccessfulAuth != AppLockLockedState.INVALID_AUTH_TIME_MS;
    }

    @GuardedBy("mAmService")
    private boolean anyProcessInPackageIsInForegroundLocked(String packageName, int uid) {
        final UidRecord uidRecord = mAmService.mProcessList.getUidRecordLOSP(uid);

        return uidRecord != null && uidRecord.anyProcessInPackageMatches(packageName,
                process -> process.getProcState() <= PROCESS_STATE_TOP);
    }

    /**
     * Updates the App Lock locked state for packages when a UID's process state changes.
     *
     * <p>This method is called when a UID's process state changes (e.g., from foreground to
     * background). It checks all packages associated with that UID and, if any of them have App
     * Lock enabled, it updates their locked state.
     *
     * <ul>
     *   <li>If a package becomes locked (i.e., it moves to the background), a delayed job is queued
     *       to update the state. This provides a grace period for the user to switch back to the
     *       app before it actually locks.
     *   <li>If a package becomes unlocked (i.e., it moves to the foreground), the state is updated
     *       immediately.
     *   <li>If a package moves to the background and then back to the foreground within the grace
     *       period, the queued lock update is canceled.
     * </ul>
     *
     * <p>Callbacks are sent to registered {@link PackageLockedStateListener}s to notify them of any
     * changes to the locked state.
     *
     * @param uidRec         object for the uid
     * @param uid            uid
     * @param enqueuedChange what kind of change
     * @param procState      the process state the uid is moving to
     */
    @GuardedBy("mAmService")
    public void handleUidChangeLocked(@Nullable UidRecord uidRec, int uid,
            int enqueuedChange, @ProcessState int procState) {
        Trace.beginSection(TAG + ".handleUidChangeLocked");
        try {
            if (uidRec == null) {
                return;
            }
            if ((enqueuedChange & UidRecord.CHANGE_PROCSTATE) == 0) {
                // Only handles process state changes, e.g. TOP <-> NOT_TOP
                return;
            }
            final int userId = UserHandle.getUserId(uid);

            // 1. Collect packages involved in the UID change.
            final ArraySet<String> packageSet = new ArraySet<>();
            for (int i = 0; i < uidRec.getNumOfProcs(); i++) {
                final ProcessRecord proc = uidRec.getProcessRecordByIndex(i);
                final String[] packages = proc.getProcessPackageNames();
                packageSet.addAll(Set.of(packages));
            }

            // 2. Remove packages that have App Lock disabled, as only App Lock enabled packages are
            //    relevant.
            packageSet.removeIf(pkg -> !isPackageAppLockEnabled(pkg, userId));

            if (packageSet.isEmpty()) {
                // No App Lock enabled packages involved in the UID change, nothing to do.
                return;
            }

            // 3. Iterate over App Lock enabled packages and schedule listener updates.
            for (int i = 0; i < packageSet.size(); i++) {
                final String packageName = packageSet.valueAt(i);
                if (DEBUG) {
                    Slog.d(TAG, "handleUidChangeLocked: packageName: " + packageName);
                }
                // isPackageLocked should be called outside of this synchronized block because it
                // acquires the outer lock (mAmService).
                //
                // Note: respectGracePeriod is set to false here. If the user recently authenticated
                // and then immediately left the app, isPackageLocked would normally return false
                // (unlocked) due to the authentication grace period. By ignoring it, we ensure
                // that moving to the background correctly triggers handleLockedStateLocked to
                // schedule the grace period lock.
                //
                // Note: If the package is in PROCESS_STATE_TOP due to an activity permitted to
                // bypass App Lock (e.g. ACTION_REVIEW_SECURE, see
                // com.android.server.wm.AppLockOverlayController
                // #isActivityPermittedToBypassAppLock), isPackageLocked will return the last sent
                // locked state rather than forcing an unlocked state.
                final boolean isCurrentlyLocked = isPackageLocked(packageName, userId,
                        /* respectGracePeriod= */ false);
                final ArrayList<PackageLockedStateListener> listenersToNotify;
                synchronized (mLock) {
                    final Boolean lastSentLockedState = getOrCreateAppLockLockedStateLocked(
                            packageName, userId).mLastSentLockedState;

                    if (lastSentLockedState != null && lastSentLockedState == isCurrentlyLocked) {
                        if (DEBUG) {
                            Slog.d(TAG, "handleUidChangeLocked: lastSentLockedState is the same");
                        }
                        // No change since last listener update.
                        if (!isCurrentlyLocked) {
                            // If the update that the package is locked hasn't been sent yet, but
                            // the package was moved off of the top (and now back to the top),
                            // cancel the queued lock update
                            cancelPackageAppLockedJobLocked(packageName, userId);
                        }
                        continue;
                    }

                    if (isCurrentlyLocked) {
                        scheduleLockedStateLocked(packageName, userId);
                        continue;
                    }

                    // Package is no longer locked.
                    if (!updatePackageLockedStateLocked(packageName, userId, /* locked= */ false)) {
                        continue;
                    }
                    // Package was updated to unlocked, collect listeners to notify and update them
                    // outside the synchronized block.
                    listenersToNotify = copyPackageLockedStateListenersLocked();
                }

                // As mentioned above, reaching this point means the package is no longer locked, so
                // send listener updates outside the synchronized block to prevent deadlocks.
                dispatchPackageLockedStateChanged(listenersToNotify, packageName, userId,
                        /* locked= */ false);
            }
        } finally {
            Trace.endSection();
        }
    }

    /**
     * Handles changes in the visibility of a task associated with App Lock enabled packages.
     *
     * <p>This method is called when the visibility of a task changes. It updates the locked state
     * of the affected packages based on whether their tasks are becoming visible or invisible.
     *
     * <ul>
     *   <li><b>Task becomes invisible:</b> If a package's tasks are becoming invisible
     *       ({@code isVisibleRequested} is false) and the package is determined to be in a locked
     *       state, a delayed job is scheduled to lock the package after a grace period. This
     *       provides a grace period for the user to switch back to the app before it actually
     *       locks.</li>
     *   <li><b>Task becomes visible:</b> If a package's tasks are becoming visible
     *       ({@code isVisibleRequested} is true) and the package is not currently locked, any
     *       pending lock jobs are canceled, and listeners are immediately notified that the package
     *       is unlocked. This handles the case where a user returns to an app within the grace
     *       period. If the package is already locked, becoming visible does not automatically
     *       unlock it; an overlay will be shown for authentication.</li>
     * </ul>
     *
     * @param packages The list of package names whose task visibility has changed.
     * @param userId The user ID associated with the packages.
     * @param isVisibleRequested {@code true} if the task for these packages are becoming visible,
     *     {@code false} if they are becoming invisible.
     */
    @Override
    public void handleTaskVisibilityChanged(List<String> packages, int userId,
            boolean isVisibleRequested) {
        Trace.beginSection(TAG + ".handleTaskVisibilityChanged");
        try {
            for (int i = 0; i < packages.size(); i++) {
                final String packageName = packages.get(i);

                if (!isPackageAppLockEnabled(packageName, userId)) {
                    continue;
                }
                // Check if the package should be locked, ignoring any grace periods to get the
                // true current state.
                final boolean isCurrentlyLocked = isPackageLocked(packageName,
                        userId, /* respectGracePeriod= */ false);
                ArrayList<PackageLockedStateListener> listenersToNotify = null;
                if (DEBUG) {
                    Slog.d(TAG, "handleTaskVisibilityChanged: package: " + packageName
                            + ", isVisibleRequested: " + isVisibleRequested
                            + ", isCurrentlyLocked: " + isCurrentlyLocked);
                }
                synchronized (mLock) {
                    if (!isVisibleRequested && isCurrentlyLocked) {
                        // The task is becoming invisible, and the package should be locked.
                        // Schedule a delayed lock job to respect the grace period.
                        final Boolean lastSentLockedState = getOrCreateAppLockLockedStateLocked(
                                packageName, userId).mLastSentLockedState;
                        if (!Boolean.TRUE.equals(lastSentLockedState)) {
                            if (DEBUG) {
                                Slog.d(TAG,
                                        "handleTaskVisibilityChanged: scheduleLockedStateLocked "
                                                + "for package: " + packageName);
                            }
                            scheduleLockedStateLocked(packageName, userId);
                        }
                    } else if (isVisibleRequested && !isCurrentlyLocked) {
                        // The task is becoming visible, and the package is not locked. This handles
                        // the case where a user returns to an app within the grace period.
                        // updatePackageLockedStateLocked will cancel any pending lock jobs.
                        if (updatePackageLockedStateLocked(packageName, userId, /* locked= */
                                false)) {
                            listenersToNotify = copyPackageLockedStateListenersLocked();
                        }
                    }
                    // If the task is becoming visible AND the package is already locked, we do
                    // nothing. The AppLockOverlayController will handle showing the App Lock
                    // overlay.
                }
                if (listenersToNotify != null) {
                    if (DEBUG) {
                        Slog.d(TAG,
                                "handleTaskVisibilityChanged: dispatchPackageLockedStateChanged "
                                        + "for package: " + packageName);
                    }
                    dispatchPackageLockedStateChanged(listenersToNotify, packageName, userId,
                            /* locked= */ false);
                }
            }
        } finally {
            Trace.endSection();
        }
    }

    /**
     * Updates the internal locked state for the given package and returns whether listeners should
     * be notified of a change. In the unlocked state, pending locked jobs are always canceled.
     *
     * @return {@code true} if the package's locked state has changed and listeners should be
     * notified, {@code false} otherwise.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    boolean updatePackageLockedStateLocked(@NonNull String packageName, int userId,
            boolean locked) {
        Objects.requireNonNull(packageName);

        if (DEBUG) {
            Slog.d(TAG, "updatePackageLockedStateLocked: " + packageName
                    + " (user " + userId + ") state changing to locked=" + locked);
        }

        final AppLockLockedState state = getOrCreateAppLockLockedStateLocked(packageName, userId);

        // Transitioning to unlocked always cancels any pending lock job.
        if (!locked) {
            cancelPackageAppLockedJobLocked(packageName, userId);
        }

        if (Objects.equals(locked, state.mLastSentLockedState)) {
            if (DEBUG) {
                Slog.d(TAG, "updatePackageLockedStateLocked: already sent an update with locked="
                        + locked + ", returning false");
            }
            return false;
        }

        state.mLastSentLockedState = locked;

        // If we are sending an update that the package is locked, any pending delayed job is now
        // obsolete.
        if (locked) {
            cancelPackageAppLockedJobLocked(packageName, userId);
        }

        return true;
    }

    @GuardedBy("mLock")
    @NonNull
    private ArrayList<PackageLockedStateListener> copyPackageLockedStateListenersLocked() {
        return new ArrayList<>(mPackageLockedStateListeners);
    }

    /**
     * Dispatches a package locked state change to the provided listeners. Each listener is notified
     * on the service's handler thread.
     *
     * <p>This method must be called without holding {@link #mLock} to prevent deadlocks, as
     * listeners might perform operations that call back into this service and attempt to acquire
     * the same lock.
     */
    private void dispatchPackageLockedStateChanged(
            @NonNull ArrayList<PackageLockedStateListener> listeners, @NonNull String packageName,
            int userId, boolean locked) {
        Objects.requireNonNull(listeners);
        Objects.requireNonNull(packageName);

        if (listeners.isEmpty()
                && mRemotePackageLockedStateListeners.getRegisteredCallbackCount() == 0) {
            if (DEBUG) {
                Slog.d(TAG, "dispatchPackageLockedStateChanged: no listeners");
            }
            return;
        }

        if (DEBUG) {
            Slog.d(TAG, "dispatchPackageLockedStateChanged: " + packageName + " (user " + userId
                    + ") locked=" + locked + " for " + listeners.size() + " listeners");
        }

        if (Thread.holdsLock(mLock)) {
            Slog.wtf(TAG, "dispatchPackageLockedStateChanged: Should not be holding the internal"
                    + " lock!");
        }

        mInjector.getHandler().post(() -> {
            if (DEBUG) {
                Slog.d(TAG, "dispatchPackageLockedStateChanged's runnable: Notifying listener"
                        + " onPackageLockedStateChanged for " + packageName + " (user " + userId
                        + ") locked=" + locked);
            }

            // 1. Notify remote listeners.
            dispatchPackageLockedStateChangedForRemoteListeners(
                    packageName, userId, locked);

            // 2. Notify local listeners.
            for (int i = 0; i < listeners.size(); i++) {
                final PackageLockedStateListener listener = listeners.get(i);
                if (listener != null) {
                    listener.onPackageLockedStateChanged(packageName, userId, locked);
                }
            }
        });
    }

    /**
     * Dispatches a package locked state change to the remote listeners.
     *
     * @param packageName The package whose locked state has changed.
     * @param userId The user for whom the state has changed.
     * @param locked The new locked state of the package.
     */
    private void dispatchPackageLockedStateChangedForRemoteListeners(
            @NonNull String packageName, int userId, boolean locked) {
        if (DEBUG) {
            Slog.d(TAG, "dispatchPackageLockedStateChangedForRemoteListeners: "
                    + packageName + " user " + userId + " locked=" + locked);
        }
        final int remoteListenerCount = mRemotePackageLockedStateListeners.beginBroadcast();
        try {
            for (int j = 0; j < remoteListenerCount; j++) {
                try {
                    mRemotePackageLockedStateListeners
                            .getBroadcastItem(j)
                            .onPackageLockedStateChanged(packageName, userId, locked);
                } catch (RemoteException e) {
                    // The RemoteCallbackList will take care of removing the dead listeners.
                    Slog.i(TAG, "Failed to notify remote listener of package "
                            + "locked state change", e);
                }
            }
        } finally {
            mRemotePackageLockedStateListeners.finishBroadcast();
        }
    }

    /**
     * Handles the event when a package becomes App Lock enabled. This involves adding the package
     * to the internal locked states map, and notifying listeners if the package is now locked. The
     * package may not be immediately locked if it had open windows during the enablement flow.
     *
     * @param packageName The package that had App Lock enabled.
     * @param userId      The user ID for which App Lock was enabled.
     */
    @VisibleForTesting
    void handleAppLockEnabled(String packageName, int userId) {
        synchronized (mLock) {
            getOrCreateAppLockLockedStateLocked(packageName, userId);
        }

        if (isPackageLocked(packageName, userId)) {
            final ArrayList<PackageLockedStateListener> listenersToNotify;
            synchronized (mLock) {
                if (!updatePackageLockedStateLocked(packageName, userId, /* locked= */ true)) {
                    return;
                }
                listenersToNotify = copyPackageLockedStateListenersLocked();
            }
            dispatchPackageLockedStateChanged(listenersToNotify, packageName, userId,
                    /* locked= */ true);
        }
    }

    /**
     * Schedules a delayed update to notify listeners that a package has become locked.
     *
     * <p>Scheduling the locked state change while holding {@link #mLock} ensures that the check for
     * existing pending jobs and the update of the package's state are performed atomically. This
     * prevents duplicate jobs from being queued for the same package.
     */
    @VisibleForTesting
    @GuardedBy("mLock")
    void scheduleLockedStateLocked(String packageName, int userId) {
        if (DEBUG) {
            Slog.d(TAG, "handleLockedState for " + packageName + " and user: " + userId);
        }

        if (getOrCreateAppLockLockedStateLocked(packageName, userId).mLockedUpdateRunnable
                != null) {
            if (DEBUG) {
                Slog.d(TAG, "handleLockedState: there is already a job to lock the package,"
                        + " returning early");
            }
            // This shouldn't happen, but if there's already a job to lock the package, don't
            // schedule a new one and let the existing one run.
            return;
        }

        final Runnable setPackageLocked = new SetPackageLockedRunnable(this, packageName, userId);

        getOrCreateAppLockLockedStateLocked(packageName, userId).mLockedUpdateRunnable =
                setPackageLocked;
        mInjector.getHandler().postDelayed(setPackageLocked, mAppLockGracePeriodMs);
    }

    @Override
    public void onDeviceLockedStateChanged(boolean isDeviceLocked) {
        Trace.beginSection(TAG + ".onDeviceLockedStateChanged");
        try {
            if (!isDeviceLocked) {
                return;
            }
            final ArrayList<PackageLockedStateListener> listeners;
            final SparseArray<ArraySet<String>> packagesByUserIdToNotify = new SparseArray<>();
            synchronized (mLock) {
                for (int i = 0; i < mAppLockLockedStatesForUser.size(); i++) {
                    final int userId = mAppLockLockedStatesForUser.keyAt(i);
                    final ArrayMap<String, AppLockLockedState> userPackages =
                            mAppLockLockedStatesForUser.valueAt(i);

                    if (userPackages == null) {
                        continue;
                    }
                    for (int j = 0; j < userPackages.size(); j++) {
                        final String packageName = userPackages.keyAt(j);
                        final AppLockLockedState state = userPackages.valueAt(j);
                        // When the device locks, unconditionally invalidate any prior
                        // authentication timestamps so that unlocking the device requires
                        // re-authenticating for App Lock.
                        if (state != null) {
                            state.mLastAuthTimeSinceDeviceUnlock =
                                    AppLockLockedState.INVALID_AUTH_TIME_MS;
                        }
                        // When the device locks, all apps should be immediately locked.
                        if (state != null && updatePackageLockedStateLocked(packageName, userId,
                                /* locked= */ true)) {
                            if (DEBUG) {
                                Slog.d(TAG, packageName
                                        + " has become locked due to the device locking");
                            }
                            if (!packagesByUserIdToNotify.contains(userId)) {
                                packagesByUserIdToNotify.put(userId, new ArraySet<>());
                            }
                            packagesByUserIdToNotify.get(userId).add(packageName);
                        }
                    }
                }
                if (packagesByUserIdToNotify.size() == 0) {
                    return;
                }
                listeners = copyPackageLockedStateListenersLocked();
            }

            // Listener updates are dispatched outside the synchronized block to prevent deadlocks.
            for (int i = 0; i < packagesByUserIdToNotify.size(); i++) {
                final int userId = packagesByUserIdToNotify.keyAt(i);
                final ArraySet<String> packages = packagesByUserIdToNotify.valueAt(i);
                for (int j = 0; j < packages.size(); j++) {
                    dispatchPackageLockedStateChanged(listeners, packages.valueAt(j), userId,
                            /* locked= */ true);
                }
            }
        } finally {
            Trace.endSection();
        }
    }

    @Override
    public void setAppLockEnabledPackageSuccessfullyAuthenticated(@NonNull String packageName,
            int userId) {
        Trace.beginSection(TAG + ".setAppLockEnabledPackageSuccessfullyAuthenticated");
        try {
            Objects.requireNonNull(packageName);
            if (!UserHandle.isSameApp(mInjector.getCallingUid(), Process.SYSTEM_UID)
                    && !UserHandle.isSameApp(mInjector.getCallingUid(), Process.ROOT_UID)) {
                throw new SecurityException(
                        "setAppLockEnabledPackageSuccessfullyAuthenticated can only be called by "
                                + "the system");
            }

            if (DEBUG) {
                Slog.d(TAG, "setAppLockEnabledPackageSuccessfullyAuthenticated for " + packageName
                        + " and user: " + userId);
            }

            final ArraySet<String> packagesToAuthenticate = new ArraySet<>();
            packagesToAuthenticate.add(packageName);
            // In a multi-window scenario, e.g. split screen and freeform windows, multiple packages
            // can be visible with an App Lock overlay simultaneously. To improve user experience,
            // retrieve all such packages for the current user and authenticate them along with the
            // primary package.
            final Set<String> packagesWithVisibleAppLockOverlay = mAtmInternal
                    .getPackagesWithVisibleAppLockOverlay(userId);
            if (packagesWithVisibleAppLockOverlay != null
                    && !packagesWithVisibleAppLockOverlay.isEmpty()) {
                packagesToAuthenticate.addAll(packagesWithVisibleAppLockOverlay);
            }

            final ArrayList<PackageLockedStateListener> listeners;
            final ArraySet<String> packagesToNotify = new ArraySet<>();
            synchronized (mLock) {
                // All packages receive the same 'authTime' to accurately reflect a single user
                // authentication event. Even if processing multiple packages takes longer than a
                // very short grace period, the functional impact is practically negligible due to
                // the microsecond scale of loop operations vs. the millisecond or second scale of
                // typical grace periods.
                final long authTime = SystemClock.elapsedRealtime();

                for (int i = 0; i < packagesToAuthenticate.size(); i++) {
                    final String packageToAuthenticate = packagesToAuthenticate.valueAt(i);
                    if (packageToAuthenticate == null
                            || !isPackageAppLockEnabledLocked(packageToAuthenticate, userId)) {
                        // Ensure the package still has App Lock enabled.
                        continue;
                    }
                    if (DEBUG) {
                        Slog.d(TAG, "setAppLockEnabledPackageSuccessfullyAuthenticated:"
                                + " authenticating package " + packageToAuthenticate);
                    }
                    final AppLockLockedState state = getOrCreateAppLockLockedStateLocked(
                            packageToAuthenticate, userId);
                    state.mLastAuthTimeSinceDeviceUnlock = authTime;
                    if (updatePackageLockedStateLocked(packageToAuthenticate, userId,
                            /* locked= */ false)) {
                        packagesToNotify.add(packageToAuthenticate);
                    }
                }
                if (packagesToNotify.isEmpty()) {
                    return;
                }
                listeners = copyPackageLockedStateListenersLocked();
            }

            // Listener updates are dispatched outside the synchronized block to prevent deadlocks.
            for (int i = 0; i < packagesToNotify.size(); i++) {
                dispatchPackageLockedStateChanged(listeners, packagesToNotify.valueAt(i), userId,
                        /* locked= */ false);
            }
        } finally {
            Trace.endSection();
        }
    }

    @VisibleForTesting
    long getLastSuccessfulAuthTimeForLockedPackage(String packageName, int userId) {
        synchronized (mLock) {
            final AppLockLockedState state = getOrCreateAppLockLockedStateLocked(packageName,
                    userId);
            return state.mLastAuthTimeSinceDeviceUnlock;
        }
    }

    @NonNull
    @GuardedBy("mLock")
    private AppLockLockedState getOrCreateAppLockLockedStateLocked(String packageName, int userId) {
        ArrayMap<String, AppLockLockedState> userStates = mAppLockLockedStatesForUser.get(userId);
        if (userStates == null) {
            userStates = new ArrayMap<>();
            mAppLockLockedStatesForUser.put(userId, userStates);
        }
        return userStates.computeIfAbsent(packageName, pkgName -> new AppLockLockedState());
    }

    @GuardedBy("mLock")
    private void cancelPackageAppLockedJobLocked(String packageName, int userId) {
        if (DEBUG) {
            Slog.d(TAG, "cancelPackageAppLockedJobLocked for " + packageName + " and user: "
                    + userId);
        }
        final AppLockLockedState state = getOrCreateAppLockLockedStateLocked(packageName, userId);
        if (state.mLockedUpdateRunnable == null) {
            if (DEBUG) {
                Slog.d(TAG, "cancelPackageAppLockedJobLocked: no job to cancel");
            }
            return;
        }
        mInjector.getHandler().removeCallbacks(state.mLockedUpdateRunnable);
        state.mLockedUpdateRunnable = null;
    }

    boolean packageHasQueuedAppLockedJob(int userId, String packageName) {
        synchronized (mLock) {
            return getOrCreateAppLockLockedStateLocked(packageName, userId).mLockedUpdateRunnable
                    != null;
        }
    }

    @VisibleForTesting
    long getAppLockGracePeriodMs() {
        return mAppLockGracePeriodMs;
    }

    @VisibleForTesting
    interface Injector {
        Handler getHandler();

        int getCallingUid();

        long getAppLockGracePeriodMs(Context context);
    }

    /**
     * Represents the App Lock state for a specific package and user combination.
     *
     * <p>This class tracks the last successful authentication time, any pending runnables to
     * lock the app, and the last state change that was communicated to listeners. This allows the
     * service to manage the grace period before an app is locked and to avoid sending redundant
     * state change updates.
     */
    static final class AppLockLockedState {
        private static final long INVALID_AUTH_TIME_MS = -1L;
        // Last successful authentication timestamp, which is required to calculate grace period
        // expiration. This gets reset to {@link #INVALID_AUTH_TIME_MS} when the device becomes
        // locked.
        private long mLastAuthTimeSinceDeviceUnlock;
        // A runnable to inform listeners that the package has become locked after the grace period
        // has expired. If the package moves back to PROCESS_STATE_TOP, the runnable should be
        // canceled. If this runnable exists for this package and user combination, the package
        // should be considered unlocked.
        private Runnable mLockedUpdateRunnable;
        // Last sent locked state to locked state listeners.
        private Boolean mLastSentLockedState;

        AppLockLockedState() {
            mLastAuthTimeSinceDeviceUnlock = INVALID_AUTH_TIME_MS;
            mLockedUpdateRunnable = null;
            mLastSentLockedState = null;
        }
    }

    private static final class SetPackageLockedRunnable implements Runnable {
        private final AppLockLocalService mService;
        private final String mPackageName;
        private final int mUserId;

        SetPackageLockedRunnable(AppLockLocalService service, String packageName, int userId) {
            mService = service;
            this.mPackageName = packageName;
            this.mUserId = userId;
        }

        @Override
        public void run() {
            if (DEBUG) {
                Slog.d(TAG, "SetPackageLockedRunnable for " + mPackageName + " and user: "
                        + mUserId);
            }
            synchronized (mService.mLock) {
                if (!mService.isPackageAppLockEnabledLocked(mPackageName, mUserId)) {
                    // Ensure the package still has App Lock enabled.
                    if (DEBUG) {
                        Slog.d(TAG, "SetPackageLockedRunnable: package has App Lock disabled,"
                                + " returning");
                    }
                    return;
                }

                final AppLockLockedState state = mService.getOrCreateAppLockLockedStateLocked(
                        mPackageName, mUserId);
                if (Boolean.TRUE.equals(state.mLastSentLockedState)) {
                    // Already sent an update that the package is locked.
                    if (DEBUG) {
                        Slog.d(TAG, "SetPackageLockedRunnable: already sent a locked update,"
                                + " updating state and returning");
                    }
                    state.mLockedUpdateRunnable = null;
                    return;
                }
                if (state.mLockedUpdateRunnable != this) {
                    // Job has been canceled or replaced.
                    Slog.w(TAG, "SetPackageLockedRunnable: job was canceled or replaced,"
                            + " returning");
                    return;
                }
            }

            // Check if the package is still locked before sending the update.
            // isPackageLocked acquires the AMS lock, so it must be called without holding mLock to
            // avoid deadlocks.
            //
            // Note: We should ignore the grace period here. Otherwise, isPackageLocked would see
            // this current execution as a "pending lock job" and return false (unlocked), causing
            // this runnable to incorrectly abort.
            final boolean isPackageLocked = mService.isPackageLocked(mPackageName, mUserId,
                    /* respectGracePeriod= */ false);

            final ArrayList<PackageLockedStateListener> listenersToNotify;
            synchronized (mService.mLock) {
                final AppLockLockedState state = mService.getOrCreateAppLockLockedStateLocked(
                        mPackageName, mUserId);
                if (!isPackageLocked) {
                    if (DEBUG) {
                        Slog.d(TAG, "SetPackageLockedRunnable: package is no longer locked,"
                                + " updating state and returning");
                    }
                    state.mLockedUpdateRunnable = null;
                    return;
                }
                // Check again in case state changed while we weren't holding the lock.
                if (!mService.updatePackageLockedStateLocked(mPackageName, mUserId,
                        /* locked= */ true)) {
                    return;
                }
                listenersToNotify = mService.copyPackageLockedStateListenersLocked();
            }
            mService.dispatchPackageLockedStateChanged(listenersToNotify, mPackageName, mUserId,
                    /* locked= */ true);
            if (DEBUG) {
                Slog.d(TAG, "SetPackageLockedRunnable: completed");
            }
        }
    }

    /**
     * Called by the {@link ActivityManagerService} when a user is removed from the device.
     */
    void onUserRemoved(int userId) {
        final ArraySet<String> packagesToUnlock;
        final ArrayList<PackageLockedStateListener> listenersToNotify;
        synchronized (mLock) {
            if (!mAppLockLockedStatesForUser.contains(userId)) {
                return;
            }
            packagesToUnlock = new ArraySet<>(mAppLockLockedStatesForUser.get(userId).keySet());
            listenersToNotify = copyPackageLockedStateListenersLocked();

            for (int i = packagesToUnlock.size() - 1; i >= 0; i--) {
                if (!updatePackageLockedStateLocked(packagesToUnlock.valueAt(i),
                        userId, /* locked= */ false)) {
                    // Don't need to notify already unlocked packages
                    packagesToUnlock.removeAt(i);
                }
            }
            mAppLockLockedStatesForUser.remove(userId);
        }

        for (int i = packagesToUnlock.size() - 1; i >= 0; i--) {
            final String packageName = packagesToUnlock.valueAt(i);
            if (DEBUG) {
                Slog.d(TAG, "onUserRemoved for " + packageName);
            }
            dispatchPackageLockedStateChanged(listenersToNotify, packageName, userId, /* locked= */
                    false);
        }
    }

    private static final class AppLockPackageMonitor extends PackageMonitor {
        private final AppLockLocalService mService;

        AppLockPackageMonitor(AppLockLocalService service) {
            mService = service;
        }

        @Override
        public void onPackageAppLockEnabled(String packageName) {
            Trace.beginSection(TAG + ".onPackageAppLockEnabled");
            try {
                super.onPackageAppLockEnabled(packageName);
                if (DEBUG) {
                    Slog.d(TAG, "onPackageAppLockEnabled for " + packageName);
                }
                final int userId = getChangingUserId();

                mService.handleAppLockEnabled(packageName, userId);
            } finally {
                Trace.endSection();
            }
        }

        @Override
        public void onPackageAppLockDisabled(String packageName) {
            Trace.beginSection(TAG + ".onPackageAppLockDisabled");
            try {
                super.onPackageAppLockDisabled(packageName);
                if (DEBUG) {
                    Slog.d(TAG, "onPackageAppLockDisabled for " + packageName);
                }

                updateMapAndListenersPackageNoLongerAppLockEnabled(packageName);
            } finally {
                Trace.endSection();
            }
        }

        @Override
        public void onPackageRemoved(String packageName, int uid) {
            Trace.beginSection(TAG + ".onPackageRemoved");
            try {
                super.onPackageRemoved(packageName, uid);
                if (DEBUG) {
                    Slog.d(TAG, "onPackageRemoved for " + packageName);
                }

                updateMapAndListenersPackageNoLongerAppLockEnabled(packageName);
            } finally {
                Trace.endSection();
            }
        }

        private void updateMapAndListenersPackageNoLongerAppLockEnabled(String packageName) {
            final int userId = getChangingUserId();

            mService.mInjector.getHandler().post(() -> {
                if (DEBUG) {
                    Slog.d(TAG, "updateMapAndListenersPackageNoLongerAppLockEnabled's runnable for "
                            + packageName);
                }
                final ArrayList<PackageLockedStateListener> listenersToNotify;
                synchronized (mService.mLock) {
                    final ArrayMap<String, AppLockLockedState> map =
                            mService.mAppLockLockedStatesForUser.get(userId);
                    if (map == null || !map.containsKey(packageName)) {
                        return;
                    }
                    final boolean shouldNotify = mService.updatePackageLockedStateLocked(
                            packageName, userId, /* locked= */ false);

                    map.remove(packageName);
                    if (map.isEmpty()) {
                        mService.mAppLockLockedStatesForUser.remove(userId);
                    }

                    if (!shouldNotify) {
                        return;
                    }
                    listenersToNotify = mService.copyPackageLockedStateListenersLocked();
                }

                // Listener updates are dispatched outside the synchronized block to prevent
                // deadlocks.
                mService.dispatchPackageLockedStateChanged(listenersToNotify, packageName, userId,
                        /* locked= */ false);
            });
        }
    }

    @Override
    public boolean isAppLockSupportedForDevice() {
        if (mIsAppLockSupportedForDevice != null) {
            return mIsAppLockSupportedForDevice;
        }
        boolean isAppLockEnabledByConfig = false;
        try {
            isAppLockEnabledByConfig = mContext.getResources().getBoolean(
                    com.android.internal.R.bool.config_enableAppLock);
        } catch (Resources.NotFoundException e) {
            // Fallback to false if the resource is missing
        }
        if (!isAppLockEnabledByConfig) {
            mIsAppLockSupportedForDevice = false;
            return false;
        }
        final PackageManager pm = mContext.getPackageManager();
        mIsAppLockSupportedForDevice =
                !pm.hasSystemFeature(PackageManager.FEATURE_WATCH)
                        && !pm.hasSystemFeature(PackageManager.FEATURE_AUTOMOTIVE)
                        && !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK);
        return mIsAppLockSupportedForDevice;
    }

    @Override
    public boolean isAppLockSupportedForUser(int userId) {
        if (!isAppLockSupportedForDevice()) {
            return false;
        }

        // App Lock is not supported for profile users.
        if (!isFullUser(userId)) {
            return false;
        }

        // App Lock is not supported on enterprise users.
        if (isEnterpriseUser(userId)) {
            return false;
        }

        // App Lock is not supported for supervised users.
        if (isSupervisedUser(userId)) {
            return false;
        }

        return true;
    }

    private boolean isFullUser(int userId) {
        final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
        if (umi == null) {
            return false;
        }
        final UserInfo userInfo = umi.getUserInfo(userId);
        return userInfo != null && userInfo.isFull();
    }

    private boolean isEnterpriseUser(int userId) {
        final DevicePolicyManagerInternal dpmi = LocalServices.getService(
                DevicePolicyManagerInternal.class);
        return dpmi != null && dpmi.isUserOrganizationManaged(userId);
    }

    private boolean isSupervisedUser(int userId) {
        final SupervisionManagerInternal smInternal = LocalServices.getService(
                SupervisionManagerInternal.class);
        if (smInternal == null) {
            return false;
        }
        final long token = Binder.clearCallingIdentity();
        try {
            return smInternal.isSupervisionEnabledForUser(userId);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /**
     * Default implementation of {@link Injector}.
     */
    private static final class InjectorImpl implements Injector {
        final ActivityManagerService mAms;

        InjectorImpl(ActivityManagerService service) {
            this.mAms = service;
        }

        @Override
        public Handler getHandler() {
            return BackgroundThread.getHandler();
        }

        @Override
        public int getCallingUid() {
            return Binder.getCallingUid();
        }

        @Override
        public long getAppLockGracePeriodMs(Context context) {
            return context.getResources()
                    .getInteger(com.android.internal.R.integer.config_appLockGracePeriodMs);
        }
    }
}
