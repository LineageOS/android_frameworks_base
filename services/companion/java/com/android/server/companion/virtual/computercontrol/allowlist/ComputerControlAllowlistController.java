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

import static android.Manifest.permission.ACCESS_COMPUTER_CONTROL;
import static android.Manifest.permission.POST_NOTIFICATIONS;

import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.getApplicationInfo;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.hasComputerControlAccessPermission;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isPackageTestOnly;
import static com.android.server.companion.virtual.computercontrol.utils.ComputerControlUtils.isTestAgent;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.KeyguardManager;
import android.app.role.RoleManager;
import android.companion.virtualdevice.flags.Flags;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.SigningDetails;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.os.Binder;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.os.UserHandle;
import android.os.UserManager;
import android.os.allowlist.AllowlistManager;
import android.util.Slog;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.os.BackgroundThread;
import com.android.server.LocalServices;
import com.android.server.pm.permission.PermissionManagerServiceInterface;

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
    private final PermissionManagerServiceInterface mPermissionManager;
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
                LocalServices.getService(PermissionManagerServiceInterface.class),
                Build.isDebuggable());
    }

    @VisibleForTesting
    ComputerControlAllowlistController(@NonNull Context context, @NonNull Executor executor,
            @Nullable AllowlistManager allowlistManager, @NonNull File agentAllowlistFile,
            @NonNull File automatableAppsAllowlistFile, @NonNull File automatableAppsDenylistFile,
            @NonNull PermissionManagerServiceInterface permissionManager,
            boolean buildIsDebuggable) {
        mContext = context;
        mPermissionManager = permissionManager;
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
     * Returns whether the given {@code packageName} and {@code uid} can create a computer
     * control session, by having all required agent privileges such as holding the correct
     * permission, being allowlisted (as an agent) and being set as the default assistant.
     */
    @SuppressLint("AndroidFrameworkRequiresPermission")
    public boolean isPackageAllowedToCreateSession(@Nullable String packageName, int uid,
            @NonNull PackageManager packageManager) {
        if (packageName == null) {
            return false;
        }

        final UserHandle callingUser = UserHandle.getUserHandleForUid(uid);
        final int callingUserId = callingUser.getIdentifier();
        final int packageUid = getPackageUid(packageName, packageManager, callingUserId);
        // Check if the caller actually has this packageName.
        if (packageUid != uid) {
            Slog.w(TAG, "Package with name " + packageName + " is not owned by calling uid "
                    + uid);
            return false;
        }

        final SigningDetails signingDetails = getSigningDetails(packageName, packageManager);
        if (isSuperAgent(packageName, signingDetails)) {
            Slog.i(TAG, "isPackageAllowedToCreateSession: Found super agent " + packageName);
            return true;
        }

        // Manually enforce the computer control session creation permission for non-super-agents.
        mContext.enforceCallingOrSelfPermission(
                ACCESS_COMPUTER_CONTROL, "Requires ACCESS_COMPUTER_CONTROL permission");
        mContext.enforceCallingOrSelfPermission(
                POST_NOTIFICATIONS, "Requires POST_NOTIFICATIONS permission");

        final long token = Binder.clearCallingIdentity();
        try {
            RoleManager roleManager = mContext.getSystemService(RoleManager.class);
            UserManager userManager = mContext.getSystemService(UserManager.class);
            UserHandle userToCheck = callingUser;
            if (roleManager != null && userManager != null) {
                // If the calling user is a profile (Work Profile, Clone Profile, Private
                // Space), check the Assistant role holder on the parent user instead.
                UserInfo parentInfo = userManager.getProfileParent(callingUserId);
                if (parentInfo != null) {
                    userToCheck = UserHandle.of(parentInfo.id);
                }
                if (!roleManager
                        .getRoleHoldersAsUser(RoleManager.ROLE_ASSISTANT, userToCheck)
                        .contains(packageName)) {
                    Slog.i(
                            TAG,
                            "isPackageAllowedToCreateSession: Calling application "
                                    + packageName
                                    + " is not the ASSISTANT role holder for user "
                                    + userToCheck.getIdentifier());
                    return false;
                }
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }

        if (!hasComputerControlAccessPermission(packageUid, mPermissionManager)
                || packageUid == Process.SHELL_UID) {
            final ApplicationInfo appInfo = getApplicationInfo(packageName, packageManager);
            if (appInfo == null) {
                return false;
            }

            // Being here means that the permission was obtained via shell permission identity.
            if (isPackageTestOnly(appInfo)) {
                Slog.i(TAG, "isPackageAllowedToCreateSession: Found test agent " + packageName);
                return true;
            } else {
                Slog.e(TAG, "isPackageAllowedToCreateSession: Test agent " + packageName
                        + " is not testOnly app");
                return false;
            }
        }
        return isPackageApprovedToRunAutomation(packageName, callingUserId);
    }

    /**
     * Returns whether the given {@code packageName} is allowlisted as a computer control agent.
     *
     * @param packageName package name of the package
     * @param userId      user id where the package is running
     */
    public boolean isPackageApprovedToRunAutomation(@NonNull String packageName,
            @UserIdInt int userId) {
        final PackageManager packageManager = getPackageManagerForUser(userId);
        return isPackageApprovedToRunAutomation(packageName, packageManager);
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
     * Returns whether the given {@code targetPackage} is automatable in a computer control session.
     *
     * @param targetPackage    package name of the package that is being considered to be automated
     * @param userId           userId of the package that is being considered to be automated
     * @param isTestSession    whether the session is a test session
     * @param agentPackageName package name of the agent package
     * @param packageManager   package manager for the user of the agent package
     * @param keyguardManager  keyguard manager for the user of the agent package
     */
    public boolean isPackageAutomatable(@Nullable String targetPackage, @UserIdInt int userId,
            boolean isTestSession, @Nullable String agentPackageName,
            @NonNull PackageManager packageManager, @Nullable KeyguardManager keyguardManager) {
        if (isTestSession) {
            if (targetPackage == null) {
                return false;
            }
            final ApplicationInfo appInfo = getApplicationInfo(targetPackage, packageManager);
            if (appInfo == null || !isPackageTestOnly(appInfo)) {
                Slog.e(TAG, "isPackageAutomatable: Test automation requires testOnly target "
                        + "package");
                return false;
            }
            if (keyguardManager != null && keyguardManager.isKeyguardSecure()) {
                Slog.e(TAG, "isPackageAutomatable: Test automation requires insecure keyguard");
                return false;
            }
            return true;
        }

        return isPackageAutomatable(targetPackage, userId, agentPackageName, packageManager);
    }

    /**
     * Returns whether the given {@code targetPackage} is automatable by the provided agent package.
     *
     * @param targetPackage  package name of the package that is being considered to be automated
     * @param userId         userId where the target package is running
     * @param agentPackage   package name of the package that is automating {@code targetPackage}
     * @param packageManager package manager for the user of the agent package that is initiating
     *                       the automation request
     */
    public boolean isPackageAutomatable(@Nullable String targetPackage, @UserIdInt int userId,
            @Nullable String agentPackage, @NonNull PackageManager packageManager) {
        if (targetPackage == null || agentPackage == null) {
            return false;
        }

        final SigningDetails sessionOwnerPackageSigningDetails =
                getSigningDetails(agentPackage, packageManager);
        if (isSuperAgent(agentPackage, sessionOwnerPackageSigningDetails)) {
            Slog.i(TAG, "isPackageAutomatable: Found super agent " + agentPackage);
            return true;
        }

        final int sessionOwnerUid = getPackageUid(agentPackage, packageManager, userId);
        final boolean isTestAgent = isTestAgent(sessionOwnerUid, agentPackage, packageManager,
                mPermissionManager);
        return isPackageTargetableForAutomation(targetPackage, userId, isTestAgent);
    }

    /**
     * Returns whether the given {@code targetPackage} is an approved computer control session
     * target. This method checks whether the target package is a launchable app, is not
     * denylisted and is part of device allowlist of automatable apps.
     *
     * @param targetPackage package name of the package that is being automated
     * @param userId        user id of the target package
     */
    public boolean isPackageTargetableForAutomation(@NonNull String targetPackage,
            @UserIdInt int userId, boolean isTestAgent) {
        final PackageManager packageManager = getPackageManagerForUser(userId);
        return isPackageTargetableForAutomation(targetPackage, packageManager, isTestAgent);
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
            Slog.i(TAG, "isPackageAutomatable: No launch intent for package "
                    + targetPackage);
            return false;
        }

        if (Objects.equals(packageManager.getPermissionControllerPackageName(), targetPackage)) {
            Slog.i(TAG, "isPackageAutomatable: Cannot automate permission controller");
            return false;
        }
        if (isTestAgent) {
            final ApplicationInfo appInfo = getApplicationInfo(targetPackage, packageManager);
            if (appInfo == null || !isPackageTestOnly(appInfo)) {
                Slog.e(TAG, "isPackageAutomatable: Test automation requires testOnly target "
                        + "package");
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
            Slog.e(TAG, "isPackageAutomatable: Failed to fetch signing details for target package "
                    + targetPackage);
            return false;
        }

        if (isPackageApprovedToRunAutomation(targetPackage, targetPackageSigningDetails)) {
            Slog.i(
                    TAG,
                    "isPackageAutomatable: Cannot automate an approved agent application: "
                            + targetPackage);
            return false;
        }

        // Check if the app is denylisted first.
        if (fetchBackendValue(
                backend ->
                        backend.isAutomatableAppDenylisted(
                                targetPackage, targetPackageSigningDetails))) {
            Slog.i(TAG, "isPackageAutomatable: Found denylist entry for " + targetPackage);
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
        Slog.i(TAG, "isPackageAutomatable: Is there any allowlist entry for " + targetPackage
                + " : " + isInAllowlist);
        return isInAllowlist;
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

    private static int getPackageUid(@NonNull String packageName,
            @NonNull PackageManager packageManager, int userId) {
        try {
            return packageManager.getPackageUidAsUser(packageName, userId);
        } catch (PackageManager.NameNotFoundException e) {
            Slog.e(TAG, "Failed to get uid for " + packageName, e);
            return Process.INVALID_UID;
        }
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
