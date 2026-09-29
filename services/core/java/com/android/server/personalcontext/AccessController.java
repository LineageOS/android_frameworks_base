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

package com.android.server.personalcontext;

import static android.companion.AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION;

import android.Manifest;
import android.annotation.ArrayRes;
import android.annotation.Hide;
import android.annotation.IntDef;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.app.privatecompute.PccSandboxManager;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.SignedPackage;
import android.content.res.Resources;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.UserHandle;
import android.permission.PermissionManager;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.text.TextUtils;
import android.util.Log;
import android.util.Slog;
import android.util.SparseArray;

import com.android.internal.R;
import com.android.server.LocalServices;
import com.android.server.personalcontext.component.client.BaseServiceClientComponent;
import com.android.server.privatecompute.PccSandboxManagerInternal;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@link AccessController} is in charge of verifying that a specific component has the access
 * necessary to complete the given operation.
 */
@Hide
public class AccessController {
    private static final String TAG = "AccessController";

    @Retention(RetentionPolicy.SOURCE)
    @IntDef(flag = true, prefix = {"ACCESS_"}, value = {
            ACCESS_NONE,
            ACCESS_PUBLISH_HINTS_ALLOWLIST,
            ACCESS_RECEIVE_HINTS_ALLOWLIST,
            ACCESS_PUBLISH_INSIGHTS_ALLOWLIST,
            ACCESS_RECEIVE_INSIGHTS_ALLOWLIST,
            ACCESS_FILTER_INSIGHTS_ALLOWLIST,
            ACCESS_REGISTER_VISUALIZER_ALLOWLIST,
            ACCESS_PUBLISH_HINTS_PERMISSION,
            ACCESS_RECEIVE_HINTS_PERMISSION,
            ACCESS_PUBLISH_INSIGHTS_PERMISSION,
            ACCESS_RECEIVE_INSIGHTS_PERMISSION,
            ACCESS_HOST_INSIGHT_SURFACE_PERMISSION,
            ACCESS_PCC_OR_TRUSTED_PACKAGE,
            ACCESS_PCC_OR_AUTO_COMPANION_ROLE,
            ACCESS_BIND_CONTEXT_PERMISSION,
            ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE,
            ACCESS_ACTIVE_ASSISTANT_ROLE,
            ACCESS_SYSTEM_PACKAGE,
    })
    public @interface Access {
    }

    /** Undefined / no access value. */
    public static final int ACCESS_NONE = 0;

    /** Access to publish hints via the allowlist. */
    public static final int ACCESS_PUBLISH_HINTS_ALLOWLIST = 1;

    /** Access to receive hints via the allowlist. */
    public static final int ACCESS_RECEIVE_HINTS_ALLOWLIST = 1 << 1;

    /** Access to publish insights via the allowlist. */
    public static final int ACCESS_PUBLISH_INSIGHTS_ALLOWLIST = 1 << 2;

    /** Access to receive insights via the allowlist. */
    public static final int ACCESS_RECEIVE_INSIGHTS_ALLOWLIST = 1 << 3;

    /** Access to receive insights without RenderTokens via the allowlist. */
    public static final int ACCESS_FILTER_INSIGHTS_ALLOWLIST = 1 << 4;

    /** Access to register a visualizer via the allowlist. */
    public static final int ACCESS_REGISTER_VISUALIZER_ALLOWLIST = 1 << 5;

    /** Access to publish hints via permissions. */
    public static final int ACCESS_PUBLISH_HINTS_PERMISSION = 1 << 6;

    /** Access to receive hints via permissions. */
    public static final int ACCESS_RECEIVE_HINTS_PERMISSION = 1 << 7;

    /** Access to publish insights via permissions. */
    public static final int ACCESS_PUBLISH_INSIGHTS_PERMISSION = 1 << 8;

    /** Access to receive insights via permissions. */
    public static final int ACCESS_RECEIVE_INSIGHTS_PERMISSION = 1 << 9;

    /** Access to host insight surface */
    public static final int ACCESS_HOST_INSIGHT_SURFACE_PERMISSION = 1 << 10;

