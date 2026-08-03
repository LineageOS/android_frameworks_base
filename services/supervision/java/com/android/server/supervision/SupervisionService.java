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

package com.android.server.supervision;

import static android.Manifest.permission.BYPASS_ROLE_QUALIFICATION;
import static android.Manifest.permission.INTERACT_ACROSS_USERS;
import static android.Manifest.permission.MANAGE_ROLE_HOLDERS;
import static android.Manifest.permission.MANAGE_SUPERVISION;
import static android.Manifest.permission.MANAGE_USERS;
import static android.Manifest.permission.QUERY_USERS;
import static android.app.role.RoleManager.ROLE_SUPERVISION;
import static android.app.role.RoleManager.ROLE_SYSTEM_SUPERVISION;
import static android.content.pm.PackageInstaller.SessionParams.MAX_PACKAGE_NAME_LENGTH;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.provider.Settings.Secure.BROWSER_CONTENT_FILTERS_ENABLED;
import static android.provider.Settings.Secure.SEARCH_CONTENT_FILTERS_ENABLED;

import static com.android.internal.util.Preconditions.checkCallAuthorization;

import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.RequiresPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.StatsManager;
import android.app.admin.DevicePolicyManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.role.OnRoleHoldersChangedListener;
import android.app.role.RoleManager;
import android.app.supervision.ISupervisionListener;
import android.app.supervision.ISupervisionManager;
import android.app.supervision.PackageUsagePolicy;
import android.app.supervision.Policy;
import android.app.supervision.PolicyKey;
import android.app.supervision.SupervisionManager;
import android.app.supervision.SupervisionManagerInternal;
import android.app.supervision.SupervisionRecoveryInfo;
import android.app.supervision.flags.Flags;
import android.app.usage.UsageStatsManagerInternal;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.SuspendDialogInfo;
import android.content.pm.UserInfo;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.util.ArrayMap;

import com.android.internal.R;
import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.SystemServerLock;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.content.PackageMonitor;
import com.android.internal.util.ConcurrentUtils;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.FrameworkStatsLog;
import com.android.internal.util.FunctionalUtils.RemoteExceptionIgnoringConsumer;
import com.android.internal.util.IndentingPrintWriter;
import com.android.server.LocalServices;
import com.android.server.LockGuard;
import com.android.server.ServiceThread;
import com.android.server.SystemService;
import com.android.server.SystemService.TargetUser;
import com.android.server.appbinding.AppBindingService;
import com.android.server.appbinding.AppServiceConnection;
import com.android.server.appbinding.finders.SupervisionAppServiceFinder;
import com.android.server.pm.UserManagerInternal;
import com.android.server.pm.UserRestrictionsUtils;
import com.android.server.supervision.SupervisionUserData.PolicyData;
import com.android.server.utils.Slogf;

import java.io.FileDescriptor;
import java.io.PrintWriter;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;

/** Service for handling system supervision. */
public class SupervisionService extends ISupervisionManager.Stub {
    /**
     * Activity action: Requests user confirmation of supervision credentials.
     *
     * <p>Use {@link Activity#startActivityForResult} to launch this activity. The result will be
     * {@link Activity#RESULT_OK} if credentials are valid.
     *
     * <p>If supervision credentials are not configured, this action initiates the setup flow.
     */
    @VisibleForTesting
    static final String ACTION_CONFIRM_SUPERVISION_CREDENTIALS =
            "android.app.supervision.action.CONFIRM_SUPERVISION_CREDENTIALS";

    @VisibleForTesting static final String SETTINGS_PACKAGE_NAME = "com.android.settings";

    @VisibleForTesting
    static final List<String> SYSTEM_ENTITIES =
            List.of(SupervisionManager.SUPERVISION_SYSTEM_ENTITY);

    @VisibleForTesting static final long LIMIT_REACHED_MS = 0;
    @VisibleForTesting static final long WARNING_THRESHOLD_MS = Duration.ofMinutes(5).toMillis();
    private static final long SESSION_TIMEOUT_MS = Duration.ofMinutes(10).toMillis();

    @SystemServerLock(LockGuard.INDEX_SUPERVISION)
    private final Object mLockDoNoUseDirectly =
            Flags.appBindingServiceRefinement()
                    ? LockGuard.installNewLock(LockGuard.INDEX_SUPERVISION)
                    : new Object();

    private final Injector mInjector;
    final SupervisionManagerInternal mInternal = new SupervisionManagerInternalImpl();

    private PackageManager mPackageManager;
    private PackageManagerInternal mPackageManagerInternal;
    private RoleManager mRoleManager;
    private UserManagerInternal mUserManagerInternal;
    private AppBindingService mAppBindingService;
    private DevicePolicyManagerInternal mDpmInternal;
    private KeyguardManager mKeyguardManager;
    private NotificationManager mNotificationManager;
    private StatsManager mStatsManager;
    private DevicePolicyManager mDevicePolicyManager;
    private UsageStatsManagerInternal mUsageStatsManagerInternal;
    private SupervisionNotificationHelper mNotificationHelper;

    @GuardedBy("getLockObject()")
    final ArrayMap<IBinder, SupervisionListenerRecord> mSupervisionListeners = new ArrayMap<>();

    @GuardedBy("getLockObject()")
    private final ArrayMap<SessionKey, SupervisionSession> mActiveSupervisionSessions =
            new ArrayMap<>();

    // We need to create a new background thread here because the AppBindingService uses the
    // BackgroundThread for its connection callbacks. Using the same thread would block while
    // waiting for those callbacks, preventing the new connections from being perceived.
    private final Handler mServiceThreadHandler;

    @VisibleForTesting
    final SupervisionPackageMonitor mPackageMonitor = new SupervisionPackageMonitor();

    private final RoleObserver mRoleObserver = new RoleObserver();
    private final UserLifecycleListener mUserLifecycleListener = new UserLifecycleListener();
    private final UsageStatsManagerInternal.AppUsageLimitListener mAppUsageLimitListener =
            new SupervisionAppUsageLimitListener();

    public static final boolean DEBUG = false; // DO NOT SUBMIT WITH TRUE

    @GuardedBy("getLockObject()")
    final SupervisionSettings mSupervisionSettings = SupervisionSettings.getInstance();

    private boolean mAllowBypassingSupervisionRoleQualification = false;
    private volatile boolean mServiceReady = false;

    private final ScreenOffBroadcastReceiver mScreenOffReceiver = new ScreenOffBroadcastReceiver();
    private boolean mScreenOffReceiverRegistered = false;

    public SupervisionService(Context context) {
        this(new Injector(context.createAttributionContext(SupervisionLog.TAG)));
    }

    @VisibleForTesting
    SupervisionService(Injector injector) {
        mInjector = injector;
        mServiceThreadHandler = mInjector.getServiceThreadHandler();
    }

