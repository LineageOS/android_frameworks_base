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
package com.android.server.modes;

import static android.Manifest.permission.STATUS_BAR_SERVICE;
import static android.app.Flags.refactorModesCode;
import static android.app.NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED;
import static android.app.NotificationManager.ACTION_CONSOLIDATED_NOTIFICATION_POLICY_CHANGED;
import static android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED;
import static android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED_INTERNAL;
import static android.app.NotificationManager.ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED;
import static android.app.NotificationManager.ACTION_NOTIFICATION_POLICY_CHANGED;
import static android.app.NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_ID;
import static android.app.NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_STATUS;
import static android.app.NotificationManager.EXTRA_NOTIFICATION_POLICY;
import static android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY;
import static android.app.NotificationManager.Policy.ALLOWED_INTERRUPTION_TYPE_UNSET;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECTS_UNSET;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_OFF;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_STATUS_BAR;
import static android.app.NotificationManager.zenModeFromInterruptionFilter;
import static android.app.modes.ContextualMode.STATE_ACTIVE;
import static android.app.modes.ContextualMode.STATE_INACTIVE;
import static android.app.modes.ContextualMode.STATE_UNKNOWN;
import static android.app.modes.ContextualMode.TYPE_MANUAL_DO_NOT_DISTURB;
import static android.app.modes.ContextualMode.modeStateToString;
import static android.app.modes.ContextualMode.modeTypeToString;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.RemoteCallbackList.FROZEN_CALLEE_POLICY_ENQUEUE_ALL;
import static android.os.RemoteCallbackList.FROZEN_CALLEE_POLICY_ENQUEUE_MOST_RECENT;
import static android.os.UserHandle.USER_NULL;
import static android.service.notification.Flags.enableDndSync;
import static android.service.notification.Flags.listenerHintExemptPackages;
import static android.service.notification.Flags.splitSoundVibrationForNotificationBreakthrough;
import static android.service.notification.ZenModeConfig.MANUAL_RULE_ID;
import static android.service.notification.ZenModeConfig.ORIGIN_SYSTEM;

import static com.android.server.pm.UserManagerInternal.USER_FILTER_WITH_ALL_COMPLETE_USERS;

import android.Manifest;
import android.Manifest.permission;
import android.annotation.EnforcePermission;
import android.annotation.NonNull;
import android.annotation.Nullable;
import android.annotation.PermissionManuallyEnforced;
import android.annotation.RequiresNoPermission;
import android.annotation.SuppressLint;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.AppGlobals;
import android.app.AutomaticZenRule;
import android.app.NotificationManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.backup.BackupRestoreEventLogger;
import android.app.compat.CompatChanges;
import android.app.modes.ContextualMode;
import android.app.modes.ContextualModeManager;
import android.app.modes.ContextualModesMutation;
import android.app.modes.IContextualModeListener;
import android.app.modes.IContextualModeManager;
import android.app.modes.IContextualModeSyncListener;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.ICompanionDeviceManager;
import android.compat.annotation.ChangeId;
import android.compat.annotation.EnabledSince;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ParceledListSlice;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IInterface;
import android.os.Looper;
import android.os.PermissionEnforcer;
import android.os.Process;
import android.os.RemoteCallbackList;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.provider.Settings;
import android.provider.Settings.Secure;
import android.service.notification.Condition;
import android.service.notification.DeviceEffectsApplier;
import android.service.notification.IConditionProvider;
import android.service.notification.INotificationListener;
import android.service.notification.NotificationListenerService;
import android.service.notification.ZenDeviceEffects;
import android.service.notification.ZenModeConfig;
import android.service.notification.ZenPolicy;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.util.IndentingPrintWriter;
import android.util.Slog;
import android.util.StatsEvent;
import android.util.proto.ProtoOutputStream;

import com.android.internal.annotations.GuardedBy;
import com.android.internal.annotations.VisibleForTesting;
import com.android.internal.util.DumpUtils;
import com.android.internal.util.FunctionalUtils.ThrowingConsumer;
import com.android.internal.util.function.TriPredicate;
import com.android.modules.utils.TypedXmlPullParser;
import com.android.modules.utils.TypedXmlSerializer;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.notification.Flags;
import com.android.server.notification.ManagedServices;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.notification.NotificationManagerService;
import com.android.server.notification.NotificationRecord;
import com.android.server.pm.UserManagerInternal;

import org.xmlpull.v1.XmlPullParserException;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A system service managing contextual modes. E.g. Do not disturb. See {@link
 * ContextualModeManager}.
 */
public final class ContextualModeManagerService extends SystemService {
    private static final String TAG = "CtxModeManager";
    private static final boolean DEBUG = !Build.IS_USER;

    private static final String ROOT_PKG = "root";
    public static final Duration ZEN_BROADCAST_DELAY = Duration.ofMillis(250);
    // When #matchesCallFilter is called from the ringer, wait at most
    // 3s to resolve the contacts. This timeout is required since
    // ContactsProvider might take a long time to start up.
    //
    // Return STARRED_CONTACT when the timeout is hit in order to avoid
    // missed calls in ZEN mode "Important".
    public static final int MATCHES_CALL_FILTER_CONTACTS_TIMEOUT_MS = 3000;
    public static final float MATCHES_CALL_FILTER_TIMEOUT_AFFINITY =
            NotificationRecord.CONTACT_LEVEL_STARRED_CONTACT;

    private final Object mLock = new Object();
    private final Executor mMainExecutor;
    private final AtomicBoolean mCacheRefreshPending = new AtomicBoolean();
    private final BinderService mBinderService;
    private final Resources mResources;
    private final ContentResolver mResolver;
    private final PermissionEnforcer mPermissionEnforcer;

    /**
     * App calls to {@link NotificationManager#setInterruptionFilter} and
     * {@link NotificationManager#setNotificationPolicy} manage DND through the
     * creation and activation of an implicit {@link AutomaticZenRule}.
     */
    @ChangeId
    @EnabledSince(targetSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    public static final long MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES = 308670109L;

    @GuardedBy("mLock")
    private final Map<UserHandle, RemoteCallbackList<IContextualModeListener>> mModeListeners =
            new HashMap<>();

    @GuardedBy("mLock")
    private final Map<UserHandle, RemoteCallbackList<IContextualModeSyncListener>>
            mModeSyncListeners = new HashMap<>();

    @GuardedBy("mLock")
    private final Map<UserHandle, ContentObserver> mObservers = new HashMap<>();

    @GuardedBy("mLock")
    private final Map<UserHandle, Set<ContextualMode>> mCurrentModeStates = new HashMap<>();
    private final Looper mMainLooper;

    private boolean mModeSyncSupported;
    @Nullable private volatile NotificationManagerInternal mNotificationManagerInternal;
    private UserManagerInternal mUserManagerInternal;
    private ActivityManagerInternal mActivityManagerInternal;
    private PackageManagerInternal mPackageManagerInternal;
    private PackageManager mPackageManager;
    private DevicePolicyManagerInternal mDevicePolicyManagerInternal;

    private ContextualModeManagerInternal mInternalService;
    @VisibleForTesting
    Handler mBroadcastsHandler;
    private ZenModeHelper mZenModeHelper;
    private ConditionProviders mConditionProviders;
    private int mInterruptionFilter = NotificationListenerService.INTERRUPTION_FILTER_UNKNOWN;
    @VisibleForTesting
    ICompanionDeviceManager mCompanionManager;
    private final ManagedServices.UserProfiles mUserProfiles = new ManagedServices.UserProfiles();
    private TriPredicate<String, Integer, String> mAllowedManagedServicePackages;

    private final BroadcastReceiver mPackageIntentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) {
                return;
            }

            boolean queryRemove = false;

