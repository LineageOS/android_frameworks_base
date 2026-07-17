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

package com.android.server.aiseal;

import android.annotation.NonNull;
import android.annotation.PermissionManuallyEnforced;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.os.Binder;
import android.os.Environment;
import android.os.IBinder;
import android.os.IBinder.DeathRecipient;
import android.os.Process;
import android.os.RemoteException;
import android.os.SELinux;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.os.UserManager;
import android.text.format.DateUtils;
import android.util.ArraySet;
import android.util.Slog;

import com.android.internal.aiseal.IAiSealInternalService;
import com.android.internal.aiseal.IAiSealSystemInternalService;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.SystemService;
import com.android.server.SystemService.TargetUser;

import java.io.File;
import java.util.Objects;
import java.util.Set;

/** AiSeal system service. */
public class AiSealSystemService extends SystemService implements ComponentCallbacks2 {

    private static final String TAG = "AiSealSystemService";
    private static final String AISEAL_PRIVATE_FOLDER = "AiSeal";
    private static final String KEK_FILENAME = "kek";
    private static final String AISEAL_SYSTEM_SERVICE_NAME = "aiseal_system_internal";
    private static final int MAX_UNLOCK_ATTEMPT = 4;

    private final Context mContext;

    // Synchronizes user state changes with the AiSeal internal service connection.
    static final Object sLock = new Object();

    @GuardedBy("sLock")
    private IAiSealInternalService mAiSealInternalService;

    @GuardedBy("sLock")
    private final Set<Integer> mUnlockedUsers = new ArraySet<>();

    @GuardedBy("sLock")
    private boolean mPruned = false;

    private final IBinder mServiceBinder =
            new IAiSealSystemInternalService.Stub() {
                @Override
                @PermissionManuallyEnforced
                public void registerAiSealInternalService(IAiSealInternalService binder) {
                    enforceSystemOrRoot(
                            "Calling AiSealSystemInternalService is only allowed for system");
                    AiSealSystemService.this.registerAiSealInternalService(binder);
                }
            };

    public AiSealSystemService(Context context) {
        super(context);
        mContext = Objects.requireNonNull(context);
    }

    @Override
    public void onStart() {
        Slog.i(TAG, "AiSealSystemService has started, publishing " + AISEAL_SYSTEM_SERVICE_NAME);
        publishService(AISEAL_SYSTEM_SERVICE_NAME, mServiceBinder);
        getContext().registerComponentCallbacks(this);
        mContext.registerReceiverForAllUsers(
                new UserActionReceiver(),
                new IntentFilter(Intent.ACTION_USER_REMOVED),
                /* broadcastPermission= */ null,
                /* scheduler= */ null);
    }

    @VisibleForTesting
    protected void publishService(String name, IBinder service) {
        publishBinderService(name, service);
    }

    @Override
    public void onUserUnlocking(TargetUser user) {
        synchronized (sLock) {
            onUserUnlockingLocked(user.getUserIdentifier());
        }
    }

    @Override
    public void onUserStopped(TargetUser user) {
        synchronized (sLock) {
            onUserStoppedLocked(user.getUserIdentifier());
        }
    }

    @VisibleForTesting
    public void registerAiSealInternalService(IAiSealInternalService binder) {
        synchronized (sLock) {
            mAiSealInternalService = binder;
            if (mAiSealInternalService != null) {
                try {
                    mAiSealInternalService
                            .asBinder()
                            .linkToDeath(
                                    new DeathRecipient() {
                                        @Override
                                        public void binderDied() {
                                            synchronized (sLock) {
                                                Slog.w(TAG, "AiSeal host service died");
                                                mAiSealInternalService = null;
                                            }
                                        }
                                    },
                                    0);
                } catch (RemoteException e) {
                    Slog.e(TAG, "Failed to link to death for AiSeal host callback", e);
                    mAiSealInternalService = null;
                    return;
                }
                onAiSealInternalServiceConnectedLocked();
            }
        }
    }

    @GuardedBy("sLock")
    private void onAiSealInternalServiceConnectedLocked() {
        Slog.i(TAG, "Connected to AiSeal internal service");
        for (int userId : mUnlockedUsers) {
            notifyUserUnlockingLocked(userId);
        }
    }

    @GuardedBy("sLock")
    private void onUserUnlockingLocked(int userId) {
        mUnlockedUsers.add(userId);
        if (mAiSealInternalService != null) {
            notifyUserUnlockingLocked(userId);
        } else {
            // The user will be unlocked in onAiSealInternalServiceConnected().
            Slog.w(TAG, "Not yet connected to AiSeal to unlock user " + userId);
        }
    }

    @GuardedBy("sLock")
    private void onUserStoppedLocked(int userId) {
        mUnlockedUsers.remove(userId);
        if (mAiSealInternalService != null) {
            notifyUserStoppedLocked(userId);
        } else {
            Slog.w(TAG, "Not yet connected to AiSeal to stop user " + userId);
        }
    }