    /**
     * Component is PCC compliant, trusted by PCC, or has restricted connection and internet access.
     *
     * <p>Used for refiners and understanders.</p>
     */
    public static final int ACCESS_PCC_OR_TRUSTED_PACKAGE = 1 << 11;

    /**
     * Component is PCC compliant or has the automotive companion app role.
     *
     * <p>Used for renderers.</p>
     */
    public static final int ACCESS_PCC_OR_AUTO_COMPANION_ROLE = 1 << 12;

    /** Access to bind context via permissions. */
    public static final int ACCESS_BIND_CONTEXT_PERMISSION = 1 << 13;

    /** Access to bind visualizer surface via permissions. */
    public static final int ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE = 1 << 14;

    /**
     * Component is the active digital assistant.
     */
    public static final int ACCESS_ACTIVE_ASSISTANT_ROLE = 1 << 15;

    /**
     * Component must be a system package.
     */
    public static final int ACCESS_SYSTEM_PACKAGE = 1 << 16;

    /** All access flags related to permissions */
    public static final int ACCESS_ALL_PERMISSIONS =
            ACCESS_PUBLISH_HINTS_PERMISSION
                    | ACCESS_RECEIVE_HINTS_PERMISSION
                    | ACCESS_PUBLISH_INSIGHTS_PERMISSION
                    | ACCESS_RECEIVE_INSIGHTS_PERMISSION
                    | ACCESS_HOST_INSIGHT_SURFACE_PERMISSION;

    /** All access flags related to allowlists */
    public static final int ACCESS_ALL_ALLOWLISTS =
            ACCESS_PUBLISH_HINTS_ALLOWLIST
            | ACCESS_RECEIVE_HINTS_ALLOWLIST
            | ACCESS_PUBLISH_INSIGHTS_ALLOWLIST
            | ACCESS_RECEIVE_INSIGHTS_ALLOWLIST
            | ACCESS_FILTER_INSIGHTS_ALLOWLIST
            | ACCESS_REGISTER_VISUALIZER_ALLOWLIST;

    /**
     * Returns the access flags required for an understander of the specified type.
     *
     * @param type The understander type, e.g.
     *             {@link PersonalContextManager#UNDERSTANDER_TYPE_AGENT} or
     *             {@link PersonalContextManager#UNDERSTANDER_TYPE_OEM}.
     * @return The access flags required for the understander.
     */
    @Access
    public static int getUnderstanderAccessFlags(
            @PersonalContextManager.UnderstanderType int type) {
        @Access int accessFlags = ACCESS_PCC_OR_TRUSTED_PACKAGE;
        if (type == PersonalContextManager.UNDERSTANDER_TYPE_AGENT) {
            accessFlags |= ACCESS_ACTIVE_ASSISTANT_ROLE;
        } else if (type == PersonalContextManager.UNDERSTANDER_TYPE_OEM) {
            accessFlags |= ACCESS_SYSTEM_PACKAGE;
        }
        return accessFlags;
    }

    /** Interface to inject dependencies. */
    public interface Injector {
        /** Get {@link Resources}. */
        Resources getResources();

        /** Get {@link PackageManager}. */
        PackageManager getPackageManager();

        /** Get {@link PermissionEnforcer}. */
        PermissionEnforcer getPermissionEnforcer();

        /** Get {@link PermissionManager}. */
        PermissionManager getPermissionManager();

        /** Get {@link RoleManager}. */
        RoleManager getRoleManager();

        /** Get {@link PccSandboxManager}. */
        PccSandboxManager getPccSandboxManager();

        /** Get {@link PccSandboxManagerInternal}. */
        default PccSandboxManagerInternal getPccSandboxManagerInternal() {
            return LocalServices.getService(PccSandboxManagerInternal.class);
        }

        /** Get {@link EventListener}. */
        EventListener getEventListener();

        /** Get {@link UnderstanderAllowlistManager}. */
        UnderstanderAllowlistManager getUnderstanderAllowlistManager();
    }

