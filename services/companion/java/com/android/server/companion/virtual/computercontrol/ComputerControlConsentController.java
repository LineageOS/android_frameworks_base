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

import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getApplicationInfo;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isPackageTestOnly;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isTestAgent;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.UserHandle;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.server.LocalServices;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

import java.util.Map;
import java.util.Set;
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

    @NonNull
    private ConsentRevocationListener mConsentRevocationListener = (uid, pkg) -> {};

    // List of automatable apps per agent package uid, package name.
    // Maps: Agent UID -> (Agent Package Name -> Set of Target Package Names)
    @GuardedBy("mPerAgentAutomatableAppList")
    private final SparseArray<Map<String, Set<String>>> mPerAgentAutomatableAppList =
            new SparseArray<>();

    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor) {
        this(context, executor, new ComputerControlDataStore(),
                LocalServices.getService(PermissionManagerServiceInterface.class));
    }

    @VisibleForTesting
    ComputerControlConsentController(@NonNull Context context, @NonNull Executor executor,
            @NonNull ComputerControlDataStore dataStore,
            @NonNull PermissionManagerServiceInterface permissionManager) {
        mContext = context;
        mBackgroundExecutor = executor;
        mDataStore = dataStore;
        mPermissionManager = permissionManager;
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
        if (!android.companion.virtualdevice.flags.Flags.computerControlPerAppConsent()) {
            return;
        }

        mBackgroundExecutor.execute(() -> {
            SparseArray<Map<String, Set<String>>> automatableApps =
                    mDataStore.readAutomatableAppList();
            synchronized (mPerAgentAutomatableAppList) {
                for (int i = 0; i < automatableApps.size(); i++) {
                    mPerAgentAutomatableAppList.put(automatableApps.keyAt(i),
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

    /**
     * Returns whether the given {@code agentUid} and {@code agentPackageName} have consent to
     * automate the {@code targetPackage}
     */
    boolean doesAgentHaveConsentToAutomateTargetApp(int agentUid, @Nullable String agentPackageName,
            @Nullable String targetPackage) {
        if (!android.companion.virtualdevice.flags.Flags.computerControlPerAppConsent()) {
            return true;
        }
        if (targetPackage == null || agentPackageName == null) {
            return false;
        }

        // Allow test agents to automate test targets regardless of formal consent records.
        final PackageManager pm = getPackageManagerForUser(UserHandle.getUserId(agentUid));
        if (isTestAgent(agentUid, agentPackageName, pm, mPermissionManager)) {
            final ApplicationInfo targetAppInfo = getApplicationInfo(targetPackage, pm);
            if (targetAppInfo != null && isPackageTestOnly(targetAppInfo)) {
                Slog.i(TAG, "doesAgentHaveConsentToAutomateTargetApp: Allowing test automation "
                        + "for test agent " + agentPackageName + " on target " + targetPackage);
                return true;
            }
        }
        synchronized (mPerAgentAutomatableAppList) {
            final Map<String, Set<String>> agentMap = mPerAgentAutomatableAppList.get(agentUid);
            if (agentMap == null) {
                return false;
            }
            final Set<String> allowList = agentMap.get(agentPackageName);
            return allowList != null && allowList.contains(targetPackage);
        }
    }

    /** Returns the list of automatable apps for the given agent. */
    String[] getAutomatableAppListForAgent(int agentUid, @NonNull String agentPackageName) {
        synchronized (mPerAgentAutomatableAppList) {
            final Map<String, Set<String>> agentMap = mPerAgentAutomatableAppList.get(agentUid);
            if (agentMap == null) {
                return new String[0];
            }
            final Set<String> allowlist = agentMap.get(agentPackageName);
            if (allowlist == null) {
                return new String[0];
            }
            return allowlist.toArray(new String[0]);
        }
    }

    /** Adds the given package to the automatable app list for the given agent. */
    void addAppToAutomatableAppListForAgent(int agentUid, @NonNull String agentPackageName,
            @NonNull String packageName) {
        synchronized (mPerAgentAutomatableAppList) {
            Map<String, Set<String>> agentMap = mPerAgentAutomatableAppList.get(agentUid);
            if (agentMap == null) {
                agentMap = new ArrayMap<>();
                mPerAgentAutomatableAppList.put(agentUid, agentMap);
            }
            Set<String> allowlist = agentMap.get(agentPackageName);
            if (allowlist == null) {
                allowlist = new ArraySet<>();
                agentMap.put(agentPackageName, allowlist);
            }
            allowlist.add(packageName);
            scheduleWritePerAgentConsentData();
            // No callback on addition.
        }
    }

    /** Removes the given package from the automatable app list for the given agent. */
    void removeAppFromAutomatableAppListForAgent(int agentUid, @NonNull String agentPackageName,
            @NonNull String packageName) {
        synchronized (mPerAgentAutomatableAppList) {
            final Map<String, Set<String>> agentMap = mPerAgentAutomatableAppList.get(agentUid);
            if (agentMap == null) {
                return;
            }
            final Set<String> allowlist = agentMap.get(agentPackageName);
            if (allowlist == null) {
                return;
            }
            boolean changed = allowlist.remove(packageName);
            if (!changed) {
                return;
            }
            if (allowlist.isEmpty()) {
                agentMap.remove(agentPackageName);
                if (agentMap.isEmpty()) {
                    mPerAgentAutomatableAppList.remove(agentUid);
                }
            }
            scheduleWritePerAgentConsentData();
            mConsentRevocationListener.onConsentRevoked(agentUid, agentPackageName);
        }
    }

    /** Clears the automatable app list for the given agent. */
    void clearAutomatableAppListForAgent(int agentUid, @NonNull String agentPackageName) {
        synchronized (mPerAgentAutomatableAppList) {
            final Map<String, Set<String>> agentMap = mPerAgentAutomatableAppList.get(agentUid);
            if (agentMap == null) {
                return;
            }
            if (!agentMap.containsKey(agentPackageName)) {
                return;
            }
            agentMap.remove(agentPackageName);
            if (agentMap.isEmpty()) {
                mPerAgentAutomatableAppList.remove(agentUid);
            }
            scheduleWritePerAgentConsentData();
            mConsentRevocationListener.onConsentRevoked(agentUid, agentPackageName);
        }
    }

    private void handlePackageRemoval(@NonNull String packageName, int uid) {
        final int userId = UserHandle.getUserId(uid);
        synchronized (mPerAgentAutomatableAppList) {
            boolean changed = false;
            // If the removed package was an agent, remove it from the agent map
            Map<String, Set<String>> agentMap = mPerAgentAutomatableAppList.get(uid);
            if (agentMap != null) {
                if (agentMap.remove(packageName) != null) {
                    changed = true;
                    mConsentRevocationListener.onConsentRevoked(uid, packageName);
                }
                if (agentMap.isEmpty()) {
                    mPerAgentAutomatableAppList.remove(uid);
                }
            }

            // If the removed package was a target app, notify all agents of that user
            // that might have had consent for it.
            for (int i = 0; i < mPerAgentAutomatableAppList.size(); i++) {
                final int agentUid = mPerAgentAutomatableAppList.keyAt(i);
                if (UserHandle.getUserId(agentUid) == userId) {
                    Map<String, Set<String>> map = mPerAgentAutomatableAppList.valueAt(i);
                    for (Map.Entry<String, Set<String>> entry : map.entrySet()) {
                        String agentPackageName = entry.getKey();
                        Set<String> targets = entry.getValue();
                        if (targets.remove(packageName)) {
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
        final SparseArray<Map<String, Set<String>>> automatableAppsCopy = new SparseArray<>();
        synchronized (mPerAgentAutomatableAppList) {
            for (int i = 0; i < mPerAgentAutomatableAppList.size(); i++) {
                int key = mPerAgentAutomatableAppList.keyAt(i);
                Map<String, Set<String>> value = mPerAgentAutomatableAppList.valueAt(i);
                Map<String, Set<String>> valueCopy = new ArrayMap<>();
                for (Map.Entry<String, Set<String>> entry : value.entrySet()) {
                    valueCopy.put(entry.getKey(), new ArraySet<>(entry.getValue()));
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
