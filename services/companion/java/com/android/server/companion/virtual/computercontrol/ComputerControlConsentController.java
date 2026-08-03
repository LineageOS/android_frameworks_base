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

package com.android.server.companion.virtual.computercontrol;

import static android.companion.virtualdevice.flags.Flags.computerControlConsentMigration;
import static android.permission.flags.Flags.appInteractionAccessControlEnabled;

import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getApplicationInfo;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isPackageTestOnly;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isTestAgent;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionManager;
import android.app.IOnAppInteractionAccessChangeListener;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.content.pm.UserInfo;
import android.os.Binder;
import android.os.UserHandle;
import android.os.UserManager;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.SparseArray;
import android.util.SparseIntArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;

/**
 * Manages per agent per target app user consent for computer control.
 */
final class ComputerControlConsentController {
    private static final String TAG = "ComputerControlConsentController";

    /** Callback for when consent is revoked. */
    interface ConsentRevocationListener {
        /** Called when consent for an agent is revoked (e.g. manually or via package removal). */
        void onConsentRevoked(int agentUid, @NonNull String agentPackageName);
    }

    private final Context mContext;
    private final Executor mBackgroundExecutor;
    private final ComputerControlDataStore mDataStore;
    private final PermissionManagerServiceInterface mPermissionManager;
    @Nullable
    private final AppInteractionAccessServiceInterface mAppInteractionAccessService;

    @NonNull
    private ConsentRevocationListener mConsentRevocationListener = (uid, pkg) -> {};

    // List of automatable apps per agent package uid, package name.
    // Maps: Agent UID -> (Agent Package Name -> (Target Package Name -> Consent State))
    @GuardedBy("mPerAgentUserConsents")
    private final SparseArray<Map<String, Map<String, Integer>>> mPerAgentUserConsents =
            new SparseArray<>();

