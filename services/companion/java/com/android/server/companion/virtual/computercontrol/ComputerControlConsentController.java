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
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getPackageManagerForUser;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isPackageTestOnly;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isTestAgent;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresNoPermission;
import android.app.AppInteractionAccessServiceInterface;
import android.app.AppInteractionManager;
import android.app.AppInteractionManagerInternal;
import android.app.IOnAppInteractionAccessChangeListener;
import android.companion.virtual.computercontrol.ComputerControlConsentManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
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

    private static final int ACCESS_FLAGS_MASK =
            AppInteractionManager.ACCESS_FLAG_MASK_USER
                    | AppInteractionManager.ACCESS_FLAG_ONE_TIME
                    | AppInteractionManager.ACCESS_FLAG_UNREQUESTABLE;

    /** Callback for when consent changes for an agent. */
    interface ConsentChangeListener {
        /** Called when consent for an agent changes (e.g. granted, revoked, or package removed). */
        void onConsentChanged(int agentUid);
    }

    private final Context mContext;
    private final Executor mBackgroundExecutor;
    private final ComputerControlDataStore mDataStore;
    private final PermissionManagerServiceInterface mPermissionManager;
    @Nullable
    private final AppInteractionAccessServiceInterface mAppInteractionAccessService;
    private final ComputerControlPackageManager mComputerControlPackageManager;

    @NonNull
    private ConsentChangeListener mConsentChangeListener = uid -> {};

    // Maps: Agent UID -> (Agent Package Name -> (Target Package Name -> Consent State))
    @GuardedBy("mPerAgentUserConsents")
    private final SparseArray<Map<String, Map<String, Integer>>> mPerAgentUserConsents =
            new SparseArray<>();

    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor) {
        this(context, executor, new ComputerControlPackageManager(context));
    }

    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor,
            @NonNull ComputerControlPackageManager computerControlPackageManager) {
        this(context, executor, ComputerControlDataStore.getInstance(),
                LocalServices.getService(PermissionManagerServiceInterface.class),
                LocalServices.getService(AppInteractionAccessServiceInterface.class),
                computerControlPackageManager);
    }

    @VisibleForTesting
    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor,
            @NonNull ComputerControlDataStore dataStore,
            @NonNull PermissionManagerServiceInterface permissionManager,
            @Nullable AppInteractionAccessServiceInterface appInteractionAccessService,
            @NonNull ComputerControlPackageManager computerControlPackageManager) {
        mContext = context;
        mBackgroundExecutor = executor;
        mDataStore = dataStore;
        mPermissionManager = permissionManager;
        mAppInteractionAccessService = appInteractionAccessService;
        mComputerControlPackageManager = computerControlPackageManager;
    }

    /** Sets the listener for consent change events. */
    void setConsentChangeListener(@NonNull ConsentChangeListener listener) {
        mConsentChangeListener = listener;
    }

    /**
     * Initializes the controller.
     */
    void initialize() {
        final AppInteractionAccessServiceInterface service = mAppInteractionAccessService;
        if (service != null && appInteractionAccessControlEnabled()
                && computerControlConsentMigration()) {
            initialize(service);
        } else {
            initializeLegacy();
        }
    }

    /** Returns the current consent state for the agent to automate the target application. */
    @ComputerControlConsentManager.ConsentState
    int getUserConsent(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName) {
        final AppInteractionAccessServiceInterface service = mAppInteractionAccessService;
        if (service != null && appInteractionAccessControlEnabled()
                && computerControlConsentMigration()) {
            return getUserConsent(service, agentUid, agentPackageName, targetPackageName);
        }
        return getUserConsentLegacy(agentUid, agentPackageName, targetPackageName);
    }

    /** Returns a map of target packages to their current consent states for the given agent. */
    @NonNull
    Map<String, Integer> getUserConsents(int agentUid, @NonNull String agentPackageName) {
        final AppInteractionAccessServiceInterface service = mAppInteractionAccessService;
        if (service != null && appInteractionAccessControlEnabled()
                && computerControlConsentMigration()) {
            return getUserConsents(service, agentUid, agentPackageName);
        }
        return getUserConsentsLegacy(agentUid, agentPackageName);
    }

    /** Sets the consent state for the agent to automate the target app. */
    void setUserConsent(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName,
            @ComputerControlConsentManager.ConsentState int consentState) {
        final AppInteractionAccessServiceInterface service = mAppInteractionAccessService;
        if (service != null && appInteractionAccessControlEnabled()
                && computerControlConsentMigration()) {
            setUserConsent(service, agentUid, agentPackageName, targetPackageName, consentState);
        } else {
            setUserConsentLegacy(agentUid, agentPackageName, targetPackageName, consentState);
        }
    }

    /** Resets all user consents for the given agent to the default state. */
    void clearAllUserConsents(int agentUid, @NonNull String agentPackageName) {
        final AppInteractionAccessServiceInterface service = mAppInteractionAccessService;
        if (service != null && appInteractionAccessControlEnabled()
                && computerControlConsentMigration()) {
            clearAllUserConsents(service, agentUid, agentPackageName);
        } else {
            clearAllUserConsentsLegacy(agentUid, agentPackageName);
        }
    }

    // =============================================================================================
    // Legacy Implementation (uses ComputerControlDataStore)
    // =============================================================================================

    private void initializeLegacy() {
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
    }

    private Map<String, Integer> getUserConsentsLegacy(int agentUid,
            @NonNull String agentPackageName) {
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

    void setUserConsentLegacy(int agentUid, @NonNull String agentPackageName,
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
            mConsentChangeListener.onConsentChanged(agentUid);
        }
    }

    private int getUserConsentLegacy(int agentUid, @NonNull String agentPackageName,
            @NonNull String targetPackageName) {
        // Allow test agents to automate test targets regardless of formal consent records.
        final PackageManager pm = getPackageManagerForUser(mContext,
                UserHandle.getUserId(agentUid));
        if (isTestAgent(agentUid, agentPackageName, pm, mPermissionManager)) {
            final ApplicationInfo targetAppInfo = getApplicationInfo(targetPackageName, pm);
            if (targetAppInfo != null && isPackageTestOnly(targetAppInfo)) {
                Slog.i(TAG, "getUserConsent: Allowing test automation "
                        + "for test agent " + agentPackageName + " on target " + targetPackageName);
                return ComputerControlConsentManager.ALLOWED;
            }
        }

        synchronized (mPerAgentUserConsents) {
            final Map<String, Map<String, Integer>> agentMap = mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                return ComputerControlConsentManager.DEFAULT;
            }
            final Map<String, Integer> targetMap = agentMap.get(agentPackageName);
            if (targetMap == null) {
                return ComputerControlConsentManager.DEFAULT;
            }
            return targetMap.getOrDefault(targetPackageName, ComputerControlConsentManager.DEFAULT);
        }
    }

    private void clearAllUserConsentsLegacy(int agentUid, @NonNull String agentPackageName) {
        synchronized (mPerAgentUserConsents) {
            final Map<String, Map<String, Integer>> agentMap =
                    mPerAgentUserConsents.get(agentUid);
            if (agentMap == null) {
                return;
            }
            if (!agentMap.containsKey(agentPackageName)) {
                return;
            }
            agentMap.remove(agentPackageName);
            if (agentMap.isEmpty()) {
                mPerAgentUserConsents.remove(agentUid);
            }
            scheduleWritePerAgentConsentData();
            mConsentChangeListener.onConsentChanged(agentUid);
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
                    mConsentChangeListener.onConsentChanged(uid);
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
                    for (Map<String, Integer> targetMap : map.values()) {
                        if (targetMap.remove(packageName) != null) {
                            changed = true;
                            mConsentChangeListener.onConsentChanged(agentUid);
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

    // =============================================================================================
    // Consent migration (uses AppInteractionService backend)
    // =============================================================================================

    private void initialize(@NonNull AppInteractionAccessServiceInterface service) {
        try {
            service.addOnAccessChangedListener(
                    new IOnAppInteractionAccessChangeListener.Stub() {
                        @Override
                        @RequiresNoPermission
                        public void onAppInteractionAccessChanged(int interactorUid) {
                            mConsentChangeListener.onConsentChanged(interactorUid);
                        }
                    },
                    UserHandle.USER_ALL);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to register AppInteractionAccessService listener", e);
        }
    }

    private int getUserConsent(@NonNull AppInteractionAccessServiceInterface service,
            int agentUid, @NonNull String agentPackageName, @NonNull String targetPackageName) {
        final int userId = UserHandle.getUserId(agentUid);
        final long token = Binder.clearCallingIdentity();
        try {
            final int accessState = service.checkAccess(agentPackageName, targetPackageName,
                    userId, /* allowCompatGrant = */false);
            return checkAccessStateToConsentState(accessState);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to check access in AppInteractionAccessService", e);
            return ComputerControlConsentManager.DEFAULT;
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private Map<String, Integer> getUserConsents(
            @NonNull AppInteractionAccessServiceInterface service, int agentUid,
            @NonNull String agentPackageName) {
        final int userId = UserHandle.getUserId(agentUid);
        final List<String> targetPackages = mComputerControlPackageManager
                .getTargetPackageNamesForInteractor(agentPackageName, userId);
        if (targetPackages == null || targetPackages.isEmpty()) {
            return Collections.emptyMap();
        }
        final Map<String, Integer> result = new ArrayMap<>();
        final long token = Binder.clearCallingIdentity();
        try {
            for (int i = 0; i < targetPackages.size(); i++) {
                final String targetPackageName = targetPackages.get(i);
                final int accessState = service.checkAccess(agentPackageName, targetPackageName,
                        userId, /* allowCompatGrant = */false);
                result.put(targetPackageName, checkAccessStateToConsentState(accessState));
            }
            return result;
        } catch (Exception e) {
            Slog.e(TAG, "Failed to check access in AppInteractionAccessService", e);
            return Collections.emptyMap();
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void setUserConsent(@NonNull AppInteractionAccessServiceInterface service,
            int agentUid, @NonNull String agentPackageName, @NonNull String targetPackageName,
            int consentState) {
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
            service.updateAccessFlags(agentPackageName, userId, targetPackageName, userId,
                    ACCESS_FLAGS_MASK, flags);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to update access flags in AppInteractionAccessService", e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void clearAllUserConsents(@NonNull AppInteractionAccessServiceInterface service,
            int agentUid, @NonNull String agentPackageName) {
        final int userId = UserHandle.getUserId(agentUid);
        final long token = Binder.clearCallingIdentity();
        try {
            final Map<String, Integer> targetFlagsMap = service.getInteractorAccessFlags(
                    agentPackageName, userId);
            if (targetFlagsMap != null) {
                for (String targetPackageName : targetFlagsMap.keySet()) {
                    service.updateAccessFlags(agentPackageName, userId, targetPackageName,
                            userId, ACCESS_FLAGS_MASK, /* flags = */ 0);
                }
            }
        } catch (Exception e) {
            Slog.e(TAG, "Failed to clear access flags in AppInteractionAccessService", e);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    @ComputerControlConsentManager.ConsentState
    private static int checkAccessStateToConsentState(int accessState) {
        switch (accessState) {
            case AppInteractionManagerInternal.ACCESS_ALLOWED:
                return ComputerControlConsentManager.ALLOWED;
            case AppInteractionManagerInternal.ACCESS_DENIED:
                return ComputerControlConsentManager.NOT_ALLOWED;
            case AppInteractionManagerInternal.ACCESS_REQUESTABLE:
            default:
                return ComputerControlConsentManager.DEFAULT;
        }
    }
}