            if (action.equals(Intent.ACTION_PACKAGE_ADDED)
                    || (queryRemove=action.equals(Intent.ACTION_PACKAGE_REMOVED))
                    || action.equals(Intent.ACTION_PACKAGE_RESTARTED)
                    || action.equals(Intent.ACTION_PACKAGE_CHANGED)
                    || action.equals(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE)
                    || action.equals(Intent.ACTION_PACKAGES_SUSPENDED)
                    || action.equals(Intent.ACTION_PACKAGES_UNSUSPENDED)
                    || action.equals(Intent.ACTION_DISTRACTING_PACKAGES_CHANGED)) {
                String pkgList[] = null;
                int uidList[] = null;
                boolean removingPackage = queryRemove &&
                        !intent.getBooleanExtra(Intent.EXTRA_REPLACING, false);
                if (action.equals(Intent.ACTION_EXTERNAL_APPLICATIONS_UNAVAILABLE)
                        || action.equals(Intent.ACTION_PACKAGES_SUSPENDED)
                        || action.equals(Intent.ACTION_PACKAGES_UNSUSPENDED)
                        || action.equals(Intent.ACTION_DISTRACTING_PACKAGES_CHANGED)) {
                    pkgList = intent.getStringArrayExtra(Intent.EXTRA_CHANGED_PACKAGE_LIST);
                    uidList = intent.getIntArrayExtra(Intent.EXTRA_CHANGED_UID_LIST);
                } else {
                    Uri uri = intent.getData();
                    if (uri == null) {
                        return;
                    }
                    String pkgName = uri.getSchemeSpecificPart();
                    if (pkgName == null) {
                        return;
                    }
                    pkgList = new String[]{pkgName};
                    uidList = new int[] {intent.getIntExtra(Intent.EXTRA_UID, -1)};
                }
                if (queryRemove && !removingPackage) {
                    // For PACKAGE_REMOVED with EXTRA_REPLACING, this will be immediately
                    // followed by a PACKAGE_ADDED, so this one is safe to ignore.
                    return;
                }

                final String[] finalPkgList = pkgList;
                final int[] finalUidList = uidList;
                mMainExecutor.execute(
                        () -> handleOnPackageChanged(removingPackage, finalPkgList, finalUidList));
            }
        }
    };

    protected final BroadcastReceiver mLocaleChangeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_LOCALE_CHANGED.equals(intent.getAction())) {
                mZenModeHelper.updateZenRulesOnLocaleChange();
            }
        }
    };

    @VisibleForTesting
    final BroadcastReceiver mUserIntentReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();

            if (action.equals(Intent.ACTION_USER_STOPPED)) {
                int userHandle = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, -1);
                if (userHandle >= 0) {
                    mConditionProviders.onUserStopped(userHandle);
                }
            } else if (action.equals(Intent.ACTION_USER_ADDED)) {
                final int userId = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, USER_NULL);
                if (userId != USER_NULL) {
                    mUserProfiles.updateCache(context);
                }
            } else if (action.equals(Intent.ACTION_USER_REMOVED)) {
                final int userId = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, USER_NULL);
                mUserProfiles.updateCache(context);
                mZenModeHelper.onUserRemoved(userId);
                mConditionProviders.onUserRemoved(userId);
                triggerSettingsWrite();
            } else if (action.equals(Intent.ACTION_USER_UNLOCKED)) {
                final int userId = intent.getIntExtra(Intent.EXTRA_USER_HANDLE, USER_NULL);
                mUserProfiles.updateCache(context);
                if (!mUserProfiles.isProfileUser(userId, context)) {
                    mConditionProviders.onUserUnlocked(userId);
                }
            }
        }
    };

    private final BroadcastReceiver mRestoreReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SETTING_RESTORED.equals(intent.getAction())) {
                try {
                    String element = intent.getStringExtra(Intent.EXTRA_SETTING_NAME);
                    String newValue = intent.getStringExtra(Intent.EXTRA_SETTING_NEW_VALUE);
                    int restoredFromSdkInt = intent.getIntExtra(
                            Intent.EXTRA_SETTING_RESTORED_FROM_SDK_INT, 0);
                    mConditionProviders.onSettingRestored(
                            element, newValue, restoredFromSdkInt, getSendingUserId());
                } catch (Exception e) {
                    Slog.wtf(TAG, "Cannot restore Condition Providers from settings", e);
                }
            }
        }
    };

    public ContextualModeManagerService(@NonNull Context context) {
        this(
                context,
                PermissionEnforcer.fromContext(context),
                context.getResources(),
                context.getContentResolver(),
                context.getMainExecutor(),
                Looper.myLooper());
    }

    @VisibleForTesting
    ContextualModeManagerService(
            @NonNull Context context,
            PermissionEnforcer permissionEnforcer,
            Resources resources,
            ContentResolver resolver,
            Executor mainExecutor,
            Looper looper) {
        super(context);
        mPermissionEnforcer = permissionEnforcer;
        mBinderService = new BinderService(permissionEnforcer);
        mResources = resources;
        mResolver = resolver;
        mMainExecutor = mainExecutor;
        mMainLooper = looper;
    }

    @Override
    public void onStart() {
        mModeSyncSupported = enableDndSync() &&
                (mResources.getBoolean(com.android.internal.R.bool.config_supportContextualModeSync)
                        && (com.android.crossdevicesync.flags.Flags.startSyncServiceOnBoot()
                        || android.companion.Flags.startCdmSyncService()));
        mUserManagerInternal = LocalServices.getService(UserManagerInternal.class);
        mActivityManagerInternal = LocalServices.getService(ActivityManagerInternal.class);
        mPackageManagerInternal = LocalServices.getService(PackageManagerInternal.class);
        mPackageManager = getContext().getPackageManager();
        mDevicePolicyManagerInternal = LocalServices.getService(DevicePolicyManagerInternal.class);

        if (refactorModesCode()) {
            HandlerThread broadcastsThread = new HandlerThread(" Broadcasts");
            broadcastsThread.start();
            mBroadcastsHandler = new Handler(broadcastsThread.getLooper());

            mUserProfiles.updateCache(getContext());
            mConditionProviders = new ConditionProviders(
                    getContext(), mUserProfiles, AppGlobals.getPackageManager());
            mZenModeHelper = new ZenModeHelper(getContext(), mMainLooper, Clock.systemUTC(),
                    mConditionProviders);
            mZenModeHelper.addCallback(new ZenModeHelper.Callback() {
                @Override
                public void onConfigApplied() {
                    triggerSettingsWrite();
                    getContext().sendBroadcastAsUser(
                            new Intent(
                                    NotificationManager.ACTION_ZEN_CONFIGURATION_CHANGED_INTERNAL)
                                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT),
                            UserHandle.ALL, android.Manifest.permission.MANAGE_NOTIFICATIONS);
                }

                @Override
                public void onConfigChanged(UserHandle user) {
                    if (DEBUG) {
                        Slog.d(TAG, "onConfigChanged: user=" + user);
                    }
                    refreshModesCache(user, /* async= */ true);
                    triggerSettingsWrite();
                }

                @Override
                public void onZenModeChanged() {
                    Binder.withCleanCallingIdentity(() -> {
                        sendRegisteredOnlyBroadcast(ACTION_INTERRUPTION_FILTER_CHANGED);
                        getContext().sendBroadcastAsUser(
                                new Intent(ACTION_INTERRUPTION_FILTER_CHANGED_INTERNAL)
                                        .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT),
                                UserHandle.ALL, android.Manifest.permission.MANAGE_NOTIFICATIONS);

                        int interruptionFilter =
                                mZenModeHelper.getZenModeListenerInterruptionFilter();
                        if (interruptionFilter == mInterruptionFilter) return;
                        mInterruptionFilter = interruptionFilter;
                        getNotificationManagerInternal();
                        if (mNotificationManagerInternal != null) {
                            mNotificationManagerInternal.onInterruptionFilterChanged(
                                    interruptionFilter);
                            mNotificationManagerInternal.triggerRankingSort();
                        }
                    });
                }

                @Override
                public void onPolicyChanged(NotificationManager.Policy newPolicy) {
                    Binder.withCleanCallingIdentity(() -> {
                        Intent intent = new Intent(ACTION_NOTIFICATION_POLICY_CHANGED);
                        intent.putExtra(EXTRA_NOTIFICATION_POLICY, newPolicy);
                        sendRegisteredOnlyBroadcast(intent);
                        getNotificationManagerInternal();
                        if (mNotificationManagerInternal != null) {
                            mNotificationManagerInternal.triggerRankingSort();
                        }
                    });
                }

                @Override
                public void onConsolidatedPolicyChanged(NotificationManager.Policy
                        newConsolidatedPolicy) {
                    Binder.withCleanCallingIdentity(() -> {
                        Intent intent = new Intent(ACTION_CONSOLIDATED_NOTIFICATION_POLICY_CHANGED);
                        intent.putExtra(EXTRA_NOTIFICATION_POLICY, newConsolidatedPolicy);
                        sendRegisteredOnlyBroadcast(intent);

                        getNotificationManagerInternal();
                        if (mNotificationManagerInternal != null) {
                            mNotificationManagerInternal.triggerRankingSort();
                        }
                    });
                }

                @Override
                public void onAutomaticRuleStatusChanged(
                        int userId, String pkg, String id, int status) {
                    Binder.withCleanCallingIdentity(() -> {
                        Intent intent = new Intent(ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED);
                        intent.setPackage(pkg);
                        intent.putExtra(EXTRA_AUTOMATIC_ZEN_RULE_ID, id);
                        intent.putExtra(EXTRA_AUTOMATIC_ZEN_RULE_STATUS, status);
                        intent.addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT);
                        getContext().sendBroadcastAsUser(intent, UserHandle.of(userId));
                    });
                }
            });
            mZenModeHelper.initZenMode();
            mInterruptionFilter = mZenModeHelper.getZenModeListenerInterruptionFilter();
            if (listenerHintExemptPackages()) {
                mZenModeHelper.setExemptPackages(
                        getContext().getResources().getStringArray(
                                com.android.internal.R.array.config_priorityOnlyDndExemptPackages),
                        getContext().getResources().getStringArray(
                                com.android.internal.R.array.config_listenerHintsExemptPackages));
            } else {
                mZenModeHelper.setPriorityOnlyDndExemptPackages(
                        getContext().getResources().getStringArray(
                                com.android.internal.R.array.config_priorityOnlyDndExemptPackages));
            }

            mInternalService = new ContextualModeManagerInternalImpl();

            IntentFilter settingsRestoredFilter = new IntentFilter(Intent.ACTION_SETTING_RESTORED);
            getContext().registerReceiver(mRestoreReceiver, settingsRestoredFilter);

            IntentFilter localeChangedFilter = new IntentFilter(Intent.ACTION_LOCALE_CHANGED);
            getContext().registerReceiver(mLocaleChangeReceiver, localeChangedFilter);

            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_USER_STOPPED);
            filter.addAction(Intent.ACTION_USER_ADDED);
            filter.addAction(Intent.ACTION_USER_REMOVED);
            filter.addAction(Intent.ACTION_USER_UNLOCKED);
            getContext().registerReceiverAsUser(
                    mUserIntentReceiver, UserHandle.ALL, filter, null, null);

            IntentFilter pkgFilter = new IntentFilter();
            pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
            pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
            pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
            pkgFilter.addAction(Intent.ACTION_PACKAGE_RESTARTED);
            pkgFilter.addDataScheme("package");
            getContext().registerReceiverAsUser(mPackageIntentReceiver, UserHandle.ALL, pkgFilter,
                    null, null);

            IntentFilter suspendedPkgFilter = new IntentFilter();
            suspendedPkgFilter.addAction(Intent.ACTION_PACKAGES_SUSPENDED);
            suspendedPkgFilter.addAction(Intent.ACTION_PACKAGES_UNSUSPENDED);
            suspendedPkgFilter.addAction(Intent.ACTION_DISTRACTING_PACKAGES_CHANGED);
            getContext().registerReceiverAsUser(mPackageIntentReceiver, UserHandle.ALL,
                    suspendedPkgFilter, null, null);

            mAllowedManagedServicePackages = this::canUseManagedServices;
        }

        // We can't get notification manager here since it initializes after contextual mode
        // manager. It will be accessed lazily instead.
        try {
            publishBinderService(Context.CONTEXTUAL_MODE_SERVICE, mBinderService);
            if (refactorModesCode()) {
                publishLocalService(ContextualModeManagerInternal.class, mInternalService);
            }
        } catch (Exception e) {
            // This should only happen during unit test, so catch it here instead of letting it
            // crash.
            Slog.e(TAG, "Failed to publish binder service!", e);
        }
    }

    @Override
    public void onBootPhase(int phase) {
        if (!refactorModesCode()) {
            return;
        }
        if (phase == SystemService.PHASE_SYSTEM_SERVICES_READY) {
            // Warm up reference to avoid lazy-init deadlock on binder thread
            getNotificationManagerInternal();
            mZenModeHelper.onSystemReady();
            final List<UserInfo> activeUsers = mUserManagerInternal.getUsers(
                    USER_FILTER_WITH_ALL_COMPLETE_USERS);
            for (UserInfo userInfo : activeUsers) {
                refreshModesCache(UserHandle.of(userInfo.id), true);
            }
        } else if (phase == SystemService.PHASE_THIRD_PARTY_APPS_CAN_START) {
            mConditionProviders.onBootPhaseAppsCanStart();
            if (!mZenModeHelper.hasDeviceEffectsApplier()) {
                // Cannot be done earlier, as some services aren't ready until this point.
                mZenModeHelper.setDeviceEffectsApplier(
                        new DefaultDeviceEffectsApplier(getContext()));
            }
        }
    }

    @Override
    public void onUserSwitching(@Nullable TargetUser from, @NonNull TargetUser to) {
        if (!refactorModesCode()) {
            return;
        }
        final int userId = to.getUserIdentifier();
        mUserProfiles.updateCache(getContext());
        if (!mUserProfiles.isProfileUser(userId, getContext())) {
            mZenModeHelper.onUserSwitched(userId);
            mConditionProviders.onUserSwitched(userId);
        }
    }

    void handleOnPackageChanged(boolean removingPackage, String[] pkgList, int[] uidList) {
        if (!refactorModesCode()) {
            return;
        }
        if (removingPackage) {
            if (pkgList != null && (pkgList.length > 0)) {
                for (int i = 0; i < pkgList.length; i++) {
                    String pkgName = pkgList[i];
                    int uid = uidList[i];
                    try {
                        mZenModeHelper.removeAutomaticZenRules(
                                UserHandle.getUserHandleForUid(uid), pkgName, ORIGIN_SYSTEM,
                                "pkg removed", Binder.getCallingUid());
                        getBinderService().setNotificationPolicyAccessGranted(pkgName, false);
                    } catch (Exception e) {
                        Slog.e(TAG, "Failed to clean up rules for " + pkgName, e);
                    }
                }
            }
        }

        mConditionProviders.onPackagesChanged(removingPackage, pkgList, uidList);
    }

    @VisibleForTesting
    ContextualModeManagerInternal getInternalService() {
        return mInternalService;
    }

    @VisibleForTesting
    IContextualModeManager getBinderService() {
        return mBinderService;
    }

    private void triggerSettingsWrite() {
        getNotificationManagerInternal();
        if (mNotificationManagerInternal != null) {
            mNotificationManagerInternal.triggerSettingsWrite();
        }
    }

    private void sendRegisteredOnlyBroadcast(String action) {
        sendRegisteredOnlyBroadcast(new Intent(action));
    }

    /**
     * Schedules a broadcast to be sent to runtime receivers and DND-policy-access packages. The
     * broadcast will be sent after {@link #ZEN_BROADCAST_DELAY}, unless a new broadcast is
     * scheduled in the interim, in which case the previous one is dropped and the waiting period
     * is <em>restarted</em>.
     *
     * <p>Note that this uses <em>equality of the {@link Intent#getAction}</em> as the criteria for
     * deduplicating pending broadcasts, ignoring the extras and anything else. This is intentional
     * so that e.g. rapidly changing some value A -> B -> C will only produce a broadcast for C
     * (instead of every time because the extras are different).
     */
    private void sendZenBroadcastWithDelay(Intent intent) {
        String token = "zen_broadcast:" + intent.getAction();
        mBroadcastsHandler.removeCallbacksAndEqualMessages(token);
        mBroadcastsHandler.postDelayed(() -> sendRegisteredOnlyBroadcast(intent), token,
                ZEN_BROADCAST_DELAY.toMillis());
    }

    private void sendRegisteredOnlyBroadcast(Intent baseIntent) {
        int[] userIds = mUserManagerInternal.getProfileIds(
                mActivityManagerInternal.getCurrentUserId(), true);
        for (int userId : userIds) {
            Context userContext = getContext().createContextAsUser(UserHandle.of(userId), 0);
            String[] dndPackages = mConditionProviders.getAllowedPackages(userId)
                    .toArray(new String[0]);

            // We send the broadcast to all DND packages in the second step, so leave them out
            // of this first broadcast for *running* receivers. That ensures each package only
            // receives it once.
            Intent registeredOnlyIntent = new Intent(baseIntent)
                    .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY);
            userContext.sendBroadcastMultiplePermissions(registeredOnlyIntent,
                    /* receiverPermissions= */ new String[0],
                    /* excludedPermissions= */ new String[0],
                    /* excludedPackages= */ dndPackages);

            for (String pkg : dndPackages) {
                Intent pkgIntent = new Intent(baseIntent).setPackage(pkg)
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT);
                userContext.sendBroadcast(pkgIntent);
            }
        }
    }

    private void setNotificationPolicyAccessGrantedForUserInternal(String pkg,
            @UserIdInt int userId, boolean granted) {
        final long identity = Binder.clearCallingIdentity();
        try {
            if (mAllowedManagedServicePackages.test(
                    pkg, userId, mConditionProviders.getRequiredPermission())) {
                boolean changed = mConditionProviders.setPackageOrComponentEnabled(pkg, userId,
                        /* isPrimary= */ true, granted);
                if (!changed) {
                    return;
                }

                getContext().sendBroadcastAsUser(new Intent(
                                ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
                                .setPackage(pkg)
                                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT),
                        UserHandle.of(userId), null);
                triggerSettingsWrite();
            }
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
    }

    /**
     * Validate and potentially "fix" a rule supplied to
     * {@link NotificationManager#addAutomaticZenRule} or
     * {@link NotificationManager#updateAutomaticZenRule}.
     */
    @NonNull
    private AutomaticZenRule validateAutomaticZenRule(@Nullable String updateId,
            AutomaticZenRule rule) {
        Objects.requireNonNull(rule, "automaticZenRule is null");
        Objects.requireNonNull(rule.getName(), "Name is null");
        Objects.requireNonNull(rule.getConditionId(), "ConditionId is null");
        rule.validate();

        // Implicit rules have no ConditionProvider or Activity. We allow the user to customize
        // them (via Settings), but not the owner app. Should the app want to start using it as
        // a "normal" rule, it must provide a CP/ConfigActivity too.
        boolean isImplicitRuleUpdateFromSystem = updateId != null
                && ZenModeConfig.isImplicitRuleId(updateId)
                && isCallerSystemOrSystemUi();
        if (!isImplicitRuleUpdateFromSystem
                && rule.getOwner() == null
                && rule.getConfigurationActivity() == null) {
            throw new IllegalArgumentException(
                    "Rule must have a ConditionProviderService and/or configuration "
                            + "activity");
        }

        // If supplied, both CPS and ConfigurationActivity must be accessible to the calling
        // package. Clear them out if invalid -- but at least one must remain.
        if (Flags.strictZenRuleComponentValidation() && !isCallerSystemOrSystemUi()) {
            ComponentName ruleOwner = rule.getOwner();
            if (ruleOwner != null) {
                PackageItemInfo ownerInfo = mZenModeHelper.getServiceInfo(ruleOwner);
                if (ownerInfo == null) {
                    Slog.e(TAG, "AZR.owner " + ruleOwner
                            + " is not valid. This might throw in a future release.");
                    rule = new AutomaticZenRule.Builder(rule).setOwner(null).build();
                }
            }
            ComponentName ruleActivity = rule.getConfigurationActivity();
            if (ruleActivity != null) {
                PackageItemInfo activityInfo = mZenModeHelper.getActivityInfo(ruleActivity);
                if (activityInfo == null) {
                    Slog.e(TAG, "AZR.configurationActivity " + ruleActivity
                            + " is not valid. This might throw in a future release.");
                    rule = new AutomaticZenRule.Builder(rule)
                            .setConfigurationActivity(null)
                            .build();
                }
            }
            if (rule.getOwner() == null && rule.getConfigurationActivity() == null) {
                throw new IllegalArgumentException(
                        "Rule must have a valid (enabled) ConditionProviderService or "
                                + "configurationActivity");
            }
        }

        if (isCallerSystemOrSystemUi()) {
            return rule; // System callers can use any type.
        }
        int uid = Binder.getCallingUid();
        int userId = UserHandle.getUserId(uid);
        if (rule.getType() == AutomaticZenRule.TYPE_MANAGED) {
            boolean isActiveDeviceManagementApp = Binder.withCleanCallingIdentity(
                    () -> mDevicePolicyManagerInternal.isActiveDeviceManagementApp(uid));
            if (!isActiveDeviceManagementApp) {
                throw new IllegalArgumentException(
                        "Only Device Owners can use AutomaticZenRules with TYPE_MANAGED");
            }
        } else if (rule.getType() == AutomaticZenRule.TYPE_BEDTIME) {
            String wellbeingPackage = getContext().getResources().getString(
                    com.android.internal.R.string.config_systemWellbeing);
            boolean isCallerWellbeing = !TextUtils.isEmpty(wellbeingPackage)
                    && isCallerSameApp(wellbeingPackage, uid, userId);
            if (!isCallerWellbeing) {
                throw new IllegalArgumentException(
                        "Only the 'Wellbeing' package can use AutomaticZenRules with "
                                + "TYPE_BEDTIME");
            }
        }

        return rule;
    }

    private List<ContextualMode> getModes(UserHandle userHandle) {
        refreshModesCache(userHandle, /* async= */ false);
        synchronized (mCurrentModeStates) {
            if (mCurrentModeStates.containsKey(userHandle)) {
                return List.copyOf(mCurrentModeStates.get(userHandle));
            } else {
                return List.of();
            }
        }
    }

    /**
     * Refresh modes cache to match the NotificationManager's zen mode state. Also fires listeners
     * if changes are detected.
     */
    private void refreshModesCache(UserHandle userHandle, boolean async) {
        boolean refreshPending = mCacheRefreshPending.getAndSet(true);
        if (!async) {
            // Synchronously invalidate cache.
            doRefreshModesCache(userHandle);
            return;
        }
        // Post refreshing only if we haven't done it.
        if (!refreshPending) {
            mMainExecutor.execute(() -> doRefreshModesCache(userHandle));
        }
    }

    private void doRefreshModesCache(UserHandle userHandle) {
        if (!mCacheRefreshPending.getAndSet(false)) {
            // Prevent duplicate refreshing.
            return;
        }
        synchronized (mLock) {
            Set<ContextualMode> set = new HashSet<>();
            if (refactorModesCode()) {
                if (mZenModeHelper.hasZenModeConfig(userHandle)) {
                    set.add(getManualDnd(userHandle));
                    for (Entry<String, AutomaticZenRule> entry :
                            mZenModeHelper.getAutomaticZenRules(userHandle, Process.SYSTEM_UID)
                                    .entrySet()) {
                        String id = entry.getKey();
                        AutomaticZenRule rule = entry.getValue();
                        set.add(getAutomaticZenMode(userHandle, id, rule));
                    }
                }
            } else {
                NotificationManagerInternal nm = getNotificationManagerInternal();
                if (nm.hasZenModeConfig(userHandle)) {
                    set.add(getManualDnd(userHandle));
                    for (Entry<String, AutomaticZenRule> entry :
                            nm.getAutomaticZenRules(userHandle).entrySet()) {
                        String id = entry.getKey();
                        AutomaticZenRule rule = entry.getValue();
                        set.add(getAutomaticZenMode(userHandle, id, rule));
                    }
                }
            }

            // Apply change to cache and notify delta.
            List<ContextualMode> changedModes = new ArrayList<>();
            List<String> deletedModeIds = new ArrayList<>();
            Map<String, ContextualMode> prevModes;
            if (set.isEmpty()) {
                prevModes = toMap(mCurrentModeStates.remove(userHandle));
            } else {
                prevModes = toMap(mCurrentModeStates.put(userHandle, set));
            }
            for (ContextualMode mode : set) {
                ContextualMode prevMode = prevModes.get(mode.getId());
                if (!mode.equals(prevMode)) {
                    changedModes.add(mode);
                }
            }
            Map<String, ContextualMode> currentModes = toMap(set);
            for (String prevModeId : prevModes.keySet()) {
                if (!currentModes.containsKey(prevModeId)) {
                    deletedModeIds.add(prevModeId);
                }
            }
            RemoteCallbackList<IContextualModeListener> callbackList =
                    mModeListeners.get(userHandle);
            if (!changedModes.isEmpty()) {
                if (DEBUG) {
                    Slog.d(TAG, "Modes changed: user=" + userHandle + ", change=" + changedModes
                            + " notifying " + callbackList);
                }
                if (callbackList != null) {
                    notifyListenersLocked(callbackList, l -> l.onModesChanged(changedModes));
                }
            }
            if (!deletedModeIds.isEmpty()) {
                if (DEBUG) {
                    Slog.d(
                            TAG,
                            "Modes deleted: user=" + userHandle + ", deleted=" + deletedModeIds);
                }
                if (callbackList != null) {
                    for (String deletedId : deletedModeIds) {
                        notifyListenersLocked(callbackList, l -> l.onModeRemoved(deletedId));
                    }
                }
            }
        }
    }

    private static Map<String, ContextualMode> toMap(@Nullable Collection<ContextualMode> modes) {
        if (modes == null) {
            return Map.of();
        }
        Map<String, ContextualMode> map = new ArrayMap<>(modes.size());
        for (ContextualMode mode : modes) {
            map.put(mode.getId(), mode);
        }
        return map;
    }

    private ContextualMode getManualDnd(UserHandle userHandle) {
        boolean active = refactorModesCode()
                ? mZenModeHelper.getManualZenMode(userHandle) != Settings.Global.ZEN_MODE_OFF
                : getNotificationManagerInternal().isManualZenRuleActive(userHandle);
        return new ContextualMode.Builder(MANUAL_RULE_ID)
                .setType(TYPE_MANUAL_DO_NOT_DISTURB)
                .setState(active ? STATE_ACTIVE : STATE_INACTIVE)
                .build();
    }

    /**
     * Get automatic zen mode from notification manager and convert it into a {@link
     * ContextualMode}. Must pass a valid mode id and a valid {@link AutomaticZenRule}.
     */
    @SuppressLint("WrongConstant")
    private ContextualMode getAutomaticZenMode(
            UserHandle userHandle, String id, AutomaticZenRule rule) {
        boolean active = refactorModesCode()
                ? mZenModeHelper.getAutomaticZenRuleState(userHandle, id, Binder.getCallingUid())
                        == Condition.STATE_TRUE
                : getNotificationManagerInternal().isAutomaticZenRuleActive(userHandle, id);
        return new ContextualMode.Builder(id)
                .setType(rule.getType())
                .setState(active ? STATE_ACTIVE : STATE_INACTIVE)
                .build();
    }

    @SuppressLint("WrongConstant")
    private void mutateModes(UserHandle userHandle, ContextualModesMutation mutation) {
        if (mutation.getUpdatedModes().isEmpty()) {
            // No change.
            return;
        }
        NotificationManagerInternal nm = getNotificationManagerInternal();
        boolean hasZenModeConfig = refactorModesCode()
                ? mZenModeHelper.hasZenModeConfig(userHandle)
                : nm.hasZenModeConfig(userHandle);
        if (!hasZenModeConfig) {
            throw new IllegalArgumentException("User " + userHandle + " has no mode!");
        }

        // First pass: validate mutation.
        Map<String, AutomaticZenRule> automaticZenRules = null;
        Set<String> ids = new HashSet<>();
        for (ContextualMode change : mutation.getUpdatedModes()) {
            if (!ids.add(change.getId())) {
                throw new IllegalArgumentException(
                        "Illegal mutation: duplicate mode id " + change.getState());
            }
            if (change.getState() == STATE_UNKNOWN) {
                throw new IllegalArgumentException(
                        "Illegal mutation: unsupported new state "
                                + modeStateToString(change.getState()));
            }
            if (change.getType() == TYPE_MANUAL_DO_NOT_DISTURB) {
                continue;
            }
            if (automaticZenRules == null) {
                // Lazily fetch automatic zen rules.
                automaticZenRules = refactorModesCode()
                        ? mZenModeHelper.getAutomaticZenRules(userHandle, Binder.getCallingUid())
                : nm.getAutomaticZenRules(userHandle);
            }
            AutomaticZenRule rule = automaticZenRules.get(change.getId());
            if (rule == null) {
                throw new IllegalArgumentException(
                        "Illegal mutation: unknown mode id " + change.getId());
            }
            if (rule.getType() != change.getType()) {
                throw new IllegalArgumentException(
                        "Illegal mutation: expected type "
                                + modeTypeToString(rule.getType())
                                + ", but got "
                                + modeTypeToString(change.getType()));
            }
        }

        // Second pass: apply mutation. Acquire lock to ensure atomicity between batch update and
        // config change callback.
        synchronized (mLock) {
            for (ContextualMode change : mutation.getUpdatedModes()) {
                if (DEBUG) {
                    Slog.d(TAG, "Applying mode state change " + change + " for user " + userHandle);
                }
                boolean isActive = change.getState() == STATE_ACTIVE;
                if (refactorModesCode()) {
                    if (change.getType() == TYPE_MANUAL_DO_NOT_DISTURB) {
                        mZenModeHelper.setManualZenMode(
                                userHandle,
                                isActive
                                        ? Settings.Global.ZEN_MODE_IMPORTANT_INTERRUPTIONS
                                        : Settings.Global.ZEN_MODE_OFF,
                                /* conditionId= */ null,
                                ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI,
                                /* reason= */ "NotificationManagerInternal.setManualZenRuleActive",
                                /* caller= */ null,
                                Process.SYSTEM_UID);
                    } else {
                        AutomaticZenRule rule = mZenModeHelper.getAutomaticZenRule(
                                userHandle, change.getId(), Process.SYSTEM_UID);
                        if (rule == null) {
                            return;
                        }
                        // This should act as if user toggles the systemui button.
                        // TODO(b/461827745): allow callers to specify the origin, and possibly
                        //  support cross-device origins.
                        Condition condition =
                                new Condition(
                                        rule.getConditionId(),
                                        /* summary= */ "",
                                        isActive ? Condition.STATE_TRUE : Condition.STATE_FALSE,
                                        Condition.SOURCE_USER_ACTION);
                        mZenModeHelper.setAutomaticZenRuleState(userHandle, change.getId(),
                                condition,
                                ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI, Process.SYSTEM_UID);
                    }
                } else {
                    if (change.getType() == TYPE_MANUAL_DO_NOT_DISTURB) {
                        nm.setManualZenRuleActive(userHandle, isActive);
                    } else {
                        nm.setAutomaticZenRuleActive(userHandle, change.getId(), isActive);
                    }
                }
            }
        }
    }

    private NotificationManagerInternal getNotificationManagerInternal() {
        if (mNotificationManagerInternal != null) {
            return mNotificationManagerInternal;
        }
        synchronized (mLock) {
            if (mNotificationManagerInternal == null) {
                mNotificationManagerInternal =
                        LocalServices.getService(NotificationManagerInternal.class);
                if (!refactorModesCode()) {
                    mNotificationManagerInternal.addZenModeCallback(
                            new ZenModeHelper.Callback() {
                                @Override
                                public void onConfigChanged(UserHandle user) {
                                    if (DEBUG) {
                                        Slog.d(TAG, "onConfigChanged: user=" + user);
                                    }
                                    // Must invalidate cache async to prevent blocking notification
                                    // manager and avoid potential deadlock.
                                    refreshModesCache(user, /* async= */ true);
                                }
                            });
                }
            }
            return mNotificationManagerInternal;
        }
    }

    private boolean isModeSyncEnabled(UserHandle userHandle) {
        if (!mModeSyncSupported) {
            return false;
        }
        return Settings.Secure.getIntForUser(
                        mResolver,
                        Settings.Secure.CONTEXTUAL_MODE_SYNC_ENABLED,
                        1, // Default enabled
                        userHandle.getIdentifier())
                != 0;
    }

    /** Test-only helper for fake content observer callback. */
    @VisibleForTesting
    void notifyModeSyncEnabledChanged(UserHandle userHandle) {
        synchronized (mLock) {
            ContentObserver observer = mObservers.get(userHandle);
            if (observer == null) {
                return;
            }
            mMainExecutor.execute(() -> observer.onChange(/* selfChange= */ false));
        }
    }

    private void onModeListenerCallbackDied(UserHandle userHandle) {
        synchronized (mLock) {
            RemoteCallbackList<IContextualModeListener> callbackList =
                    mModeListeners.get(userHandle);
            if (callbackList.getRegisteredCallbackCount() == 0) {
                callbackList.kill();
                mModeListeners.remove(userHandle);
            }
        }
    }

    private void onModeSyncListenerCallbackDied(UserHandle userHandle) {
        synchronized (mLock) {
            RemoteCallbackList<IContextualModeSyncListener> callbackList =
                    mModeSyncListeners.get(userHandle);
            if (callbackList.getRegisteredCallbackCount() == 0) {
                callbackList.kill();
                mModeSyncListeners.remove(userHandle);
            }
        }
    }

    @VisibleForTesting
    boolean canUseManagedServices(String pkg, Integer userId, String requiredPermission) {
        boolean canUseManagedServices = true;
        if (requiredPermission != null) {
            try {
                if (AppGlobals.getPackageManager().checkPermission(requiredPermission, pkg, userId)
                        != PERMISSION_GRANTED) {
                    canUseManagedServices = false;
                }
            } catch (RemoteException e) {
                Slog.e(TAG, "can't talk to pm", e);
            }
        }

        return canUseManagedServices;
    }

    @SuppressWarnings("AndroidFrameworkRequiresPermission")
    boolean isCallerSystemOrSystemUiOrShell() {
        int callingUid = Binder.getCallingUid();
        if (callingUid == Process.SHELL_UID) {
            return true;
        }
        return isCallerSystemOrSystemUi();
    }

    private boolean isCallerSystemOrSystemUi() {
        if (isUidSystem(Binder.getCallingUid())) {
            return true;
        }
        return getContext().checkCallingPermission(STATUS_BAR_SERVICE) == PERMISSION_GRANTED;
    }

    private boolean isUidSystem(int uid) {
        final int appid = UserHandle.getAppId(uid);
        return appid == Process.SYSTEM_UID || uid == Process.ROOT_UID;
    }

    private void checkCallerIsSystem() {
        if (isCallerSystemOrPhone()) {
            return;
        }
        throw new SecurityException("Disallowed call for uid " + Binder.getCallingUid());
    }

    private boolean isCallerSameApp(String pkg, int uid, int userId) {
        try {
            checkCallerIsSameApp(pkg, uid, userId);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    private void enforceSystemOrSystemUIOrSamePackage(String pkg, String message) {
        try {
            checkCallerIsSystemOrSameApp(pkg);
        } catch (SecurityException e) {
            getContext().enforceCallingPermission(
                    STATUS_BAR_SERVICE,
                    message);
        }
    }

    private void checkCallerIsSystemOrSameApp(String pkg) {
        if (isCallerSystemOrPhone()) {
            return;
        }
        checkCallerIsSameApp(pkg);
    }

    @VisibleForTesting
    boolean isCallingAppIdSystem() {
        final int uid = Binder.getCallingUid();
        final int appid = UserHandle.getAppId(uid);
        return appid == Process.SYSTEM_UID;
    }

    private void checkCallerIsSameApp(String pkg) {
        checkCallerIsSameApp(pkg, Binder.getCallingUid(), UserHandle.getCallingUserId());
    }

    private void checkCallerIsSameApp(String pkg, int uid, int userId) {
        if (uid == Process.ROOT_UID && ROOT_PKG.equals(pkg)) {
            return;
        }
        // malicious sdks could make use of sdksandbox uid to cause DoS b/396667508
        if (Process.isSdkSandboxUid(uid)
                || !mPackageManagerInternal.isSameApp(pkg, 0L, uid, userId)) {
            throw new SecurityException("Package " + pkg + " is not owned by uid " + uid);
        }
    }

    private void enforceSystemOrSystemUI(String message) {
        if (isCallerSystemOrPhone()) return;
        getContext().enforceCallingPermission(STATUS_BAR_SERVICE,
                message);
    }

    protected boolean isUidSystemOrPhone(int uid) {
        final int appid = UserHandle.getAppId(uid);
        return (appid == Process.SYSTEM_UID || appid == Process.PHONE_UID
                || uid == Process.ROOT_UID);
    }

    // TODO: Most calls should probably move to isCallerSystem.
    protected boolean isCallerSystemOrPhone() {
        return isUidSystemOrPhone(Binder.getCallingUid());
    }

    private void enforceUserOriginOnlyFromSystem(boolean fromUser, String method) {
        if (fromUser && !isCallerSystemOrSystemUiOrShell()) {
            throw new SecurityException(TextUtils.formatSimple(
                    "Calling %s with fromUser == true is only allowed for system", method));
        }
    }

    private void enforcePolicyAccess(int uid, String method) {
        if (PERMISSION_GRANTED == getContext().checkCallingOrSelfPermission(
                android.Manifest.permission.MANAGE_NOTIFICATIONS)) {
            return;
        }
        boolean accessAllowed = false;
        String[] packages = mPackageManager.getPackagesForUid(uid);
        final int packageCount = packages.length;
        for (int i = 0; i < packageCount; i++) {
            if (mConditionProviders.isPackageOrComponentAllowed(
                    packages[i], UserHandle.getUserId(uid))) {
                accessAllowed = true;
            }
        }
        if (!accessAllowed) {
            Slog.w(TAG, "Notification policy access denied calling " + method);
            throw new SecurityException("Notification policy access denied");
        }
    }

    private void enforcePolicyAccess(String pkg, String method) {
        if (PERMISSION_GRANTED == getContext().checkCallingOrSelfPermission(
                android.Manifest.permission.MANAGE_NOTIFICATIONS)) {
            return;
        }
        checkCallerIsSameApp(pkg);
        if (!checkPolicyAccess(pkg)) {
            Slog.w(TAG, "Notification policy access denied calling " + method);
            throw new SecurityException("Notification policy access denied");
        }
    }

    private boolean checkPolicyAccess(@UserIdInt int userId, String pkg) {
        final int uid;
        try {
            uid = getContext().getPackageManager().getPackageUidAsUser(pkg, userId);

            if (PERMISSION_GRANTED == ActivityManager.checkComponentPermission(
                    android.Manifest.permission.MANAGE_NOTIFICATIONS, uid, -1, true)) {
                return true;
            }
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }

        // TODO(b/169395065) Figure out if this flow makes sense in Device Owner mode.
        return mConditionProviders.isPackageOrComponentAllowed(pkg, userId)
                || isDeviceOrProfileManagementApp(uid);
    }

    private boolean isDeviceOrProfileManagementApp(int uid) {
        return mDevicePolicyManagerInternal != null
                && (mDevicePolicyManagerInternal.isActiveProfileOwner(uid)
                || mDevicePolicyManagerInternal.isActiveDeviceManagementApp(uid));
    }

    private boolean checkPolicyAccess(String pkg) {
        return checkPolicyAccess(UserHandle.getCallingUserId(), pkg);
    }

    /**
     * Returns the {@link UserHandle} corresponding to the caller that is performing a
     * zen-related operation (such as {@link NotificationManager#setInterruptionFilter},
     * {@link NotificationManager#addAutomaticZenRule},
     * {@link NotificationManager#setAutomaticZenRuleState}, etc). The user is
     * {@link UserHandle#USER_CURRENT} if the caller is the system or SystemUI (assuming
     * that all interactions in SystemUI are for the "current" user); otherwise it's the user
     * associated to the binder call.
     */
    private UserHandle getCallingZenUser() {
        if (isCallerSystemOrSystemUiOrShell()) {
            return UserHandle.CURRENT;
        } else {
            return Binder.getCallingUserHandle();
        }
    }

    @ZenModeConfig.ConfigOrigin
    private int computeZenOrigin(boolean fromUser) {
        if (fromUser) {
            if (isCallerSystemOrSystemUi()) {
                return ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI;
            } else {
                return ZenModeConfig.ORIGIN_USER_IN_APP;
            }
        } else if (isCallerSystemOrSystemUi()) {
            return ORIGIN_SYSTEM;
        } else {
            return ZenModeConfig.ORIGIN_APP;
        }
    }

    int correctCategory(int requestedCategoryList, int categoryType,
            int currentCategoryList) {
        if ((requestedCategoryList & categoryType) != 0
                && (currentCategoryList & categoryType) == 0) {
            requestedCategoryList &= ~categoryType;
        } else if ((requestedCategoryList & categoryType) == 0
                && (currentCategoryList & categoryType) != 0){
            requestedCategoryList |= categoryType;
        }
        return requestedCategoryList;
    }

    @VisibleForTesting
    int calculateSuppressedVisualEffects(NotificationManager.Policy incomingPolicy,
            NotificationManager.Policy currPolicy, int targetSdkVersion) {
        if (incomingPolicy.suppressedVisualEffects == SUPPRESSED_EFFECTS_UNSET) {
            return incomingPolicy.suppressedVisualEffects;
        }
        final int[] effectsIntroducedInP = {
                SUPPRESSED_EFFECT_FULL_SCREEN_INTENT,
                SUPPRESSED_EFFECT_LIGHTS,
                SUPPRESSED_EFFECT_PEEK,
                SUPPRESSED_EFFECT_STATUS_BAR,
                SUPPRESSED_EFFECT_BADGE,
                SUPPRESSED_EFFECT_AMBIENT,
                SUPPRESSED_EFFECT_NOTIFICATION_LIST
        };

        int newSuppressedVisualEffects = incomingPolicy.suppressedVisualEffects;
        if (targetSdkVersion < Build.VERSION_CODES.P) {
            // unset higher order bits introduced in P, maintain the user's higher order bits
            for (int i = 0; i < effectsIntroducedInP.length ; i++) {
                newSuppressedVisualEffects &= ~effectsIntroducedInP[i];
                newSuppressedVisualEffects |=
                        (currPolicy.suppressedVisualEffects & effectsIntroducedInP[i]);
            }
            // set higher order bits according to lower order bits
            if ((newSuppressedVisualEffects & SUPPRESSED_EFFECT_SCREEN_OFF) != 0) {
                newSuppressedVisualEffects |= SUPPRESSED_EFFECT_LIGHTS;
                newSuppressedVisualEffects |= SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
            }
            if ((newSuppressedVisualEffects & SUPPRESSED_EFFECT_SCREEN_ON) != 0) {
                newSuppressedVisualEffects |= SUPPRESSED_EFFECT_PEEK;
            }
        } else {
            boolean hasNewEffects = (newSuppressedVisualEffects
                    - SUPPRESSED_EFFECT_SCREEN_ON - SUPPRESSED_EFFECT_SCREEN_OFF) > 0;
            // if any of the new effects introduced in P are set
            if (hasNewEffects) {
                // clear out the deprecated effects
                newSuppressedVisualEffects &= ~ (SUPPRESSED_EFFECT_SCREEN_ON
                        | SUPPRESSED_EFFECT_SCREEN_OFF);

                // set the deprecated effects according to the new more specific effects
                if ((newSuppressedVisualEffects & SUPPRESSED_EFFECT_PEEK) != 0) {
                    newSuppressedVisualEffects |= SUPPRESSED_EFFECT_SCREEN_ON;
                }
                if ((newSuppressedVisualEffects & SUPPRESSED_EFFECT_LIGHTS) != 0
                        && (newSuppressedVisualEffects
                        & SUPPRESSED_EFFECT_FULL_SCREEN_INTENT) != 0
                        && (newSuppressedVisualEffects
                        & SUPPRESSED_EFFECT_AMBIENT) != 0) {
                    newSuppressedVisualEffects |= SUPPRESSED_EFFECT_SCREEN_OFF;
                }
            } else {
                // set higher order bits according to lower order bits
                if ((newSuppressedVisualEffects & SUPPRESSED_EFFECT_SCREEN_OFF) != 0) {
                    newSuppressedVisualEffects |= SUPPRESSED_EFFECT_LIGHTS;
                    newSuppressedVisualEffects |= SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
                    newSuppressedVisualEffects |= SUPPRESSED_EFFECT_AMBIENT;
                }
                if ((newSuppressedVisualEffects & SUPPRESSED_EFFECT_SCREEN_ON) != 0) {
                    newSuppressedVisualEffects |= SUPPRESSED_EFFECT_PEEK;
                }
            }
        }

        return newSuppressedVisualEffects;
    }

    private boolean hasCompanionDevice(String pkg, @UserIdInt int userId,
            @Nullable Set</* @AssociationRequest.DeviceProfile */ String> withDeviceProfiles) {
        if (mCompanionManager == null) {
            mCompanionManager = getCompanionManager();
        }
        // Companion mgr doesn't exist on all device types
        if (mCompanionManager == null) {
            return false;
        }
        final long identity = Binder.clearCallingIdentity();
        try {
            List<AssociationInfo> associations = mCompanionManager.getAssociations(pkg, userId);
            for (AssociationInfo association : associations) {
                if (withDeviceProfiles == null || withDeviceProfiles.contains(
                        association.getDeviceProfile())) {
                    return true;
                }
            }
        } catch (SecurityException se) {
            // Not a privileged listener
        } catch (RemoteException re) {
            Slog.e(TAG, "Cannot reach companion device service", re);
        } catch (Exception e) {
            Slog.e(TAG, "Cannot verify caller pkg=" + pkg + ", userId=" + userId, e);
        } finally {
            Binder.restoreCallingIdentity(identity);
        }
        return false;
    }

    private ICompanionDeviceManager getCompanionManager() {
        return ICompanionDeviceManager.Stub.asInterface(
                ServiceManager.getService(Context.COMPANION_DEVICE_SERVICE));
    }

    private boolean canManageGlobalZenPolicy(String callingPkg, int callingUid) {
        boolean isCompatChangeEnabled = Binder.withCleanCallingIdentity(
                () -> CompatChanges.isChangeEnabled(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES,
                        callingUid));
        return !isCompatChangeEnabled
                || isCallerSystemOrSystemUi()
                || hasCompanionDevice(callingPkg, UserHandle.getUserId(callingUid),
                Set.of(AssociationRequest.DEVICE_PROFILE_WATCH,
                        AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION,
                        AssociationRequest.DEVICE_PROFILE_GLASSES,
                        AssociationRequest.DEVICE_PROFILE_MEDICAL));
    }

    @VisibleForTesting
    ZenModeHelper getZenModeHelper() {
        return mZenModeHelper;
    }

    @VisibleForTesting
    ConditionProviders getConditionProviders() {
        return mConditionProviders;
    }

    /**
     * The private API only accessible to the system process.
     */
    private class ContextualModeManagerInternalImpl implements ContextualModeManagerInternal {

        @Override
        public void setDeviceEffectsApplier(DeviceEffectsApplier applier) {
            // This can also throw IllegalStateException if called too late.
            mZenModeHelper.setDeviceEffectsApplier(applier);
        }

        @Override
        public void resetDefaultModesAccessIfNecessary() {
            boolean removed = false;
            final List<UserInfo> activeUsers = mUserManagerInternal.getUsers(
                    USER_FILTER_WITH_ALL_COMPLETE_USERS);
            for (UserInfo userInfo : activeUsers) {
                int userId = userInfo.getUserHandle().getIdentifier();
                if (isDNDMigrationDone(userId)) {
                    continue;
                }
                removed |= mConditionProviders.removeDefaultFromConfig(userId);
                mConditionProviders.resetDefaultFromConfig();
                allowDndPackages(userId);
            }
            if (removed) {
                triggerSettingsWrite();
            }
        }

        @Override
        public void stageDefaultModesAccessPackages() {
            mConditionProviders.loadDefaultsFromConfig();
        }

        @Override
        public void allowDefaultModesAccessPackages(@UserIdInt int userId) {
            allowDndPackages(userId);
        }

        @Override
        public void writeModesAccessXml(TypedXmlSerializer out, boolean forBackup, int userId,
                BackupRestoreEventLogger logger) throws IOException {
            mConditionProviders.writeXml(out, forBackup, userId, logger);
        }

        @Override
        public void readModesAccessXml(TypedXmlPullParser parser,
                boolean forRestore, int userId, BackupRestoreEventLogger logger)
                throws XmlPullParserException, IOException {
            mConditionProviders.readXml(
                    parser, mAllowedManagedServicePackages, forRestore, userId, logger);
        }

        @Override
        public void writeXml(TypedXmlSerializer out, boolean forBackup, int userId,
                BackupRestoreEventLogger logger) throws IOException {
            mZenModeHelper.writeXml(out, forBackup, null, userId, logger);
        }

        @Override
        public boolean readXml(TypedXmlPullParser parser,
                boolean forRestore, int userId, BackupRestoreEventLogger logger)
                throws XmlPullParserException, IOException {
            return mZenModeHelper.readXml(parser, forRestore, userId, logger);
        }

        @Override
        public void migrateToXml() {
            mConditionProviders.migrateToXml();
        }

        @Override
        public void dumpModesAccessSettings(ProtoOutputStream proto,
                NotificationManagerService.DumpFilter filter) {
            mConditionProviders.dump(proto, filter);
        }

        @Override
        public void dumpModeSettings(ProtoOutputStream proto) {
            mZenModeHelper.dump(proto);
        }

        @Override
        public void grantSecondaryModesAccess(int userId, ComponentName component,
                boolean granted, boolean userSet) {
            mConditionProviders.setPackageOrComponentEnabled(component.flattenToString(),
                    userId, false, granted, userSet);
            getContext().sendBroadcastAsUser(
                    new Intent(ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
                            .setPackage(component.getPackageName())
                            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY),
                    UserHandle.of(userId), null);
        }

        @Override
        public long getSuppressedEffects() {
            return mZenModeHelper.getSuppressedEffects();
        }

        @Override
        public void setSuppressedEffects(List<ComponentName> oldSuppressors,
                List<ComponentName> newSuppressors, long effects) {
            ZenLog.traceEffectsSuppressorChanged(
                    oldSuppressors, newSuppressors, mZenModeHelper.getSuppressedEffects(), effects);
            mZenModeHelper.setSuppressedEffects(effects);

            if (!Objects.equals(oldSuppressors, newSuppressors)) {
                sendZenBroadcastWithDelay(
                        new Intent(NotificationManager.ACTION_EFFECTS_SUPPRESSOR_CHANGED));
            }
        }

        @Override
        public void onNotificationCanceled(NotificationRecord record) {
            if (mZenModeHelper.isCall(record)) {
                mZenModeHelper.recordCaller(record);
            }
        }

        @Override
        public boolean shouldIntercept(NotificationRecord record) {
            return mZenModeHelper.shouldIntercept(record);
        }

        @Override
        public void setHasPriorityChannels(UserHandle user, boolean hasPriorityChannels) {
            mZenModeHelper.updateHasPriorityChannels(user, hasPriorityChannels);
        }

        @Override
        public void clearData(String packageName, int uid) {
            int userId = UserHandle.getUserId(uid);
            boolean packagesChanged = mConditionProviders.resetPackage(
                    packageName, userId);
            if (packagesChanged) {
                getContext().sendBroadcastAsUser(new Intent(
                                ACTION_NOTIFICATION_POLICY_ACCESS_GRANTED_CHANGED)
                                .setPackage(packageName)
                                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT),
                        UserHandle.of(userId), null);
                triggerSettingsWrite();
            }
        }

        @Override
        public void pullModesAtoms(List<StatsEvent> events) {
            mZenModeHelper.pullRules(events);
        }

        @Override
        public boolean isModesAccessAllowed(int userId, String pkg) {
            return checkPolicyAccess(userId, pkg);
        }

        @Override
        public boolean doesCurrentUserHavePriorityChannels() {
            return (mZenModeHelper.getNotificationPolicy(UserHandle.CURRENT).state
                    & NotificationManager.Policy.STATE_HAS_PRIORITY_CHANNELS) != 0;
        }

        @Override
        public boolean doesCurrentUserAllowPriorityChannelBreakthrough() {
            return mZenModeHelper.getConsolidatedNotificationPolicy()
                    .allowPriorityChannels();
        }

        private void allowDndPackages(int userId) {
            ArraySet<String> defaultDnds = mConditionProviders.getDefaultPackages();
            for (int i = 0; i < defaultDnds.size(); i++) {
                setNotificationPolicyAccessGrantedForUserInternal(
                        defaultDnds.valueAt(i), userId, true);
            }
            if (!isDNDMigrationDone(userId)) {
                setDNDMigrationDone(userId);
            }
        }

        @VisibleForTesting
        boolean isDNDMigrationDone(int userId) {
            return Secure.getIntForUser(getContext().getContentResolver(),
                    Secure.DND_CONFIGS_MIGRATED, 0, userId) == 1;
        }

        @VisibleForTesting
        void setDNDMigrationDone(int userId) {
            Secure.putIntForUser(getContext().getContentResolver(),
                    Secure.DND_CONFIGS_MIGRATED, 1, userId);
        }
    }

    /** Binder service for clients to interact with. */
    private class BinderService extends IContextualModeManager.Stub {

        BinderService(PermissionEnforcer permissionEnforcer) {
            super(permissionEnforcer);
        }

        @Override
        @RequiresNoPermission
        public boolean isModeSyncSupported() {
            return mModeSyncSupported;
        }

        @Override
        @RequiresNoPermission
        public boolean isModeSyncEnabled(UserHandle userHandle) {
            UserHandle resolvedUserHandle = resolveUser(userHandle);
            return Binder.withCleanCallingIdentity(
                    () -> ContextualModeManagerService.this.isModeSyncEnabled(resolvedUserHandle));
        }

        @Override
        @EnforcePermission(Manifest.permission.WRITE_SECURE_SETTINGS)
        public void setModeSyncEnabled(UserHandle userHandle, boolean enabled) {
            setModeSyncEnabled_enforcePermission();
            UserHandle resolvedUserHandle = resolveUser(userHandle);
            Binder.withCleanCallingIdentity(
                    () ->
                            Settings.Secure.putIntForUser(
                                    mResolver,
                                    Secure.CONTEXTUAL_MODE_SYNC_ENABLED,
                                    enabled ? 1 : 0,
                                    resolvedUserHandle.getIdentifier()));
        }

        @Override
        @EnforcePermission(Manifest.permission.MANAGE_CONTEXTUAL_MODES)
        public List<ContextualMode> getModes(UserHandle userHandle) {
            getModes_enforcePermission();
            UserHandle resolvedUserHandle = resolveUser(userHandle);
            return Binder.withCleanCallingIdentity(
                    () -> ContextualModeManagerService.this.getModes(resolvedUserHandle));
        }

        @Override
        @EnforcePermission(Manifest.permission.MANAGE_CONTEXTUAL_MODES)
        public void mutateModes(UserHandle userHandle, ContextualModesMutation mutation) {
            mutateModes_enforcePermission();
            final UserHandle resolvedUserHandle = resolveUser(userHandle);
            Binder.withCleanCallingIdentity(
                    () ->
                            ContextualModeManagerService.this.mutateModes(
                                    resolvedUserHandle, mutation));
        }

        @Override
        @RequiresNoPermission
        public void registerModeSyncListener(
                UserHandle userHandle, IContextualModeSyncListener listener) {
            if (!isModeSyncSupported()) {
                return;
            }
            final UserHandle resolvedUserHandle = resolveUser(userHandle);
            synchronized (mLock) {
                RemoteCallbackList<IContextualModeSyncListener> callbackList =
                        mModeSyncListeners.computeIfAbsent(
                                resolvedUserHandle,
                                k ->
                                        new RemoteCallbackList.Builder<IContextualModeSyncListener>(
                                                        FROZEN_CALLEE_POLICY_ENQUEUE_MOST_RECENT)
                                                .setInterfaceDiedCallback(
                                                        (remoteCallbackList,
                                                                deadInterface,
                                                                cookie) ->
                                                                onModeSyncListenerCallbackDied(
                                                                        resolvedUserHandle))
                                                .build());
                if (callbackList.getRegisteredCallbackCount() == 0) {
                    ContentObserver observer =
                            new ModeSyncEnabledContentObserver(resolvedUserHandle);
                    Binder.withCleanCallingIdentity(
                            () -> {
                                try {
                                    mResolver.registerContentObserverAsUser(
                                            Settings.Secure.getUriFor(
                                                    Secure.CONTEXTUAL_MODE_SYNC_ENABLED),
                                            /* notifyForDescendants= */ false,
                                            observer,
                                            resolvedUserHandle);
                                } catch (Exception e) {
                                    // This should only happen in unit test. So catch the exception
                                    // instead of letting it crash.
                                    Slog.e(TAG, "Failed to register content observer.", e);
                                }
                            });
                    mObservers.put(resolvedUserHandle, observer);
                }
                callbackList.register(listener);
            }
        }

        @Override
        @RequiresNoPermission
        public void unregisterModeSyncListener(IContextualModeSyncListener listener) {
            synchronized (mLock) {
                var iterator = mModeSyncListeners.entrySet().iterator();
                while (iterator.hasNext()) {
                    var entry = iterator.next();
                    UserHandle userHandle = entry.getKey();
                    RemoteCallbackList<IContextualModeSyncListener> callbackList = entry.getValue();
                    callbackList.unregister(listener);
                    if (callbackList.getRegisteredCallbackCount() == 0) {
                        callbackList.kill();
                        iterator.remove();
                        ContentObserver observer = mObservers.remove(userHandle);
                        if (observer != null) {
                            mResolver.unregisterContentObserver(observer);
                        }
                    }
                }
            }
        }

        @Override
        @EnforcePermission(Manifest.permission.MANAGE_CONTEXTUAL_MODES)
        public void registerModeListener(UserHandle userHandle, IContextualModeListener listener) {
            registerModeListener_enforcePermission();
            final UserHandle resolvedUserHandle = resolveUser(userHandle);
            synchronized (mLock) {
                RemoteCallbackList<IContextualModeListener> callbackList =
                        mModeListeners.computeIfAbsent(
                                resolvedUserHandle,
                                k ->
                                        new RemoteCallbackList.Builder<IContextualModeListener>(
                                                        FROZEN_CALLEE_POLICY_ENQUEUE_ALL)
                                                .setInterfaceDiedCallback(
                                                        (remoteCallbackList,
                                                                deadInterface,
                                                                cookie) ->
                                                                onModeListenerCallbackDied(
                                                                        resolvedUserHandle))
                                                .build());
                if (callbackList.getRegisteredCallbackCount() == 0) {
                    // First callback. Invalidate cache in case we have never cached this user's
                    // modes before. This ensures we have an initial cache of the user's modes, so
                    // that we only notify future changes.
                    Binder.withCleanCallingIdentity(
                            () -> refreshModesCache(resolvedUserHandle, /* async= */ false));
                }
                callbackList.register(listener);
            }
        }

        @Override
        @EnforcePermission(Manifest.permission.MANAGE_CONTEXTUAL_MODES)
        public void unregisterModeListener(IContextualModeListener listener) {
            unregisterModeListener_enforcePermission();
            synchronized (mLock) {
                var iterator = mModeListeners.values().iterator();
                while (iterator.hasNext()) {
                    RemoteCallbackList<IContextualModeListener> callbackList = iterator.next();
                    callbackList.unregister(listener);
                    if (callbackList.getRegisteredCallbackCount() == 0) {
                        callbackList.kill();
                        iterator.remove();
                    }
                }
            }
        }

        @Override
        @PermissionManuallyEnforced
        public void requestUnbindProvider(IConditionProvider provider) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            int uid = Binder.getCallingUid();
            final long identity = Binder.clearCallingIdentity();
            try {
                // allow bound services to disable themselves
                final ManagedServices.ManagedServiceInfo info =
                        mConditionProviders.checkServiceToken(provider);
                info.getOwner().setComponentState(info.component, UserHandle.getUserId(uid), false);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public void requestBindProvider(ComponentName component) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            checkCallerIsSystemOrSameApp(component.getPackageName());
            int uid = Binder.getCallingUid();
            final long identity = Binder.clearCallingIdentity();
            try {
                mConditionProviders.setComponentState(component, UserHandle.getUserId(uid), true);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public int getZenMode() {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            return mZenModeHelper.getZenMode();
        }

        @Override
        @PermissionManuallyEnforced
        public ZenModeConfig getZenModeConfig() {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforceSystemOrSystemUI("INotificationManager.getZenModeConfig");
            return mZenModeHelper.getConfig();
        }

        @Override
        @PermissionManuallyEnforced
        public NotificationManager.Policy getConsolidatedNotificationPolicy() {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            final long identity = Binder.clearCallingIdentity();
            try {
                return mZenModeHelper.getConsolidatedNotificationPolicy();
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public void setZenMode(int mode, Uri conditionId, String reason, boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforceSystemOrSystemUI("INotificationManager.setZenMode");
            enforceUserOriginOnlyFromSystem(fromUser, "setZenMode");
            UserHandle zenUser = getCallingZenUser();

            @ZenModeConfig.ConfigOrigin int origin = computeZenOrigin(fromUser);
            final int callingUid = Binder.getCallingUid();
            final long identity = Binder.clearCallingIdentity();
            try {
                mZenModeHelper.setManualZenMode(zenUser, mode, conditionId, origin, reason,
                        /* caller= */ null, callingUid);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public void notifyConditions(String pkg, IConditionProvider provider,
                Condition[] conditions) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            final ManagedServices.ManagedServiceInfo info =
                    mConditionProviders.checkServiceToken(provider);
            checkCallerIsSystemOrSameApp(pkg);
            mMainExecutor.execute(
                    () -> mConditionProviders.notifyConditions(pkg, info, conditions));
        }


        @Override
        @PermissionManuallyEnforced
        public NotificationManager.Policy getNotificationPolicy(String pkg) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            final int callingUid = Binder.getCallingUid();
            UserHandle zenUser = getCallingZenUser();
            if (!canManageGlobalZenPolicy(pkg, callingUid)) {
                return mZenModeHelper.getNotificationPolicyFromImplicitZenRule(zenUser, pkg);
            }
            final long identity = Binder.clearCallingIdentity();
            try {
                return mZenModeHelper.getNotificationPolicy(zenUser);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public void setNotificationPolicy(String pkg, NotificationManager.Policy policy,
                boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforcePolicyAccess(pkg, "setNotificationPolicy");
            enforceUserOriginOnlyFromSystem(fromUser, "setNotificationPolicy");
            int callingUid = Binder.getCallingUid();
            @ZenModeConfig.ConfigOrigin int origin = computeZenOrigin(fromUser);
            UserHandle zenUser = getCallingZenUser();

            boolean isSystemCaller = isCallerSystemOrSystemUiOrShell();
            boolean shouldApplyAsImplicitRule = !canManageGlobalZenPolicy(pkg, callingUid);

            final long identity = Binder.clearCallingIdentity();
            try {
                final ApplicationInfo applicationInfo = mPackageManagerInternal.getApplicationInfo(
                        pkg, 0, callingUid, UserHandle.getUserId(callingUid));
                NotificationManager.Policy currPolicy =
                        mZenModeHelper.getNotificationPolicy(zenUser);

                if (applicationInfo.targetSdkVersion < Build.VERSION_CODES.P) {
                    int priorityCategories = policy.priorityCategories;
                    // ignore alarm and media values from new policy
                    priorityCategories &= ~NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS;
                    priorityCategories &= ~NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA;
                    priorityCategories &= ~NotificationManager.Policy.PRIORITY_CATEGORY_SYSTEM;
                    // use user-designated values
                    priorityCategories |= currPolicy.priorityCategories
                            & NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS;
                    priorityCategories |= currPolicy.priorityCategories
                            & NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA;
                    priorityCategories |= currPolicy.priorityCategories
                            & NotificationManager.Policy.PRIORITY_CATEGORY_SYSTEM;

                    policy = new NotificationManager.Policy(priorityCategories,
                            policy.priorityCallSenders, policy.priorityMessageSenders,
                            policy.suppressedVisualEffects);
                }
                if (applicationInfo.targetSdkVersion < Build.VERSION_CODES.R) {
                    int priorityCategories = correctCategory(policy.priorityCategories,
                            NotificationManager.Policy.PRIORITY_CATEGORY_CONVERSATIONS,
                            currPolicy.priorityCategories);

                    policy = new NotificationManager.Policy(priorityCategories,
                            policy.priorityCallSenders, policy.priorityMessageSenders,
                            policy.suppressedVisualEffects, currPolicy.priorityConversationSenders);
                }

                int newVisualEffects = calculateSuppressedVisualEffects(
                        policy, currPolicy, applicationInfo.targetSdkVersion);

                // 1. Callers should not modify STATE_CHANNELS_BYPASSING_DND, which is
                // internally calculated and only indicates whether channels that want to bypass
                // DND _exist_.
                // 2. Only system callers should modify STATE_PRIORITY_CHANNELS_BLOCKED because
                // it is @hide.
                // 3. If the policy has been modified by the targetSdkVersion checks above then
                // it has lost its state flags and that's fine (STATE_PRIORITY_CHANNELS_BLOCKED
                // didn't exist until V).
                int newState = NotificationManager.Policy.STATE_UNSET;
                if (isSystemCaller && policy.state != NotificationManager.Policy.STATE_UNSET) {
                    newState = NotificationManager.Policy.policyState(
                            currPolicy.hasPriorityChannels(),
                            policy.allowPriorityChannels());
                }

                final int priorityCategories = policy.priorityCategories;
                if (splitSoundVibrationForNotificationBreakthrough()) {
                    int allowSound;
                    int allowVibration;

                    if (policy.allowSoundForPriorityCategory == ALLOWED_INTERRUPTION_TYPE_UNSET
                            || policy.allowVibrationForPriorityCategory
                            == ALLOWED_INTERRUPTION_TYPE_UNSET) {
                        // Caller did not specify granular control. So, we preserve the existing
                        // granular settings if the new setting does not change the corresponding
                        // priority bit and we discard the granular settings if the corresponding
                        // priority bit is changed.

                        // if new priority bit is 0, we disable both sound and vibration.
                        allowSound = currPolicy.allowSoundForPriorityCategory
                                & priorityCategories;
                        allowVibration = currPolicy.allowVibrationForPriorityCategory
                                & priorityCategories;

                        // if new priority bit is switched from 0 -> 1, we enable both sound
                        // and vibration.
                        int newlyAllowedCategories =
                                (priorityCategories ^ currPolicy.priorityCategories)
                                        & priorityCategories;
                        allowSound |= newlyAllowedCategories;
                        allowVibration |= newlyAllowedCategories;
                    } else {
                        // Caller specified granular control. So, the passed-in policy's allow mask
                        // will override the existing setting.
                        allowSound = policy.allowSoundForPriorityCategory;
                        allowVibration = policy.allowVibrationForPriorityCategory;
                    }

                    policy = new NotificationManager.Policy(priorityCategories,
                            policy.priorityCallSenders, policy.priorityMessageSenders,
                            newVisualEffects, newState, policy.priorityConversationSenders,
                            allowSound, allowVibration);
                } else {
                    policy = new NotificationManager.Policy(priorityCategories,
                            policy.priorityCallSenders, policy.priorityMessageSenders,
                            newVisualEffects, newState, policy.priorityConversationSenders);
                }

                if (shouldApplyAsImplicitRule) {
                    mZenModeHelper.applyGlobalPolicyAsImplicitZenRule(zenUser, pkg, callingUid,
                            policy);
                } else {
                    ZenLog.traceSetNotificationPolicy(pkg, applicationInfo.targetSdkVersion,
                            policy);
                    mZenModeHelper.setNotificationPolicy(zenUser, policy, origin, callingUid);
                }
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public ZenPolicy getDefaultZenPolicy() {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforceSystemOrSystemUI("INotificationManager.getDefaultZenPolicy");
            final long identity = Binder.clearCallingIdentity();
            try {
                return mZenModeHelper.getDefaultZenPolicy();
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public AutomaticZenRule getAutomaticZenRule(String id) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            Objects.requireNonNull(id, "Id is null");
            int callingUid = Binder.getCallingUid();
            enforcePolicyAccess(callingUid, "getAutomaticZenRule");
            return mZenModeHelper.getAutomaticZenRule(getCallingZenUser(), id, callingUid);
        }

        @Override
        @PermissionManuallyEnforced
        public ParceledListSlice getAutomaticZenRules() {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            int callingUid = Binder.getCallingUid();
            enforcePolicyAccess(callingUid, "getAutomaticZenRules");
            List<AutomaticZenRule.AzrWithId> ruleList = new ArrayList<>();
            for (Map.Entry<String, AutomaticZenRule> rule : mZenModeHelper.getAutomaticZenRules(
                    getCallingZenUser(), callingUid).entrySet()) {
                ruleList.add(new AutomaticZenRule.AzrWithId(rule.getKey(), rule.getValue()));
            }
            return new ParceledListSlice<>(ruleList);
        }

        @Override
        @PermissionManuallyEnforced
        public String addAutomaticZenRule(AutomaticZenRule automaticZenRule, String pkg,
                boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            automaticZenRule = validateAutomaticZenRule(/* updateId= */ null, automaticZenRule);
            checkCallerIsSameApp(pkg);
            if (automaticZenRule.getZenPolicy() != null
                    && automaticZenRule.getInterruptionFilter() != INTERRUPTION_FILTER_PRIORITY) {
                throw new IllegalArgumentException("ZenPolicy is only applicable to "
                        + "INTERRUPTION_FILTER_PRIORITY filters");
            }
            enforcePolicyAccess(Binder.getCallingUid(), "addAutomaticZenRule");
            enforceUserOriginOnlyFromSystem(fromUser, "addAutomaticZenRule");
            UserHandle zenUser = getCallingZenUser();

            // Allow the system (and crucially, Settings) to choose an arbitrary package as owner;
            // otherwise forcibly use the calling package.
            String rulePkg = pkg;
            if (isCallingAppIdSystem()) {
                if (automaticZenRule.getOwner() != null) {
                    rulePkg = automaticZenRule.getOwner().getPackageName();
                }
            }

            return mZenModeHelper.addAutomaticZenRule(zenUser, rulePkg, automaticZenRule,
                    computeZenOrigin(fromUser), "addAutomaticZenRule", Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public boolean updateAutomaticZenRule(String id, AutomaticZenRule automaticZenRule,
                boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            automaticZenRule = validateAutomaticZenRule(id, automaticZenRule);
            enforcePolicyAccess(Binder.getCallingUid(), "updateAutomaticZenRule");
            enforceUserOriginOnlyFromSystem(fromUser, "updateAutomaticZenRule");
            UserHandle zenUser = getCallingZenUser();

            return mZenModeHelper.updateAutomaticZenRule(zenUser, id, automaticZenRule,
                    computeZenOrigin(fromUser), "updateAutomaticZenRule", Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public boolean removeAutomaticZenRule(String id, boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            Objects.requireNonNull(id, "Id is null");
            // Verify that they can modify zen rules.
            enforcePolicyAccess(Binder.getCallingUid(), "removeAutomaticZenRule");
            enforceUserOriginOnlyFromSystem(fromUser, "removeAutomaticZenRule");
            UserHandle zenUser = getCallingZenUser();

            return mZenModeHelper.removeAutomaticZenRule(zenUser, id, computeZenOrigin(fromUser),
                    "removeAutomaticZenRule", Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public boolean removeAutomaticZenRules(String packageName, boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            Objects.requireNonNull(packageName, "Package name is null");
            enforceSystemOrSystemUI("removeAutomaticZenRules");
            enforceUserOriginOnlyFromSystem(fromUser, "removeAutomaticZenRules");
            UserHandle zenUser = getCallingZenUser();

            return mZenModeHelper.removeAutomaticZenRules(zenUser, packageName,
                    computeZenOrigin(fromUser), packageName + "|removeAutomaticZenRules",
                    Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public int getRuleInstanceCount(ComponentName owner) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            Objects.requireNonNull(owner, "Owner is null");
            enforceSystemOrSystemUI("getRuleInstanceCount");

            return mZenModeHelper.getCurrentInstanceCount(getCallingZenUser(), owner);
        }

        @Override
        @Condition.State
        @PermissionManuallyEnforced
        public int getAutomaticZenRuleState(String id) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            Objects.requireNonNull(id, "id is null");
            int callingUid = Binder.getCallingUid();
            enforcePolicyAccess(callingUid, "getAutomaticZenRuleState");
            return mZenModeHelper.getAutomaticZenRuleState(getCallingZenUser(), id, callingUid);
        }

        @Override
        @PermissionManuallyEnforced
        public void setAutomaticZenRuleState(String id, Condition condition) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            Objects.requireNonNull(id, "id is null");
            Objects.requireNonNull(condition, "Condition is null");
            condition.validate();

            enforcePolicyAccess(Binder.getCallingUid(), "setAutomaticZenRuleState");
            boolean fromUser = (condition.source == Condition.SOURCE_USER_ACTION);
            UserHandle zenUser = getCallingZenUser();

            mZenModeHelper.setAutomaticZenRuleState(zenUser, id, condition,
                    computeZenOrigin(fromUser), Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public void setManualZenRuleDeviceEffects(ZenDeviceEffects effects) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            checkCallerIsSystem();
            UserHandle zenUser = getCallingZenUser();

            mZenModeHelper.setManualZenRuleDeviceEffects(zenUser, effects,
                    computeZenOrigin(true), "Update manual mode non-policy settings",
                    Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public void requestInterruptionFilterFromListener(INotificationListener token,
                int interruptionFilter) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            final int callingUid = Binder.getCallingUid();
            ComponentName listener = getNotificationManagerInternal()
                    .checkNotificationListenerAccess(token);

            final int zenMode = zenModeFromInterruptionFilter(interruptionFilter, -1);
            if (zenMode == -1) return;

            UserHandle zenUser = getCallingZenUser();
            if (!canManageGlobalZenPolicy(listener.getPackageName(), callingUid)) {
                mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(
                        zenUser, listener.getPackageName(), callingUid, zenMode);
            } else {
                int origin = computeZenOrigin(/* fromUser= */ false);
                Binder.withCleanCallingIdentity(() -> {
                    mZenModeHelper.setManualZenMode(zenUser, zenMode, /* conditionId= */ null,
                            origin, "listener:" + listener.flattenToShortString(),
                            /* caller= */ listener.getPackageName(),
                            callingUid);
                });
            }
        }

        @Override
        @PermissionManuallyEnforced
        public void setInterruptionFilter(String pkg, int filter, boolean fromUser) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforcePolicyAccess(pkg, "setInterruptionFilter");
            final int zen = zenModeFromInterruptionFilter(filter, -1);
            if (zen == -1) throw new IllegalArgumentException("Invalid filter: " + filter);
            final int callingUid = Binder.getCallingUid();
            enforceUserOriginOnlyFromSystem(fromUser, "setInterruptionFilter");
            UserHandle zenUser = getCallingZenUser();

            if (!canManageGlobalZenPolicy(pkg, callingUid)) {
                mZenModeHelper.applyGlobalZenModeAsImplicitZenRule(zenUser, pkg, callingUid, zen);
                return;
            }

            @ZenModeConfig.ConfigOrigin int origin = computeZenOrigin(fromUser);
            final long identity = Binder.clearCallingIdentity();
            try {
                mZenModeHelper.setManualZenMode(zenUser, zen, null, origin,
                        /* reason= */ "setInterruptionFilter", /* caller= */ pkg,
                        callingUid);
            } finally {
                Binder.restoreCallingIdentity(identity);
            }
        }

        @Override
        @PermissionManuallyEnforced
        public boolean isNotificationPolicyAccessGranted(String pkg) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            return checkPolicyAccess(pkg);
        }

        @Override
        @PermissionManuallyEnforced
        public boolean isNotificationPolicyAccessGrantedForPackage(String pkg) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforceSystemOrSystemUIOrSamePackage(pkg,
                    "request policy access status for another package");
            return checkPolicyAccess(pkg);
        }

        @Override
        @PermissionManuallyEnforced
        public void setNotificationPolicyAccessGranted(String pkg, boolean granted) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            setNotificationPolicyAccessGrantedForUser(
                    pkg, getCallingUserHandle().getIdentifier(), granted);
        }

        @Override
        @PermissionManuallyEnforced
        public void setNotificationPolicyAccessGrantedForUser(
                String pkg, int userId, boolean granted) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            if (UserHandle.getCallingUserId() != userId) {
                getContext().enforceCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS,
                        "setNotificationPolicyAccessGrantedForUser for user " + userId);
            }
            if (!isCallerSystemOrSystemUiOrShell()) {
                getContext().enforceCallingPermission(
                        android.Manifest.permission.MANAGE_NOTIFICATIONS,
                        "setNotificationPolicyAccessGrantedForUser");
            }
            setNotificationPolicyAccessGrantedForUserInternal(pkg, userId, granted);
        }

        @Override
        @PermissionManuallyEnforced
        public List<String> getEnabledZenPackages() {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            checkCallerIsSystem();
            return mConditionProviders.getAllowedPackages(getCallingUserHandle().getIdentifier());
        }

        @Override
        @PermissionManuallyEnforced
        public boolean matchesCallFilter(Bundle extras) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            // Because matchesCallFilter may use contact data to filter calls, the callers of this
            // method need to either have notification listener access or permission to read
            // contacts.
            boolean systemAccess = false;
            try {
                enforceSystemOrSystemUI("INotificationManager.matchesCallFilter");
                systemAccess = true;
            } catch (SecurityException e) {
            }

            boolean listenerAccess = false;
            try {
                NotificationManager nm = getContext().getSystemService(NotificationManager.class);
                String[] pkgNames = mPackageManager.getPackagesForUid(Binder.getCallingUid());
                UserHandle callingUser = Binder.getCallingUserHandle();
                if (pkgNames != null) {
                    for (String pkgName : pkgNames) {
                        if (Binder.withCleanCallingIdentity(() ->
                                nm.hasEnabledNotificationListener(pkgName, callingUser))) {
                            listenerAccess = true;
                            break;
                        }
                    }
                }
            } finally {
                if (!systemAccess && !listenerAccess) {
                    getContext().enforceCallingPermission(Manifest.permission.READ_CONTACTS,
                            "matchesCallFilter requires listener permission, contacts read access,"
                                    + " or system level access");
                }
            }

            return mZenModeHelper.matchesCallFilter(
                    Binder.getCallingUserHandle(),
                    extras,
                    getNotificationManagerInternal(),
                    MATCHES_CALL_FILTER_CONTACTS_TIMEOUT_MS,
                    MATCHES_CALL_FILTER_TIMEOUT_AFFINITY,
                    Binder.getCallingUid());
        }

        @Override
        @PermissionManuallyEnforced
        public void cleanUpCallersAfter(long timeThreshold) {
            if (!refactorModesCode()) {
                throw new IllegalStateException("requires refactor_modes_code flag");
            }
            enforceSystemOrSystemUI("INotificationManager.cleanUpCallersAfter");
            mZenModeHelper.cleanUpCallersAfter(timeThreshold);
        }

        private UserHandle resolveUser(UserHandle userHandle) {
            if (UserHandle.ALL.equals(userHandle)) {
                throw new IllegalArgumentException("Unsupported user: " + userHandle);
            }
            if (UserHandle.CURRENT_OR_SELF.equals(userHandle)) {
                userHandle =
                        isCallerSystemOrSystemUiOrShell()
                                ? UserHandle.CURRENT
                                : Binder.getCallingUserHandle();
                // Fall through
            }
            if (UserHandle.CURRENT.equals(userHandle)) {
                userHandle = UserHandle.of(mActivityManagerInternal.getCurrentUserId());
            } else if (!mUserManagerInternal.exists(userHandle.getIdentifier())) {
                throw new IllegalArgumentException("User " + userHandle + " doesn't exist!");
            }
            if (!Binder.getCallingUserHandle().equals(userHandle)) {
                mPermissionEnforcer.enforcePermission(
                        permission.INTERACT_ACROSS_USERS,
                        Binder.getCallingPid(),
                        Binder.getCallingUid());
            }
            return userHandle;
        }

        @Override
        @PermissionManuallyEnforced
        public void dump(FileDescriptor fd, PrintWriter pw, String[] args) {
            if (!DumpUtils.checkDumpAndUsageStatsPermission(getContext(), TAG, pw)) {
                return;
            }
            IndentingPrintWriter ipw = new IndentingPrintWriter(pw, "  ");
            Binder.withCleanCallingIdentity(
                    () -> {
                        synchronized (mLock) {
                            ipw.println("isModeSyncSupported: " + isModeSyncSupported());
                            ipw.println("mCacheInvalidationPending: " + mCacheRefreshPending.get());
                            dumpUserStatesLocked(ipw);
                        }
                        if (refactorModesCode()) {
                            pw.println("\n  Zen Mode:");
                            pw.print("    mInterruptionFilter=");
                            pw.println(mInterruptionFilter);
                            mZenModeHelper.dump(pw, "    ");

                            pw.println("\n  Zen Log:");
                            ZenLog.dump(pw, "    ");

                            pw.println("\n  Condition providers:");
                            mConditionProviders.dump(pw, null);
                        }
                    });
        }

        @GuardedBy("mLock")
        private void dumpUserStatesLocked(IndentingPrintWriter ipw) {
            Set<UserHandle> users = new HashSet<>();
            users.addAll(mCurrentModeStates.keySet());
            users.addAll(mModeSyncListeners.keySet());
            users.addAll(mModeListeners.keySet());
            users.addAll(mObservers.keySet());
            ipw.println("User states:");
            ipw.increaseIndent();
            if (users.isEmpty()) {
                ipw.println("No user states!");
            } else {
                for (UserHandle user : users) {
                    ipw.println("User " + user + ":");
                    ipw.increaseIndent();
                    boolean userExists = mUserManagerInternal.exists(user.getIdentifier());
                    ipw.println("User exists: " + userExists);
                    ipw.println("Modes cache: " + mCurrentModeStates.get(user));
                    ipw.println("Mode listeners: " + mModeListeners.get(user));
                    if (userExists) {
                        ipw.println("Mode sync enabled: " + isModeSyncEnabled(user));
                    }
                    ipw.println("Mode sync listeners: " + mModeSyncListeners.get(user));
                    ipw.println(
                            "Registered mode sync content observer: "
                                    + mObservers.containsKey(user));
                    ipw.decreaseIndent();
                }
            }
            ipw.decreaseIndent();
        }
    }

    @GuardedBy("mLock")
    private <E extends IInterface> void notifyListenersLocked(
            RemoteCallbackList<E> callbackList, ThrowingConsumer<E> consumer) {
        callbackList.broadcast(
                l -> {
                    try {
                        consumer.acceptOrThrow(l);
                    } catch (Throwable t) {
                        Slog.e(TAG, "Failed to notify listener!", t);
                    }
                });
    }

    private class ModeSyncEnabledContentObserver extends ContentObserver {
        private final UserHandle mUserHandle;
        @Nullable private Boolean mLastNotifiedVal;

        ModeSyncEnabledContentObserver(UserHandle userHandle) {
            super(mMainExecutor, 0);
            mUserHandle = userHandle;
        }

        @Override
        public void onChange(boolean selfChange) {
            boolean enabled = isModeSyncEnabled(mUserHandle);
            synchronized (mLock) {
                RemoteCallbackList<IContextualModeSyncListener> callbackList =
                        mModeSyncListeners.get(mUserHandle);
                if (callbackList == null) {
                    return;
                }
                if (mLastNotifiedVal == null || mLastNotifiedVal != enabled) {
                    mLastNotifiedVal = enabled;
                    notifyListenersLocked(callbackList, l -> l.onModeSyncEnabledChanged(enabled));
                }
            }
        }
    }
}