    // TODO(b/519542004): Temporary sync between CC consent state stored here and the app
    //  interaction service access flags. This is to support the current Settings implementation
    //  while migrating everything else on CC side to use the app interaction access flags as
    //  backend. Once the Settings pages are ready on permission controller side, we should
    //  remove this sync logic and remove the Settings impl altogether.
    @GuardedBy("mAccessChangeListeners")
    private final SparseArray<IOnAppInteractionAccessChangeListener> mAccessChangeListeners =
            new SparseArray<>();

    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor) {
        this(context, executor, new ComputerControlDataStore(),
                LocalServices.getService(PermissionManagerServiceInterface.class),
                (appInteractionAccessControlEnabled() && computerControlConsentMigration())
                        ? LocalServices.getService(AppInteractionAccessServiceInterface.class)
                        : null);
    }

    @VisibleForTesting
    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor,
            @NonNull ComputerControlDataStore dataStore,
            @NonNull PermissionManagerServiceInterface permissionManager,
            @Nullable AppInteractionAccessServiceInterface appInteractionAccessService) {
        mContext = context;
        mBackgroundExecutor = executor;
        mDataStore = dataStore;
        mPermissionManager = permissionManager;
        mAppInteractionAccessService = appInteractionAccessService;
    }

    /** Sets the listener for consent revocation events. */
    void setConsentRevocationListener(@NonNull ConsentRevocationListener listener) {
        mConsentRevocationListener = listener;
    }

    /**
     * Initializes the controller, reading the stored consent data and registering for package
     * removal events.
     */
    void initialize() {
        mBackgroundExecutor.execute(() -> {
            SparseArray<Map<String, Map<String, Integer>>> automatableApps =
                    mDataStore.readAutomatableAppList();
            synchronized (mPerAgentUserConsents) {
                for (int i = 0; i < automatableApps.size(); i++) {
                    mPerAgentUserConsents.put(automatableApps.keyAt(i),
                            automatableApps.valueAt(i));
                }
            }
        });

        // Register broadcast receiver for package removal events.
        final IntentFilter intentFilter = new IntentFilter(Intent.ACTION_PACKAGE_REMOVED);
        intentFilter.addDataScheme("package");
        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                final String action = intent.getAction();
                if (!Intent.ACTION_PACKAGE_REMOVED.equals(action)) {
                    return;
                }
                final boolean replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);
                if (replacing) {
                    return;
                }
                final String packageName = intent.getData().getSchemeSpecificPart();
                final int uid = intent.getIntExtra(Intent.EXTRA_UID, -1);
                if (packageName == null || uid == -1) {
                    return;
                }
                handlePackageRemoval(packageName, uid);
            }
        }, intentFilter);

        if (mAppInteractionAccessService != null) {
            final UserManager userManager = mContext.getSystemService(UserManager.class);
            if (userManager != null) {
                final List<UserInfo> aliveUsers = userManager.getAliveUsers();
                for (int i = 0; i < aliveUsers.size(); i++) {
                    registerAccessChangeListenerForUser(aliveUsers.get(i).id);
                }
            }
            final UserManagerInternal umi = LocalServices.getService(UserManagerInternal.class);
            if (umi != null) {
                umi.addUserLifecycleListener(new UserManagerInternal.UserLifecycleListener() {
                    @Override
                    public void onUserCreated(UserInfo user, @Nullable Object token) {
                        registerAccessChangeListenerForUser(user.id);
                    }

                    @Override
                    public void onUserRemoved(UserInfo user) {
                        unregisterAccessChangeListenerForUser(user.id);
                    }
                });
            }
        }
    }

    private void registerAccessChangeListenerForUser(int userId) {
        if (mAppInteractionAccessService == null) {
            return;
        }
        final IOnAppInteractionAccessChangeListener listener;
        synchronized (mAccessChangeListeners) {
            if (mAccessChangeListeners.contains(userId)) {
                return;
            }
            listener =
                    new IOnAppInteractionAccessChangeListener.Stub() {
                        @Override
                        @RequiresNoPermission
                        public void onAppInteractionAccessChanged(int interactorUid) {
                            handleAppInteractionAccessChanged(interactorUid);
                        }
                    };
            mAccessChangeListeners.put(userId, listener);
        }
        try {
            mAppInteractionAccessService.addOnAccessChangedListener(listener, userId);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to register AppInteractionAccessService listener for user "
                    + userId, e);
            synchronized (mAccessChangeListeners) {
                mAccessChangeListeners.remove(userId);
            }
        }
    }

    private void unregisterAccessChangeListenerForUser(int userId) {
        if (mAppInteractionAccessService == null) {
            return;
        }
        final IOnAppInteractionAccessChangeListener listener;
        synchronized (mAccessChangeListeners) {
            listener = mAccessChangeListeners.get(userId);
            if (listener == null) {
                return;
            }
            mAccessChangeListeners.remove(userId);
        }
        try {
            mAppInteractionAccessService.removeOnAccessChangedListener(listener, userId);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to remove AppInteractionAccessService listener for user "
                    + userId, e);
        }
    }

    /** Returns a map of target packages to their current consent states for the given agent. */
    Map<String, Integer> getUserConsents(int agentUid, @NonNull String agentPackageName) {
        synchronized (mPerAgentUserConsents) {
            final Map<String, Map<String, Integer>> agentMap =
                    mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                return Collections.emptyMap();
            }
            final Map<String, Integer> targetMap = agentMap.get(agentPackageName);
            if (targetMap == null) {
                return Collections.emptyMap();
            }
            Map<String, Integer> result = new ArrayMap<>();
            result.putAll(targetMap);
            return result;
        }
    }

    /**
     * Returns a map of agent UID to target UIDs and their corresponding consent states
     * across all users.
     */
    @NonNull
    SparseArray<SparseIntArray> getComputerControlConsentStates() {
        final SparseArray<ArrayMap<String, ArrayMap<String, Integer>>> consentsCopy =
                new SparseArray<>();
        synchronized (mPerAgentUserConsents) {
            for (int i = 0; i < mPerAgentUserConsents.size(); i++) {
                final int agentUid = mPerAgentUserConsents.keyAt(i);
                final Map<String, Map<String, Integer>> agentMap =
                        mPerAgentUserConsents.valueAt(i);
                final ArrayMap<String, ArrayMap<String, Integer>> agentMapCopy =
                        new ArrayMap<>(agentMap.size());
                for (Map.Entry<String, Map<String, Integer>> entry : agentMap.entrySet()) {
                    final ArrayMap<String, Integer> targetCopy = new ArrayMap<>();
                    targetCopy.putAll(entry.getValue());
                    agentMapCopy.put(entry.getKey(), targetCopy);
                }
                consentsCopy.put(agentUid, agentMapCopy);
            }
        }

        final SparseArray<SparseIntArray> result = new SparseArray<>();
        for (int i = 0; i < consentsCopy.size(); i++) {
            final int agentUid = consentsCopy.keyAt(i);
            final int userId = UserHandle.getUserId(agentUid);
            final PackageManager pm = getPackageManagerForUser(userId);
            final ArrayMap<String, ArrayMap<String, Integer>> agentMap = consentsCopy.valueAt(i);
            final SparseIntArray mergedTargetMap = new SparseIntArray();
            for (int j = 0; j < agentMap.size(); j++) {
                final ArrayMap<String, Integer> targetMap = agentMap.valueAt(j);
                for (int k = 0; k < targetMap.size(); k++) {
                    final String targetPkg = targetMap.keyAt(k);
                    final int consent = targetMap.valueAt(k);
                    try {
                        // Resolve target package name to UID for the same user as the agent.
                        final int targetUid = pm.getPackageUid(targetPkg, 0);
                        final int existingConsent = mergedTargetMap.get(targetUid, -1);
                        if (existingConsent == -1) {
                            mergedTargetMap.put(targetUid, consent);
                        } else {
                            mergedTargetMap.put(targetUid, Math.max(existingConsent, consent));
                        }
                    } catch (NameNotFoundException e) {
                        Slog.w(TAG, "Target package not found: " + targetPkg + " for user "
                                + userId, e);
                    }
                }
            }
            if (mergedTargetMap.size() > 0) {
                result.put(agentUid, mergedTargetMap);
            }
        }
        return result;
    }

    /** Sets the consent state for the agent to automate the target app. */
    void setUserConsent(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName, int consentState) {
        setUserConsentInternal(agentUid, agentPackageName, targetPackageName, consentState);
        updateAppInteractionAccessService(agentUid, agentPackageName, targetPackageName,
                consentState);
    }

    private void setUserConsentInternal(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName, int consentState) {
        synchronized (mPerAgentUserConsents) {
            Map<String, Map<String, Integer>> agentMap = mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                agentMap = new ArrayMap<>();
                mPerAgentUserConsents.put(agentUid, agentMap);
            }
            Map<String, Integer> targetMap = agentMap.get(agentPackageName);
            if (targetMap == null) {
                targetMap = new ArrayMap<>();
                agentMap.put(agentPackageName, targetMap);
            }
            Integer oldState = targetMap.put(targetPackageName, consentState);
            if (oldState != null && oldState == consentState) {
                return;
            }
            scheduleWritePerAgentConsentData();
            boolean wasAllowed = oldState == null
                    || oldState != ComputerControlConsentManager.NOT_ALLOWED;
            if (wasAllowed && consentState == ComputerControlConsentManager.NOT_ALLOWED) {
                mConsentRevocationListener.onConsentRevoked(agentUid, agentPackageName);
            }
        }
    }

    private static final int ACCESS_FLAGS_MASK =
            AppInteractionManager.ACCESS_FLAG_MASK_USER
                    | AppInteractionManager.ACCESS_FLAG_ONE_TIME
                    | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE;

    private void updateAppInteractionAccessService(int agentUid,
            @NonNull String agentPackageName, @NonNull String targetPackageName,
            @ComputerControlConsentManager.ConsentState int consentState) {
        if (mAppInteractionAccessService == null) {
            return;
        }
        final int userId = UserHandle.getUserId(agentUid);
        int flags = 0;
        if (consentState == ComputerControlConsentManager.ALLOWED) {
            flags = AppInteractionManager.ACCESS_FLAG_USER_GRANTED;
        } else if (consentState == ComputerControlConsentManager.NOT_ALLOWED) {
            flags = AppInteractionManager.ACCESS_FLAG_USER_REVOKED
                    | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE;
        } else if (consentState == ComputerControlConsentManager.DEFAULT) {
            flags = AppInteractionManager.ACCESS_FLAG_ONE_TIME;
        }
        final long token = Binder.clearCallingIdentity();
        try {
            mAppInteractionAccessService.updateAccessFlags(
                    agentPackageName, userId, targetPackageName, userId,
                    ACCESS_FLAGS_MASK, flags);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to update access flags in AppInteractionAccessService", e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void removeUserConsentInternal(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName) {
        synchronized (mPerAgentUserConsents) {
            Map<String, Map<String, Integer>> agentMap = mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                return;
            }
            Map<String, Integer> targetMap = agentMap.get(agentPackageName);
            if (targetMap == null) {
                return;
            }
            if (targetMap.remove(targetPackageName) != null) {
                if (targetMap.isEmpty()) {
                    agentMap.remove(agentPackageName);
                    if (agentMap.isEmpty()) {
                        mPerAgentUserConsents.remove(agentUid);
                    }
                }
                scheduleWritePerAgentConsentData();
            }
        }
    }

    private void handleAppInteractionAccessChanged(int interactorUid) {
        if (mAppInteractionAccessService == null) {
            return;
        }
        final String[] packageNames = mContext.getPackageManager().getPackagesForUid(interactorUid);
        if (packageNames == null || packageNames.length == 0) {
            return;
        }
        final int userId = UserHandle.getUserId(interactorUid);
        final long token = Binder.clearCallingIdentity();
        try {
            for (int i = 0; i < packageNames.length; i++) {
                final String agentPackageName = packageNames[i];
                final Map<String, Integer> targetFlagsMap =
                        mAppInteractionAccessService.getInteractorAccessFlags(
                                agentPackageName, userId);
                if (targetFlagsMap == null) {
                    continue;
                }
                for (Map.Entry<String, Integer> entry : targetFlagsMap.entrySet()) {
                    final int flags = entry.getValue() != null ? entry.getValue() : 0;
                    final String targetPackageName = entry.getKey();
                    if ((flags & (AppInteractionManager.ACCESS_FLAG_USER_REVOKED
                            | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE)) != 0) {
                        setUserConsentInternal(
                                interactorUid, agentPackageName, targetPackageName,
                                ComputerControlConsentManager.NOT_ALLOWED);
                    } else if ((flags & AppInteractionManager.ACCESS_FLAG_USER_GRANTED) != 0) {
                        setUserConsentInternal(
                                interactorUid, agentPackageName, targetPackageName,
                                ComputerControlConsentManager.ALLOWED);
                    } else if ((flags & AppInteractionManager.ACCESS_FLAG_ONE_TIME) != 0) {
                        setUserConsentInternal(
                                interactorUid, agentPackageName, targetPackageName,
                                ComputerControlConsentManager.DEFAULT);
                    } else if (flags == 0) {
                        removeUserConsentInternal(
                                interactorUid, agentPackageName, targetPackageName);
                    }
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Error handling AppInteraction access change for uid " + interactorUid, e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    /** Returns the current consent state for the agent to automate the target application. */
    int getUserConsent(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName) {
        // Allow test agents to automate test targets regardless of formal consent records.
        final PackageManager pm = getPackageManagerForUser(UserHandle.getUserId(agentUid));
        if (isTestAgent(agentUid, agentPackageName, pm, mPermissionManager)) {
            final ApplicationInfo targetAppInfo = getApplicationInfo(targetPackageName, pm);
            if (targetAppInfo != null && isPackageTestOnly(targetAppInfo)) {
                Slog.i(TAG, "getUserConsent: Allowing test automation "
                        + "for test agent " + agentPackageName + " on target " + targetPackageName);
                return ComputerControlConsentManager.ALLOWED;
            }
        }

        synchronized (mPerAgentUserConsents) {
            final Map<String, Map<String, Integer>> agentMap =
                    mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                return ComputerControlConsentManager.DEFAULT;
            }
            final Map<String, Integer> targetMap = agentMap.get(agentPackageName);
            if (targetMap == null) {
                return ComputerControlConsentManager.DEFAULT;
            }
            return targetMap.getOrDefault(targetPackageName,
                    ComputerControlConsentManager.DEFAULT);
        }
    }

    /** Resets all user consents for the given agent to the default state. */
    void clearAllUserConsents(int agentUid, @NonNull String agentPackageName) {
        final Map<String, Integer> targetMap;
        synchronized (mPerAgentUserConsents) {
            final Map<String, Map<String, Integer>> agentMap =
                    mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                return;
            }
            targetMap = agentMap.remove(agentPackageName);
            if (targetMap == null) {
                return;
            }
            if (agentMap.isEmpty()) {
                mPerAgentUserConsents.remove(agentUid);
            }
            scheduleWritePerAgentConsentData();
            mConsentRevocationListener.onConsentRevoked(agentUid, agentPackageName);
        }
        if (mAppInteractionAccessService != null) {
            final int userId = UserHandle.getUserId(agentUid);
            final long token = Binder.clearCallingIdentity();
            try {
                for (String targetPackageName : targetMap.keySet()) {
                    mAppInteractionAccessService.updateAccessFlags(
                            agentPackageName, userId, targetPackageName, userId,
                            ACCESS_FLAGS_MASK, /* flags = */ 0);
                }
            } catch (Exception e) {
                Slog.e(TAG, "Failed to clear access flags in AppInteractionAccessService", e);
            } finally {
                Binder.restoreCallingIdentity(token);
            }
        }
    }

    private void handlePackageRemoval(@NonNull String packageName, int uid) {
        final int userId = UserHandle.getUserId(uid);
        synchronized (mPerAgentUserConsents) {
            boolean changed = false;
            // If the removed package was an agent, remove it from the agent map
            Map<String, Map<String, Integer>> agentMap = mPerAgentUserConsents.get(uid);
            if (agentMap != null) {
                if (agentMap.remove(packageName) != null) {
                    changed = true;
                    mConsentRevocationListener.onConsentRevoked(uid, packageName);
                }
                if (agentMap.isEmpty()) {
                    mPerAgentUserConsents.remove(uid);
                }
            }

            // If the removed package was a target app, notify all agents of that user
            // that might have had consent for it.
            for (int i = 0; i < mPerAgentUserConsents.size(); i++) {
                final int agentUid = mPerAgentUserConsents.keyAt(i);
                if (UserHandle.getUserId(agentUid) == userId) {
                    Map<String, Map<String, Integer>> map = mPerAgentUserConsents.valueAt(i);
                    for (Map.Entry<String, Map<String, Integer>> entry : map.entrySet()) {
                        String agentPackageName = entry.getKey();
                        Map<String, Integer> targetMap = entry.getValue();
                        if (targetMap.remove(packageName) != null) {
                            changed = true;
                            mConsentRevocationListener.onConsentRevoked(agentUid, agentPackageName);
                        }
                    }
                }
            }
            if (changed) {
                scheduleWritePerAgentConsentData();
            }
        }
    }

    private void scheduleWritePerAgentConsentData() {
        // Create a copy of the data to write, to avoid holding the lock during I/O.
        final SparseArray<Map<String, Map<String, Integer>>> automatableAppsCopy =
                new SparseArray<>();
        synchronized (mPerAgentUserConsents) {
            for (int i = 0; i < mPerAgentUserConsents.size(); i++) {
                int key = mPerAgentUserConsents.keyAt(i);
                Map<String, Map<String, Integer>> value = mPerAgentUserConsents.valueAt(i);
                Map<String, Map<String, Integer>> valueCopy = new ArrayMap<>();
                for (Map.Entry<String, Map<String, Integer>> entry : value.entrySet()) {
                    Map<String, Integer> targetCopy = new ArrayMap<>();
                    targetCopy.putAll(entry.getValue());
                    valueCopy.put(entry.getKey(), targetCopy);
                }
                automatableAppsCopy.put(key, valueCopy);
            }
        }
        mBackgroundExecutor.execute(() -> {
            mDataStore.writeAutomatableAppList(automatableAppsCopy);
        });
    }

    private PackageManager getPackageManagerForUser(int userId) {
        final UserHandle user = UserHandle.of(userId);
        final long token = Binder.clearCallingIdentity();
        try {
            return mContext.createContextAsUser(user, /* flags = */ 0).getPackageManager();
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }
}
