/*
 * Copyright (C) 2024 The Android Open Source Project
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
package com.android.server.pm;

import static android.app.ActivityManager.PROCESS_STATE_NONEXISTENT;
import static android.content.pm.PackageManager.MATCH_ALL;
import static android.os.Process.INVALID_UID;

import static com.android.window.flags.Flags.enableAppRestartAfterUpdate;

import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.IActivityManager;
import android.app.IUidObserver;
import android.app.UidObserver;
import android.os.Process;
import android.os.RemoteException;
import android.util.ArraySet;
import android.util.IntArray;
import android.util.Slog;

import com.android.internal.annotations.GuardedBy;

import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Use to monitor UIDs are really killed by the {@link IUidObserver}
 */
final class KillAppBlocker {
    private static final String TAG = "KillAppBlocker";
    private static final int DEFAULT_MAX_WAIT_TIMEOUT_MS = 1000;
    private final int mMaxWaitTimeoutMs;
    private final Object mLock = new Object();
    private final CountDownLatch mUidsGoneCountDownLatch = new CountDownLatch(1);
    @GuardedBy("mLock")
    private final Set<Integer> mActiveUids = new ArraySet<>();
    @GuardedBy("mLock")
    private final Set<Integer> mEarlyDeadUids = new ArraySet<>();
    @GuardedBy("mLock")
    private boolean mSetupComplete = false;
    private volatile boolean mRegistered = false;

    KillAppBlocker() {
        this(DEFAULT_MAX_WAIT_TIMEOUT_MS);
    }

    KillAppBlocker(int maxWaitTimeoutMs) {
        mMaxWaitTimeoutMs = maxWaitTimeoutMs;
    }

    private final IUidObserver mUidObserver = new UidObserver() {
        @Override
        public void onUidGone(int uid, boolean disabled) {
            synchronized (mLock) {
                // Until our mActiveUid list is ready, we save the uid received in mEarlyDeadUids
                // so that we can then reconcile our list once setup is complete.
                if (mSetupComplete) {
                    if (mActiveUids.remove(uid)) {
                        if (mActiveUids.isEmpty()) {
                            mUidsGoneCountDownLatch.countDown();
                        }
                    }
                } else {
                    mEarlyDeadUids.add(uid);
                }
            }
        }
    };

    void register() {
        if (!mRegistered) {
            IActivityManager am = ActivityManager.getService();
            if (am != null) {
                try {
                    am.registerUidObserver(mUidObserver, ActivityManager.UID_OBSERVER_GONE,
                            ActivityManager.PROCESS_STATE_UNKNOWN, "pm");
                    mRegistered = true;
                } catch (RemoteException e) {
                    // no-op
                }
            }
        }
    }

    void unregister() {
        if (mRegistered) {
            IActivityManager am = ActivityManager.getService();
            if (am != null) {
                try {
                    mRegistered = false;
                    am.unregisterUidObserver(mUidObserver);
                } catch (RemoteException e) {
                    // no-op
                }
            }
        }
    }

    /**
     * Waits for all processes associated with the given package name to terminate.
     * This method monitors the UIDs (including isolated UIDs if applicable) across all users.
     *
     * @param ami The ActivityManagerInternal service.
     * @param snapshot The current computer snapshot for package metadata.
     * @param userManager The UserManagerService.
     * @param packageName The name of the package to wait for.
     * @return {@code true} if all monitored processes have terminated before the timeout;
     *         {@code false} if the timeout was reached or the observer is not registered.
     */
    boolean waitAppProcessGone(ActivityManagerInternal ami, Computer snapshot,
            UserManagerService userManager, String packageName) {
        if (!mRegistered) {
            return false;
        }

        // 1. Query all active UIDs outside the lock to minimize lock scope and avoid deadlocks.
        final ArraySet<Integer> ownerUids = new ArraySet<>();
        final ArraySet<Integer> isolatedUids = new ArraySet<>();
        final ArraySet<Integer> pccUids = new ArraySet<>();

        if (ami != null) {
            int[] users = userManager.getUserIds();

            for (int i = 0; i < users.length; i++) {
                final int userId = users[i];
                final int uid = snapshot.getPackageUidInternal(
                        packageName, MATCH_ALL, userId, Process.SYSTEM_UID);
                if (uid != INVALID_UID) {
                    if (ami.getUidProcessState(uid) != PROCESS_STATE_NONEXISTENT) {
                        ownerUids.add(uid);
                    }
                    if (enableAppRestartAfterUpdate()) {
                        // Add isolated UIDs owned by this app UID
                        IntArray snapshotIsolatedUids = snapshot.getIsolatedUidsForUid(uid);
                        for (int j = 0; j < snapshotIsolatedUids.size(); j++) {
                            int isolatedUid = snapshotIsolatedUids.get(j);
                            if (ami.getUidProcessState(isolatedUid)
                                    != PROCESS_STATE_NONEXISTENT) {
                                isolatedUids.add(isolatedUid);
                            }
                        }
                    }
                }

                final int pccUid = snapshot.getPackageUidInternal(
                        packageName, MATCH_ALL, userId,
                        Process.SYSTEM_UID, true /* forPcc */);
                if (pccUid != INVALID_UID
                        && ami.getUidProcessState(pccUid) != PROCESS_STATE_NONEXISTENT) {
                    pccUids.add(pccUid);
                }
            }
        }

        // 2. Lock briefly to merge results and filter out processes that died early.
        synchronized (mLock) {
            ownerUids.removeAll(mEarlyDeadUids);
            isolatedUids.removeAll(mEarlyDeadUids);
            pccUids.removeAll(mEarlyDeadUids);
            mEarlyDeadUids.clear();

            for (int i = 0; i < ownerUids.size(); i++) {
                Slog.d(TAG, "Adding uid " + ownerUids.valueAt(i) + " for package " + packageName);
            }
            for (int i = 0; i < isolatedUids.size(); i++) {
                Slog.d(TAG, "Adding isolated uid " + isolatedUids.valueAt(i) + " for package "
                        + packageName);
            }
            for (int i = 0; i < pccUids.size(); i++) {
                Slog.d(TAG, "Adding pcc uid " + pccUids.valueAt(i) + " for package " + packageName);
            }

            mActiveUids.addAll(ownerUids);
            mActiveUids.addAll(isolatedUids);
            mActiveUids.addAll(pccUids);

            mSetupComplete = true;
            if (mActiveUids.isEmpty()) {
                return true;
            }
        }

        try {
            return mUidsGoneCountDownLatch.await(mMaxWaitTimeoutMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // no-op
        }
        return false;
    }
}
