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

package com.android.server.companion.virtual.computercontrol;

import static android.companion.virtual.computercontrol.ComputerControlSession.CLOSE_REASON_CALLER_INITIATED;
import static android.companion.virtual.computercontrol.ComputerControlSession.EXTRA_AUTOMATING_PACKAGE_NAME;
import static android.companion.virtual.computercontrol.ComputerControlSession.EXTRA_IS_BLOCKED;
import static android.companion.virtual.computercontrol.ComputerControlSession.EXTRA_PREVIEW_INTENT;
import static android.companion.virtual.computercontrol.ComputerControlSession.RESULT_STOP_AUTOMATION;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.Activity;
import android.app.PendingIntent;
import android.companion.virtual.computercontrol.IAutomatedPackageListener;
import android.companion.virtual.computercontrol.LifecycleState;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcel;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Pair;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** Keeps track of all packages running on computer control sessions and notifies listeners. */
public final class AutomatedPackagesRepository {

    private static final String TAG = AutomatedPackagesRepository.class.getSimpleName();

    private static final ArraySet<String> EMPTY_SET = new ArraySet<>();

    private static final String AUTOMATED_APP_LAUNCH_WARNING_PACKAGE =
            "com.android.virtualdevicemanager";

    private static final ComponentName AUTOMATED_APP_LAUNCH_WARNING_ACTIVITY = new ComponentName(
            AUTOMATED_APP_LAUNCH_WARNING_PACKAGE,
            AUTOMATED_APP_LAUNCH_WARNING_PACKAGE + ".AutomatedAppLaunchWarningActivity");

    private final Handler mHandler;
    private final Function<Integer, PendingIntent> mPreviewIntentProvider;

    private final Object mLock = new Object();

    @GuardedBy("mLock")
    private final RemoteCallbackList<IAutomatedPackageListener> mAutomatedPackageListeners =
            new RemoteCallbackList<>();

    // Currently automated package names keyed by device owner and user id.
    // The listeners need to be notified if this changes.
    @GuardedBy("mLock")
    private final ArrayMap<String, SparseArray<ArraySet<String>>> mAutomatedPackages =
            new ArrayMap<>();

    // Mapping of deviceId to the info of that automation session.
    // The session is closed if the deviceId is not present.
    @GuardedBy("mLock")
    private final SparseArray<SessionInfo> mSessionInfos = new SparseArray<>();

    public AutomatedPackagesRepository(@NonNull Handler handler,
            @NonNull Consumer<ComputerControlSessionProcessor.SessionLifecycleListener>
                    registerLifecycleListener,
            @NonNull Consumer<ComputerControlSessionProcessor.TargetPackagesListener>
                    registerTargetPackagesListener,
            @NonNull Function<Integer, PendingIntent> previewIntentProvider) {
        mHandler = handler;
        mPreviewIntentProvider = previewIntentProvider;
        registerLifecycleListener.accept(this::onSessionStateChanged);
        registerTargetPackagesListener.accept(this::onSessionTargetPackagesChanged);
    }

    /** Watchdog monitor for deadlocks. */
    public void monitor() {
        synchronized (mLock) { /* no-op */ }
    }

    /** Register a listener for automated package changes. */
    public void registerAutomatedPackageListener(IAutomatedPackageListener listener) {
        synchronized (mLock) {
            mAutomatedPackageListeners.register(listener);

            // Immediately dispatch the currently automated packages.
            for (int i = 0; i < mAutomatedPackages.size(); ++i) {
                final String ownerPackage = mAutomatedPackages.keyAt(i);
                final SparseArray<ArraySet<String>> userToPackages = mAutomatedPackages.valueAt(i);
                for (int j = 0; j < userToPackages.size(); ++j) {
                    final UserHandle user = UserHandle.of(userToPackages.keyAt(j));
                    final ArrayList<String> packages = new ArrayList<>(userToPackages.valueAt(j));
                    Slog.v(TAG, "New listener registered, calling onAutomatedPackagesChanged"
                            + " for owner package " + ownerPackage + " for userId " + user
                            + " for automated packages " + packages);
                    mHandler.post(() -> {
                        try {
                            listener.onAutomatedPackagesChanged(ownerPackage, packages, user);
                        } catch (RemoteException e) {
                            Slog.w(TAG, "Failed to invoke onAutomatedPackagesChanged listener: "
                                    + e.getMessage());
                        }
                    });
                }
            }
        }
    }

    /** Unregister a listener for automated package changes. */
    public void unregisterAutomatedPackageListener(IAutomatedPackageListener listener) {
        synchronized (mLock) {
            mAutomatedPackageListeners.unregister(listener);
        }
    }