    private static Injector defaultInjector(
            Context context,
            EventListener eventListener,
            @NonNull UnderstanderAllowlistManager understanderAllowlistManager) {
        return new Injector() {
            @Override
            public Resources getResources() {
                return context.getResources();
            }

            @Override
            public PackageManager getPackageManager() {
                return context.getPackageManager();
            }

            @Override
            public PermissionEnforcer getPermissionEnforcer() {
                return PermissionEnforcer.fromContext(context);
            }

            @Override
            public PermissionManager getPermissionManager() {
                return context.getSystemService(PermissionManager.class);
            }

            @Override
            public RoleManager getRoleManager() {
                return context.getSystemService(RoleManager.class);
            }

            @Override
            public PccSandboxManager getPccSandboxManager() {
                return context.getSystemService(PccSandboxManager.class);
            }

            @Override
            public EventListener getEventListener() {
                return eventListener;
            }

            @Override
            public UnderstanderAllowlistManager getUnderstanderAllowlistManager() {
                return understanderAllowlistManager;
            }
        };
    }

    @Retention(RetentionPolicy.SOURCE)
    @IntDef(prefix = {"RESULT_"}, value = {
            RESULT_ALLOWED,
            RESULT_DENIED,
            RESULT_BYPASSED,
            RESULT_SYSTEM,
    })
    public @interface AccessResult {
    }

    /** Allowed. */
    public static final int RESULT_ALLOWED = 0;

    /** Denied. */
    public static final int RESULT_DENIED = 1;

    /** Bypassed. */
    public static final int RESULT_BYPASSED = 2;

    /** System. */
    public static final int RESULT_SYSTEM = 3;

    /** Listener for access checks and allowlist updates. */
    public interface EventListener {
        /** Called whenever an access determination is made. */
        default void onAccessChecked(
                String packageName,
                UserHandle user,
                String description,
                @AccessResult int result) {
        }

        /** Called whenever the allowed understanders change. */
        default void onAllowedUnderstandersChanged(int userId) {
        }
    }

    private final Resources mResources;
    private final PackageManager mPackageManager;

    private final PermissionEnforcer mPermissionEnforcer;
    private final PermissionManager mPermissionManager;
    private final RoleManager mRoleManager;
    private final PccSandboxManager mPccSandboxManager;
    private final PccSandboxManagerInternal mPccSandboxManagerInternal;
    @NonNull private final UserHandle mUser;
    private final SparseArray<Set<String>> mAllowLists = new SparseArray<>();
    private final EventListener mEventListener;
    private volatile List<SignedPackage> mAllowedAgentUnderstanders = Collections.emptyList();
    private final UnderstanderAllowlistManager mUnderstanderAllowlistManager;

    /**
     * Creates an {@link AccessController} from the given {@link Context} and
     * {@link UnderstanderAllowlistManager}.
     */
    public AccessController(
            Context context,
            EventListener eventListener,
            @NonNull UserHandle user,
            @NonNull UnderstanderAllowlistManager understanderAllowlistManager) {
        this(defaultInjector(context, eventListener, understanderAllowlistManager), user);
    }

    AccessController(Injector injector, @NonNull UserHandle user) {
        mResources = injector.getResources();
        mPackageManager = injector.getPackageManager();
        mPermissionEnforcer = injector.getPermissionEnforcer();
        mPermissionManager = injector.getPermissionManager();
        mRoleManager = injector.getRoleManager();
        mPccSandboxManager = injector.getPccSandboxManager();
        mPccSandboxManagerInternal = injector.getPccSandboxManagerInternal();
        mEventListener = injector.getEventListener();
        mUser = Objects.requireNonNull(user);
        mUnderstanderAllowlistManager =
                Objects.requireNonNull(injector.getUnderstanderAllowlistManager());
    }

    private final UnderstanderAllowlistManager.Listener mAllowlistListener =
            (userId, allowedPackages) -> setAllowedAgentUnderstanders(userId, allowedPackages);
    private boolean mIsStarted = false;

    /**
     * Starts the access controller for its user, registering for allowlist changes and fetching
     * the current allowlist from {@link UnderstanderAllowlistManager}.
     */
    public synchronized void start() {
        if (mIsStarted) {
            return;
        }
        mIsStarted = true;
        final int userId = mUser.getIdentifier();
        mUnderstanderAllowlistManager.registerListener(userId, mAllowlistListener);
        mUnderstanderAllowlistManager.fetchAllowlistForUser(
                userId, allowedPackages -> setAllowedAgentUnderstanders(userId, allowedPackages));
    }