    /**
     * Returns whether supervision is enabled for the given user.
     *
     * <p>Supervision is automatically enabled when the supervision app becomes the profile owner or
     * explicitly enabled via an internal call to {@link #setSupervisionEnabledForUser}.
     */
    @Override
    public boolean isSupervisionEnabledForUser(@UserIdInt int userId) {
        enforceAnyPermission(QUERY_USERS, MANAGE_USERS);
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }
        synchronized (getLockObject()) {
            return getUserDataLocked(userId).supervisionEnabled;
        }
    }

    @Override
    public void setSupervisionEnabledForUser(@UserIdInt int userId, boolean enabled) {
        enforceCallerCanSetSupervisionEnabled();
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }

        if (!areAllRequiredServicesAvailable()) {
            return;
        }
        setSupervisionEnabledForUserInternal(userId, enabled, getSystemSupervisionPackage());
    }

    private void registerStatsPullAtomCallback() {
        mStatsManager.setPullAtomCallback(
                FrameworkStatsLog.SUPERVISION_STATE,
                null, // metadata
                ConcurrentUtils.DIRECT_EXECUTOR,
                this::onPullAtom);
    }

    @VisibleForTesting
    int onPullAtom(int atomTag, List<android.util.StatsEvent> data) {
        boolean isCredentialSet = hasSupervisionCredentials();

        synchronized (getLockObject()) {
            SupervisionRecoveryInfo recoveryInfo = getSupervisionRecoveryInfo();
            int recoveryState = (recoveryInfo != null) ? recoveryInfo.getState() : -1;

            mSupervisionSettings.forEachUserData(
                    (userId, userData) -> {
                        data.add(
                                FrameworkStatsLog.buildStatsEvent(
                                        atomTag,
                                        userData.supervisionEnabled,
                                        isCredentialSet,
                                        recoveryState,
                                        userId));
                    });
        }

        return StatsManager.PULL_SUCCESS;
    }

    /**
     * Returns the package name of the active supervision app or null if supervision is disabled.
     *
     * @deprecated Multiple applications can now hold the {@link
     *     android.app.role.RoleManager#ROLE_SUPERVISION} role. To find all apps with this role,
     *     please use {@link android.app.role.RoleManager#getRoleHolders(String)}.
     */
    @Override
    @Nullable
    @Deprecated
    public String getActiveSupervisionAppPackage(@UserIdInt int userId) {
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }
        synchronized (getLockObject()) {
            return getUserDataLocked(userId).supervisionAppPackage;
        }
    }

    /**
     * Creates an {@link Intent} that can be used with {@link Context#startActivityForResult(String,
     * Intent, int, Bundle)} to launch the activity to verify supervision credentials.
     *
     * <p>A valid {@link Intent} is always returned if supervision is enabled at the time this
     * method is called, the launched activity still need to perform validity checks as the
     * supervision state can change when it's launched. A null intent is returned if supervision is
     * disabled at the time of this method call.
     *
     * <p>A result code of {@link android.app.Activity#RESULT_OK} indicates successful verification
     * of the supervision credentials.
     */
    @Override
    @Nullable
    public Intent createConfirmSupervisionCredentialsIntent(@UserIdInt int userId) {
        enforceAnyPermission(QUERY_USERS, MANAGE_USERS);
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }
        if (!areAllRequiredServicesAvailable()) {
            return null;
        }

        return Binder.withCleanCallingIdentity(
                () -> {
                    if (!isSupervisionEnabledForUser(userId)
                            || !hasAnySupervisionApprovalMethods(userId)) {
                        return null;
                    }

                    final Intent intent = new Intent(ACTION_CONFIRM_SUPERVISION_CREDENTIALS);
                    // explicitly set the package for security
                    intent.setPackage(SETTINGS_PACKAGE_NAME);

                    return intent;
                });
    }

    /** Set the Supervision Recovery Info. */
    @Override
    public void setSupervisionRecoveryInfo(SupervisionRecoveryInfo recoveryInfo) {
        checkCallAuthorization(isCallerSystem());
        if (!areAllRequiredServicesAvailable()) {
            return;
        }

        synchronized (getLockObject()) {
            mSupervisionSettings.saveRecoveryInfo(recoveryInfo);
        }

        maybeApplyUserRestrictions();
    }

    /** Returns the Supervision Recovery Info or null if recovery is not set. */
    @Override
    public SupervisionRecoveryInfo getSupervisionRecoveryInfo() {
        checkCallAuthorization(isCallerSystem());

        synchronized (getLockObject()) {
            return mSupervisionSettings.getRecoveryInfo();
        }
    }

    @Override
    @RequiresPermission(MANAGE_ROLE_HOLDERS)
    public boolean shouldAllowBypassingSupervisionRoleQualification() {
        enforcePermission(MANAGE_ROLE_HOLDERS);
        if (!areAllRequiredServicesAvailable()) {
            return false;
        }

        if (!Flags.enableSupervisionManagerPolicyApis()) {
            return shouldAllowBypassingSupervisionRoleQualificationBasedOnState();
        }

        if (hasNonTestDefaultUsers()) {
            return false;
        }

        synchronized (getLockObject()) {
            return mAllowBypassingSupervisionRoleQualification;
        }
    }

    @Override
    public void setUserRestrictionForUser(
            @UserIdInt int userId, @NonNull String restriction, boolean enabled) {
        if (!Flags.enableSupervisionSettingsSessionUpdates()) {
            return;
        }
        checkCallAuthorization(isCallerSystem());

        if (!areAllRequiredServicesAvailable()) {
            return;
        }

        setUserRestrictionInternal(userId, restriction, enabled);
    }

    @Override
    public void startSupervisionSession(
            @UserIdInt int userId, @NonNull String sessionKey, @NonNull IBinder token) {
        if (!Flags.enableSupervisionSettingsSessionUpdates()) {
            return;
        }
        checkCallAuthorization(isCallerSystem());
        if (!areAllRequiredServicesAvailable()) {
            return;
        }
        synchronized (getLockObject()) {
            requireSupervisionEnabledLocked(userId);
            SessionKey key = new SessionKey(userId, sessionKey);
            if (mActiveSupervisionSessions.containsKey(key)) {
                return;
            }
            // If the session key is a restriction managed by supervision, lift the restriction
            // for the duration of the session.
            if (UserRestrictionsUtils.getDefaultSupervisionRestrictions().contains(sessionKey)) {
                setUserRestrictionInternal(userId, sessionKey, false);
                // By default, DISALLOW_GRANT_ADMIN prevents supervised users from elevating
                // other users to admin status. However, when DISALLOW_ADD_USER is temporarily
                // lifted to allow new user creation, both restrictions must be lifted to let the
                // creator configure the new user's admin privilege level during the setup flow.
                if (UserManager.DISALLOW_ADD_USER.equals(sessionKey)) {
                    setUserRestrictionInternal(userId, UserManager.DISALLOW_GRANT_ADMIN, false);
                }
            }
            Runnable timeoutRunnable =
                    () -> {
                        synchronized (getLockObject()) {
                            SupervisionSession session = mActiveSupervisionSessions.remove(key);
                            if (session != null) {
                                Slogf.i(
                                        SupervisionLog.TAG,
                                        "Supervision session timed out for user %d, restriction %s",
                                        userId,
                                        sessionKey);
                                session.unlink();
                                reapplyRestrictionIfRequired(userId, sessionKey);
                            }
                            if (mActiveSupervisionSessions.isEmpty()) {
                                unregisterScreenOffReceiver();
                            }
                        }
                    };
            SupervisionSession session = new SupervisionSession(key, token, timeoutRunnable);
            mActiveSupervisionSessions.put(key, session);
            executeOnServiceThreadDelayed(timeoutRunnable, SESSION_TIMEOUT_MS);
            if (mActiveSupervisionSessions.size() == 1) {
                registerScreenOffReceiver();
            }
        }
    }

    @Override
    public void stopAllSupervisionSessions(@UserIdInt int userId) {
        if (!Flags.enableSupervisionSettingsSessionUpdates()) {
            return;
        }
        checkCallAuthorization(isCallerSystem());
        if (!areAllRequiredServicesAvailable()) {
            return;
        }

        synchronized (getLockObject()) {
            List<SessionKey> keysToRemove = new ArrayList<>();
            for (SessionKey key : mActiveSupervisionSessions.keySet()) {
                if (key.userId == userId) {
                    keysToRemove.add(key);
                }
            }
            for (SessionKey key : keysToRemove) {
                SupervisionSession session = mActiveSupervisionSessions.remove(key);
                if (session != null) {
                    mServiceThreadHandler.removeCallbacks(session.mTimeoutRunnable);
                    session.unlink();
                    reapplyRestrictionIfRequired(userId, key.key);
                }
            }
            if (mActiveSupervisionSessions.isEmpty()) {
                unregisterScreenOffReceiver();
            }
        }
    }

    @GuardedBy("getLockObject()")
    private void reapplyRestrictionIfRequired(@UserIdInt int userId, @NonNull String sessionKey) {
        if (!getUserDataLocked(userId).supervisionEnabled) {
            return;
        }
        if (UserRestrictionsUtils.getDefaultSupervisionRestrictions().contains(sessionKey)) {
            Slogf.i(
                    SupervisionLog.TAG,
                    "Re-applying restriction %s for user %d",
                    sessionKey,
                    userId);
            setUserRestrictionInternal(userId, sessionKey, true);
            // If we reapply DISALLOW_ADD_USER, also reapply DISALLOW_GRANT_ADMIN.
            if (UserManager.DISALLOW_ADD_USER.equals(sessionKey)) {
                setUserRestrictionInternal(userId, UserManager.DISALLOW_GRANT_ADMIN, true);
            }
        }
    }

    private boolean shouldAllowBypassingSupervisionRoleQualificationBasedOnState() {
        if (hasNonTestDefaultUsers()) {
            return false;
        }

        synchronized (getLockObject()) {
            if (mSupervisionSettings.anySupervisedUser()) {
                return false;
            }
        }

        return true;
    }

    @Override
    @RequiresPermission(BYPASS_ROLE_QUALIFICATION)
    public void setShouldAllowBypassingSupervisionRoleQualification(boolean allowBypassing) {
        enforcePermission(BYPASS_ROLE_QUALIFICATION);
        synchronized (getLockObject()) {
            mAllowBypassingSupervisionRoleQualification = allowBypassing;
        }
    }

    private boolean hasAnySupervisionApprovalMethods(@UserIdInt int userId) {
        return hasSupervisionCredentials() || hasAnySupervisionAppApprovalMethods(userId);
    }

    @Override
    public boolean hasSupervisionCredentials() {
        enforceAnyPermission(QUERY_USERS, MANAGE_USERS);
        if (!areAllRequiredServicesAvailable()) {
            return false;
        }

        // Verify the supervising user profile exists and has a secure credential set.
        final int supervisingUserId = mUserManagerInternal.getSupervisingProfileId();
        final long token = Binder.clearCallingIdentity();
        try {
            if (supervisingUserId == UserHandle.USER_NULL
                    || !mKeyguardManager.isDeviceSecure(supervisingUserId)) {
                return false;
            }
        } finally {
            Binder.restoreCallingIdentity(token);
        }
        return true;
    }

    private boolean hasAnySupervisionAppApprovalMethods(@UserIdInt int userId) {
        if (!Flags.enableSupervisionSettingsUiUpdates()) {
            return false;
        }
        return !querySupervisionApprovalActivities(userId).isEmpty();
    }

    @Override
    public void registerSupervisionListener(
            @UserIdInt int userId, @Nullable ISupervisionListener listener) {
        if (listener == null) {
            return;
        }
        enforceCallerCanRegisterListener();
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }

        synchronized (getLockObject()) {
            SupervisionListenerRecord record = mSupervisionListeners.get(listener.asBinder());
            if (record == null) {
                try {
                    mSupervisionListeners.put(
                            listener.asBinder(), new SupervisionListenerRecord(listener, userId));
                } catch (RemoteException e) {
                    // Binder died, ignore
                }
            }
        }
    }

    @Override
    public void unregisterSupervisionListener(@Nullable ISupervisionListener listener) {
        if (listener == null) {
            return;
        }
        enforceCallerCanRegisterListener();
        removeSupervisionListener(listener);
    }

    private void removeSupervisionListener(@NonNull ISupervisionListener listener) {
        synchronized (getLockObject()) {
            SupervisionListenerRecord record = mSupervisionListeners.remove(listener.asBinder());
            if (record != null) {
                record.unlinkToDeath();
            }
        }
    }

    /**
     * Returns true if the user has at least one supervision credential recovery method available.
     */
    @Override
    public boolean canLaunchPinRecovery(int userId) {
        if (!areAllRequiredServicesAvailable() || !Flags.enableSupervisionSettingsUiUpdates()) {
            return false;
        }
        List<ResolveInfo> activities = querySupervisionApprovalActivities(userId);
        SupervisionRecoveryInfo recoveryInfo = getSupervisionRecoveryInfo();
        return !activities.isEmpty()
                || (recoveryInfo != null && !recoveryInfo.getAccountName().isEmpty());
    }

    @Override
    public List<Policy> getPolicies(@UserIdInt int userId) {
        enforceCallerCanGetPolicies();
        synchronized (getLockObject()) {
            return getUserDataLocked(userId).policies.getPolicies();
        }
    }

    @Override
    public void setPolicy(@UserIdInt int userId, @NonNull Policy policy) {
        enforceCallerCanSetPolicy();
        if (!areAllRequiredServicesAvailable()) {
            return;
        }
        final Policy persistedPolicy;
        synchronized (getLockObject()) {
            requireSupervisionEnabledLocked(userId);
            validatePolicyLocked(userId, policy);
            persistedPolicy = policy.toBuilder().setVersion(policy.getVersion() + 1).build();
            getUserDataLocked(userId).policies.add(persistedPolicy);
            mSupervisionSettings.saveUserData();
            SupervisionManager.invalidateGetPoliciesCache();
        }

        executeOnServiceThread(
                () -> {
                    applyPolicy(userId, persistedPolicy);
                    handlePolicyUpdateNotification(userId, persistedPolicy);
                    dispatchSupervisionEvent(
                            userId, listener -> listener.onPolicyChanged(persistedPolicy));
                });
    }

    /**
     * Returns true if the user has a verified recovery email or if there exist alternative recovery
     * methods.
     */
    @Override
    public boolean hasValidRecoveryMethod(int userId) {
        if (!areAllRequiredServicesAvailable() || !Flags.enableSupervisionSettingsUiUpdates()) {
            return false;
        }
        List<ResolveInfo> activities = querySupervisionApprovalActivities(userId);
        SupervisionRecoveryInfo recoveryInfo = getSupervisionRecoveryInfo();
        return !activities.isEmpty()
                || (recoveryInfo != null
                        && (recoveryInfo.getState() == SupervisionRecoveryInfo.STATE_VERIFIED));
    }

    private void clearAllPolicies(@UserIdInt int userId) {
        if (!Flags.enableSupervisionManagerPolicyApis()) {
            return;
        }
        final List<Policy> policiesToClear;
        synchronized (getLockObject()) {
            SupervisionUserData data = getUserDataLocked(userId);
            if (data.policies.isEmpty()) {
                return;
            }
            policiesToClear = data.policies.getPolicies();
            data.policies.clear();
            mSupervisionSettings.saveUserData();
            SupervisionManager.invalidateGetPoliciesCache();
        }
        if (Flags.enableSupervisionPackageUsageApis()) {
            for (Policy policy : policiesToClear) {
                switch (policy) {
                    case PackageUsagePolicy pp -> clearPackageUsagePolicy(userId, pp);
                    default -> {} // No teardown needed for other policy types.
                }
            }
        }
    }

    private void clearPackageUsagePolicy(@UserIdInt int userId, PackageUsagePolicy policy) {
        String packageName = policy.getPackageName();
        int type = policy.getType();
        switch (type) {
            case PackageUsagePolicy.TYPE_TIME_LIMIT -> {
                mUsageStatsManagerInternal.removeAppUsageLimit(
                        userId, packageName, SupervisionManager.SUPERVISION_SYSTEM_ENTITY);
            }
            default -> {} // Not needed for other package usage policy types.
        }
    }

    private void applyPolicy(@UserIdInt int userId, @NonNull Policy policy) {
        switch (policy) {
            case PackageUsagePolicy pp -> applyPackageUsagePolicy(userId, pp);
            default -> Slogf.w(SupervisionLog.TAG, "Unsupported policy type.");
        }
    }

    private void applyPackageUsagePolicy(@UserIdInt int userId, PackageUsagePolicy policy) {
        String packageName = policy.getPackageName();
        int type = policy.getType();
        switch (type) {
            case PackageUsagePolicy.TYPE_BLOCKED -> {
                if (Flags.enableSupervisionPackageUsageApis()) {
                    setPackageSuspendedForUser(userId, packageName, false);
                    mUsageStatsManagerInternal.removeAppUsageLimit(
                            userId, packageName, SupervisionManager.SUPERVISION_SYSTEM_ENTITY);
                }
                setApplicationHiddenForUser(userId, packageName, true);
            }
            case PackageUsagePolicy.TYPE_ALLOWED -> {
                if (Flags.enableSupervisionPackageUsageApis()) {
                    setPackageSuspendedForUser(userId, packageName, false);
                    mUsageStatsManagerInternal.removeAppUsageLimit(
                            userId, packageName, SupervisionManager.SUPERVISION_SYSTEM_ENTITY);
                }
                setApplicationHiddenForUser(userId, packageName, false);
            }
            case PackageUsagePolicy.TYPE_TIME_LIMIT ->
                    applyTimeLimitPolicy(userId, packageName, policy);
            default ->
                    Slogf.w(
                            SupervisionLog.TAG,
                            "Unsupported restriction type: %s for package: %s",
                            type,
                            packageName);
        }
    }

    private void applyTimeLimitPolicy(
            @UserIdInt int userId, String packageName, PackageUsagePolicy policy) {
        if (!Flags.enableSupervisionPackageUsageApis()) {
            return;
        }
        setApplicationHiddenForUser(userId, packageName, false);
        Duration timeLimit = policy.getTimeLimit();
        if (timeLimit == null) {
            setPackageSuspendedForUser(userId, packageName, false);
            mUsageStatsManagerInternal.removeAppUsageLimit(
                    userId, packageName, SupervisionManager.SUPERVISION_SYSTEM_ENTITY);
            return;
        }

        long timeLimitMillis = timeLimit.toMillis();
        long dailyUsageMillis = mUsageStatsManagerInternal.getDailyUsageMillis(userId, packageName);
        long remainingMillis = timeLimitMillis - dailyUsageMillis;

        boolean limitReached = remainingMillis <= LIMIT_REACHED_MS;
        boolean warningReached = !limitReached && remainingMillis <= WARNING_THRESHOLD_MS;

        setPackageSuspendedForUser(userId, packageName, limitReached);

        try {
            if (limitReached) {
                mUsageStatsManagerInternal.removeAppUsageLimit(
                        userId, packageName, SupervisionManager.SUPERVISION_SYSTEM_ENTITY);
            } else {
                mUsageStatsManagerInternal.addAppUsageLimit(
                        userId,
                        packageName,
                        timeLimitMillis,
                        SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                        timeLimitMillis > WARNING_THRESHOLD_MS
                                ? new long[] {LIMIT_REACHED_MS, WARNING_THRESHOLD_MS}
                                : new long[] {LIMIT_REACHED_MS});
            }
        } catch (IllegalArgumentException e) {
            Slogf.e(SupervisionLog.TAG, "Failed to apply app usage limit", e);
        }

        if (warningReached) {
            if (mNotificationHelper != null) {
                mNotificationHelper.postApplicationTimeLimitWarningNotification(
                        userId, packageName, Duration.ofMillis(remainingMillis));
            }
        }
    }

    private void handlePolicyUpdateNotification(@UserIdInt int userId, @NonNull Policy policy) {
        switch (policy) {
            case PackageUsagePolicy pp -> handlePackageUsagePolicyNotification(userId, pp);
            default -> {} // No notification needed for other policy types.
        }
    }

    private void handlePackageUsagePolicyNotification(
            @UserIdInt int userId, @NonNull PackageUsagePolicy policy) {
        int type = policy.getType();
        switch (type) {
            case PackageUsagePolicy.TYPE_BLOCKED, PackageUsagePolicy.TYPE_ALLOWED ->
                    enablePendingNotificationState(userId, policy);
            case PackageUsagePolicy.TYPE_TIME_LIMIT -> {
                if (!Flags.enableSupervisionPackageUsageApis()) {
                    return;
                }
                Duration timeLimit = policy.getTimeLimit();
                if (timeLimit != null && mNotificationHelper != null) {
                    mNotificationHelper.postApplicationTimeLimitSetNotification(
                            userId, policy.getPackageName(), timeLimit);
                }
            }
            default -> {}
        }
    }

    private void enablePendingNotificationState(@UserIdInt int userId, PackageUsagePolicy policy) {
        synchronized (getLockObject()) {
            PolicyData policyData = getUserDataLocked(userId).policies.get(policy.getPolicyKey());
            if (policyData != null) {
                policyData.hasPendingNotification = true;
            }
        }
    }

    @Override
    public List<ResolveInfo> querySupervisionApprovalActivities(int userId) {
        checkCallAuthorization(isCallerSystem());
        if (UserHandle.getUserId(Binder.getCallingUid()) != userId) {
            enforcePermission(INTERACT_ACROSS_USERS);
        }

        if (!areAllRequiredServicesAvailable()) {
            return List.of();
        }

        UserHandle userHandle = UserHandle.of(userId);

        // Use a user-scoped PackageManager to query activities available to the target user.
        PackageManager packageManager =
                mInjector
                        .context
                        .createContextAsUser(userHandle, /* flags= */ 0)
                        .getPackageManager();
        List<String> supervisionPackages =
                mRoleManager.getRoleHoldersAsUser(ROLE_SUPERVISION, userHandle);

        Intent intent = new Intent(SupervisionManager.ACTION_CONFIRM_SUPERVISION_APPROVAL);
        List<ResolveInfo> availableMethods = new ArrayList<>();

        for (String packageName : supervisionPackages) {
            intent.setPackage(packageName);
            List<ResolveInfo> resolveInfo =
                    packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
            availableMethods.addAll(resolveInfo);
        }

        return availableMethods;
    }

    private void setApplicationHiddenForUser(
            @UserIdInt int userId, String packageName, boolean hidden) {
        mDpmInternal.setApplicationHiddenBySystem(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY, packageName, userId, hidden);
    }

    private void setPackageSuspendedForUser(
            @UserIdInt int userId, String packageName, boolean suspended) {
        SuspendDialogInfo dialogInfo = null;
        if (suspended) {
            dialogInfo =
                    new SuspendDialogInfo.Builder()
                            .setTitle(
                                    mInjector.context.getString(
                                            R.string.supervision_suspended_app_dialog_title))
                            .setMessage(
                                    mInjector.context.getString(
                                            R.string
                                                    .supervision_suspended_app_time_limits_dialog_message))
                            .setNeutralButtonAction(SuspendDialogInfo.BUTTON_ACTION_MORE_DETAILS)
                            .setNeutralButtonText(
                                    mInjector.context.getString(
                                            R.string
                                                    .supervision_suspended_app_time_limits_dialog_button))
                            .build();
        }
        mPackageManagerInternal.setPackagesSuspendedBySystemEntity(
                userId,
                new String[] {packageName},
                suspended,
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                dialogInfo);
    }

    private void validatePolicyLocked(@UserIdInt int userId, @NonNull Policy policy) {
        switch (policy) {
            case PackageUsagePolicy pp -> validatePackageUsagePolicy(pp);
            default -> {
                throw new IllegalArgumentException(
                        "Unsupported policy type: " + policy.getClass().getSimpleName());
            }
        }
        long currentPolicyVersion =
                getUserDataLocked(userId).policies.getCurrentVersion(policy.getPolicyKey());
        if (currentPolicyVersion != policy.getVersion()) {
            throw new IllegalArgumentException("Policy version mismatch.");
        }
    }

    private void validatePackageUsagePolicy(@NonNull PackageUsagePolicy policy) {
        if (policy.getPackageName().isEmpty()
                || policy.getPackageName().length() > MAX_PACKAGE_NAME_LENGTH
                || !PackageUsagePolicy.isTypeValid(policy.getType())) {
            throw new IllegalArgumentException("Invalid package policy");
        }
    }

    @Override
    public List<UserInfo> getUsersThatRequirePlatformCredential() {
        if (!areAllRequiredServicesAvailable() || !Flags.enableSupervisionSettingsUiUpdates()) {
            return List.of();
        }
        List<UserInfo> users =
                mUserManagerInternal.getUsers(
                        UserManagerInternal.USER_FILTER_WITH_ALL_COMPLETE_USERS);
        return users.stream().filter(this::doesUserRequirePlatformCredential).toList();
    }

    /**
     * Returns true if the user requires a platform credential.
     *
     * <p>A user requires a platform credential if they have supervision enabled and there is no
     * supervision approval activity for the user.
     */
    private boolean doesUserRequirePlatformCredential(UserInfo userInfo) {
        if (!isSupervisionEnabledForUser(userInfo.id)) {
            return false;
        }
        List<String> roleHolders =
                mRoleManager.getRoleHoldersAsUser(ROLE_SUPERVISION, UserHandle.of(userInfo.id));
        List<String> packagesWithSupervisionApprovalActivities =
                querySupervisionApprovalActivities(userInfo.id).stream()
                        .map(resolveInfo -> resolveInfo.activityInfo.packageName)
                        .toList();
        return roleHolders.isEmpty()
                || roleHolders.stream()
                        .anyMatch(pkg -> !packagesWithSupervisionApprovalActivities.contains(pkg));
    }

    /**
     * Returns true if there are any non-default non-test users.
     *
     * <p>This excludes the system and main user(s) as those users are created by default.
     */
    private boolean hasNonTestDefaultUsers() {
        // Headless system user mode has two default users: system and main/primary users.
        int numOfDefaultUsers = mUserManagerInternal.isHeadlessSystemUserMode() ? 2 : 1;
        List<UserInfo> users =
                mUserManagerInternal.getUsers(
                        UserManagerInternal.USER_FILTER_WITH_ALL_COMPLETE_USERS);
        return users.stream().filter(user -> !user.isForTesting()).count() > numOfDefaultUsers;
    }

    @Override
    public void onShellCommand(
            @Nullable FileDescriptor in,
            @Nullable FileDescriptor out,
            @Nullable FileDescriptor err,
            @NonNull String[] args,
            @Nullable ShellCallback callback,
            @NonNull ResultReceiver resultReceiver)
            throws RemoteException {
        new SupervisionServiceShellCommand(this)
                .exec(this, in, out, err, args, callback, resultReceiver);
    }

    @Override
    protected void dump(
            @NonNull FileDescriptor fd, @NonNull PrintWriter printWriter, @Nullable String[] args) {
        if (!DumpUtils.checkDumpPermission(mInjector.context, SupervisionLog.TAG, printWriter)) {
            return;
        }

        try (var pw = new IndentingPrintWriter(printWriter, "  ")) {
            pw.println("SupervisionService state:");
            pw.increaseIndent();

            pw.println(
                    "bypassingRoleQualification: " + mAllowBypassingSupervisionRoleQualification);
            pw.println();

            List<UserInfo> users =
                    mUserManagerInternal.getUsers(UserManagerInternal.USER_FILTER_WITH_DYING_USERS);
            synchronized (getLockObject()) {
                if (Flags.enableSupervisionManagerPolicyApis()) {
                    mSupervisionSettings.dump(pw);
                }
                for (var user : users) {
                    getUserDataLocked(user.id).dump(pw);
                    pw.println();
                }
            }
        }
    }

    /** Upgrades supervision settings from an older version. This is a one-way migration. */
    private void doUpgrade(int fromVersion, int toVersion) {
        final Context context = mInjector.context;
        new SupervisionPolicyMigrator(
                        context,
                        mUserManagerInternal,
                        mDpmInternal,
                        mPackageManagerInternal,
                        mRoleManager)
                .upgrade(fromVersion, toVersion);
    }

    /**
     * Performs data migration if necessary and completes boot-time initialization.
     *
     * <p>On boot, this checks the stored settings version and runs a data migration if it's out of
     * date. It then registers listeners needed for supervision functionality.
     */
    private void onBootCompleted() {
        if (Flags.enableSupervisionSettingsUiUpdates()) {
            registerStatsPullAtomCallback();
        }
        if (Flags.enableSupervisionManagerPolicyApis()) {
            final int fromVersion;
            final int toVersion = SupervisionSettings.getTargetVersion();

            synchronized (getLockObject()) {
                fromVersion = mSupervisionSettings.getVersion();
            }

            if (fromVersion < toVersion) {
                // The lock is released before calling doUpgrade and re-acquired after. This is a
                // non-obvious but important pattern to avoid holding locks for long-running
                // operations.
                doUpgrade(fromVersion, toVersion);
                synchronized (getLockObject()) {
                    mSupervisionSettings.setVersion(toVersion);
                    mSupervisionSettings.saveUserData();
                }
            }
        }
    }

    private void onUserStarting(@NonNull TargetUser user) {
        executeOnServiceThread(
                () -> {
                    updateSupervisionRoleHolders(user.getUserIdentifier());
                    if (!user.isPreCreated()) {
                        syncStateWithDevicePolicyManager(user.getUserIdentifier());
                    }
                    maybeApplyUserRestrictionsFor(user.getUserHandle());
                });
    }

    private void onUserUnlocked(@NonNull TargetUser user) {
        if (Flags.enableSupervisionPackageUsageApis()) {
            executeOnServiceThread(
                    () -> {
                        Slogf.i(
                                SupervisionLog.TAG,
                                "[onUserUnlocked] Applying policies on user unlock for user %d",
                                user.getUserIdentifier());
                        checkAndApplyAppUsageForUser(user.getUserIdentifier());
                    });
        }
    }

    /** Returns true if all services that SupervisionService depends on are available. */
    private boolean areAllRequiredServicesAvailable() {
        if (!mServiceReady) {
            Slogf.w(SupervisionLog.TAG, "Required services are not available.");
        }
        return mServiceReady;
    }

    /**
     * Called when system services are ready.
     *
     * <p>This assigns the required services and registers listeners needed for supervision
     * functionality.
     */
    private void onSystemServicesReady() {
        mPackageManager = mInjector.getPackageManager();
        mPackageManagerInternal = mInjector.getPackageManagerInternal();
        mRoleManager = mInjector.getRoleManager();
        mUserManagerInternal = mInjector.getUserManagerInternal();
        mAppBindingService = mInjector.getAppBindingService();
        mDpmInternal = mInjector.getDpmInternal();
        mKeyguardManager = mInjector.getKeyguardManager();
        mNotificationManager = mInjector.getNotificationManager();
        mStatsManager = mInjector.getStatsManager();
        mDevicePolicyManager = mInjector.getDevicePolicyManager();
        mUsageStatsManagerInternal = mInjector.getUsageStatsManagerInternal();

        if (mPackageManager != null
                && mPackageManagerInternal != null
                && mRoleManager != null
                && mUserManagerInternal != null
                && mAppBindingService != null
                && mDpmInternal != null
                && mKeyguardManager != null
                && mNotificationManager != null
                && mStatsManager != null
                && mDevicePolicyManager != null
                && mUsageStatsManagerInternal != null) {
            mServiceReady = true;
            mNotificationHelper =
                    new SupervisionNotificationHelper(mInjector.context, mNotificationManager);
            registerListenersOnServiceReady();
            executeOnServiceThread(SupervisionManager::invalidateGetPoliciesCache);
        } else {
            Slogf.e(
                    SupervisionLog.TAG,
                    "Required services are not available after PHASE_SYSTEM_SERVICES_READY.");
        }
    }

    /** Registers listeners that depend on other system services. */
    private void registerListenersOnServiceReady() {
        mRoleObserver.register();
        mUserLifecycleListener.register();
        mPackageMonitor.register(
                mInjector.context,
                mServiceThreadHandler.getLooper(),
                UserHandle.ALL,
                /* externalStorage= */ false);

        registerProfileOwnerListener();
        if (Flags.enableSupervisionPackageUsageApis()) {
            mUsageStatsManagerInternal.registerAppUsageLimitListener(
                    SupervisionManager.SUPERVISION_SYSTEM_ENTITY, mAppUsageLimitListener);
        }
    }

    @SuppressLint("MissingPermission")
    private void registerProfileOwnerListener() {
        IntentFilter poIntentFilter = new IntentFilter();
        poIntentFilter.addAction(DevicePolicyManager.ACTION_PROFILE_OWNER_CHANGED);
        poIntentFilter.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        mInjector.context.registerReceiverForAllUsers(
                new ProfileOwnerBroadcastReceiver(),
                poIntentFilter,
                /* broadcastPermission= */ null,
                /* scheduler= */ null);
    }

    private Object getLockObject() {
        if (Flags.appBindingServiceRefinement()) {
            LockGuard.guard(LockGuard.INDEX_SUPERVISION);
        }
        return mLockDoNoUseDirectly;
    }

    @NonNull
    @GuardedBy("getLockObject()")
    SupervisionUserData getUserDataLocked(@UserIdInt int userId) {
        return mSupervisionSettings.getUserData(userId);
    }

    @GuardedBy("getLockObject()")
    private void requireSupervisionEnabledLocked(@UserIdInt int userId) {
        SupervisionUserData data = getUserDataLocked(userId);
        if (!data.supervisionEnabled) {
            throw new IllegalStateException("Supervision is disabled for user " + userId);
        }
    }

    /**
     * Sets supervision as enabled or disabled for the given user and, in case supervision is being
     * enabled, the package of the active supervision app.
     */
    private void setSupervisionEnabledForUserInternal(
            @UserIdInt int userId, boolean enabled, @Nullable String supervisionAppPackage) {
        synchronized (getLockObject()) {
            SupervisionUserData data = getUserDataLocked(userId);
            data.supervisionEnabled = enabled;
            data.supervisionAppPackage = enabled ? supervisionAppPackage : null;
            mSupervisionSettings.saveUserData();
        }
        if (enabled) {
            onSupervisionEnabled(userId);
        } else {
            onSupervisionDisabled(userId);
        }
    }

    private void onSupervisionEnabled(@UserIdInt int userId) {
        Binder.withCleanCallingIdentity(
                () -> {
                    updateWebContentFilters(userId, true);
                    dispatchSupervisionEvent(
                            userId, listener -> listener.onSetSupervisionEnabled(userId, true));
                    maybeApplyUserRestrictionsFor(
                            UserHandle.of(userId), /* forceReapplyDevSettingsRestriction= */ true);
                });
    }

    private void onSupervisionDisabled(@UserIdInt int userId) {
        if (!Flags.removeRoleAfterEventDispatch()) {
            onSupervisionDisabledLegacy(userId);
            return;
        }

        Binder.withCleanCallingIdentity(
                () -> {
                    stopAllSupervisionSessions(userId);
                    updateWebContentFilters(userId, false);
                    clearAllDevicePoliciesAndSuspendedPackages(userId);
                    dispatchSupervisionEvent(
                            userId,
                            new SupervisionAppEvent(
                                    listener -> listener.onSetSupervisionEnabled(userId, false),
                                    packageName ->
                                            removeSupervisionRoleHolder(
                                                    UserHandle.of(userId), packageName)));
                    clearAllPolicies(userId);
                });
    }

    private void onSupervisionDisabledLegacy(@UserIdInt int userId) {
        Binder.withCleanCallingIdentity(
                () -> {
                    updateWebContentFilters(userId, false);
                    dispatchSupervisionEvent(
                            userId, listener -> listener.onSetSupervisionEnabled(userId, false));
                    mAppBindingService.unbindAndRemoveInvalidConnections(
                            userId, SupervisionAppServiceFinder.class);
                    clearAllDevicePoliciesAndSuspendedPackages(userId);
                    clearAllPolicies(userId);
                });
    }

    private void executeOnServiceThread(Runnable runnable) {
        mServiceThreadHandler.post(runnable);
    }

    private void executeOnServiceThreadDelayed(Runnable runnable, long delayMillis) {
        mServiceThreadHandler.postDelayed(runnable, delayMillis);
    }

    private void dispatchSupervisionEvent(
            @UserIdInt int userId,
            @NonNull RemoteExceptionIgnoringConsumer<ISupervisionListener> action) {
        dispatchSupervisionEvent(userId, new SupervisionAppEvent(action, null));
    }

    private void dispatchSupervisionEvent(@UserIdInt int userId, SupervisionAppEvent action) {
        dispatchSupervisionAppServiceEvent(userId, action);

        ArrayList<ISupervisionListener> listeners = new ArrayList<>();

        synchronized (getLockObject()) {
            mSupervisionListeners.forEach(
                    (binder, record) -> {
                        if (record.userId == userId || record.userId == UserHandle.USER_ALL) {
                            listeners.add(record.listener);
                        }
                    });
        }

        listeners.forEach(action.event);
    }

    private void dispatchSupervisionAppServiceEvent(
            @UserIdInt int userId, SupervisionAppEvent action) {
        mAppBindingService.dispatchAppServiceEvent(
                SupervisionAppServiceFinder.class,
                userId,
                connection -> onAppServiceConnection(connection, action));
    }

    private void onAppServiceConnection(
            AppServiceConnection connection, SupervisionAppEvent action) {
        if (connection == null) {
            if (DEBUG) {
                Slogf.i(SupervisionLog.TAG, "AppService connection is null.");
            }
            return;
        }

        ISupervisionListener binder = (ISupervisionListener) connection.getServiceBinder();
        String target = connection.getPackageName();
        if (binder == null) {
            if (DEBUG) {
                Slogf.i(
                        SupervisionLog.TAG,
                        "Failed to connect to SupervisionAppService in %s",
                        target);
            }
        } else {
            if (DEBUG) {
                Slogf.i(SupervisionLog.TAG, "Connected to SupervisionAppService in %s", target);
            }
            action.event.accept(binder);
        }
        if (action.onEventComplete != null) {
            action.onEventComplete.accept(target);
        }
    }

    private void clearAllDevicePoliciesAndSuspendedPackages(@UserIdInt int userId) {
        enforcePermission(MANAGE_ROLE_HOLDERS);
        UserHandle user = UserHandle.of(userId);
        List<String> supervisionPackages =
                mRoleManager.getRoleHoldersAsUser(ROLE_SUPERVISION, user);
        List<String> systemSupervisionPackage =
                mRoleManager.getRoleHoldersAsUser(ROLE_SYSTEM_SUPERVISION, user);

        Set<String> allSupervisionPackages = new HashSet<>(supervisionPackages);
        allSupervisionPackages.addAll(systemSupervisionPackage);

        clearSuspendedPackagesFor(userId, allSupervisionPackages);
        if (Flags.enableSupervisionPackageUsageApis()) {
            mPackageManagerInternal.unsuspendForSuspendingPackage(
                    SupervisionManager.SUPERVISION_SYSTEM_ENTITY, userId, userId);
        }
        if (!Flags.removeRoleAfterEventDispatch()) {
            removeSupervisionRoleHolders(user, supervisionPackages);
        }

        // Ideally all policy removals would be done atomically in a single call, but there
        // isn't a good way to handle that right now so they will be done separately.
        // It is currently safe to separate them because no restrictions are set by the
        // system entity when supervision role holders are present anyway.
        mDpmInternal.removePoliciesForAdmins(userId, new ArrayList<>(allSupervisionPackages));
        // We're only setting local policies for now, but if we ever were to add a global policy
        // we should also clear that here, if there are no longer any users with supervision
        // enabled.
        mDpmInternal.removeLocalPoliciesForSystemEntities(userId, SYSTEM_ENTITIES);
    }

    private void clearSuspendedPackagesFor(int userId, Collection<String> supervisionPackages) {
        for (String packageName : supervisionPackages) {
            mPackageManagerInternal.unsuspendForSuspendingPackage(packageName, userId, userId);
        }
    }

    private void removeSupervisionRoleHolders(UserHandle user, List<String> supervisionPackages) {
        for (String packageName : supervisionPackages) {
            removeSupervisionRoleHolder(user, packageName);
        }
    }

    private void removeSupervisionRoleHolder(UserHandle user, String packageName) {
        mRoleManager.removeRoleHolderAsUser(
                ROLE_SUPERVISION,
                packageName,
                RoleManager.MANAGE_HOLDERS_FLAG_DONT_KILL_APP,
                user,
                mInjector.context.getMainExecutor(),
                success -> {
                    if (!success) {
                        Slogf.e(
                                SupervisionLog.TAG,
                                "Failed to remove role %s for %s",
                                packageName,
                                ROLE_SUPERVISION);
                    }
                });
    }

    private void maybeApplyUserRestrictions() {
        List<UserInfo> users =
                mUserManagerInternal.getUsers(UserManagerInternal.USER_FILTER_WITH_DYING_USERS);

        for (var user : users) {
            maybeApplyUserRestrictionsFor(user.getUserHandle());
        }
    }

    private void maybeApplyUserRestrictionsFor(@NonNull UserHandle user) {
        maybeApplyUserRestrictionsFor(user, /* forceReapplyDevSettingsRestriction= */ false);
    }

    /**
     * Re-applies applicable default supervision user restrictions to the given user.
     *
     * <p>The Developer Options restriction is special in that it is sticky once released. It should
     * only be re-applied if the user manually disables Developer Options or it is right after
     * supervision is enabled.
     */
    private void maybeApplyUserRestrictionsFor(
            @NonNull UserHandle user, boolean forceReapplyDevSettingsRestriction) {
        if (!Flags.enableSupervisionSettingsSessionUpdates()) {
            applyFactoryResetRestrictionFor(user);
            return;
        }

        int userId = user.getIdentifier();
        boolean isSupervised = isSupervisionEnabledForUser(userId);
        UserInfo userInfo = mUserManagerInternal.getUserInfo(userId);
        boolean isAdmin = userInfo != null && userInfo.isAdmin();

        for (String restriction : UserRestrictionsUtils.getDefaultSupervisionRestrictions()) {
            boolean enabled = isSupervised;

            if (UserManager.DISALLOW_FACTORY_RESET.equals(restriction)) {
                enabled = enabled && hasValidRecoveryMethod(userId);
            } else if (Flags.enableDevOptionsRestrictionOverride()
                    && UserManager.DISALLOW_DEBUGGING_FEATURES.equals(restriction)) {
                boolean isDevSettingsEnabled =
                        Settings.Global.getInt(
                                        mInjector.context.getContentResolver(),
                                        Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
                                        0)
                                != 0;
                enabled = enabled && (forceReapplyDevSettingsRestriction || !isDevSettingsEnabled);
            }

            if (UserRestrictionsUtils.isMainUserOnly(restriction) && !isAdmin) {
                continue;
            }

            setUserRestrictionInternal(userId, restriction, enabled);
        }
    }

    private void applyFactoryResetRestrictionFor(@NonNull UserHandle user) {
        boolean enabled = shouldApplyFactoryResetRestriction(user);
        mDpmInternal.setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY,
                UserManager.DISALLOW_FACTORY_RESET,
                enabled,
                user.getIdentifier());
    }

    private void setUserRestrictionInternal(
            @UserIdInt int userId, @NonNull String restriction, boolean enabled) {
        mDpmInternal.setUserRestrictionForUser(
                SupervisionManager.SUPERVISION_SYSTEM_ENTITY, restriction, enabled, userId);
    }

    private boolean shouldApplyFactoryResetRestriction(@NonNull UserHandle user) {
        List<String> supervisionRoleHolders =
                mRoleManager.getRoleHoldersAsUser(ROLE_SUPERVISION, user);
        @UserIdInt int userId = user.getIdentifier();

        synchronized (getLockObject()) {
            // If there are no Supervision role holders to otherwise enforce restrictions, set a
            // factory reset restriction by default when supervision is enabled and recovery info is
            // set.
            SupervisionRecoveryInfo recoveryInfo = mSupervisionSettings.getRecoveryInfo();
            return supervisionRoleHolders.isEmpty()
                    && getUserDataLocked(userId).supervisionEnabled
                    && recoveryInfo != null
                    && recoveryInfo.getState() == SupervisionRecoveryInfo.STATE_VERIFIED;
        }
    }

    /**
     * Updates Web Content Filters when supervision status is updated.
     *
     * <p>Only change the content filter value if it is not in sync with the supervision state.
     * Disable the filter when disabling supervision and re-set to original value when re-enabling
     * supervision. (If the filter is already enabled when enabling supervision, do not disable it).
     */
    private void updateWebContentFilters(@UserIdInt int userId, boolean enabled) {
        updateContentFilterSetting(userId, enabled, BROWSER_CONTENT_FILTERS_ENABLED);
        updateContentFilterSetting(userId, enabled, SEARCH_CONTENT_FILTERS_ENABLED);
    }

    private void updateContentFilterSetting(@UserIdInt int userId, boolean enabled, String key) {
        try {
            final ContentResolver contentResolver = mInjector.context.getContentResolver();
            if (Flags.enableSupervisionSettingsUiUpdates()) {
                if (!enabled) {
                    Settings.Secure.putIntForUser(contentResolver, key, 0, userId);
                }
            } else {
                final int value = Settings.Secure.getIntForUser(contentResolver, key, userId);
                if (!enabled || value != 1) {
                    Settings.Secure.putIntForUser(contentResolver, key, value * -1, userId);
                }
            }
        } catch (Settings.SettingNotFoundException ignored) {
            // Ignore the exception and do not change the value as no value has been set.
        }
    }

    /**
     * Ensures that supervision is enabled when the supervision app is the profile owner.
     *
     * <p>The state syncing with the DevicePolicyManager can only enable supervision and never
     * disable. Supervision can only be disabled explicitly via calls to the {@link
     * #setSupervisionEnabledForUser} method.
     */
    private void syncStateWithDevicePolicyManager(@UserIdInt int userId) {
        final ComponentName po = mDpmInternal.getProfileOwnerAsUser(userId);

        if (po != null && po.getPackageName().equals(getSystemSupervisionPackage())) {
            setSupervisionEnabledForUserInternal(userId, true, getSystemSupervisionPackage());
        } else if (po != null && po.equals(getSupervisionProfileOwnerComponent())) {
            // TODO(b/392071637): Consider not enabling supervision in case profile owner is given
            // to the legacy supervision profile owner component.
            setSupervisionEnabledForUserInternal(userId, true, po.getPackageName());
        }
    }

    /**
     * Returns the {@link ComponentName} of the supervision profile owner component.
     *
     * <p>This component is used to give GMS Kids Module permission to supervise the device and may
     * still be active during the transition to the {@code SYSTEM_SUPERVISION} role.
     */
    private ComponentName getSupervisionProfileOwnerComponent() {
        return ComponentName.unflattenFromString(
                mInjector
                        .context
                        .getResources()
                        .getString(R.string.config_defaultSupervisionProfileOwnerComponent));
    }

    /** Returns the package assigned to the {@code SYSTEM_SUPERVISION} role. */
    private String getSystemSupervisionPackage() {
        return mInjector.context.getResources().getString(R.string.config_systemSupervision);
    }

    /** Enforces that the caller has the given permission. */
    private void enforcePermission(String permission) {
        checkCallAuthorization(hasCallingPermission(permission));
    }

    /** Enforces that the caller has at least one of the given permission. */
    private void enforceAnyPermission(String... permissions) {
        boolean authorized = false;
        for (String permission : permissions) {
            if (hasCallingPermission(permission)) {
                authorized = true;
                break;
            }
        }
        checkCallAuthorization(authorized);
    }

    /**
     * Enforces that the caller can set supervision enabled state.
     *
     * <p>This is restricted to the callers with the root, shell, or system uid or callers with the
     * BYPASS_ROLE_QUALIFICATION permission. This permission is only granted to the SYSTEM_SHELL
     * role holder.
     */
    private void enforceCallerCanSetSupervisionEnabled() {
        checkCallAuthorization(isCallerSystem() || hasCallingPermission(BYPASS_ROLE_QUALIFICATION));
    }

    private boolean hasCallingPermission(String permission) {
        return mInjector.context.checkCallingOrSelfPermission(permission) == PERMISSION_GRANTED;
    }

    private boolean isCallerSystem() {
        return UserHandle.isSameApp(mInjector.getCallingUid(), Process.SYSTEM_UID);
    }

    private void enforceCallerCanSetPolicy() {
        checkCallAuthorization(isCallerSystem() || hasCallingPermission(MANAGE_SUPERVISION));
    }

    private void enforceCallerCanGetPolicies() {
        checkCallAuthorization(isCallerSystem() || hasCallingPermission(MANAGE_SUPERVISION));
    }

    private void enforceCallerCanRegisterListener() {
        checkCallAuthorization(
                isCallerSystem()
                        || hasCallingPermission(QUERY_USERS)
                        || hasCallingPermission(MANAGE_USERS));
    }

    /**
     * Updates the cache of supervision role holders for a given user and returns the ones that were
     * removed.
     *
     * @param userId The ID of the user for whom to update the role holders.
     * @return A list of the supervision role holders that were removed.
     */
    private List<String> updateSupervisionRoleHolders(@UserIdInt int userId) {
        List<String> allSupervisionRoleHolders =
                new ArrayList<String>(
                        mRoleManager.getRoleHoldersAsUser(
                                ROLE_SYSTEM_SUPERVISION, UserHandle.of(userId)));

        List<String> supervisionRoleHolders =
                new ArrayList<String>(
                        mRoleManager.getRoleHoldersAsUser(ROLE_SUPERVISION, UserHandle.of(userId)));
        allSupervisionRoleHolders.addAll(supervisionRoleHolders);

        synchronized (getLockObject()) {
            SupervisionUserData data = getUserDataLocked(userId);
            List<String> removedRoleHolders = new ArrayList<>(data.supervisionRoleHolders);
            removedRoleHolders.removeAll(allSupervisionRoleHolders);
            data.supervisionRoleHolders.clear();
            data.supervisionRoleHolders.addAll(allSupervisionRoleHolders);
            data.escrowTokenRequired = !supervisionRoleHolders.isEmpty();
            mSupervisionSettings.saveUserData();
            return removedRoleHolders;
        }
    }

    private void checkAndApplyAppUsageForUser(@UserIdInt int userId) {
        List<Policy> policiesToApply = new ArrayList<>();
        synchronized (getLockObject()) {
            SupervisionUserData data = getUserDataLocked(userId);
            if (data.supervisionEnabled) {
                for (Policy policy : data.policies.getPolicies()) {
                    if (policy instanceof PackageUsagePolicy
                            && ((PackageUsagePolicy) policy).getType()
                                    == PackageUsagePolicy.TYPE_TIME_LIMIT) {
                        policiesToApply.add(policy);
                    }
                }
            }
        }

        for (Policy policy : policiesToApply) {
            applyPolicy(userId, policy);
        }
    }

    /** Provides local services in a lazy manner. */
    static class Injector {
        public final Context context;
        private final Handler mServiceThreadHandler;

        Injector(Context context) {
            this.context = context;
            ServiceThread mServiceThread =
                    new ServiceThread(SupervisionLog.TAG, Process.THREAD_PRIORITY_BACKGROUND, true);
            mServiceThread.start();
            mServiceThreadHandler = new Handler(mServiceThread.getLooper());
        }

        @VisibleForTesting
        Injector(Context context, Handler serviceThreadHandler) {
            this.context = context;
            mServiceThreadHandler = serviceThreadHandler;
        }

        @Nullable
        AppBindingService getAppBindingService() {
            return LocalServices.getService(AppBindingService.class);
        }

        @Nullable
        DevicePolicyManagerInternal getDpmInternal() {
            return LocalServices.getService(DevicePolicyManagerInternal.class);
        }

        @Nullable
        UsageStatsManagerInternal getUsageStatsManagerInternal() {
            return LocalServices.getService(UsageStatsManagerInternal.class);
        }

        @Nullable
        KeyguardManager getKeyguardManager() {
            return context.getSystemService(KeyguardManager.class);
        }

        @Nullable
        PackageManager getPackageManager() {
            return context.getPackageManager();
        }

        @Nullable
        RoleManager getRoleManager() {
            return context.getSystemService(RoleManager.class);
        }

        @Nullable
        UserManagerInternal getUserManagerInternal() {
            return LocalServices.getService(UserManagerInternal.class);
        }

        @Nullable
        PackageManagerInternal getPackageManagerInternal() {
            return LocalServices.getService(PackageManagerInternal.class);
        }

        @Nullable
        NotificationManager getNotificationManager() {
            return context.getSystemService(NotificationManager.class);
        }

        @Nullable
        StatsManager getStatsManager() {
            return context.getSystemService(StatsManager.class);
        }

        @Nullable
        DevicePolicyManager getDevicePolicyManager() {
            return context.getSystemService(DevicePolicyManager.class);
        }

        /** Returns the handler for the background service thread. */
        @NonNull
        Handler getServiceThreadHandler() {
            return mServiceThreadHandler;
        }

        // TODO: b/458276188 - potentially get rid of this if we can use a robolectric shadow to
        //  set the calling uid instead.
        /** Provides a way to override the calling uid for testing purposes. */
        int getCallingUid() {
            return Binder.getCallingUid();
        }
    }

    /**
     * Monitors package changes for the device.
     *
     * <p>Should only be registered after all required services are available.
     */
    final class SupervisionPackageMonitor extends PackageMonitor {
        @Override
        public void onPackageAppeared(String packageName, int reason) {
            final int userId = getChangingUserId();
            Policy policy = handlePackageHiddenStateChange(packageName, userId);
            if (Flags.enableSupervisionPackageUsageApis()) {
                if (policy != null) {
                    applyPolicy(userId, policy);
                }
            }
        }

        @Override
        public void onPackageDisappeared(String packageName, int reason) {
            handlePackageHiddenStateChange(packageName, getChangingUserId());
        }

        private Policy handlePackageHiddenStateChange(String packageName, int userId) {
            Policy policy = null;
            final boolean isHidden =
                    mPackageManager.getApplicationHiddenSettingAsUser(
                            packageName, UserHandle.of(userId));

            boolean shouldPostNotification = false;
            synchronized (getLockObject()) {
                final SupervisionUserData data = getUserDataLocked(userId);
                if (Flags.enableSupervisionPackageUsageApis() && !data.supervisionEnabled) {
                    return null;
                }

                final PolicyKey policyKey =
                        PolicyKey.builder()
                                .setType(Policy.PACKAGE_POLICY_IDENTIFIER)
                                .setPackageName(packageName)
                                .build();
                final PolicyData policyData = data.policies.get(policyKey);

                if (policyData == null) {
                    return null;
                }

                if (policyData.policy instanceof PackageUsagePolicy pp) {
                    boolean shouldBeHidden = pp.getType() == PackageUsagePolicy.TYPE_BLOCKED;
                    if (policyData.hasPendingNotification && shouldBeHidden == isHidden) {
                        shouldPostNotification = true;
                        policyData.hasPendingNotification = false;
                    }
                }
                policy = policyData.policy;
            }

            // Post the notification if needed, after releasing the lock.
            if (shouldPostNotification && mNotificationHelper != null) {
                mNotificationHelper.postApplicationHiddenNotification(
                        userId, packageName, isHidden);
            }

            return policy;
        }
    }

    /** Publishes local and binder services and allows the service to act during initialization. */
    public static class Lifecycle extends SystemService {
        private final SupervisionService mSupervisionService;

        public Lifecycle(@NonNull Context context) {
            super(context);
            mSupervisionService = new SupervisionService(context);
        }

        @VisibleForTesting
        Lifecycle(Context context, SupervisionService supervisionService) {
            super(context);
            mSupervisionService = supervisionService;
        }

        @Override
        public void onStart() {
            publishLocalService(SupervisionManagerInternal.class, mSupervisionService.mInternal);
            publishBinderService(Context.SUPERVISION_SERVICE, mSupervisionService);
        }

        @Override
        public void onBootPhase(int phase) {
            switch (phase) {
                case SystemService.PHASE_SYSTEM_SERVICES_READY ->
                        mSupervisionService.onSystemServicesReady();
                case SystemService.PHASE_BOOT_COMPLETED -> mSupervisionService.onBootCompleted();
            }
        }

        @Override
        public void onUserStarting(@NonNull TargetUser user) {
            mSupervisionService.onUserStarting(user);
        }

        @Override
        public void onUserUnlocked(@NonNull TargetUser user) {
            mSupervisionService.onUserUnlocked(user);
        }
    }

    /** Implementation of the local service, API used by other services. */
    private final class SupervisionManagerInternalImpl extends SupervisionManagerInternal {
        @Override
        public boolean isActiveSupervisionApp(int uid) {
            if (!areAllRequiredServicesAvailable()) {
                return false;
            }
            String[] packages = mPackageManager.getPackagesForUid(uid);
            if (packages == null) {
                return false;
            }
            int userId = UserHandle.getUserId(uid);
            if (Flags.useRoleHoldersForIsActiveSupervisionApp()) {
                synchronized (getLockObject()) {
                    SupervisionUserData data = getUserDataLocked(userId);
                    for (var packageName : packages) {
                        if (data.supervisionEnabled
                                && data.supervisionRoleHolders.contains(packageName)) {
                            return true;
                        }
                    }
                }
                return false;
            }

            String supervisionAppPackage = getActiveSupervisionAppPackage(userId);
            if (supervisionAppPackage == null) {
                return false;
            }
            for (var packageName : packages) {
                if (supervisionAppPackage.equals(packageName)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public boolean isSupervisionEnabledForUser(@UserIdInt int userId) {
            return SupervisionService.this.isSupervisionEnabledForUser(userId);
        }

        @Override
        public void setSupervisionEnabledForUser(@UserIdInt int userId, boolean enabled) {
            SupervisionService.this.setSupervisionEnabledForUser(userId, enabled);
        }

        @Override
        public boolean isSupervisionLockscreenEnabledForUser(@UserIdInt int userId) {
            synchronized (getLockObject()) {
                return getUserDataLocked(userId).supervisionLockScreenEnabled;
            }
        }

        @Override
        public void setSupervisionLockscreenEnabledForUser(
                @UserIdInt int userId, boolean enabled, @Nullable PersistableBundle options) {
            synchronized (getLockObject()) {
                SupervisionUserData data = getUserDataLocked(userId);
                data.supervisionLockScreenEnabled = enabled;
                data.supervisionLockScreenOptions = options;
                mSupervisionSettings.saveUserData();
            }
        }

        @Override
        public boolean isEscrowTokenRequired(@UserIdInt int userId) {
            synchronized (getLockObject()) {
                return getUserDataLocked(userId).escrowTokenRequired;
            }
        }
    }

    private void handleAppUsageLimitReached(@UserIdInt int userId, @NonNull String packageName) {
        PolicyKey policyKey =
                PolicyKey.builder()
                        .setType(Policy.PACKAGE_POLICY_IDENTIFIER)
                        .setPackageName(packageName)
                        .build();
        Policy policy;
        synchronized (getLockObject()) {
            SupervisionUserData data = getUserDataLocked(userId);
            if (!data.supervisionEnabled) {
                return;
            }
            policy = data.policies.getPolicy(policyKey);
        }

        if (policy != null) {
            applyPolicy(userId, policy);
        } // else no policy, nothing to apply
    }

    @GuardedBy("getLockObject()")
    private void registerScreenOffReceiver() {
        if (!mScreenOffReceiverRegistered) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            // Register on the service thread handler to avoid blocking the main thread
            mInjector.context.registerReceiver(
                    mScreenOffReceiver, filter, null, mServiceThreadHandler);
            mScreenOffReceiverRegistered = true;
        }
    }

    @GuardedBy("getLockObject()")
    private void unregisterScreenOffReceiver() {
        if (mScreenOffReceiverRegistered) {
            mInjector.context.unregisterReceiver(mScreenOffReceiver);
            mScreenOffReceiverRegistered = false;
        }
    }

    private final class SupervisionAppUsageLimitListener
            implements UsageStatsManagerInternal.AppUsageLimitListener {
        @Override
        public void onUsageThresholdReached(
                int userId,
                @NonNull String packageName,
                long usageConsumedMillis,
                long usageRemainingMillis) {

            executeOnServiceThread(
                    () -> {
                        synchronized (getLockObject()) {
                            if (!getUserDataLocked(userId).supervisionEnabled) {
                                return;
                            }
                        }

                        if (usageRemainingMillis <= LIMIT_REACHED_MS) {
                            handleAppUsageLimitReached(userId, packageName);

                        } else if (usageRemainingMillis <= WARNING_THRESHOLD_MS) {
                            mNotificationHelper.postApplicationTimeLimitWarningNotification(
                                    userId, packageName, Duration.ofMillis(usageRemainingMillis));
                        } else if (DEBUG) {
                            Slogf.w(
                                    SupervisionLog.TAG,
                                    "Unexpected usage remaining millis: %d for package: %s",
                                    usageRemainingMillis,
                                    packageName);
                        }
                    });
        }

        @Override
        public void onDailyUsageReset() {
            executeOnServiceThread(
                    () -> {
                        List<Integer> userIds = new ArrayList<>();
                        synchronized (getLockObject()) {
                            mSupervisionSettings.forEachUserData(
                                    (userId, data) -> userIds.add(userId));
                        }

                        for (int userId : userIds) {
                            if (mUserManagerInternal.isUserRunning(userId)) {
                                checkAndApplyAppUsageForUser(userId);
                            }
                        }
                    });
        }
    }

    /**
     * Monitors role holder changes for the device.
     *
     * <p>Should only be registered after all required services are available.
     */
    private final class RoleObserver implements OnRoleHoldersChangedListener {
        private void register() {
            mRoleManager.addOnRoleHoldersChangedListenerAsUser(
                    SupervisionService.this::executeOnServiceThread, this, UserHandle.ALL);
        }

        @Override
        public void onRoleHoldersChanged(@NonNull String roleName, @NonNull UserHandle user) {
            if (ROLE_SUPERVISION.equals(roleName) || ROLE_SYSTEM_SUPERVISION.equals(roleName)) {
                executeOnServiceThread(
                        () -> {
                            maybeApplyUserRestrictionsFor(user);
                            List<String> removedRoleHolders =
                                    updateSupervisionRoleHolders(user.getIdentifier());
                            clearSuspendedPackagesFor(user.getIdentifier(), removedRoleHolders);
                        });
            }
        }
    }

    /**
     * Deletes user data when the user gets removed.
     *
     * <p>Should only be registered after all required services are available.
     */
    private final class UserLifecycleListener implements UserManagerInternal.UserLifecycleListener {
        private void register() {
            mUserManagerInternal.addUserLifecycleListener(this);
        }

        @Override
        public void onUserRemoved(UserInfo user) {
            synchronized (getLockObject()) {
                mSupervisionSettings.removeUserData(user.id);
            }
        }
    }

    private final class ProfileOwnerBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            syncStateWithDevicePolicyManager(getSendingUserId());
        }
    }

    private final class ScreenOffBroadcastReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) {
                synchronized (getLockObject()) {
                    if (mActiveSupervisionSessions.isEmpty()) {
                        return;
                    }
                    List<SessionKey> keysToEnd =
                            new ArrayList<>(mActiveSupervisionSessions.keySet());
                    for (SessionKey key : keysToEnd) {
                        SupervisionSession session = mActiveSupervisionSessions.remove(key);
                        if (session != null) {
                            mServiceThreadHandler.removeCallbacks(session.mTimeoutRunnable);
                            session.unlink();
                            reapplyRestrictionIfRequired(key.userId, key.key);
                        }
                    }
                    unregisterScreenOffReceiver();
                }
            }
        }
    }
    ;

    private final class SupervisionListenerRecord implements DeathRecipient {
        public final ISupervisionListener listener;
        public final int userId;

        SupervisionListenerRecord(@NonNull ISupervisionListener listener, @UserIdInt int userId)
                throws RemoteException {
            this.listener = listener;
            this.userId = userId;
            listener.asBinder().linkToDeath(this, 0);
        }

        public void unlinkToDeath() {
            listener.asBinder().unlinkToDeath(this, 0);
        }

        @Override
        public void binderDied() {
            removeSupervisionListener(listener);
        }
    }

    private record SessionKey(int userId, String key) {}

    /** Wraps a supervision session and listens for client process death. */
    private final class SupervisionSession implements IBinder.DeathRecipient {
        final SessionKey mKey;
        final IBinder mToken;
        final Runnable mTimeoutRunnable;

        SupervisionSession(SessionKey key, IBinder token, Runnable timeoutRunnable) {
            this.mKey = key;
            this.mToken = token;
            this.mTimeoutRunnable = timeoutRunnable;
            try {
                token.linkToDeath(this, 0);
            } catch (RemoteException e) {
                binderDied();
            }
        }

        void unlink() {
            try {
                mToken.unlinkToDeath(this, 0);
            } catch (NoSuchElementException e) {
                // Ignore if already unlinked
            }
        }

        @Override
        public void binderDied() {
            synchronized (getLockObject()) {
                Slogf.w(
                        SupervisionLog.TAG,
                        "Client process died for supervision session: %s",
                        mKey.key);
                if (mActiveSupervisionSessions.remove(mKey) != null) {
                    mServiceThreadHandler.removeCallbacks(mTimeoutRunnable);
                    reapplyRestrictionIfRequired(mKey.userId, mKey.key);
                }
                if (mActiveSupervisionSessions.isEmpty()) {
                    unregisterScreenOffReceiver();
                }
            }
        }
    }

    private record SupervisionAppEvent(
            @NonNull RemoteExceptionIgnoringConsumer<ISupervisionListener> event,
            @Nullable RemoteExceptionIgnoringConsumer<String> onEventComplete) {}
}