    /** Returns an intent for intercepting an automated app launch if needed. */
    @Nullable
    public Intent createAutomatedAppLaunchWarningIntent(
            @NonNull String packageName, @UserIdInt int userId,
            @Nullable String callingPackageName, int computerControlSessionOwnerUid,
            @NonNull Consumer<Integer> closeVirtualDevice) {
        synchronized (mLock) {
            for (int i = 0; i < mSessionInfos.size(); ++i) {
                final int deviceId = mSessionInfos.keyAt(i);
                final SessionInfo sessionInfo = mSessionInfos.valueAt(i);

                if (!sessionInfo.isPackageConsideredForAutomation(packageName, userId)) {
                    continue;
                }
                final String deviceOwner = sessionInfo.mOwnerPackageName;
                if (Objects.equals(deviceOwner, callingPackageName)
                        || computerControlSessionOwnerUid == sessionInfo.mOwnerUid) {
                    // The automating package initiated the launch or the target display belongs
                    // to a ComputerControl session owned by the same automating package.
                    continue;
                }

                final LifecycleState state = sessionInfo.mLifecycleState;
                if (state != null && state.isSuspended()) {
                    // The session is suspended, so allow app launch without warnings.
                    continue;
                }
                final var resultReceiver = new StopAutomationResultReceiver(
                        deviceId, () -> closeVirtualDevice.accept(deviceId));
                final PendingIntent previewIntent = mPreviewIntentProvider.apply(deviceId);

                Slog.d(TAG, "Creating AutomatedAppLaunchWarningIntent for " + packageName);
                return new Intent()
                        .setComponent(AUTOMATED_APP_LAUNCH_WARNING_ACTIVITY)
                        .putExtra(Intent.EXTRA_PACKAGE_NAME, packageName)
                        .putExtra(Intent.EXTRA_USER_ID, userId)
                        .putExtra(EXTRA_AUTOMATING_PACKAGE_NAME, deviceOwner)
                        .putExtra(Intent.EXTRA_RESULT_RECEIVER, resultReceiver.prepareForIpc())
                        .putExtra(EXTRA_IS_BLOCKED, state instanceof LifecycleState.Blocked)
                        .putExtra(EXTRA_PREVIEW_INTENT, previewIntent)
                        .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
            }
        }
        return null;
    }

