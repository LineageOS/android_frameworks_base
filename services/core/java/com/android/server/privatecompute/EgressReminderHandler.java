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

package com.android.server.privatecompute;

import static android.app.role.RoleManager.ROLE_ASSISTANT;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.UserIdInt;
import android.annotation.WorkerThread;
import android.app.ActivityManager;
import android.app.role.RoleManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.UserHandle;
import android.os.UserManager;
import android.service.personalcontext.PersonalContextManager;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseBooleanArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

/**
 * Handler class managed by {@link PccSandboxManagerService} that orchestrates
 * the database, job scheduling, and receivers for PCC egress notification reminders.
 */
public final class EgressReminderHandler {
    private static final String TAG = "EgressReminderHandler";

    public static final String FEATURE_PROACTIVE_ASSISTANCE = "Proactive_Assistance";

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    static final long REMINDER_INTERVAL_MILLIS = TimeUnit.DAYS.toMillis(180);

    private final Context mContext;
    private final Executor mBackgroundExecutor;
    private final EgressReminderNotifier mNotifier;
    private final EgressReminderDatabaseHandler mDatabaseHandler;

    private final Object mLock = new Object();
    private final Object mProactiveListenersLock = new Object();

    @GuardedBy("mLock")
    private final SparseArray<String> mDefaultAssistantPackages = new SparseArray<>();
    @GuardedBy("mLock")
    private final SparseBooleanArray mProactiveAssistanceEnabled = new SparseBooleanArray();
    @GuardedBy("mProactiveListenersLock")
    private final SparseArray<Runnable> mProactiveAssistanceListeners = new SparseArray<>();
    @GuardedBy("mLock")
    private boolean mIsUnlockReceiverRegistered = false;