    /**
     * Ends the access controller for its user, unregistering from allowlist changes.
     */
    public synchronized void end() {
        if (!mIsStarted) {
            return;
        }
        mIsStarted = false;
        mUnderstanderAllowlistManager.unregisterListener(mAllowlistListener);
    }

    /**
     * Checks whether the given service client satisfies the specified access rule.
     *
     * @param serviceClient The service client to be verified
     * @param accessFlags   The access permissions to check
     * @return {@code true} if the service client has the specified access, {@code false} otherwise
     */
    public boolean isClientAllowed(
            BaseServiceClientComponent<?> serviceClient, @Access int accessFlags) {
        return isServiceAllowed(serviceClient.getServiceInfo(), accessFlags);
    }

    /**
     * Checks whether the given service satisfies the specified access rule.
     *
     * @param serviceInfo The service to be verified
     * @param accessFlags The rule to check
     * @return {@code true} if the service has the specified access, {@code false} otherwise
     */
    public boolean isServiceAllowed(ServiceInfo serviceInfo, @Access int accessFlags) {
        logDebug("Checking service " + serviceInfo);

        boolean result = true;

        // We need the service info to check the PCC flag and service permissions.
        if ((accessFlags & ACCESS_PCC_OR_TRUSTED_PACKAGE) != 0) {
            if (!checkPccOrTrusted(serviceInfo)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_PCC_OR_AUTO_COMPANION_ROLE) != 0) {
            if (!checkPccOrAutoCompanionFlag(serviceInfo)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_BIND_CONTEXT_PERMISSION) != 0) {
            if (!Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE.equals(
                    serviceInfo.permission)) {
                makeAccessDecision(
                        serviceInfo.packageName, "Bind Context Permission", RESULT_DENIED);
                result = false;
            }
        }

        if ((accessFlags & ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE) != 0) {
            if (!Manifest.permission.BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE.equals(
                    serviceInfo.permission)) {
                makeAccessDecision(
                        serviceInfo.packageName, "Bind Visualizer Service", RESULT_DENIED);
                result = false;
            }
        }

        return result
                & isPackageAllowed(
                        serviceInfo.packageName,
                        accessFlags
                                & ~ACCESS_PCC_OR_TRUSTED_PACKAGE
                                & ~ACCESS_PCC_OR_AUTO_COMPANION_ROLE
                                & ~ACCESS_BIND_CONTEXT_PERMISSION
                                & ~ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE);
    }