    /** Validates the intent to warn the user about launching an automated application. */
    public boolean validateAutomatedAppLaunchWarningIntent(@NonNull Intent intent) {
        final String packageName = intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME);
        final int userId = intent.getIntExtra(Intent.EXTRA_USER_ID, UserHandle.USER_NULL);
        return packageName != null && isPackageConsideredForAutomation(packageName, userId);
    }

    /** Update the list of packages running on a device. */
    public void update(int deviceId, @NonNull String deviceOwnerPackageName,
            @NonNull ArraySet<Pair<Integer, String>> runningPackageUids) {
        synchronized (mLock) {
            updateLocked(deviceId, deviceOwnerPackageName, runningPackageUids);
        }
    }

    @GuardedBy("mLock")
    private void updateLocked(int deviceId, @NonNull String deviceOwnerPackageName,
            @NonNull ArraySet<Pair<Integer, String>> uidPackagePairs) {
        final SessionInfo sessionInfo = mSessionInfos.get(deviceId);
        if (sessionInfo == null) {
            Slog.w(TAG, "updateLocked called for owner package " + deviceOwnerPackageName
                    + " but no session info found!");
            return;
        }

        if (uidPackagePairs.isEmpty()) {
            sessionInfo.mRunningPackages.clear();
        } else {
            sessionInfo.mRunningPackages = mapUserIdToPackages(uidPackagePairs);
        }
        Slog.v(TAG, "updateLocked called for owner package " + deviceOwnerPackageName
                + ", new running packages are " + sessionInfo.mRunningPackages);

        updateAutomatedPackagesForOwnerLocked(deviceOwnerPackageName);
    }

    @GuardedBy("mLock")
    private void updateAutomatedPackagesForOwnerLocked(@NonNull String deviceOwnerPackageName) {
        // userId -> automatedPackages for this device owner.
        // This aggregates packages from all virtual devices associated with the current
        // deviceOwnerPackageName.
        final SparseArray<ArraySet<String>> deviceOwnerAutomatedPackages = new SparseArray<>();
        for (int i = 0; i < mSessionInfos.size(); ++i) {
            final SessionInfo sessionInfo = mSessionInfos.valueAt(i);
            if (!Objects.equals(deviceOwnerPackageName, sessionInfo.mOwnerPackageName)) {
                continue;
            }

            final LifecycleState state = sessionInfo.mLifecycleState;
            if (state != null && state.isSuspended()) {
                Slog.v(TAG, "updateAutomatedPackagesForOwnerLocked called for owner package "
                        + deviceOwnerPackageName + ", skipping session as its suspended");
                continue;
            }

            // Add the targeted packages for owner userId.
            final int ownerUserId = sessionInfo.mOwnerUserId;
            if (!deviceOwnerAutomatedPackages.contains(ownerUserId)) {
                deviceOwnerAutomatedPackages.put(ownerUserId, new ArraySet<>());
            }
            deviceOwnerAutomatedPackages.get(ownerUserId).addAll(sessionInfo.mTargetPackages);

            // Add the running packages for all userIds.
            final SparseArray<ArraySet<String>> userPackageMap = sessionInfo.mRunningPackages;
            for (int j = 0; j < userPackageMap.size(); ++j) {
                final int userId = userPackageMap.keyAt(j);
                final ArraySet<String> packages = userPackageMap.valueAt(j);
                if (!deviceOwnerAutomatedPackages.contains(userId)) {
                    deviceOwnerAutomatedPackages.put(userId, new ArraySet<>());
                }
                deviceOwnerAutomatedPackages.get(userId).addAll(packages);
            }
        }

        final SparseArray<ArraySet<String>> oldPackages =
                mAutomatedPackages.get(deviceOwnerPackageName);
        // Collect all user IDs from both old and new states.
        final ArraySet<Integer> allUserIds = new ArraySet<>();
        if (oldPackages != null) {
            for (int i = 0; i < oldPackages.size(); i++) {
                allUserIds.add(oldPackages.keyAt(i));
            }
        }
        for (int i = 0; i < deviceOwnerAutomatedPackages.size(); i++) {
            allUserIds.add(deviceOwnerAutomatedPackages.keyAt(i));
        }

        // For each user, compare the old and new package sets and notify if they differ.
        for (int i = 0; i < allUserIds.size(); i++) {
            final int userId = allUserIds.valueAt(i);
            final ArraySet<String> oldUserPackages =
                    (oldPackages == null) ? null : oldPackages.get(userId);
            final ArraySet<String> newUserPackages = deviceOwnerAutomatedPackages.get(userId);

            Slog.v(TAG, "updateAutomatedPackagesForOwnerLocked called for owner package "
                    + deviceOwnerPackageName + ", old packages are " + oldUserPackages
                    + " and new packages are " + newUserPackages + " for user " + userId);

            if (Objects.equals(oldUserPackages, newUserPackages)) {
                continue;
            }

            // A change occurred. Notify with the new list of packages.
            // If the new list is null, the user's packages were all removed, so notify with an
            // empty list.
            final List<String> packagesToReport = (newUserPackages == null)
                    ? Collections.emptyList()
                    : new ArrayList<>(newUserPackages);
            notifyAutomatedPackagesChanged(deviceOwnerPackageName, packagesToReport, userId);
        }

        // Update the main automated packages map with the newly computed state.
        if (deviceOwnerAutomatedPackages.size() == 0) {
            mAutomatedPackages.remove(deviceOwnerPackageName);
        } else {
            mAutomatedPackages.put(deviceOwnerPackageName, deviceOwnerAutomatedPackages);
        }
    }

    private SparseArray<ArraySet<String>> mapUserIdToPackages(
            @NonNull ArraySet<Pair<Integer, String>> uidPackagePairs) {
        final SparseArray<ArraySet<String>> userIdToPackages = new SparseArray<>();
        for (int i = 0; i < uidPackagePairs.size(); ++i) {
            final Pair<Integer, String> uidAndPackage = uidPackagePairs.valueAt(i);
            final int uid = uidAndPackage.first;
            final int userId = UserHandle.getUserId(uid);
            if (!userIdToPackages.contains(userId)) {
                userIdToPackages.put(userId, new ArraySet<>());
            }
            final String packageName = uidAndPackage.second;
            if (packageName != null) {
                userIdToPackages.get(userId).add(packageName);
            }
        }
        return userIdToPackages;
    }

    private void notifyAutomatedPackagesChanged(
            @NonNull String ownerPackageName, @NonNull List<String> packageNames, int userId) {
        final UserHandle userHandle = UserHandle.of(userId);
        mHandler.post(() -> {
            synchronized (mLock) {
                mAutomatedPackageListeners.broadcast(listener -> {
                    try {
                        Slog.v(TAG, "Calling onAutomatedPackagesChanged for owner package "
                                + ownerPackageName + " for user " + userId + " for automated "
                                + "packages " + packageNames);
                        listener.onAutomatedPackagesChanged(
                                ownerPackageName, packageNames, userHandle);
                    } catch (RemoteException e) {
                        Slog.w(TAG, "Failed to invoke onAutomatedPackagesChanged listener: "
                                + e.getMessage());
                    }
                });
            }
        });
    }

    private boolean isPackageConsideredForAutomation(@NonNull String packageName, int userId) {
        synchronized (mLock) {
            for (int i = 0; i < mSessionInfos.size(); ++i) {
                final SessionInfo sessionInfo = mSessionInfos.valueAt(i);
                if (sessionInfo.isPackageConsideredForAutomation(packageName, userId)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void onSessionStateChanged(int deviceId, @NonNull LifecycleState state) {
        synchronized (mLock) {
            final SessionInfo sessionInfo = mSessionInfos.get(deviceId);
            if (sessionInfo == null) {
                Slog.w(TAG, "onSessionStateChanged called for unknown deviceId: " + deviceId);
                return;
            }
            final LifecycleState oldState = sessionInfo.mLifecycleState;
            if (state instanceof LifecycleState.Closed) {
                mSessionInfos.remove(deviceId);
                updateAutomatedPackagesForOwnerLocked(sessionInfo.mOwnerPackageName);
            } else {
                sessionInfo.mLifecycleState = state;
                final boolean wasSuspended = oldState.isSuspended();
                final boolean isSuspended = state.isSuspended();
                if (wasSuspended != isSuspended) {
                    updateAutomatedPackagesForOwnerLocked(sessionInfo.mOwnerPackageName);
                }
            }
        }
    }

    private void onSessionTargetPackagesChanged(int deviceId, @NonNull String ownerPackageName,
            int ownerUserId, int ownerUid, @NonNull ArraySet<String> targetPackages) {
        synchronized (mLock) {
            SessionInfo sessionInfo = mSessionInfos.get(deviceId);
            if (sessionInfo == null) {
                sessionInfo = new SessionInfo(
                        ownerPackageName, ownerUserId, ownerUid, targetPackages);
                mSessionInfos.put(deviceId, sessionInfo);
            } else {
                sessionInfo.mTargetPackages.clear();
                sessionInfo.mTargetPackages.addAll(targetPackages);
            }
            updateAutomatedPackagesForOwnerLocked(ownerPackageName);
        }
    }

    private final class StopAutomationResultReceiver extends ResultReceiver {

        private final int mDeviceId;
        private final Runnable mCloseVirtualDevice;

        StopAutomationResultReceiver(int deviceId, @NonNull Runnable closeVirtualDevice) {
            super(mHandler);
            mDeviceId = deviceId;
            mCloseVirtualDevice = closeVirtualDevice;
        }

        @Override
        protected void onReceiveResult(int resultCode, Bundle data) {
            switch (resultCode) {
                case RESULT_STOP_AUTOMATION -> {
                    // Update the session state to Closed. This is needed during intent interception
                    // of automated apps, when the app launch should proceed and the automation
                    // should be closed. To prevent subsequent interception of the launch intent, we
                    // need to clear the automated packages repository, then launch, then close the
                    // device.
                    onSessionStateChanged(mDeviceId, new LifecycleState.Closed(
                            CLOSE_REASON_CALLER_INITIATED));
                }
                case Activity.RESULT_OK -> mCloseVirtualDevice.run();
                default -> Slog.w(TAG, "Received unexpected resultCode: " + resultCode);
            }
        }

        /**
         * Convert this instance of a "locally-defined" ResultReceiver to an instance of
         * {@link android.os.ResultReceiver} itself, which the receiving process will be able to
         * unmarshall.
         */
        private ResultReceiver prepareForIpc() {
            final Parcel parcel = Parcel.obtain();
            writeToParcel(parcel, 0);
            parcel.setDataPosition(0);

            final ResultReceiver ipcFriendly = ResultReceiver.CREATOR.createFromParcel(parcel);
            parcel.recycle();

            return ipcFriendly;
        }
    }

    private static final class SessionInfo {
        final String mOwnerPackageName;
        @UserIdInt final int mOwnerUserId;
        final int mOwnerUid;
        // These packages are considered to be targeted for automation on the owner's userId.
        final ArraySet<String> mTargetPackages;
        // Mapping of userId -> packageNames running on this session.
        SparseArray<ArraySet<String>> mRunningPackages = new SparseArray<>();
        LifecycleState mLifecycleState = LifecycleState.ACTIVE;

        SessionInfo(@NonNull String ownerPackageName, @UserIdInt int ownerUserId,
                int ownerUid, @NonNull ArraySet<String> targetPackages) {
            mOwnerPackageName = ownerPackageName;
            mOwnerUserId = ownerUserId;
            mOwnerUid = ownerUid;
            mTargetPackages = targetPackages;
        }

        boolean isPackageConsideredForAutomation(@NonNull String packageName, int userId) {
            return isPackageTargeted(packageName, userId) || isPackageRunning(packageName, userId);
        }

        private boolean isPackageTargeted(@NonNull String packageName, int userId) {
            return userId == mOwnerUserId && mTargetPackages.contains(packageName);
        }

        private boolean isPackageRunning(@NonNull String packageName, int userId) {
            return mRunningPackages.get(userId, EMPTY_SET).contains(packageName);
        }
    }
}
