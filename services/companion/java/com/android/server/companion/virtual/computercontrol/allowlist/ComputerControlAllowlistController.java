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

package com.android.server.companion.virtual.computercontrol.allowlist;

import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getApplicationInfo;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isPackageTestOnly;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.companion.virtualdevice.flags.Flags;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.SigningDetails;
import android.content.res.Resources;
import android.os.Build;
import android.os.Environment;
import android.os.allowlist.AllowlistManager;
import android.util.Slog;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Function;

/**
 * Manages allowlists/denylists for computer control.
 */
public final class ComputerControlAllowlistController {
    private static final String TAG = "ComputerControlAllowlistController";
    private static final String COMPUTER_CONTROL_DIR = "computercontrol";
    private static final String SESSION_OWNER_ALLOWLIST_FILE_NAME = "session_owner_allowlist.txt";
    private static final String AUTOMATABLE_APP_ALLOWLIST_FILE_NAME =
            "automatable_app_allowlist.txt";
    private static final String AUTOMATABLE_APP_DENYLIST_FILE_NAME = "automatable_app_denylist.txt";

    private final Context mContext;
    @Nullable
    private final DeviceConfigAllowlistBackend mDeviceConfigBackend;
    @Nullable
    private final AllowlistManagerBackend mAllowlistManagerBackend;
    private final boolean mBuildIsDebuggable;
    // In debuggable builds, we can have a list of "super agents" (defined by a config resource)
    // which are allowed to automate any app.
    private final SignedPackageList mSuperAgentPackages = new SignedPackageList();

    @GuardedBy("mOnAllowlistChangedListeners")
    private final List<OnAllowlistChangedListener> mOnAllowlistChangedListeners =
            new ArrayList<>();

    public ComputerControlAllowlistController(@NonNull Context context) {
        this(context, BackgroundThread.getExecutor(),
                context.getSystemService(AllowlistManager.class),
                new File(new File(Environment.getDataSystemDirectory(), COMPUTER_CONTROL_DIR),
                        SESSION_OWNER_ALLOWLIST_FILE_NAME),
                new File(new File(Environment.getDataSystemDirectory(), COMPUTER_CONTROL_DIR),
                        AUTOMATABLE_APP_ALLOWLIST_FILE_NAME),
                new File(new File(Environment.getDataSystemDirectory(), COMPUTER_CONTROL_DIR),
                        AUTOMATABLE_APP_DENYLIST_FILE_NAME),
                Build.isDebuggable());
    }

    @VisibleForTesting
    ComputerControlAllowlistController(@NonNull Context context, @NonNull Executor executor,
            @Nullable AllowlistManager allowlistManager, @NonNull File agentAllowlistFile,
            @NonNull File automatableAppsAllowlistFile, @NonNull File automatableAppsDenylistFile,
            boolean buildIsDebuggable) {
        mContext = context;
        mBuildIsDebuggable = buildIsDebuggable;

        if (Flags.computerControlDisableDeviceConfig()) {
            mDeviceConfigBackend = null;
        } else {
            mDeviceConfigBackend = new DeviceConfigAllowlistBackend(executor,
                    agentAllowlistFile, automatableAppsAllowlistFile, automatableAppsDenylistFile,
                    this::notifyAllowlistChanged);
        }

        if (Flags.computerControlAllowlistFromAllowlistManager() && allowlistManager != null) {
            mAllowlistManagerBackend = new AllowlistManagerBackend(allowlistManager,
                    executor, this::notifyAllowlistChanged);
        } else {
            mAllowlistManagerBackend = null;
        }

        final Resources resources = context.getResources();
        try {
            final String[] superAgentConfigItems =
                    resources.getStringArray(R.array.config_computerControlKnownSuperAgents);
            List<SignedPackage> superAgents = new ArrayList<>();
            for (int i = 0; i < superAgentConfigItems.length; ++i) {
                superAgents.add(AllowlistParser.parse(superAgentConfigItems[i]));
            }
            mSuperAgentPackages.setSignedPackages(new SignedPackages(superAgents));
        } catch (Resources.NotFoundException e) {
            Slog.e(TAG, "superAgentPackages not found in resources", e);
        }
    }