    /**
     * Checks whether the given package satisfies the specified access rule. Not all rules can be
     * verified by package name.
     *
     * @param packageName The name of the package to be verified
     * @param accessFlags The access permissions to check
     * @return {@code true} if the package has the specified access, {@code false} otherwise
     */
    public boolean isPackageAllowed(String packageName, @Access int accessFlags) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "Checking package " + packageName);
        }

        if (PersonalContextManagerService.isSystemPackage(packageName)) {
            return true;
        }

        // We need the service info to check the PCC flag.
        if ((accessFlags & (ACCESS_PCC_OR_TRUSTED_PACKAGE | ACCESS_PCC_OR_AUTO_COMPANION_ROLE))
                != 0) {
            throw new IllegalStateException("PCC check: requires ServiceInfo");
        }

        if ((accessFlags & (ACCESS_BIND_CONTEXT_PERMISSION
                | ACCESS_BIND_INSIGHT_SURFACE_VISUALIZER_SERVICE)) != 0) {
            throw new IllegalStateException("Service permission check: requires ServiceInfo");
        }

        boolean result = true;

        if ((accessFlags & ACCESS_PUBLISH_HINTS_ALLOWLIST) != 0) {
            if (!checkAllowList(
                    packageName, R.array.config_allowlistPersonalContextHintPublishing)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_RECEIVE_HINTS_ALLOWLIST) != 0) {
            if (!checkAllowList(
                    packageName, R.array.config_allowlistPersonalContextHintReceiving)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_PUBLISH_INSIGHTS_ALLOWLIST) != 0) {
            if (!checkAllowList(
                    packageName, R.array.config_allowlistPersonalContextInsightPublishing)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_RECEIVE_INSIGHTS_ALLOWLIST) != 0) {
            if (!checkAllowList(
                    packageName, R.array.config_allowlistPersonalContextInsightReceiving)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_FILTER_INSIGHTS_ALLOWLIST) != 0) {
            if (!checkAllowList(
                    packageName, R.array.config_allowlistPersonalContextInsightFiltering)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_PUBLISH_HINTS_PERMISSION) != 0) {
            if (!checkPermission(
                    packageName, Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_RECEIVE_HINTS_PERMISSION) != 0) {
            if (!checkPermission(
                    packageName, Manifest.permission.PERSONAL_CONTEXT_RECEIVE_HINTS)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_PUBLISH_INSIGHTS_PERMISSION) != 0) {
            if (!checkPermission(
                    packageName, Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_RECEIVE_INSIGHTS_PERMISSION) != 0) {
            if (!checkPermission(
                    packageName, Manifest.permission.PERSONAL_CONTEXT_RECEIVE_INSIGHTS)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_REGISTER_VISUALIZER_ALLOWLIST) != 0) {
            if (!checkAllowList(
                    packageName, R.array.config_allowlistPersonalContextVisualizers)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_ACTIVE_ASSISTANT_ROLE) != 0) {
            if (!checkRoleFlag(packageName, RoleManager.ROLE_ASSISTANT)) {
                result = false;
            }
        }

        if ((accessFlags & ACCESS_SYSTEM_PACKAGE) != 0) {
            if (!checkSystemPackage(packageName)) {
                result = false;
            }
        }

        return result;
    }

    /** Performs checks for PCC, the auto companion role, or trusted component. */
    private boolean checkPccOrAutoCompanionFlag(ServiceInfo serviceInfo) {
        return checkPccComponent(serviceInfo)
                || checkRoleFlag(serviceInfo.packageName, DEVICE_PROFILE_AUTOMOTIVE_PROJECTION)
                || checkTrustedComponent(serviceInfo);
    }

    /** Checks if the service meets our criteria for participating in PCC. */
    private boolean checkPccOrTrusted(ServiceInfo serviceInfo) {
        return checkPccComponent(serviceInfo)
                || checkTrustedComponent(serviceInfo);
    }

    /** Performs checks for PCC. */
    private boolean checkPccComponent(ServiceInfo serviceInfo) {
        boolean hasPccFlag = (serviceInfo.flags & ServiceInfo.FLAG_RUN_IN_PCC_SANDBOX) != 0;
        boolean isPccAllowed = mPccSandboxManagerInternal != null
                && mPccSandboxManagerInternal.isPccAllowedPackage(
                        serviceInfo.packageName, mUser.getIdentifier());
        return makeAccessDecision(
                serviceInfo.packageName,
                "PCC",
                (hasPccFlag && isPccAllowed) ? RESULT_ALLOWED : RESULT_DENIED);
    }

    /** Checks if a package is a trusted system component in the PCC sandbox. */
    private boolean checkTrustedComponent(ServiceInfo serviceInfo) {
        return makeAccessDecision(
                serviceInfo.packageName,
                "Trusted component",
                mPccSandboxManager.isPccTrustedSystemComponent(
                                serviceInfo.getUid(), serviceInfo.packageName)
                        ? RESULT_ALLOWED
                        : RESULT_DENIED);
    }

    /** Performs checks for a role. */
    private boolean checkRoleFlag(String packageName, String role) {
        if (!Flags.enforcePersonalContextRoleAccessControl()) {
            // Deny if flag is disabled since this check is used in an OR statement.
            return makeAccessDecision(packageName, "Role " + role, RESULT_DENIED);
        }

        return makeAccessDecision(
                packageName,
                "Role " + role,
                mRoleManager.getRoleHoldersAsUser(role, mUser).contains(packageName)
                        ? RESULT_ALLOWED : RESULT_DENIED);
    }

    /**
     * Checks and enforces permissions associated with the provided access flags.
     */
    public void enforcePermissions(int pid, int uid, @Access int accessFlags) {
        if (uid == Process.SYSTEM_UID) {
            logDebug(
                    TextUtils.formatSimple(
                            "enforcePermissions, skipping flags: %s for system uid", accessFlags));
            return;
        }

        HashSet<String> permissions = new HashSet<>();

        if ((accessFlags & ACCESS_RECEIVE_HINTS_PERMISSION) != 0) {
            permissions.add(Manifest.permission.PERSONAL_CONTEXT_RECEIVE_HINTS);
        }

        if ((accessFlags & ACCESS_PUBLISH_HINTS_PERMISSION) != 0) {
            permissions.add(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        }

        if ((accessFlags & ACCESS_RECEIVE_INSIGHTS_PERMISSION) != 0) {
            permissions.add(Manifest.permission.PERSONAL_CONTEXT_RECEIVE_INSIGHTS);
        }

        if ((accessFlags & ACCESS_PUBLISH_INSIGHTS_PERMISSION) != 0) {
            permissions.add(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS);
        }

        if ((accessFlags & ACCESS_HOST_INSIGHT_SURFACE_PERMISSION) != 0) {
            permissions.add(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE);
        }

        if (permissions.isEmpty()) {
            return;
        }

        String[] permissionArray = new String[permissions.size()];
        permissions.toArray(permissionArray);

        mPermissionEnforcer.enforcePermissionAllOf(permissionArray, pid, uid);
    }

    /** Checks if a package is a system app. */
    private boolean checkSystemPackage(String packageName) {
        if (PersonalContextManagerService.isSystemPackage(packageName)) {
            return makeAccessDecision(packageName, "System package", RESULT_SYSTEM);
        }

        try {
            ApplicationInfo appInfo = mPackageManager.getApplicationInfoAsUser(
                    packageName, 0, mUser.getIdentifier());
            boolean isSystemApp = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    || (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
            return makeAccessDecision(
                    packageName,
                    "System package",
                    isSystemApp ? RESULT_ALLOWED : RESULT_DENIED);
        } catch (PackageManager.NameNotFoundException e) {
            return makeAccessDecision(packageName, "System package", RESULT_DENIED);
        }
    }

    /** Performs checks for a permission. */
    private boolean checkPermission(String packageName, String permission) {
        if (PersonalContextManagerService.isSystemPackage(packageName)) {
            return makeAccessDecision(packageName, "Permission " + permission, RESULT_SYSTEM);
        }

        final int permissionResult =
                mPermissionManager.checkPackageNamePermission(
                        permission, packageName, Context.DEVICE_ID_DEFAULT, mUser.getIdentifier());

        return makeAccessDecision(
                packageName,
                "Permission " + permission,
                permissionResult == PackageManager.PERMISSION_GRANTED
                        ? RESULT_ALLOWED
                        : RESULT_DENIED);
    }

    /** Performs checks for an allowlist. */
    private boolean checkAllowList(String packageName, @ArrayRes int allowListResId) {
        final String description = "AllowList " + (mResources == null
                ? "[unknown]"
                : mResources.getResourceName(allowListResId));
        if (PersonalContextManagerService.isSystemPackage(packageName)) {
            return makeAccessDecision(packageName, description, RESULT_SYSTEM);
        }

        if (!mAllowLists.contains(allowListResId)) {
            final String[] allowList = mResources.getStringArray(allowListResId);
            mAllowLists.put(allowListResId, allowList == null ? Set.of() : Set.of(allowList));
        }

        return makeAccessDecision(
                packageName,
                description,
                mAllowLists.get(allowListResId).contains(packageName)
                        ? RESULT_ALLOWED : RESULT_DENIED);
    }

    private boolean makeAccessDecision(
            String packageName,
            String description,
            @AccessResult int result) {
        logDebug(
                TextUtils.formatSimple(
                        "%s check: %s for %s",
                        description,
                        result == RESULT_ALLOWED
                                ? "allowed"
                                : result == RESULT_DENIED ? "denied" : "bypassed",
                        packageName));

        if (mEventListener != null) {
            mEventListener.onAccessChecked(
                    packageName,
                    mUser,
                    description,
                    result);
        }

        return result != RESULT_DENIED;
    }

    /**
     * Sets the list of allowed agent understander packages for the specified user.
     *
     * @param userId The ID of the user whose allowlist changed.
     * @param allowedAgentUnderstanders The collection of allowed signed packages for agent
     *                                  understanders.
     * @return {@code true} if the allowed packages list actually changed, {@code false} otherwise.
     */
    private boolean setAllowedAgentUnderstanders(
            int userId,
            @Nullable Collection<SignedPackage> allowedAgentUnderstanders) {
        if (userId != mUser.getIdentifier()) {
            return false;
        }
        final List<SignedPackage> newList = allowedAgentUnderstanders != null
                ? Collections.unmodifiableList(new ArrayList<>(allowedAgentUnderstanders))
                : Collections.emptyList();
        if (Objects.equals(mAllowedAgentUnderstanders, newList)) {
            return false;
        }
        mAllowedAgentUnderstanders = newList;
        if (mEventListener != null) {
            mEventListener.onAllowedUnderstandersChanged(mUser.getIdentifier());
        }
        return true;
    }

    /**
     * Checks whether the given package is in the agent understander allowlist.
     *
     * @param packageName The package name to verify
     * @return {@code true} if the package is in the allowlist, {@code false} otherwise
     */
    private boolean isPackageInAgentAllowlist(@Nullable String packageName) {
        if (!Flags.allowUnderstanderRegistration()) {
            return false;
        }
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        final List<SignedPackage> allowedPackages = mAllowedAgentUnderstanders;
        if (allowedPackages == null || allowedPackages.isEmpty()) {
            return false;
        }
        for (SignedPackage sp : allowedPackages) {
            if (sp.isWildcardPackageName() || packageName.equals(sp.getPackageName())) {
                if (sp.hasCertificateDigest()) {
                    if (mPackageManager.hasSigningCertificate(
                            packageName,
                            sp.getCertificateDigest(),
                            PackageManager.CERT_INPUT_SHA256)) {
                        return true;
                    }
                    continue;
                }
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether an understander component is allowed based on its type and permissions.
     *
     * @param componentName The understander component name to verify
     * @param type The understander type
     * @return {@code true} if the understander component is allowed, {@code false} otherwise
     */
    public boolean isUnderstanderComponentAllowed(
            @Nullable ComponentName componentName,
            @PersonalContextManager.UnderstanderType int type) {
        if (!Flags.allowUnderstanderRegistration()) {
            return false;
        }
        if (componentName == null) {
            return false;
        }
        final String packageName = componentName.getPackageName();
        if (TextUtils.isEmpty(packageName)) {
            return false;
        }
        boolean hasPermission = false;
        if (mPermissionManager != null) {
            hasPermission = mPermissionManager.checkPackageNamePermission(
                    Manifest.permission.USE_ON_DEVICE_INTELLIGENCE,
                    packageName,
                    Context.DEVICE_ID_DEFAULT,
                    mUser.getIdentifier()) == PackageManager.PERMISSION_GRANTED;
        }
        if (!hasPermission && mPackageManager != null) {
            hasPermission = mPackageManager.checkPermission(
                    Manifest.permission.USE_ON_DEVICE_INTELLIGENCE, packageName)
                    == PackageManager.PERMISSION_GRANTED;
        }
        if (!hasPermission) {
            Slog.w(TAG, "Component " + componentName + " is missing permission "
                    + Manifest.permission.USE_ON_DEVICE_INTELLIGENCE);
            return false;
        }
        if (type == PersonalContextManager.UNDERSTANDER_TYPE_OEM) {
            return true;
        } else if (type == PersonalContextManager.UNDERSTANDER_TYPE_AGENT) {
            if (!isPackageInAgentAllowlist(packageName)) {
                Slog.w(TAG, "Package " + packageName
                        + " is not in the agent understander allowlist");
                return false;
            }
            return true;
        }
        return false;
    }

    private static void logDebug(String msg) {
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Slog.d(TAG, msg);
        }
    }
}