    /** Receiver for user unlock events. */
    private final BroadcastReceiver mUserPresentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            int userId = UserHandle.USER_NULL;
            if (Intent.ACTION_USER_PRESENT.equals(action)) {
                userId = ActivityManager.getCurrentUser();
            } else if (Intent.ACTION_PROFILE_ACCESSIBLE.equals(action)) {
                UserHandle userHandle =
                        intent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class);
                if (userHandle != null) {
                    userId = userHandle.getIdentifier();
                }
            }

            if (userId != UserHandle.USER_NULL) {
                final int finalUserId = userId;
                mBackgroundExecutor.execute(() -> handleUserUnlocked(finalUserId));
            }
        }
    };

    /** Receiver for user removal events. */
    private final BroadcastReceiver mUserRemovedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_USER_REMOVED.equals(intent.getAction())) {
                int userId = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL);
                if (userId != UserHandle.USER_NULL) {
                    mBackgroundExecutor.execute(() -> handleUserRemoved(userId));
                }
            }
        }
    };

    /** Receiver for notification action clicks. */
    private final BroadcastReceiver mNotificationActionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (EgressReminderNotifier.ACTION_DO_NOT_SHOW_AGAIN.equals(intent.getAction())) {
                int userId = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, UserHandle.USER_NULL);
                String featureName =
                        intent.getStringExtra(EgressReminderNotifier.EXTRA_FEATURE_NAME);
                if (userId != UserHandle.USER_NULL && featureName != null) {
                    mBackgroundExecutor.execute(() -> handleDoNotShowAgain(userId, featureName));
                }
            }
        }
    };

    public EgressReminderHandler(
            @NonNull Context context, @NonNull EgressReminderDatabaseHandler databaseHandler) {
        this(context, databaseHandler, BackgroundThread.getExecutor());
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    EgressReminderHandler(@NonNull Context context,
            @NonNull EgressReminderDatabaseHandler databaseHandler,
            @NonNull Executor backgroundExecutor) {
        mContext = context;
        mDatabaseHandler = databaseHandler;
        mBackgroundExecutor = backgroundExecutor;
        mNotifier = new EgressReminderNotifier(context);
    }

    /**
     * Initializes dynamic receivers, default assistant packages, and proactive assistance
     * listeners on boot.
     */
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    public void onBoot() {
        // Register user removal receiver
        IntentFilter removedFilter = new IntentFilter(Intent.ACTION_USER_REMOVED);
        mContext.registerReceiverAsUser(mUserRemovedReceiver, UserHandle.ALL, removedFilter,
                null /* permission */, null /* scheduler */);

        // Register notification action receiver (system only, across all users)
        IntentFilter actionFilter =
                new IntentFilter(EgressReminderNotifier.ACTION_DO_NOT_SHOW_AGAIN);
        mContext.registerReceiverForAllUsers(mNotificationActionReceiver, actionFilter,
                null /* permission */, null /* scheduler */, Context.RECEIVER_NOT_EXPORTED);

        mBackgroundExecutor.execute(() -> {
            if (mDatabaseHandler.hasPendingReminders()) {
                registerUnlockReceiver();
            }
            UserManager userManager = mContext.getSystemService(UserManager.class);
            if (userManager != null) {
                for (UserHandle user : userManager.getUserHandles(true)) {
                    int userId = user.getIdentifier();
                    updateAndReturnDefaultAssistantForUser(userId);
                    registerProactiveAssistanceListenerAndSyncState(userId);
                }
            }
        });
    }

    /**
     * Reports an egress event for the user, feature, and component name.
     */
    public void reportEgress(int userId, @NonNull String featureName,
            @NonNull String componentName) {
        mBackgroundExecutor.execute(() -> {
            registerProactiveAssistanceListenerAndSyncState(userId);
            mDatabaseHandler.recordEgress(
                    userId, featureName, System.currentTimeMillis(), componentName);
        });
    }

    /**
     * Handles assistant role change for the user.
     */
    public void onAssistantRoleChanged(int userId) {
        mBackgroundExecutor.execute(() -> {
            String oldAssistant;
            synchronized (mLock) {
                int index = mDefaultAssistantPackages.indexOfKey(userId);
                if (index < 0) {
                    updateAndReturnDefaultAssistantForUser(userId);
                    return;
                }
                oldAssistant = mDefaultAssistantPackages.valueAt(index);
            }
            String newAssistant = updateAndReturnDefaultAssistantForUser(userId);

            if (!Objects.equals(oldAssistant, newAssistant)) {
                Log.i(TAG, "Default assistant changed from " + oldAssistant
                        + " to " + newAssistant + ". Resetting reminder cadence.");
                mDatabaseHandler.resetReminderState(userId, /* featureName= */ null);
                unregisterUnlockReceiver();
            }
        });
    }

    /**
     * Evaluates reminder eligibility across active users.
     */
    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @WorkerThread
    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    public void evaluateReminders() {
        UserManager userManager = mContext.getSystemService(UserManager.class);
        if (userManager == null) {
            Log.w(TAG, "UserManager not available, skipping evaluation.");
            return;
        }

        List<UserHandle> users = userManager.getUserHandles(true);
        Set<Integer> activeUserIds = new HashSet<>();
        for (UserHandle user : users) {
            activeUserIds.add(user.getIdentifier());
        }

        List<EgressReminderState> allReminderStates = mDatabaseHandler.getAllReminderStates();
        long now = System.currentTimeMillis();
        for (EgressReminderState state : allReminderStates) {
            int userId = state.getUserId();
            if (!activeUserIds.contains(userId)) {
                Log.d(TAG, "Pruning inactive user during reminder evaluation: " + userId);
                handleUserRemoved(userId);
                continue;
            }

            if (FEATURE_PROACTIVE_ASSISTANCE
                    .equals(state.getFeatureName())) {
                PersonalContextManager pcm = getPersonalContextManager(userId);
                registerProactiveAssistanceListenerForUser(userId, pcm);
                boolean isEnabled = isProactiveAssistanceEnabledForUser(userId, pcm);
                boolean stateChanged = updateProactiveAssistanceState(userId, isEnabled);
                if (stateChanged) {
                    continue;
                }
                if (!isEnabled || !state.isReminderEnabled()) {
                    continue;
                }
                boolean reminderExpired = (now - state.getLastReminderTimestamp())
                        >= REMINDER_INTERVAL_MILLIS;
                boolean egressRecent = (now - state.getLastEgressTimestamp())
                        <= REMINDER_INTERVAL_MILLIS;
                if (reminderExpired && egressRecent && !state.isReminderPending()) {
                    mDatabaseHandler.setReminderPending(
                            userId,
                            state.getFeatureName(),
                            true);
                    registerUnlockReceiver();
                    Log.d(TAG, "Marked reminder pending for user: " + userId);
                }
            }
        }
        unregisterUnlockReceiver();
    }

    /**
     * Returns the underlying database handler.
     */
    @NonNull
    public EgressReminderDatabaseHandler getDatabaseHandler() {
        return mDatabaseHandler;
    }

    /**
     * Returns the underlying egress reminder notifier.
     */
    @NonNull
    public EgressReminderNotifier getNotifier() {
        return mNotifier;
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @WorkerThread
    void handleUserUnlocked(@UserIdInt int userId) {
        showNotificationIfPending(userId);
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @WorkerThread
    void handleUserRemoved(@UserIdInt int userId) {
        unregisterProactiveAssistanceListenerForUser(userId);
        synchronized (mLock) {
            mDefaultAssistantPackages.remove(userId);
            mProactiveAssistanceEnabled.delete(userId);
        }
        mDatabaseHandler.deleteUser(userId);
        unregisterUnlockReceiver();
        Log.d(TAG, "Cleaned up database for removed user: " + userId);
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @WorkerThread
    void handleDoNotShowAgain(@UserIdInt int userId, @NonNull String featureName) {
        mDatabaseHandler.setReminderEnabled(userId, featureName, false);
        mNotifier.cancelNotification(userId, featureName);
        unregisterUnlockReceiver();
        Log.d(TAG, "User opted out of reminders for feature: " + featureName
                + ", user: " + userId);
    }

    private void registerProactiveAssistanceListenerAndSyncState(int userId) {
        PersonalContextManager pcm = getPersonalContextManager(userId);
        registerProactiveAssistanceListenerForUser(userId, pcm);
        boolean isEnabled = isProactiveAssistanceEnabledForUser(userId, pcm);
        updateProactiveAssistanceState(userId, isEnabled);
    }

    private void registerProactiveAssistanceListenerForUser(
            int userId, @Nullable PersonalContextManager pcm) {
        if (pcm != null) {
            synchronized (mProactiveListenersLock) {
                if (mProactiveAssistanceListeners.indexOfKey(userId) < 0) {
                    Runnable listener = () -> handlePersonalContextEnabledChanged(userId);
                    mProactiveAssistanceListeners.put(userId, listener);
                    try {
                        pcm.registerOnPersonalContextEnabledChangedListener(
                                mBackgroundExecutor, listener);
                        Log.d(TAG, "Registered proactive assistance listener for user: " + userId);
                    } catch (Exception e) {
                        mProactiveAssistanceListeners.remove(userId);
                        Log.e(TAG, "Failed to register proactive assistance listener for user: "
                                + userId, e);
                    }
                }
            }
        }
    }

    private void unregisterProactiveAssistanceListenerForUser(int userId) {
        synchronized (mProactiveListenersLock) {
            Runnable listener = mProactiveAssistanceListeners.get(userId);
            if (listener != null) {
                PersonalContextManager pcm = getPersonalContextManager(userId);
                if (pcm != null) {
                    try {
                        pcm.unregisterOnPersonalContextEnabledChangedListener(listener);
                        Log.d(TAG,
                                "Unregistered proactive assistance listener for user: " + userId);
                    } catch (Exception e) {
                        Log.e(TAG,
                                "Failed to unregister proactive assistance listener for user: "
                                        + userId, e);
                    }
                }
                mProactiveAssistanceListeners.remove(userId);
            }
        }
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    @WorkerThread
    void handlePersonalContextEnabledChanged(int userId) {
        PersonalContextManager pcm = getPersonalContextManager(userId);
        boolean isEnabled = isProactiveAssistanceEnabledForUser(userId, pcm);
        updateProactiveAssistanceState(userId, isEnabled);
    }

    private boolean updateProactiveAssistanceState(int userId, boolean currentState) {
        boolean previousState;
        synchronized (mLock) {
            int index = mProactiveAssistanceEnabled.indexOfKey(userId);
            if (index < 0) {
                mProactiveAssistanceEnabled.put(userId, currentState);
                return false;
            }
            previousState = mProactiveAssistanceEnabled.valueAt(index);
            mProactiveAssistanceEnabled.setValueAt(index, currentState);
        }

        if (previousState != currentState) {
            Log.i(TAG, "Proactive assistance enabled state changed from " + previousState
                    + " to " + currentState + " for user " + userId
                    + ". Resetting reminder state.");
            if (!currentState) {
                mNotifier.cancelNotification(
                        userId, FEATURE_PROACTIVE_ASSISTANCE);
            }
            mDatabaseHandler.resetReminderState(
                    userId, FEATURE_PROACTIVE_ASSISTANCE);
            unregisterUnlockReceiver();
            return true;
        }
        return false;
    }

    @WorkerThread
    private void showNotificationIfPending(int userId) {
        List<EgressReminderState> states =
                mDatabaseHandler.getReminderStates(userId, /* featureName= */ null);
        long now = System.currentTimeMillis();
        for (EgressReminderState state : states) {
            if (!state.isReminderEnabled() || !state.isReminderPending()) {
                continue;
            }

            if (FEATURE_PROACTIVE_ASSISTANCE
                    .equals(state.getFeatureName())) {
                PersonalContextManager pcm = getPersonalContextManager(userId);
                if (!isProactiveAssistanceEnabledForUser(userId, pcm)) {
                    Log.d(TAG, "PersonalContext not enabled, skipping notification for user: "
                            + userId);
                    continue;
                }
            }

            mNotifier.showNotification(userId, state.getFeatureName());
            mDatabaseHandler.recordReminderShown(userId, state.getFeatureName(), now);
        }
        unregisterUnlockReceiver();
    }

    private boolean isProactiveAssistanceEnabledForUser(
            int userId, @Nullable PersonalContextManager pcm) {
        if (pcm == null) {
            return false;
        }
        try {
            return pcm.isEnabled();
        } catch (Exception e) {
            Log.w(TAG, "Error checking PersonalContextManager.isEnabled for user " + userId, e);
            return false;
        }
    }

    @Nullable
    private PersonalContextManager getPersonalContextManager(int userId) {
        try {
            Context userContext = mContext.createContextAsUser(UserHandle.of(userId), 0);
            return userContext.getSystemService(PersonalContextManager.class);
        } catch (Exception e) {
            Log.e(TAG, "Failed to get PersonalContextManager for user: " + userId, e);
            return null;
        }
    }

    @WorkerThread
    @Nullable
    private String updateAndReturnDefaultAssistantForUser(int userId) {
        RoleManager roleManager = mContext.getSystemService(RoleManager.class);
        if (roleManager == null) {
            return null;
        }
        List<String> holders = roleManager.getRoleHoldersAsUser(
                ROLE_ASSISTANT, UserHandle.of(userId));
        String assistant = (holders == null || holders.isEmpty()) ? null : holders.get(0);
        synchronized (mLock) {
            mDefaultAssistantPackages.put(userId, assistant);
        }
        return assistant;
    }

    @Nullable
    String getDefaultAssistantPackageForUser(int userId) {
        synchronized (mLock) {
            int index = mDefaultAssistantPackages.indexOfKey(userId);
            if (index >= 0) {
                return mDefaultAssistantPackages.valueAt(index);
            }
        }
        return updateAndReturnDefaultAssistantForUser(userId);
    }

    @RequiresPermission(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)
    @WorkerThread
    private void registerUnlockReceiver() {
        synchronized (mLock) {
            if (!mIsUnlockReceiverRegistered) {
                IntentFilter presentFilter = new IntentFilter();
                presentFilter.addAction(Intent.ACTION_USER_PRESENT);
                presentFilter.addAction(Intent.ACTION_PROFILE_ACCESSIBLE);
                mContext.registerReceiverAsUser(mUserPresentReceiver, UserHandle.ALL, presentFilter,
                        null /* permission */, null /* scheduler */);
                mIsUnlockReceiverRegistered = true;
                Log.d(TAG, "Registered user present receiver for pending reminders.");
            }
        }
    }

    @WorkerThread
    private void unregisterUnlockReceiver() {
        synchronized (mLock) {
            if (!mIsUnlockReceiverRegistered) {
                return;
            }
        }
        if (!mDatabaseHandler.hasPendingReminders()) {
            synchronized (mLock) {
                if (mIsUnlockReceiverRegistered) {
                    try {
                        mContext.unregisterReceiver(mUserPresentReceiver);
                    } catch (IllegalArgumentException e) {
                        Log.w(TAG, "User present receiver not registered", e);
                    }
                    mIsUnlockReceiverRegistered = false;
                    Log.d(TAG, "Unregistered user present receiver; no pending reminders.");
                }
            }
        }
    }

    @VisibleForTesting(visibility = VisibleForTesting.Visibility.PACKAGE)
    boolean isUnlockReceiverRegistered() {
        synchronized (mLock) {
            return mIsUnlockReceiverRegistered;
        }
    }
}