    public void monitor() {
        if (mDeviceConfigBackend != null) {
            mDeviceConfigBackend.monitor();
        }
        if (mAllowlistManagerBackend != null) {
            mAllowlistManagerBackend.monitor();
        }
    }

    public void initialize() {
        Slog.v(TAG, "Initialize called");
        if (mDeviceConfigBackend != null) {
            mDeviceConfigBackend.initialize();
        }
        if (mAllowlistManagerBackend != null) {
            mAllowlistManagerBackend.initialize();
        }
    }

    /**
     * Closes the controller and cleans up resources.
     */
    @VisibleForTesting
    void close() {
        if (mDeviceConfigBackend != null) {
            mDeviceConfigBackend.close();
        }
        if (mAllowlistManagerBackend != null) {
            mAllowlistManagerBackend.close();
        }
    }

    /**
     * Adds a listener to be notified when any allowlist or denylist changes.
     */
    public void addOnAllowlistChangedListener(@NonNull OnAllowlistChangedListener listener) {
        synchronized (mOnAllowlistChangedListeners) {
            mOnAllowlistChangedListeners.add(Objects.requireNonNull(listener));
        }
    }

    /**
     * Removes a registered allowlist changed listener.
     */
    public void removeOnAllowlistChangedListener(@NonNull OnAllowlistChangedListener listener) {
        synchronized (mOnAllowlistChangedListeners) {
            mOnAllowlistChangedListeners.remove(listener);
        }
    }

    private void notifyAllowlistChanged() {
        final List<OnAllowlistChangedListener> listeners;
        synchronized (mOnAllowlistChangedListeners) {
            listeners = new ArrayList<>(mOnAllowlistChangedListeners);
        }
        for (int i = 0; i < listeners.size(); i++) {
            listeners.get(i).onAllowlistChanged();
        }
    }


    /**
     * Returns whether the given {@code packageName} is allowlisted as a computer control agent.
     *
     * @param packageName    package name of the package
     * @param signingDetails {@link SigningDetails} for the package
     */
    private boolean isPackageApprovedToRunAutomation(@NonNull String packageName,
            @NonNull SigningDetails signingDetails) {
        if (isSuperAgent(packageName, signingDetails)) {
            Slog.i(TAG, "isPackageApprovedToRunAutomation: Found super agent " + packageName);
            return true;
        }

        final boolean isInAllowlist =
                fetchBackendValue(
                        backend -> backend.isSessionOwnerAllowlisted(packageName, signingDetails));
        if (!isInAllowlist) {
            Slog.i(TAG, "isPackageApprovedToRunAutomation: " + packageName
                    + " is not in the allowlist");
        }
        return isInAllowlist;
    }

    /**
     * Returns whether the given {@code packageName} is allowlisted as a computer control agent.
     *
     * @param packageName package name of the package
     * @param packageManager associated package manager
     */
    public boolean isPackageApprovedToRunAutomation(@NonNull String packageName,
            @NonNull PackageManager packageManager) {
        final SigningDetails signingDetails = getSigningDetails(packageName, packageManager);
        if (signingDetails == null) {
            Slog.e(TAG, "isPackageApprovedToRunAutomation: Failed to fetch signing details "
                    + "for " + packageName);
            return false;
        }
        return isPackageApprovedToRunAutomation(packageName, signingDetails);
    }


    /**
     * Returns whether the given {@code targetPackage} is an approved computer control session
     * target. This method checks whether the target package is a launchable app, is not
     * denylisted and is part of device allowlist of automatable apps.
     *
     * @param targetPackage package name of the package that is being automated
     * @param packageManager associated package manager
     */
    public boolean isPackageTargetableForAutomation(@NonNull String targetPackage,
            @NonNull PackageManager packageManager, boolean isTestAgent) {
        if (packageManager.getLaunchIntentForPackage(targetPackage) == null) {
            Slog.i(TAG, "isPackageTargetableForAutomation: No launch intent for package "
                    + targetPackage);
            return false;
        }

        if (Objects.equals(packageManager.getPermissionControllerPackageName(), targetPackage)) {
            Slog.i(TAG, "isPackageTargetableForAutomation: Cannot automate permission controller");
            return false;
        }
        if (isTestAgent) {
            final ApplicationInfo appInfo = getApplicationInfo(targetPackage, packageManager);
            if (appInfo == null || !isPackageTestOnly(appInfo)) {
                Slog.e(TAG, "isPackageTargetableForAutomation: Test automation requires"
                        + " testOnly target package");
                return false;
            } else {
                return true;
            }
        }
        return isPackageInAutomatableAppList(targetPackage, packageManager);
    }

