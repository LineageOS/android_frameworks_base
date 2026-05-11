/*
 * Copyright (C) 2021 The Android Open Source Project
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

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SpecialUsers.CanBeALL;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo.Reason;
import android.app.ApplicationExitInfo.SubReason;
import android.content.pm.PackageManager;
import android.os.UserHandle;

import dalvik.system.CloseGuard;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Class that freezes and kills the given package upon creation, and
 * unfreezes it upon closing. This is typically used when doing surgery on
 * app code/data to prevent the app from running while you're working.
 */
final class PackageFreezer implements AutoCloseable {
    @Nullable private InstallRequest mInstallRequest;

    private final String mPackageName;

    private final AtomicBoolean mClosed = new AtomicBoolean();
    private final CloseGuard mCloseGuard = CloseGuard.get();

    @NonNull
    private final PackageManagerService mPm;

    /**
     * Create and return a stub freezer that doesn't actually do anything,
     * typically used when someone requested
     * {@link PackageManager#INSTALL_DONT_KILL_APP} or
     * {@link PackageManager#DELETE_DONT_KILL_APP}.
     */
    PackageFreezer(PackageManagerService pm, @Nullable InstallRequest request) {
        mPm = pm;
        mPackageName = null;
        mClosed.set(true);
        mCloseGuard.open("close");
        mInstallRequest = request;
        // We only focus on the install Freeze metrics now
        if (mInstallRequest != null) {
            mInstallRequest.onFreezeStarted();
        }
    }

    PackageFreezer(String packageName, @CanBeALL @UserIdInt int userId, String killReason,
            PackageManagerService pm, @Reason int exitInfoReason, @SubReason int exitInfoSubReason,
            @Nullable InstallRequest request, boolean waitAppKilled) {
        this(packageName, userId, killReason, pm, exitInfoReason, exitInfoSubReason,
                request, waitAppKilled, false);
    }

    PackageFreezer(String packageName, @CanBeALL @UserIdInt int userId, String killReason,
            PackageManagerService pm, @Reason int exitInfoReason, @SubReason int exitInfoSubReason,
            @Nullable InstallRequest request) {
        this(packageName, userId, killReason, pm, exitInfoReason, exitInfoSubReason,
                request, false, false);
    }

    PackageFreezer(String packageName, @CanBeALL @UserIdInt int userId, String killReason,
            PackageManagerService pm, @Reason int exitInfoReason, @SubReason int exitInfoSubReason,
            @Nullable InstallRequest request, boolean waitAppKilled, boolean waitAppStopped) {
        mPm = pm;
        mPackageName = packageName;
        mInstallRequest = request;
        final PackageSetting ps;
        // We only focus on the metrics for STEP_FREEZE_INSTALL and its sub-steps.
        if (mInstallRequest != null) {
            mInstallRequest.onFreezeStarted();
            if (waitAppStopped) {
                mInstallRequest.onStopAndKillStarted();
            }
        }
        synchronized (mPm.mLock) {
            final int refCounts = mPm.mFrozenPackages
                    .getOrDefault(mPackageName, 0 /* defaultValue */) + 1;
            mPm.mFrozenPackages.put(mPackageName, refCounts);
            ps = mPm.mSettings.getPackageLPr(mPackageName);
        }
        if (ps != null) {
            fetchAndSaveAppState(ps.getAppId(), userId);
            if (waitAppStopped) {
                mPm.stopAndKillApplication(ps.getPackageName(), ps.getAppId(), userId, killReason,
                        exitInfoReason, exitInfoSubReason);
            } else if (waitAppKilled) {
                mPm.killApplicationSync(ps.getPackageName(), ps.getAppId(), userId, killReason,
                        exitInfoReason, exitInfoSubReason);
            } else {
                mPm.killApplication(ps.getPackageName(), ps.getAppId(), userId, killReason,
                        exitInfoReason, exitInfoSubReason);
            }
        }
        mCloseGuard.open("close");
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    private void fetchAndSaveAppState(int appId, int userId) {
        if (mInstallRequest == null) {
            return;
        }
        int targetUserId = userId;
        if (targetUserId == UserHandle.USER_ALL) {
            targetUserId = ActivityManager.getCurrentUser();
        }
        int uid = UserHandle.getUid(targetUserId, appId);

        ActivityManager am = mPm.mContext.getSystemService(ActivityManager.class);
        if (am != null) {
            mInstallRequest.setAppImportance(am.getUidImportance(uid));
        }
    }

    @Override
    protected void finalize() throws Throwable {
        try {
            mCloseGuard.warnIfOpen();
            close();
        } finally {
            super.finalize();
        }
    }

    @Override
    public void close() {
        mCloseGuard.close();
        if (mClosed.compareAndSet(false, true)) {
            synchronized (mPm.mLock) {
                final int refCounts = mPm.mFrozenPackages
                        .getOrDefault(mPackageName, 0 /* defaultValue */) - 1;
                if (refCounts > 0) {
                    mPm.mFrozenPackages.put(mPackageName, refCounts);
                } else {
                    mPm.mFrozenPackages.remove(mPackageName);
                }
            }
        }
        // We only focus on the install Freeze metrics now
        if (mInstallRequest != null) {
            mInstallRequest.onFreezeCompleted();
            mInstallRequest = null;
        }
    }
}