    /**
     * AiSeal notifyUserUnlockingLocked, note that on seeing repeated failures, it will delete the
     * KEK file and try again.
     */
    @GuardedBy("sLock")
    public void notifyUserUnlockingLocked(int userId) {
        Slog.i(TAG, "Unlocking user " + userId);
        if (!mPruned) {
            mPruned = true;
            try {
                int[] userIds = mContext
                        .getSystemService(UserManager.class)
                        .getUsers()
                        .stream()
                        .mapToInt(user -> user.id)
                        .toArray();
                mAiSealInternalService.pruneUsers(userIds);
            } catch (Exception e) {
                Slog.wtf(TAG, "Pruning users failed - carry on", e);
            }
        }

        File kekFile = getKekFile(userId);
        kekFile.getParentFile().mkdirs();
        SELinux.restorecon(kekFile.getParentFile());
        // Logic: Attempt to unlock MAX_UNLOCK_ATTEMPT times, (on failure) cleanup, delete user data
        // for `userId` ->  try MAX_UNLOCK_ATTEMPT times -> (on failure) Give up unlocking.
        Runnable phase2 =
                () -> {
                    synchronized (sLock) {
                        attemptNotifyUserUnlockingLocked(
                                userId,
                                kekFile,
                                MAX_UNLOCK_ATTEMPT,
                                () -> {
                                    Slog.wtf(
                                            TAG,
                                            "Unable to unlock user: " + userId + " - giving up.");
                                });
                    }
                };

        Runnable phase1Failure =
                () -> {
                    synchronized (sLock) {
                        Slog.wtf(TAG, "Removing user " + userId + "'s files and key");
                        try {
                            mAiSealInternalService.onUserRemoved(userId);
                        } catch (Exception e) {
                            Slog.wtf("Failed to remove kek on failed unlock of user " + userId, e);
                        }
                        kekFile.delete();
                        phase2.run();
                    }
                };

        attemptNotifyUserUnlockingLocked(userId, kekFile, MAX_UNLOCK_ATTEMPT, phase1Failure);
    }

    @GuardedBy("sLock")
    private void attemptNotifyUserUnlockingLocked(
            int userId, File kekFile, int attemptsLeft, Runnable onFailure) {
        if (!mUnlockedUsers.contains(userId)) {
            Slog.w(TAG, "User " + userId + " no longer unlocked, aborting unlock retry");
            return;
        }

        try {
            mAiSealInternalService.onUserUnlocking(userId, kekFile.getAbsolutePath());
            return;
        } catch (Exception e) {
            int attempt = MAX_UNLOCK_ATTEMPT - attemptsLeft + 1;
            Slog.wtf(TAG, "Unable to unlock user " + userId + " on attempt " + attempt, e);

            if (attemptsLeft > 1) {
                postDelayed(
                        () -> {
                            synchronized (sLock) {
                                attemptNotifyUserUnlockingLocked(
                                        userId, kekFile, attemptsLeft - 1, onFailure);
                            }
                        },
                        DateUtils.SECOND_IN_MILLIS);
                return;
            } else if (onFailure != null) {
                onFailure.run();
            }
        }
    }

    /** AiSeal notifyUserStoppedLocked */
    @GuardedBy("sLock")
    public void notifyUserStoppedLocked(int userId) {
        Slog.i(TAG, "Stopping user " + userId);
        try {
            mAiSealInternalService.onUserStopped(userId);
        } catch (Exception e) {
            Slog.wtf(TAG, "Unable to stop user " + userId, e);
        }
    }

    private class UserActionReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(@NonNull Context context, @NonNull Intent intent) {
            Objects.requireNonNull(context);
            Objects.requireNonNull(intent);
            if (Intent.ACTION_USER_REMOVED.equals(intent.getAction())) {
                UserHandle userHandle = intent.getParcelableExtra(Intent.EXTRA_USER);
                if (userHandle == null) {
                    Slog.e(
                            TAG,
                            "Extra " + Intent.EXTRA_USER + " is missing in the intent: " + intent);
                    return;
                }
                onUserRemoved(userHandle);
            } else {
                Slog.e(TAG, "Received unknown intent: " + intent);
            }
        }
    }

    // Delete all AiSeal data to ensure the user data is properly destroyed when a user profile is
    // removed.
    private void onUserRemoved(@NonNull UserHandle userHandle) {
        Objects.requireNonNull(userHandle);
        try {
            synchronized (sLock) {
                mAiSealInternalService.onUserRemoved(userHandle.getIdentifier());
            }
        } catch (Exception e) {
            Slog.wtf(TAG, "Failed to remove AiSeal data for user " + userHandle);
        }
    }

    private File getKekFile(int userId) {
        return Environment.buildPath(
                Environment.getDataSystemCeDirectory(userId), AISEAL_PRIVATE_FOLDER, KEK_FILENAME);
    }

    @Override
    public void onTrimMemory(int level) {
        Slog.i(TAG, "onTrimMemory level=" + level);
        // We trim on any memory pressure signal.
        synchronized (sLock) {
            if (mAiSealInternalService != null) {
                try {
                    mAiSealInternalService.trimMemory();
                } catch (Exception e) {
                    Slog.e(TAG, "Unable to trim memory", e);
                }
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {}

    @Override
    public void onLowMemory() {
        onTrimMemory(TRIM_MEMORY_COMPLETE);
    }

    @VisibleForTesting
    protected void postDelayed(Runnable r, long delayMillis) {
        com.android.internal.os.BackgroundThread.getHandler().postDelayed(r, delayMillis);
    }

    private static boolean isSystemOrRoot(int uid) {
        return uid == Process.SYSTEM_UID || uid == Process.ROOT_UID;
    }

    private static void enforceSystemOrRoot(String message) {
        if (!isSystemOrRoot(Binder.getCallingUid())) {
            throw new SecurityException(message);
        }
    }
}