    private boolean isPackageInAutomatableAppList(@NonNull String targetPackage,
            @NonNull PackageManager packageManager) {
        final SigningDetails targetPackageSigningDetails =
                getSigningDetails(targetPackage, packageManager);
        if (targetPackageSigningDetails == null) {
            Slog.e(TAG, "isPackageTargetableForAutomation: Failed to fetch signing details for"
                    + " target package " + targetPackage);
            return false;
        }

        if (isPackageApprovedToRunAutomation(targetPackage, targetPackageSigningDetails)) {
            Slog.i(TAG, "isPackageTargetableForAutomation: Cannot automate an approved agent"
                    + " application: " + targetPackage);
            return false;
        }

        // Check if the app is denylisted first.
        if (fetchBackendValue(
                backend ->
                        backend.isAutomatableAppDenylisted(
                                targetPackage, targetPackageSigningDetails))) {
            Slog.i(TAG, "isPackageTargetableForAutomation: Found denylist entry for "
                    + targetPackage);
            return false;
        }
        final ApplicationInfo appInfo = getApplicationInfo(targetPackage, packageManager);
        final boolean isPreinstalled = isPreInstalledApp(appInfo);
        final boolean isInAllowlist =
                fetchBackendValue(
                        backend ->
                                backend.isAutomatableAppAllowlisted(
                                        targetPackage,
                                        targetPackageSigningDetails,
                                        isPreinstalled));
        Slog.i(TAG, "isPackageTargetableForAutomation: Is there any allowlist entry for "
                + targetPackage + " : " + isInAllowlist);
        return isInAllowlist;
    }

    /**
     * Returns whether the given {@code packageName} is a "super agent".
     */
    public boolean isSuperAgent(@NonNull String packageName,
            @NonNull PackageManager packageManager) {
        final SigningDetails signingDetails = getSigningDetails(packageName, packageManager);
        return isSuperAgent(packageName, signingDetails);
    }

    /**
     * Returns whether the given {@code packageName} is a "super agent". In debuggable builds, we
     * can have a list of "super agents" (defined by a config resource) which are allowed to
     * automate any app.
     */
    private boolean isSuperAgent(@NonNull String packageName,
            @Nullable SigningDetails signingDetails) {
        if (!mBuildIsDebuggable) {
            return false;
        }
        if (signingDetails == null) {
            return false;
        }
        return mSuperAgentPackages.anyMatch(packageName, signingDetails);
    }

    /**
     * Returns the list of configured super agent package names for debuggable builds.
     */
    @NonNull
    public List<String> getSuperAgentPackageNames() {
        if (!mBuildIsDebuggable) {
            return Collections.emptyList();
        }
        return mSuperAgentPackages.getPackageNames();
    }

    private boolean fetchBackendValue(
            @NonNull Function<AllowlistBackend, Boolean> function) {
        return (mDeviceConfigBackend != null && function.apply(mDeviceConfigBackend))
                || (mAllowlistManagerBackend != null && function.apply(mAllowlistManagerBackend));
    }

    private static boolean isPreInstalledApp(@Nullable ApplicationInfo applicationInfo) {
        return applicationInfo != null && applicationInfo.isSystemApp();
    }

    @Nullable
    private static SigningDetails getSigningDetails(@NonNull String packageName,
            @NonNull PackageManager packageManager) {
        try {
            final PackageInfo packageInfo = packageManager.getPackageInfo(packageName,
                    PackageManager.GET_SIGNING_CERTIFICATES);
            if (packageInfo == null || packageInfo.signingInfo == null) {
                return null;
            }
            return packageInfo.signingInfo.getSigningDetails();
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Failed to get package info for " + packageName, e);
        }
        return null;
    }

    /** Listener interface for notifications when allowlist data changes. */
    public interface OnAllowlistChangedListener {
        /** Called when the allowlist configuration or content has changed. */
        void onAllowlistChanged();
    }
}
