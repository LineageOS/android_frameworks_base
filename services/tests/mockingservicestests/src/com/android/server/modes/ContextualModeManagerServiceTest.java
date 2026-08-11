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

import static android.app.Flags.FLAG_REFACTOR_MODES_CODE;
import static android.app.Flags.refactorModesCode;
import static android.app.NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED;
import static android.app.NotificationManager.ACTION_EFFECTS_SUPPRESSOR_CHANGED;
import static android.app.NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED;
import static android.app.NotificationManager.AUTOMATIC_RULE_STATUS_ACTIVATED;
import static android.app.NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_ID;
import static android.app.NotificationManager.EXTRA_AUTOMATIC_ZEN_RULE_STATUS;
import static android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_CALLS;
import static android.app.NotificationManager.Policy.PRIORITY_CATEGORY_CONVERSATIONS;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_AMBIENT;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_BADGE;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_LIGHTS;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_NOTIFICATION_LIST;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_OFF;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_SCREEN_ON;
import static android.app.NotificationManager.Policy.SUPPRESSED_EFFECT_STATUS_BAR;
import static android.app.modes.ContextualMode.STATE_ACTIVE;
import static android.app.modes.ContextualMode.STATE_INACTIVE;
import static android.app.modes.ContextualMode.STATE_UNKNOWN;
import static android.app.modes.ContextualMode.TYPE_BEDTIME;
import static android.app.modes.ContextualMode.TYPE_DRIVING;
import static android.app.modes.ContextualMode.TYPE_MANUAL_DO_NOT_DISTURB;
import static android.app.modes.ContextualMode.TYPE_SCHEDULE_CALENDAR;
import static android.app.modes.ContextualMode.TYPE_SCHEDULE_TIME;
import static android.app.modes.ContextualMode.TYPE_THEATER;
import static android.content.Intent.ACTION_USER_REMOVED;
import static android.content.Intent.EXTRA_USER_HANDLE;
import static android.content.pm.PackageManager.FEATURE_WATCH;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.os.Build.VERSION_CODES.O_MR1;
import static android.os.Build.VERSION_CODES.P;
import static android.os.UserHandle.USER_SYSTEM;
import static android.provider.Settings.Global.ZEN_MODE_IMPORTANT_INTERRUPTIONS;
import static android.provider.Settings.Global.ZEN_MODE_NO_INTERRUPTIONS;
import static android.provider.Settings.Global.ZEN_MODE_OFF;
import static android.service.notification.Condition.SOURCE_CONTEXT;
import static android.service.notification.Condition.SOURCE_USER_ACTION;
import static android.service.notification.Condition.STATE_FALSE;
import static android.service.notification.Condition.STATE_TRUE;
import static android.service.notification.Flags.splitSoundVibrationForNotificationBreakthrough;
import static android.service.notification.ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID;
import static android.service.notification.ZenModeConfig.ORIGIN_SYSTEM;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.when;
import static com.android.server.SystemService.PHASE_SYSTEM_SERVICES_READY;
import static com.android.server.SystemService.PHASE_THIRD_PARTY_APPS_CAN_START;
import static com.android.server.modes.ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES;
import static com.android.server.modes.ZenModeHelper.SUPPRESSED_EFFECT_CALLS;
import static com.android.server.modes.ZenModeHelper.SUPPRESSED_EFFECT_NOTIFICATIONS;

import static com.google.common.collect.Iterables.getOnlyElement;
import static com.google.common.truth.Truth.assertThat;

import static junit.framework.Assert.assertEquals;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.Manifest;
import android.Manifest.permission;
import android.annotation.Nullable;
import android.annotation.UserIdInt;
import android.app.ActivityManager;
import android.app.ActivityManagerInternal;
import android.app.AppOpsManager;
import android.app.AutomaticZenRule;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.UiModeManager;
import android.app.WallpaperManager;
import android.app.admin.DevicePolicyManagerInternal;
import android.app.modes.ContextualMode;
import android.app.modes.ContextualModesMutation;
import android.app.modes.IContextualModeListener;
import android.app.modes.IContextualModeManager;
import android.app.modes.IContextualModeSyncListener;
import android.companion.AssociationInfo;
import android.companion.AssociationRequest;
import android.companion.ICompanionDeviceManager;
import android.compat.testing.PlatformCompatChangeRule;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.hardware.display.ColorDisplayManager;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PermissionEnforcer;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.provider.Settings.Secure;
import android.service.notification.Condition;
import android.service.notification.DeviceEffectsApplier;
import android.service.notification.Flags;
import android.service.notification.INotificationListener;
import android.service.notification.ZenModeConfig;
import android.service.notification.ZenPolicy;
import android.testing.TestWithLooperRule;
import android.testing.TestableContentResolver;
import android.testing.TestableContext;
import android.testing.TestableLooper;
import android.testing.TestableLooper.RunWithLooper;
import android.testing.TestableResources;
import android.util.ArrayMap;
import android.util.Pair;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.compatibility.common.util.ThrowingRunnable;
import com.android.internal.R;
import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.notification.ManagedServices;
import com.android.server.notification.NotificationManagerInternal;
import com.android.server.pm.UserManagerInternal;

import com.google.android.collect.Lists;

import libcore.junit.util.compat.CoreCompatChangeRule.DisableCompatChanges;
import libcore.junit.util.compat.CoreCompatChangeRule.EnableCompatChanges;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.quality.Strictness;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@SmallTest
@RunWithLooper
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_ENABLE_DND_SYNC)
public class ContextualModeManagerServiceTest {
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule
    public final ExtendedMockitoRule extendedMockitoRule =
            new ExtendedMockitoRule.Builder(this)
                    .spyStatic(ActivityManager.class)
                    .setStrictness(Strictness.LENIENT)
                    .build();
    @Rule(order = Integer.MAX_VALUE)
    public TestWithLooperRule mLooperRule = new TestWithLooperRule();
    @Rule
    public TestRule compatChangeRule = new PlatformCompatChangeRule();
    @Rule
    public TestableContext mContext =
           spy(new TestableContext(InstrumentationRegistry.getContext(), null));

    @Mock private NotificationManagerInternal mNotificationManagerInternal;
    @Mock private UserManagerInternal mUserManagerInternal;
    @Mock private ActivityManagerInternal mActivityManagerInternal;
    @Mock private Resources mResources;
    @Mock private PermissionEnforcer mPermissionEnforcer;
    @Mock private PackageManager mPackageManager;
    @Mock private UserManager mUm;
    @Mock private PackageManagerInternal mPackageManagerInternal;
    @Mock private ICompanionDeviceManager mCompanionDeviceManager;
    @Mock private PowerManager mPowerManager;
    @Mock private ColorDisplayManager mColorDisplayManager;
    @Mock private KeyguardManager mKeyguardManager;
    @Mock private UiModeManager mUiModeManager;
    @Mock private WallpaperManager mWallpaperManager;
    @Mock private AppOpsManager mAppOpsManager;
    @Mock private ActivityManager mActivityManager;
    @Mock private DevicePolicyManagerInternal mDevicePolicyManagerInternal;
    @Mock private NotificationManager mNotificationManager;
    @Mock Context mContextAsUser;

    private TestableLooper mTestableLooper;
    private final int mUid = Binder.getCallingUid();
    private final @UserIdInt int mUserId = UserHandle.getUserId(mUid);
    private final UserHandle mUserHandle = UserHandle.of(mUserId);
    private final String mPkg = mContext.getPackageName();
    private ModesInteractor mModesInteractor;
    private final @UserIdInt int mProfileUserId = mUserId + 1;
    private final UserHandle mProfileUserHandle = UserHandle.of(mProfileUserId);
    private final @UserIdInt int mSecondaryUserId = mProfileUserId + 1;
    private final UserHandle mSecondaryUserHandle = UserHandle.of(mSecondaryUserId);
    private ModesInteractor mSecondaryModesInteractor;
    private final @UserIdInt int mTertiaryUserId = mSecondaryUserId + 1;
    private final UserHandle mTertiaryUserHandle = UserHandle.of(mTertiaryUserId);

    protected static final String PKG_N_MR1 = "com.example.n_mr1";
    protected static final String PKG_O = "com.example.o";
    protected static final String PKG_P = "com.example.p";
    protected static final String PKG_R = "com.example.r";

    protected final int UID_N_MR1 = UserHandle.getUid(mUserId, 1);
    protected final int UID_O = UserHandle.getUid(mUserId, 2);
    protected final int UID_P = UserHandle.getUid(mUserId, 3);
    protected final int UID_R = UserHandle.getUid(mUserId, 4);

    private final AutomaticZenRule SOME_ZEN_RULE =
            new AutomaticZenRule.Builder("rule", Uri.parse("uri"))
                    .setConfigurationActivity(
                            new ComponentName(mPkg, AutomaticZenRuleActivity.class.getName()))
                    .build();

    private ContextualModeManagerService mService;
    private IContextualModeManager mBinderService;
    private TestableContentResolver mContentResolver;
    private ContextualModeManagerInternal mInternalService;
    private ZenModeHelper mZenModeHelper;
    private BroadcastReceiver mPackageIntentReceiver;
    private BroadcastReceiver mUserIntentReceiver;
    private ConditionProviders mConditionProviders;

    @Before
    public void setUp() throws Exception {
        doReturn(-1).when(() -> ActivityManager.checkComponentPermission(
                anyString(), anyInt(), anyInt(), anyBoolean()));
        mTestableLooper = TestableLooper.get(this);

        LocalServices.removeServiceForTest(NotificationManagerInternal.class);
        LocalServices.addService(NotificationManagerInternal.class, mNotificationManagerInternal);
        LocalServices.removeServiceForTest(UserManagerInternal.class);
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInternal);
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);
        LocalServices.removeServiceForTest(DevicePolicyManagerInternal.class);
        LocalServices.addService(DevicePolicyManagerInternal.class, mDevicePolicyManagerInternal);
        mContext.addMockSystemService(UserManager.class, mUm);
        mContext.addMockSystemService(PowerManager.class, mPowerManager);
        mContext.addMockSystemService(ColorDisplayManager.class, mColorDisplayManager);
        mContext.addMockSystemService(KeyguardManager.class, mKeyguardManager);
        mContext.addMockSystemService(UiModeManager.class, mUiModeManager);
        mContext.addMockSystemService(WallpaperManager.class, mWallpaperManager);
        mContext.addMockSystemService(AppOpsManager.class, mAppOpsManager);
        mContext.addMockSystemService(ActivityManager.class, mActivityManager);
        mContext.addMockSystemService(NotificationManager.class, mNotificationManager);
        when(mWallpaperManager.isWallpaperSupported()).thenReturn(true);

        InstrumentationRegistry.getInstrumentation()
                .getUiAutomation()
                .adoptShellPermissionIdentity(
                        permission.MANAGE_CONTEXTUAL_MODES, permission.WRITE_SECURE_SETTINGS);
        mContentResolver = mContext.getContentResolver();

        when(mActivityManagerInternal.getCurrentUserId()).thenReturn(mUserId);

        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        int iconResId = 79;
        String iconResName = "icon_79";
        ApplicationInfo appInfoSpy = spy(new ApplicationInfo());
        appInfoSpy.icon = iconResId;
        when(appInfoSpy.loadLabel(any())).thenReturn("Test App");
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.activityInfo = new ActivityInfo();
        resolveInfo.activityInfo.applicationInfo = appInfoSpy;
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = mPkg;
        serviceInfo.name = AutomaticZenRuleActivity.class.getName();
        serviceInfo.permission = permission.BIND_CONDITION_PROVIDER_SERVICE;
        serviceInfo.applicationInfo = appInfoSpy;
        resolveInfo.serviceInfo = serviceInfo;

        when(mPackageManager.getApplicationInfo(eq(mPkg), anyInt())).thenReturn(appInfoSpy);
        when(mPackageManager.getPackagesForUid(anyInt())).thenReturn(new String[] {mPkg});
        when(mPackageManager.queryIntentServicesAsUser(any(), anyInt(), anyInt())).thenReturn(
                List.of(resolveInfo));
        when(mPackageManager.getResourcesForApplication(eq(mPkg))).thenReturn(mResources);
        when(mPackageManager.queryIntentActivitiesAsUser(
                any(), anyInt(), anyInt())).thenReturn(List.of(resolveInfo));
        when(mPackageManagerInternal.isSameApp(mPkg, 0L, mUid, mUserId)).thenReturn(true);
        when(mPackageManager.getPackageUidAsUser(mPkg, mUserId)).thenReturn(mUid);

        when(mResources.getBoolean(com.android.internal.R.bool.config_supportContextualModeSync))
                .thenReturn(true);
        when(mResources.getResourceName(eq(iconResId))).thenReturn(iconResName);
        when(mResources.getIdentifier(eq(iconResName), any(), any())).thenReturn(iconResId);

        when(mUserManagerInternal.exists(mUserId)).thenReturn(true);
        when(mUserManagerInternal.exists(mProfileUserId)).thenReturn(true);
        when(mUserManagerInternal.exists(mSecondaryUserId)).thenReturn(true);
        when(mUserManagerInternal.exists(mTertiaryUserId)).thenReturn(true);
        // Defaults: when asked about profile IDs or parent profile ID for any user, return itself
        when(mUserManagerInternal.getProfileIds(anyInt(), anyBoolean())).thenAnswer(
                invocationOnMock -> new int[]{(int) invocationOnMock.getArguments()[0]});
        when(mUserManagerInternal.getProfileIds(eq(mUserId), anyBoolean())).thenReturn(
                new int[] {mUserId, mProfileUserId});

        mContext.getTestablePermissions().setPermission(
                permission.SET_WALLPAPER_DIM_AMOUNT,
                PERMISSION_GRANTED);

        mContext.getTestablePermissions().setPermission(
                permission.MANAGE_NOTIFICATIONS,
                PERMISSION_GRANTED);

        when(mPackageManagerInternal.getApplicationInfo(anyString(), anyLong(), anyInt(), anyInt()))
                .thenAnswer((Answer<ApplicationInfo>) invocation -> {
                    Object[] args = invocation.getArguments();
                    return getApplicationInfo((String) args[0], mUid);
                });

        doNothing().when(mContext).sendBroadcast(any());
        doNothing().when(mContext).sendBroadcast(any(), anyString());
        doNothing().when(mContext).sendBroadcastAsUser(any(), any());
        doNothing().when(mContext).sendBroadcastAsUser(any(), any(), any());
        doNothing().when(mContext).sendBroadcastMultiplePermissions(any(), any(), any(), any());
        doReturn(mock(Context.class)).when(mContext).createContextAsUser(any(), anyInt());
        doReturn(mContext).when(mContext).createContextAsUser(eq(mUserHandle), anyInt());


        ArgumentCaptor<BroadcastReceiver> broadcastReceiverCaptor =
                ArgumentCaptor.forClass(BroadcastReceiver.class);
        ArgumentCaptor<IntentFilter> intentFilterCaptor =
                ArgumentCaptor.forClass(IntentFilter.class);

        startNewService();

        if (refactorModesCode()) {
            verify(mContext, atLeastOnce()).registerReceiverAsUser(
                    broadcastReceiverCaptor.capture(), any(), intentFilterCaptor.capture(),
                    any(), any());
            verify(mContext, atLeastOnce()).registerReceiver(broadcastReceiverCaptor.capture(),
                    intentFilterCaptor.capture());
            List<BroadcastReceiver> broadcastReceivers = broadcastReceiverCaptor.getAllValues();
            List<IntentFilter> intentFilters = intentFilterCaptor.getAllValues();

            for (int i = 0; i < intentFilters.size(); i++) {
                final IntentFilter filter = intentFilters.get(i);
                if (filter.hasAction(Intent.ACTION_DISTRACTING_PACKAGES_CHANGED)
                        && filter.hasAction(Intent.ACTION_PACKAGES_UNSUSPENDED)
                        && filter.hasAction(Intent.ACTION_PACKAGES_SUSPENDED)) {
                    mPackageIntentReceiver = broadcastReceivers.get(i);
                }
                if (filter.hasAction(Intent.ACTION_USER_STOPPED)
                        || filter.hasAction(Intent.ACTION_USER_SWITCHED)
                        || filter.hasAction(Intent.ACTION_PROFILE_UNAVAILABLE)
                        || filter.hasAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)) {
                    if (broadcastReceivers.get(i).toString().contains(
                            ContextualModeManagerService.class.getName())) {
                        mUserIntentReceiver = broadcastReceivers.get(i);
                    }
                }
            }
            assertThat(mPackageIntentReceiver).isNotNull();
            assertThat(mUserIntentReceiver).isNotNull();
        }

        mService.mCompanionManager = mCompanionDeviceManager;

        // Ensure that there is a zen configuration for the user running the test (won't be
        // USER_SYSTEM if running on HSUM), as well as secondary users we expect to have a config.
        UserInfo userInfoSecondary = new UserInfo();
        userInfoSecondary.id = mSecondaryUserId;
        UserInfo userInfo = new UserInfo();
        userInfo.id = mUserId;

        when(mUserManagerInternal.getUsers(any())).thenReturn(List.of(userInfo, userInfoSecondary));

        if (refactorModesCode()) {
            mZenModeHelper = mService.getZenModeHelper();
            spyOn(mZenModeHelper);
            mConditionProviders = mService.getConditionProviders();
            spyOn(mConditionProviders);


            mService.onBootPhase(PHASE_SYSTEM_SERVICES_READY);
            mService.onBootPhase(PHASE_THIRD_PARTY_APPS_CAN_START);

            mService.onUserSwitching(mock(SystemService.TargetUser.class),
                    new SystemService.TargetUser(userInfoSecondary));
            mService.onUserSwitching(mock(SystemService.TargetUser.class),
                    new SystemService.TargetUser(userInfo));

            mBinderService.setNotificationPolicyAccessGranted(mPkg, true);


            if (splitSoundVibrationForNotificationBreakthrough()) {
                mContext.getTestablePermissions().setPermission(
                        permission.STATUS_BAR_SERVICE,
                        PERMISSION_GRANTED);
                mBinderService.setNotificationPolicy(
                        mPkg, getSplitSoundVibrationNotificationPolicy(), true);
            }
        } else {
            when(mNotificationManagerInternal.hasZenModeConfig(mContext.getUser()))
                    .thenReturn(true);
        }
        mModesInteractor = new ModesInteractor(mUserHandle);
        mSecondaryModesInteractor = new ModesInteractor(mSecondaryUserHandle);
        if (refactorModesCode()) {
            Mockito.clearInvocations(mZenModeHelper);
        }
        mContext.getTestablePermissions().setPermission(
                permission.STATUS_BAR_SERVICE,
                PackageManager.PERMISSION_DENIED);
        mContext.getTestablePermissions().setPermission(
                permission.MANAGE_NOTIFICATIONS,
                PackageManager.PERMISSION_DENIED);

        mContext.getSettingsProvider().setOnChangeCallback((userId, uri) ->
                mService.notifyModeSyncEnabledChanged(UserHandle.of(userId)));
    }

    @After
    public void tearDown() {
        LocalServices.removeAllServicesForTest();

        if (mPackageIntentReceiver != null) {
            mContext.unregisterReceiver(mPackageIntentReceiver);
        }
        if (mUserIntentReceiver != null) {
            mContext.unregisterReceiver(mUserIntentReceiver);
        }

        if (mService != null &&  mService.mBroadcastsHandler != null) {
            mService.mBroadcastsHandler.removeCallbacksAndMessages(null);
        }

        if (mTestableLooper != null) {
            mTestableLooper.processAllMessages();
            mTestableLooper.remove(this);
        }

        InstrumentationRegistry.getInstrumentation()
                .getUiAutomation()
                .dropShellPermissionIdentity();
    }

    private void waitForIdle() {
        if (mTestableLooper != null) {
            mTestableLooper.processAllMessages();
        }
    }

    private void runAsSystemUi(ThrowingRunnable runnable) {
        mContext.getTestablePermissions().setPermission(
                android.Manifest.permission.STATUS_BAR_SERVICE,
                PERMISSION_GRANTED);
        try {
            runnable.run();
        } catch (Exception e) {
            throw new RuntimeException("Caught exception", e);
        } finally {
            mContext.getTestablePermissions().setPermission(
                    android.Manifest.permission.STATUS_BAR_SERVICE,
                    PackageManager.PERMISSION_DENIED);
        }

    }

    private void runAsSystem(ThrowingRunnable runnable) {
        mContext.getTestablePermissions().setPermission(
                permission.MANAGE_NOTIFICATIONS,
                PERMISSION_GRANTED);
        mContext.getTestablePermissions().setPermission(
                android.Manifest.permission.STATUS_BAR_SERVICE,
                PERMISSION_GRANTED);
        try {
            runnable.run();
        } catch (Exception e) {
            throw new RuntimeException("Caught exception", e);
        } finally {
            mContext.getTestablePermissions().setPermission(
                    permission.MANAGE_NOTIFICATIONS,
                    PackageManager.PERMISSION_DENIED);
            mContext.getTestablePermissions().setPermission(
                    android.Manifest.permission.STATUS_BAR_SERVICE,
                    PackageManager.PERMISSION_DENIED);
        }

    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setDeviceEffectsApplier_succeeds() {
        mService =
                new ContextualModeManagerService(mContext, mPermissionEnforcer, mResources,
                        mContentResolver, Runnable::run, mTestableLooper.getLooper());
        mService.onStart();
        mBinderService = mService.getBinderService();
        mInternalService = mService.getInternalService();
        mInternalService.setDeviceEffectsApplier(mock(DeviceEffectsApplier.class));

        mService.onBootPhase(PHASE_THIRD_PARTY_APPS_CAN_START);
        // No exception!
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setDeviceEffectsApplier_tooLate_throws() {
        mService =
                new ContextualModeManagerService(mContext, mPermissionEnforcer, mResources,
                        mContentResolver, Runnable::run, mTestableLooper.getLooper());
        mService.onStart();
        mBinderService = mService.getBinderService();
        mInternalService = mService.getInternalService();
        mService.onBootPhase(PHASE_THIRD_PARTY_APPS_CAN_START);

        assertThrows(IllegalStateException.class, () ->
                mInternalService.setDeviceEffectsApplier(mock(DeviceEffectsApplier.class)));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setDeviceEffectsApplier_calledTwice_throws() {
        mService =
                new ContextualModeManagerService(mContext, mPermissionEnforcer, mResources,
                        mContentResolver, Runnable::run, mTestableLooper.getLooper());
        mService.onStart();
        mBinderService = mService.getBinderService();
        mInternalService = mService.getInternalService();
        mService.onBootPhase(PHASE_SYSTEM_SERVICES_READY);

        mInternalService.setDeviceEffectsApplier(mock(DeviceEffectsApplier.class));
        assertThrows(IllegalStateException.class, () ->
                mInternalService.setDeviceEffectsApplier(mock(DeviceEffectsApplier.class)));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testResetDefaultDnd() throws Settings.SettingNotFoundException {
        mContext.getOrCreateTestableResources().addOverride(
                R.string.config_defaultDndAccessPackages, mPkg);

        UserInfo user = new UserInfo(0, "owner", 0);
        when(mUserManagerInternal.getUsers(any())).thenReturn(List.of(user));
        Settings.Secure.putInt(mContext.getContentResolver(),
                Settings.Secure.DND_CONFIGS_MIGRATED, 0);

        mInternalService.resetDefaultModesAccessIfNecessary();

        assertThat(mService.getConditionProviders().getDefaultPackages()).containsExactly(mPkg);

        assertThat(Settings.Secure.getInt(mContext.getContentResolver(),
                Secure.DND_CONFIGS_MIGRATED)).isEqualTo(1);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_mappedToImplicitRule() throws RemoteException {
        NotificationManager.Policy policy = (splitSoundVibrationForNotificationBreakthrough())
                ? getSplitSoundVibrationNotificationPolicy()
                : new NotificationManager.Policy(0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, policy, false);

        verify(mZenModeHelper).applyGlobalPolicyAsImplicitZenRule(any(), eq(mPkg), anyInt(),
                eq(policy));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void setNotificationPolicy_mappedToImplicitRule_splitSoundVibration_defaultCtor()
            throws RemoteException {
        NotificationManager.Policy policy = new NotificationManager.Policy(0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, policy, false);

        NotificationManager.Policy expectedPolicy = getSplitSoundVibrationNotificationPolicy();

        verify(mZenModeHelper).applyGlobalPolicyAsImplicitZenRule(any(), eq(mPkg), anyInt(),
                eq(expectedPolicy));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_systemCaller_setsGlobalPolicy() {
        NotificationManager.Policy policy = (splitSoundVibrationForNotificationBreakthrough())
                ? getSplitSoundVibrationNotificationPolicy()
                : new NotificationManager.Policy(0, 0, 0);
        runAsSystemUi(() -> mBinderService.setNotificationPolicy(mPkg, policy, false));

        verify(mZenModeHelper).setNotificationPolicy(any(), eq(policy), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    setNotificationPolicy_systemCaller_setsGlobalPolicy_splitSoundVibration_defaultCtor() {
        NotificationManager.Policy policy = new NotificationManager.Policy(0, 0, 0);
        runAsSystemUi(() -> mBinderService.setNotificationPolicy(mPkg, policy, false));

        NotificationManager.Policy expectedPolicy = getSplitSoundVibrationNotificationPolicy();
        verify(mZenModeHelper).setNotificationPolicy(
                any(), eq(expectedPolicy), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_watchCompanionApp_setsGlobalPolicy()
            throws RemoteException {
        setNotificationPolicy_dependingOnCompanionAppDevice_maySetGlobalPolicy(
                AssociationRequest.DEVICE_PROFILE_WATCH, true,
                splitSoundVibrationForNotificationBreakthrough());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    setNotificationPolicy_watchCompanionApp_setsGlobalPolicy_splitSoundVibration_defaultCtor()
            throws RemoteException {
        setNotificationPolicy_dependingOnCompanionAppDevice_maySetGlobalPolicy(
                AssociationRequest.DEVICE_PROFILE_WATCH, true, false);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_autoCompanionApp_setsGlobalPolicy()
            throws RemoteException {
        setNotificationPolicy_dependingOnCompanionAppDevice_maySetGlobalPolicy(
                AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION, true,
                splitSoundVibrationForNotificationBreakthrough());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    setNotificationPolicy_autoCompanionApp_setsGlobalPolicy_splitSoundVibration_defaultCtor()
            throws RemoteException {
        setNotificationPolicy_dependingOnCompanionAppDevice_maySetGlobalPolicy(
                AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION, true, false);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_otherCompanionApp_doesNotSetGlobalPolicy()
            throws RemoteException {
        setNotificationPolicy_dependingOnCompanionAppDevice_maySetGlobalPolicy(
                AssociationRequest.DEVICE_PROFILE_NEARBY_DEVICE_STREAMING, false,
                splitSoundVibrationForNotificationBreakthrough());
    }

    private void setNotificationPolicy_dependingOnCompanionAppDevice_maySetGlobalPolicy(
            @AssociationRequest.DeviceProfile String deviceProfile, boolean canSetGlobalPolicy,
            boolean splitSoundVibrationPolicy)
            throws RemoteException {
        when(mCompanionDeviceManager.getAssociations(anyString(), anyInt()))
                .thenReturn(List.of(
                        new AssociationInfo.Builder(1, mUserId, "package")
                                .setDisplayName("My connected device")
                                .setDeviceProfile(deviceProfile)
                                .build()));

        NotificationManager.Policy policy = (splitSoundVibrationPolicy)
                ? getSplitSoundVibrationNotificationPolicy()
                : new NotificationManager.Policy(0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, policy, false);

        NotificationManager.Policy expectedPolicy =
                (splitSoundVibrationForNotificationBreakthrough())
                        ? getSplitSoundVibrationNotificationPolicy()
                        : new NotificationManager.Policy(0, 0, 0);

        if (canSetGlobalPolicy) {
            verify(mZenModeHelper).setNotificationPolicy(any(), eq(expectedPolicy), anyInt(),
                    anyInt());
        } else {
            verify(mZenModeHelper).applyGlobalPolicyAsImplicitZenRule(any(), anyString(), anyInt(),
                    eq(expectedPolicy));
        }
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @DisableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_withoutCompat_setsGlobalPolicy() throws RemoteException {

        NotificationManager.Policy policy = (splitSoundVibrationForNotificationBreakthrough())
                ? getSplitSoundVibrationNotificationPolicy()
                : new NotificationManager.Policy(0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, policy, false);

        verify(mZenModeHelper).setNotificationPolicy(any(), eq(policy), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @DisableCompatChanges(MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    setNotificationPolicy_withoutCompat_setsGlobalPolicy_splitSoundVibration_defaultCtor()
            throws RemoteException {
        NotificationManager.Policy policy = new NotificationManager.Policy(0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, policy, false);

        NotificationManager.Policy expectedPolicy = getSplitSoundVibrationNotificationPolicy();

        verify(mZenModeHelper).setNotificationPolicy(any(), eq(expectedPolicy), anyInt(), anyInt());
    }

    @Test
    public void testIsModeSyncSupported_requiresNoPermission() throws Exception {
        denyAllPermissions();

        mBinderService.isModeSyncSupported();
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncSupported_configEnabled() throws Exception {
        assertThat(mBinderService.isModeSyncSupported()).isTrue();
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncSupported_configDisabled() throws Exception {
        when(mResources.getBoolean(com.android.internal.R.bool.config_supportContextualModeSync))
                .thenReturn(false);
        startNewService();

        assertThat(mBinderService.isModeSyncSupported()).isFalse();
    }

    @DisableFlags({
        android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE,
        com.android.crossdevicesync.flags.Flags.FLAG_START_SYNC_SERVICE_ON_BOOT
    })
    @Test
    public void testIsModeSyncSupported_flagDisabled() throws Exception {
        assertThat(mBinderService.isModeSyncSupported()).isFalse();
    }

    @Test
    public void testIsModeSyncEnabled_forSelf_requiresNoPermission() throws Exception {
        denyAllPermissions();

        mBinderService.isModeSyncEnabled(mUserHandle);
    }

    @Test
    public void testIsModeSyncEnabled_forDifferentUser_requiresMultiUserPermission()
            throws Exception {
        mBinderService.isModeSyncEnabled(mSecondaryUserHandle);

        denyPermission(permission.INTERACT_ACROSS_USERS);

        assertThrows(SecurityException.class,
                () -> mBinderService.isModeSyncEnabled(mSecondaryUserHandle));
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncEnabled_configDisabled() throws Exception {
        when(mResources.getBoolean(com.android.internal.R.bool.config_supportContextualModeSync))
                .thenReturn(false);
        startNewService();
        Secure.putInt(mContentResolver, Secure.CONTEXTUAL_MODE_SYNC_ENABLED, 1);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isFalse();
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncEnabled_settingDisabled() throws Exception {
        Secure.putInt(mContentResolver, Secure.CONTEXTUAL_MODE_SYNC_ENABLED, 0);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isFalse();
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncEnabled_settingEnabled() throws Exception {
        Secure.putInt(mContentResolver, Secure.CONTEXTUAL_MODE_SYNC_ENABLED, 1);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isTrue();
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncEnabled_defaultEnabled() throws Exception {
        Secure.putString(mContentResolver, Secure.CONTEXTUAL_MODE_SYNC_ENABLED, null);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isTrue();
    }

    @DisableFlags({
        android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE,
        com.android.crossdevicesync.flags.Flags.FLAG_START_SYNC_SERVICE_ON_BOOT
    })
    @Test
    public void testIsModeSyncEnabled_flagDisabled() throws Exception {
        Secure.putInt(mContentResolver, Secure.CONTEXTUAL_MODE_SYNC_ENABLED, 1);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isFalse();
    }

    @Test
    public void testIsModeSyncEnabled_unknownUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.isModeSyncEnabled(UserHandle.of(1000)));
    }

    @Test
    public void testIsModeSyncEnabled_allUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.isModeSyncEnabled(UserHandle.ALL));
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testIsModeSyncEnabled_currentUser() throws Exception {
        Secure.putInt(mContentResolver, Secure.CONTEXTUAL_MODE_SYNC_ENABLED, 1);

        assertThat(mBinderService.isModeSyncEnabled(UserHandle.CURRENT)).isTrue();
    }

    @Test
    public void testSetModeSyncEnabled_requiresWriteSecureSettingsPermission() throws Exception {
        denyPermission(permission.INTERACT_ACROSS_USERS);

        mBinderService.setModeSyncEnabled(mUserHandle, true);

        denyPermission(permission.WRITE_SECURE_SETTINGS);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.setModeSyncEnabled(mUserHandle, true));
    }

    @Test
    public void testSetModeSyncEnabled_differentUser_requiresMultiUserPermission()
            throws Exception {
        mBinderService.setModeSyncEnabled(mSecondaryUserHandle, true);

        denyPermission(permission.INTERACT_ACROSS_USERS);

        assertThrows(SecurityException.class,
                () -> mBinderService.setModeSyncEnabled(mSecondaryUserHandle, true));
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testSetModeSyncEnabled() throws Exception {
        mBinderService.setModeSyncEnabled(mUserHandle, true);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isTrue();

        mBinderService.setModeSyncEnabled(mUserHandle, false);

        assertThat(mBinderService.isModeSyncEnabled(mUserHandle)).isFalse();
    }

    @Test
    public void testSetModeSyncEnabled_unknownUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.setModeSyncEnabled(UserHandle.of(1000), true));
    }

    @Test
    public void testSetModeSyncEnabled_allUser() {
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.setModeSyncEnabled(UserHandle.ALL, true));
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testSetModeSyncEnabled_currentUser() throws Exception {
        mBinderService.setModeSyncEnabled(UserHandle.CURRENT, true);

        assertThat(mBinderService.isModeSyncEnabled(UserHandle.CURRENT)).isTrue();
    }

    @Test
    public void testGetModes_requiresModesPermission() throws Exception {
        // INTERACT_ACROSS_USERS permission should not be required.
        denyPermission(permission.INTERACT_ACROSS_USERS);

        mBinderService.getModes(mUserHandle);

        denyPermission(permission.MANAGE_CONTEXTUAL_MODES);

        assertThrows(SecurityException.class, () -> mBinderService.getModes(mUserHandle));
    }

    @Test
    public void testGetModes_differentUser_requiresMultiUserPermission() throws Exception {
        mBinderService.getModes(mSecondaryUserHandle);

        denyPermission(permission.INTERACT_ACROSS_USERS);

        assertThrows(SecurityException.class, () -> mBinderService.getModes(mSecondaryUserHandle));
    }

    @Test
    public void testGetModes() throws Exception {
        mModesInteractor
                .setManualZenRuleActive(/* isActive= */ true)
                .setAutomaticZenRuleActive(
                        "id", TYPE_THEATER, /* isActive= */ true)
                .commit();
        mSecondaryModesInteractor
                .setAutomaticZenRuleActive(
                        "id", TYPE_THEATER, /* isActive= */ false)
                .commit();
        // User 3 has no modes.

        // Verify user1 modes.
        List<ContextualMode> modes1 = mBinderService.getModes(mUserHandle);
        if (refactorModesCode()) {
            // manual + added mode + default schedule mode
            assertThat(modes1).hasSize(3);
        } else {
            assertThat(modes1).hasSize(2);
        }
        verifyHasMode(modes1, TYPE_MANUAL_DO_NOT_DISTURB, STATE_ACTIVE);
        verifyHasMode(modes1, TYPE_THEATER, STATE_ACTIVE);

        // Verify user2 modes.
        List<ContextualMode> modes2 = mBinderService.getModes(mSecondaryUserHandle);
        if (refactorModesCode()) {
            // manual + added mode + default schedule mode
            assertThat(modes2).hasSize(3);
        } else {
            assertThat(modes2).hasSize(2);
        }
        verifyHasMode(modes2, TYPE_MANUAL_DO_NOT_DISTURB, STATE_INACTIVE);
        verifyHasMode(modes2, TYPE_THEATER, STATE_INACTIVE);

        // Verify user3 hsa no modes.
        assertThat(mBinderService.getModes(mTertiaryUserHandle)).isEmpty();

        // Verify accessing current user modes.
        List<ContextualMode> modesCurrent = mBinderService.getModes(mSecondaryUserHandle);
        assertThat(modesCurrent).isEqualTo(modes2);

        // Verify that a non-existing user will throw.
        assertThrows(
                IllegalArgumentException.class, () -> mBinderService.getModes(UserHandle.of(1000)));

        // Verify that accessing USER_ALL will throw.
        assertThrows(IllegalArgumentException.class, () -> mBinderService.getModes(UserHandle.ALL));
    }

    @Test
    public void testMutateModes_requiresModesPermission() throws Exception {
        ContextualModesMutation mutation = new ContextualModesMutation.Builder().build();
        // INTERACT_ACROSS_USERS permission should not be required.
        denyPermission(permission.INTERACT_ACROSS_USERS);

        mBinderService.mutateModes(mUserHandle, mutation);

        denyPermission(permission.MANAGE_CONTEXTUAL_MODES);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.mutateModes(mUserHandle, mutation));
    }

    @Test
    public void testMutateModes_differentUser_requiresMultiUserPermission() throws Exception {
        ContextualModesMutation mutation = new ContextualModesMutation.Builder().build();

        mBinderService.mutateModes(mSecondaryUserHandle, mutation);

        denyPermission(permission.INTERACT_ACROSS_USERS);

        assertThrows(SecurityException.class,
                () -> mBinderService.mutateModes(mSecondaryUserHandle, mutation));
    }

    @Test
    public void testMutateModes_modesUpdated() throws Exception {
        ContextualMode manualDnd =
                new ContextualMode.Builder("manual")
                        .setType(TYPE_MANUAL_DO_NOT_DISTURB)
                        .setState(STATE_ACTIVE)
                        .build();
        // Initial mode has BTM.
        mModesInteractor.setAutomaticZenRuleActive("id2", TYPE_BEDTIME, true)
                .commit();

        ContextualMode btm =
                new ContextualMode.Builder(mModesInteractor.mIdMap.get("id2"))
                        .setType(TYPE_BEDTIME)
                        .setState(STATE_INACTIVE)
                        .build();
        ContextualModesMutation mutation =
                new ContextualModesMutation.Builder()
                        .addUpdatedMode(manualDnd)
                        .addUpdatedMode(btm)
                        .build();

        mBinderService.mutateModes(mUserHandle, mutation);

        // Verify modes are changed.
        if (refactorModesCode()) {
            runAsSystemUi(() ->
                    assertThat(mBinderService.getZenModeConfig().manualRule.isActive()).isTrue());
            assertThat(mBinderService.getAutomaticZenRuleState(btm.getId())).isNotEqualTo(
                    STATE_TRUE);
        } else {
            verify(mNotificationManagerInternal).setManualZenRuleActive(mUserHandle, true);
            verify(mNotificationManagerInternal).setAutomaticZenRuleActive(
                    mUserHandle, btm.getId(), false);
        }
    }

    @Test
    public void testMutateModes_updateNonExistingMode_throwsException() {
        ContextualMode btm =
                new ContextualMode.Builder("id")
                        .setType(TYPE_BEDTIME)
                        .setState(STATE_INACTIVE)
                        .build();
        ContextualModesMutation mutation =
                new ContextualModesMutation.Builder().addUpdatedMode(btm).build();

        // User has no BTM, so update will fail.
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.mutateModes(mUserHandle, mutation));
    }

    @Test
    public void testMutateModes_illegalUser() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mBinderService.mutateModes(UserHandle.of(1000),
                                new ContextualModesMutation.Builder().build()));

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mBinderService.mutateModes(
                                UserHandle.ALL, new ContextualModesMutation.Builder().build()));
    }

    @Test
    public void testMutateModes_modeTypeMismatch_throwsException() {
        ContextualMode btm =
                new ContextualMode.Builder("id")
                        .setType(TYPE_BEDTIME)
                        .setState(STATE_INACTIVE)
                        .build();
        ContextualModesMutation mutation =
                new ContextualModesMutation.Builder().addUpdatedMode(btm).build();
        // Same id but type is different.
        mModesInteractor.setAutomaticZenRuleActive(btm.getId(), TYPE_DRIVING, true).commit();

        assertThrows(IllegalArgumentException.class,
                () -> mBinderService.mutateModes(mUserHandle, mutation));
    }

    @Test
    public void testMutateModes_updateStateToUnknown_throwsException() {
        ContextualMode manaulDnd =
                new ContextualMode.Builder("id")
                        .setType(TYPE_MANUAL_DO_NOT_DISTURB)
                        .setState(STATE_UNKNOWN)
                        .build();
        ContextualModesMutation mutation =
                new ContextualModesMutation.Builder().addUpdatedMode(manaulDnd).build();

        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.mutateModes(mUserHandle, mutation));
    }

    @Test
    public void testMutateModes_duplicateId_throwsException() {
        ContextualModesMutation mutation =
                new ContextualModesMutation.Builder()
                        .addUpdatedMode(
                                new ContextualMode.Builder("id")
                                        .setType(TYPE_MANUAL_DO_NOT_DISTURB)
                                        .setState(STATE_ACTIVE)
                                        .build())
                        .addUpdatedMode(
                                new ContextualMode.Builder("id")
                                        .setType(TYPE_MANUAL_DO_NOT_DISTURB)
                                        .setState(STATE_ACTIVE)
                                        .build())
                        .build();

        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.mutateModes(mUserHandle, mutation));
    }

    @Test
    public void testMutateModes_userHasNoZenMode_throwsException() {
        // Updating DND will fail.
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        mBinderService.mutateModes(
                                mTertiaryUserHandle,
                                new ContextualModesMutation.Builder()
                                        .addUpdatedMode(
                                                new ContextualMode.Builder("id")
                                                        .setType(TYPE_MANUAL_DO_NOT_DISTURB)
                                                        .setState(STATE_ACTIVE)
                                                        .build())
                                        .build()));
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testRegisterModeSyncListener_forSelf_requiresNoPermission() throws Exception {
        denyAllPermissions();

        mBinderService.registerModeSyncListener(UserHandle.SYSTEM, new TestModeSyncListener());
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testRegisterModeSyncListener_forDifferentUser_requiresMultiUserPermission()
            throws Exception {
        mBinderService.registerModeSyncListener(mSecondaryUserHandle, new TestModeSyncListener());

        denyPermission(permission.INTERACT_ACROSS_USERS);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.registerModeSyncListener(
                        mSecondaryUserHandle, new TestModeSyncListener()));
    }

    @Test
    public void testUnregisterModeSyncListener_requiresNoPermission() throws Exception {
        denyAllPermissions();

        mBinderService.unregisterModeSyncListener(new TestModeSyncListener());
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testModeSyncEnabledListener() throws Exception {
        TestModeSyncListener listener = new TestModeSyncListener();

        mBinderService.registerModeSyncListener(mUserHandle, listener);
        assertThat(listener.mEnabled).isNull();

        mBinderService.setModeSyncEnabled(mUserHandle, true);
        assertThat(listener.mEnabled).isTrue();

        mBinderService.setModeSyncEnabled(mUserHandle, false);
        assertThat(listener.mEnabled).isFalse();

        mBinderService.unregisterModeSyncListener(listener);
        mBinderService.setModeSyncEnabled(mUserHandle, true);
        assertThat(listener.mEnabled).isFalse();
    }

    @DisableFlags({
        android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE,
        com.android.crossdevicesync.flags.Flags.FLAG_START_SYNC_SERVICE_ON_BOOT
    })
    @Test
    public void testModeSyncEnabledListener_flagDisabled() throws Exception {
        TestModeSyncListener listener = new TestModeSyncListener();

        mBinderService.registerModeSyncListener(mUserHandle, listener);
        assertThat(listener.mEnabled).isNull();

        mBinderService.setModeSyncEnabled(mUserHandle, true);
        assertThat(listener.mEnabled).isNull();

        mBinderService.setModeSyncEnabled(mUserHandle, false);
        assertThat(listener.mEnabled).isNull();
    }

    @EnableFlags(android.companion.Flags.FLAG_START_CDM_SYNC_SERVICE)
    @Test
    public void testModeSyncEnabledListener_illegalUser() {
        TestModeSyncListener listener = new TestModeSyncListener();

        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.registerModeSyncListener(UserHandle.of(1000), listener));
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.registerModeSyncListener(UserHandle.ALL, listener));
    }

    @Test
    public void testRegisterModeListener_requiresModesPermission() throws Exception {
        TestModeListener listener = new TestModeListener();
        // INTERACT_ACROSS_USERS permission should not be required.
        denyPermission(permission.INTERACT_ACROSS_USERS);

        mBinderService.registerModeListener(mUserHandle, listener);

        denyPermission(permission.MANAGE_CONTEXTUAL_MODES);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.registerModeListener(mUserHandle, listener));
    }

    @Test
    public void testRegisterModeListener_forDifferentUser_requiresMultiUserPermission()
            throws Exception {
        TestModeListener listener = new TestModeListener();

        mBinderService.registerModeListener(mUserHandle, listener);

        denyPermission(permission.INTERACT_ACROSS_USERS);

        assertThrows(SecurityException.class,
                () -> mBinderService.registerModeListener(mSecondaryUserHandle, listener));
    }

    @Test
    public void testUnregisterModeListener_requiresPermission() throws Exception {
        TestModeListener listener = new TestModeListener();

        mBinderService.unregisterModeListener(listener);

        denyPermission(permission.MANAGE_CONTEXTUAL_MODES);

        assertThrows(
                SecurityException.class, () -> mBinderService.unregisterModeListener(listener));
    }

    @Test
    public void testModeListener_modeChanged() throws Exception {
        TestModeListener l1 = new TestModeListener();
        TestModeListener l2 = new TestModeListener();

        mBinderService.registerModeListener(mUserHandle, l1);
        mBinderService.registerModeListener(mSecondaryUserHandle, l2);
        assertThat(l1.mChangeCallbackCount).isEqualTo(0);
        assertThat(l1.mRemoveCallbackCount).isEqualTo(0);
        assertThat(l2.mChangeCallbackCount).isEqualTo(0);
        assertThat(l2.mRemoveCallbackCount).isEqualTo(0);

        // User 1 enables DND.
        mModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();
        assertThat(l1.mChangeCallbackCount).isEqualTo(1);
        assertThat(l2.mChangeCallbackCount).isEqualTo(0);
        verifyHasMode(l1.mModes, TYPE_MANUAL_DO_NOT_DISTURB, STATE_ACTIVE);

        // User 2 enables DND.
        mSecondaryModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();
        assertThat(l1.mChangeCallbackCount).isEqualTo(1);
        assertThat(l2.mChangeCallbackCount).isEqualTo(1);
        verifyHasMode(l2.mModes, TYPE_MANUAL_DO_NOT_DISTURB, STATE_ACTIVE);
    }

    @Test
    public void testModeListener_modeAddedThenChanged() throws Exception {
        TestModeListener l1 = new TestModeListener();
        TestModeListener l2 = new TestModeListener();
        ModesInteractor mocker1 = mModesInteractor;
        ModesInteractor mocker2 = mSecondaryModesInteractor;
        mBinderService.registerModeListener(mUserHandle, l1);
        mBinderService.registerModeListener(mSecondaryUserHandle, l2);

        // User 1 adds a time.
        mocker1.setAutomaticZenRuleActive("id", TYPE_SCHEDULE_TIME, /* isActive= */ false).commit();

        assertThat(l1.mChangeCallbackCount).isEqualTo(1);
        assertThat(l2.mChangeCallbackCount).isEqualTo(0);
        verifyHasMode(l1.mModes, TYPE_SCHEDULE_TIME, STATE_INACTIVE);

        // User 1 adds Driving mode.
        mocker1.setAutomaticZenRuleActive("id2", TYPE_DRIVING, /* isActive= */ true).commit();

        if (refactorModesCode()) {
            // 'id' added, 'id2' added, 'id2' made active
            assertThat(l1.mChangeCallbackCount).isEqualTo(3);
        } else {
            // when mocked, adding and making active are done in the same "action"
            assertThat(l1.mChangeCallbackCount).isEqualTo(2);
        }
        assertThat(l2.mChangeCallbackCount).isEqualTo(0);
        verifyHasMode(l1.mModes, TYPE_DRIVING, STATE_ACTIVE);

        // User 2 adds time.
        mocker2.setAutomaticZenRuleActive("id", TYPE_SCHEDULE_TIME, /* isActive= */ true).commit();

        if (refactorModesCode()) {
            assertThat(l1.mChangeCallbackCount).isEqualTo(3);
            // "id" added, "id" made active
            assertThat(l2.mChangeCallbackCount).isEqualTo(2);
        } else {
            // when mocked, adding and making active are done in the same "action"
            assertThat(l1.mChangeCallbackCount).isEqualTo(2);
            assertThat(l2.mChangeCallbackCount).isEqualTo(1);
        }
        verifyHasMode(l2.mModes, TYPE_SCHEDULE_TIME, STATE_ACTIVE);

        // User 2 disables time.
        mocker2.setAutomaticZenRuleActive("id", TYPE_SCHEDULE_TIME, /* isActive= */ false).commit();

        if (refactorModesCode()) {
            assertThat(l1.mChangeCallbackCount).isEqualTo(3);
            assertThat(l2.mChangeCallbackCount).isEqualTo(3);
        } else {
            assertThat(l1.mChangeCallbackCount).isEqualTo(2);
            assertThat(l2.mChangeCallbackCount).isEqualTo(2);
        }
        verifyHasMode(l2.mModes, TYPE_SCHEDULE_TIME, STATE_INACTIVE);
    }

    @Test
    // updates from zen system aren't actually batched, so this isn't valid when using real objects
    @DisableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testModeListener_batchUpdate() throws Exception {
        TestModeListener l = new TestModeListener();
        mBinderService.registerModeListener(mContext.getUser(), l);

        mModesInteractor
                .setManualZenRuleActive(/* isActive= */ true)
                .setAutomaticZenRuleActive("btm", TYPE_BEDTIME, /* isActive= */ false)
                .setAutomaticZenRuleActive("driving", TYPE_DRIVING, /* isActive= */ true)
                .commit();

        assertThat(l.mChangeCallbackCount).isEqualTo(1);
        assertThat(l.mModes).hasSize(3);
        verifyHasMode(l.mModes, TYPE_MANUAL_DO_NOT_DISTURB, STATE_ACTIVE);
        verifyHasMode(l.mModes, TYPE_BEDTIME, STATE_INACTIVE);
        verifyHasMode(l.mModes, TYPE_DRIVING, STATE_ACTIVE);
    }

    @Test
    public void testModeListener_modeRemoved() throws Exception {
        when(mUserManagerInternal.getProfileIds(anyInt(), anyBoolean())).thenReturn(
                new int[] {mUserId});
        TestModeListener l = new TestModeListener();
        mBinderService.registerModeListener(mUserHandle, l);
        ModesInteractor interactor =
                mModesInteractor
                        .setManualZenRuleActive(/* isActive= */ true)
                        .setAutomaticZenRuleActive(
                                "cal", TYPE_SCHEDULE_CALENDAR, /* isActive= */ false)
                        .setAutomaticZenRuleActive("driving", TYPE_DRIVING, /* isActive= */ true)
                        .commit();
        assertThat(l.mRemoveCallbackCount).isEqualTo(0);
        String calId = interactor.mIdMap.get("cal");
        String drivingId = interactor.mIdMap.get("driving");

        interactor.removeAutomaticZenMode("cal").commit();
        assertThat(l.mRemoveCallbackCount).isEqualTo(1);
        assertThat(l.mRemovedModes).contains(calId);

        interactor.removeAutomaticZenMode("driving").commit();
        assertThat(l.mRemoveCallbackCount).isEqualTo(2);
        assertThat(l.mRemovedModes).contains(drivingId);
    }

    @Test
    public void testModeListener_zenModeConfigDeleted() throws Exception {
        if (refactorModesCode()) {
            String dndId = mBinderService.getModes(mSecondaryUserHandle).get(0).getId();
            TestModeListener l = new TestModeListener();
            mBinderService.registerModeListener(mSecondaryUserHandle, l);
            assertThat(l.mRemoveCallbackCount).isEqualTo(0);

            final Intent intent = new Intent(ACTION_USER_REMOVED);
            Bundle extras = new Bundle();
            extras.putInt(EXTRA_USER_HANDLE, mSecondaryUserHandle.getIdentifier());
            intent.putExtras(extras);

            mService.mUserIntentReceiver.onReceive(mContext, intent);


            // manual dnd and the default rule
            assertThat(l.mRemoveCallbackCount).isEqualTo(2);

            assertThat(l.mRemovedModes).contains(dndId);
        } else {
            String dndId = mBinderService.getModes(mContext.getUser()).get(0).getId();
            TestModeListener l = new TestModeListener();
            mBinderService.registerModeListener(mContext.getUser(), l);
            assertThat(l.mRemoveCallbackCount).isEqualTo(0);

            // Simulate config removal.
            when(mNotificationManagerInternal.hasZenModeConfig(mContext.getUser()))
                    .thenReturn(false);
            triggerZenConfigChanged(mContext.getUser());

            assertThat(l.mRemoveCallbackCount).isEqualTo(1);
            assertThat(l.mRemovedModes).contains(dndId);
        }
    }

    @Test
    public void testModeListener_illegalUser() {
        TestModeListener l = new TestModeListener();

        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.registerModeListener(UserHandle.of(1000), l));
        assertThrows(
                IllegalArgumentException.class,
                () -> mBinderService.registerModeListener(UserHandle.ALL, l));
    }

    @Test
    public void testModeListener_currentUser() throws Exception {
        TestModeListener l = new TestModeListener();
        mBinderService.registerModeListener(UserHandle.CURRENT, l);
        assertThat(l.mChangeCallbackCount).isEqualTo(0);
        assertThat(l.mRemoveCallbackCount).isEqualTo(0);

        mModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();

        assertThat(l.mChangeCallbackCount).isEqualTo(1);
        verifyHasMode(l.mModes, TYPE_MANUAL_DO_NOT_DISTURB, STATE_ACTIVE);
    }

    @Test
    public void testUnregisterModeListener_noNewCallbacks() throws Exception {
        TestModeListener l = new TestModeListener();
        mBinderService.registerModeListener(UserHandle.CURRENT, l);
        mBinderService.unregisterModeListener(l);

        mModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();

        assertThat(l.mChangeCallbackCount).isEqualTo(0);
    }

    @Test
    public void testRegisterModeListenerAndGetMode_listenerNotReceivingCallback() throws Exception {
        // Starts with DND ON.
        mModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();
        TestModeListener listener = new TestModeListener();
        mBinderService.registerModeListener(mUserHandle, listener);

        // Get modes.
        List<ContextualMode> actualModes = mBinderService.getModes(mUserHandle);
        if (refactorModesCode()) {
            assertThat(actualModes).hasSize(2);
            assertThat(actualModes.get(0).getId()).isEqualTo(ZenModeConfig.MANUAL_RULE_ID);
            assertThat(actualModes.get(1).getId()).isEqualTo(
                    ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);
        } else {
            assertThat(mBinderService.getModes(mContext.getUser())).hasSize(1);
        }

        // Verify that listener is not triggered.
        assertThat(listener.mChangeCallbackCount).isEqualTo(0);
        assertThat(listener.mRemoveCallbackCount).isEqualTo(0);
    }

    @Test
    public void testGetModeAndRegisterModeListener_listenerNotReceivingCallback() throws Exception {
        // Starts with DND ON.
        mModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();
        // Trigger a getter call.
        List<ContextualMode> actualModes = mBinderService.getModes(mUserHandle);
        if (refactorModesCode()) {
            assertThat(actualModes).hasSize(2);
            assertThat(actualModes.get(0).getId()).isEqualTo(ZenModeConfig.MANUAL_RULE_ID);
            assertThat(actualModes.get(1).getId()).isEqualTo(
                    ZenModeConfig.EVERY_NIGHT_DEFAULT_RULE_ID);
        } else {
            assertThat(mBinderService.getModes(mContext.getUser())).hasSize(1);
        }

        // Register listener.
        TestModeListener listener = new TestModeListener();
        mBinderService.registerModeListener(mUserHandle, listener);

        // Verify that listener is not triggered.
        assertThat(listener.mChangeCallbackCount).isEqualTo(0);
        assertThat(listener.mRemoveCallbackCount).isEqualTo(0);
    }

    @Test
    public void testRegisterModeListener_listenerNotReceivingCallback() throws Exception {
        // Starts with DND ON.
        mModesInteractor.setManualZenRuleActive(/* isActive= */ true).commit();

        // Register listener.
        TestModeListener listener = new TestModeListener();
        mBinderService.registerModeListener(mUserHandle, listener);

        // Verify that listener is not triggered.
        assertThat(listener.mChangeCallbackCount).isEqualTo(0);
        assertThat(listener.mRemoveCallbackCount).isEqualTo(0);
    }

    private void startNewService() {
        mService = new ContextualModeManagerService(
                mContext, mPermissionEnforcer, mResources, mContentResolver, Runnable::run,
                mTestableLooper.getLooper());
        spyOn(mService);
        mService.onStart();
        mService.mBroadcastsHandler = new Handler(mTestableLooper.getLooper());
        mBinderService = mService.getBinderService();
        mInternalService = mService.getInternalService();
    }

    private void denyPermission(String permission) {
        doThrow(SecurityException.class)
                .when(mPermissionEnforcer)
                .enforcePermission(eq(permission), anyInt(), anyInt());
    }

    private void denyAllPermissions() {
        doThrow(SecurityException.class)
                .when(mPermissionEnforcer)
                .enforcePermission(anyString(), anyInt(), anyInt());
    }

    private void verifyHasMode(List<ContextualMode> modes, int type, int state) {
        Set<String> ids = new HashSet<>();
        for (ContextualMode mode : modes) {
            assertThat(mode.getId()).isNotNull();
            assertThat(ids.add(mode.getId())).isTrue();
            if (mode.getType() == type && mode.getState() == state) {
                return;
            }
        }
        fail();
    }

    private NotificationManager.Policy getSplitSoundVibrationNotificationPolicy() {
        return new NotificationManager.Policy(
                0, 0, 0,
                NotificationManager.Policy.SUPPRESSED_EFFECTS_UNSET,
                NotificationManager.Policy.STATE_UNSET,
                NotificationManager.Policy.CONVERSATION_SENDERS_UNSET,
                0, 0 // sound and vibration
        );
    }

    protected ApplicationInfo getApplicationInfo(String pkg, int uid) {
        final ApplicationInfo applicationInfo = new ApplicationInfo();
        applicationInfo.packageName = pkg;
        applicationInfo.uid = uid;
        applicationInfo.sourceDir = mContext.getApplicationInfo().sourceDir;
        switch (pkg) {
            case PKG_N_MR1:
                applicationInfo.targetSdkVersion = Build.VERSION_CODES.N_MR1;
                break;
            case PKG_O:
                applicationInfo.targetSdkVersion = Build.VERSION_CODES.O;
                break;
            case PKG_P:
                applicationInfo.targetSdkVersion = Build.VERSION_CODES.P;
                break;
            case PKG_R:
                applicationInfo.targetSdkVersion = Build.VERSION_CODES.R;
                break;
            default:
                applicationInfo.targetSdkVersion = Build.VERSION_CODES.CUR_DEVELOPMENT;
                break;
        }
        return applicationInfo;
    }

    private void triggerZenConfigChanged(UserHandle user) {
        ArgumentCaptor<ZenModeHelper.Callback> captor =
                ArgumentCaptor.forClass(ZenModeHelper.Callback.class);
        try {
            verify(mNotificationManagerInternal, atLeastOnce())
                    .addZenModeCallback(captor.capture());
            captor.getValue().onConfigChanged(user);
        } catch (Throwable t) {
            // Do nothing.
        }
    }

    private class ModesInteractor {
        private final UserHandle mUser;
        private final Map<String, Pair<AutomaticZenRule, Boolean>> mAutomaticZenRuleStates =
                new HashMap<>();
        final Map<String, String> mIdMap = new HashMap<>();
        private boolean mManualZenRuleActive;

        ModesInteractor(UserHandle user) {
            mUser = user;
            mIdMap.put(EVERY_NIGHT_DEFAULT_RULE_ID, EVERY_NIGHT_DEFAULT_RULE_ID);
        }

        ModesInteractor setManualZenRuleActive(boolean isActive) {
            mManualZenRuleActive = isActive;
            return this;
        }

        ModesInteractor setAutomaticZenRuleActive(String id, int type, boolean isActive) {
            AutomaticZenRule rule =
                    new AutomaticZenRule(
                            "name",
                            /* owner= */ null,
                            /* configurationActivity= */ new ComponentName(mPkg,
                            AutomaticZenRuleActivity.class.getCanonicalName()),
                            /* conditionId= */ Uri.EMPTY,
                            /* policy= */ null,
                            /* interruptionFilter= */ INTERRUPTION_FILTER_PRIORITY,
                            /* enabled= */ true);
            rule.setType(type);
            return setAutomaticZenRuleActive(id, rule, isActive);
        }

        ModesInteractor setAutomaticZenRuleActive(String id, AutomaticZenRule rule,
                boolean isActive) {
            Pair<AutomaticZenRule, Boolean> pair = Pair.create(rule, isActive);
            mAutomaticZenRuleStates.put(id, pair);
            return this;
        }

        ModesInteractor removeAutomaticZenMode(String id) {
            mAutomaticZenRuleStates.remove(id);
            mIdMap.remove(id);
            return this;
        }

        ModesInteractor commit() {
            int callingUid = UserHandle.getUid(mUser.getIdentifier(), UserHandle.getAppId(mUid));
            if (!refactorModesCode()) {
                when(mNotificationManagerInternal.hasZenModeConfig(mUser)).thenReturn(true);
                when(mNotificationManagerInternal.isManualZenRuleActive(mUser))
                        .thenReturn(mManualZenRuleActive);
            }
            Map<String, AutomaticZenRule> ruleMap = new HashMap<>();
            for (var entry : mAutomaticZenRuleStates.entrySet()) {
                String id = entry.getKey();
                AutomaticZenRule rule = entry.getValue().first;
                boolean isActive = entry.getValue().second;
                if (refactorModesCode()) {
                    runAsSystem(() -> {
                        if (mZenModeHelper.getAutomaticZenRule(
                                mUser, mIdMap.get(id), mUid) == null) {
                            String realId = mZenModeHelper.addAutomaticZenRule(mUser, mPkg,
                                    rule, ORIGIN_SYSTEM, "addAutomaticZenRule", callingUid);
                            mIdMap.put(id, realId);
                        } else {
                            mZenModeHelper.updateAutomaticZenRule(mUser, mIdMap.get(id), rule,
                                    ORIGIN_SYSTEM, "test", callingUid);
                        }
                    });

                    runAsSystem(() -> mZenModeHelper.setAutomaticZenRuleState(mUser, mIdMap.get(id),
                            new Condition(Uri.EMPTY, "", isActive ? STATE_TRUE : STATE_FALSE),
                            ORIGIN_SYSTEM, callingUid));
                } else {
                    mIdMap.put(id, id);
                    ruleMap.put(id, rule);
                    when(mNotificationManagerInternal.isAutomaticZenRuleActive(mUser, id))
                            .thenReturn(isActive);
                }
            }
            if (refactorModesCode()) {
                runAsSystem(() -> {
                    Map<String, AutomaticZenRule> currentRules =
                            mZenModeHelper.getAutomaticZenRules(mUser, callingUid);
                    for (String id : currentRules.keySet()) {
                        if (!mIdMap.containsValue(id)) {
                            mZenModeHelper.removeAutomaticZenRule(
                                    mUser, id, ORIGIN_SYSTEM, "test", callingUid);
                        }
                    }
                });
                boolean currentManualModeActivation =
                        mZenModeHelper.getManualZenMode(mUser) == ZEN_MODE_OFF
                                ? false
                                : true;
                if (mManualZenRuleActive != currentManualModeActivation) {
                    runAsSystem(() -> mZenModeHelper.setManualZenMode(mUser,
                            mManualZenRuleActive ? ZEN_MODE_IMPORTANT_INTERRUPTIONS : ZEN_MODE_OFF,
                            null, ORIGIN_SYSTEM, "commit", "android", 1000));
                }
            } else {
                when(mNotificationManagerInternal.getAutomaticZenRules(mUser)).thenReturn(ruleMap);
                when(mUserManagerInternal.exists(mUser.getIdentifier())).thenReturn(true);

                triggerZenConfigChanged(mUser);
            }

            return this;
        }
    }

    private static class TestModeSyncListener extends IContextualModeSyncListener.Stub {
        @Nullable Boolean mEnabled;

        @Override
        public void onModeSyncEnabledChanged(boolean enabled) {
            mEnabled = enabled;
        }
    }

    private static class TestModeListener extends IContextualModeListener.Stub {
        final Set<String> mRemovedModes = new HashSet<>();
        @Nullable List<ContextualMode> mModes;
        int mChangeCallbackCount;
        int mRemoveCallbackCount;

        @Override
        public void onModesChanged(List<ContextualMode> modes) {
            mModes = modes;
            mChangeCallbackCount++;
        }

        @Override
        public void onModeRemoved(String modeId) {
            mRemovedModes.add(modeId);
            mRemoveCallbackCount++;
        }
    }

    static Intent eqIntent(Intent wanted) {
        return argThat(
                new ArgumentMatcher<Intent>() {
                    @Override
                    public boolean matches(Intent argument) {
                        return wanted.filterEquals(argument)
                                && wanted.getFlags() == argument.getFlags()
                                && equalBundles(wanted.getExtras(), argument.getExtras());
                    }

                    @Override
                    public String toString() {
                        return wanted.toString();
                    }

                    private boolean equalBundles(Bundle one, Bundle two) {
                        if (one == null && two == null) {
                            return true;
                        }
                        if ((one == null) != (two == null)) {
                            return false;
                        }
                        if (one.size() != two.size()) {
                            return false;
                        }

                        HashSet<String> setOne = new HashSet<>(one.keySet());
                        setOne.addAll(two.keySet());

                        for (String key : setOne) {
                            if (!one.containsKey(key) || !two.containsKey(key)) {
                                return false;
                            }

                            Object valueOne = one.get(key);
                            Object valueTwo = two.get(key);
                            if (valueOne instanceof Bundle
                                    && valueTwo instanceof Bundle
                                    && !equalBundles((Bundle) valueOne, (Bundle) valueTwo)) {
                                return false;
                            } else if (valueOne == null) {
                                if (valueTwo != null) {
                                    return false;
                                }
                            } else if (!valueOne.equals(valueTwo)) {
                                return false;
                            }
                        }
                        return true;
                    }
                });
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetDndAccessForUser() {
        UserHandle user = UserHandle.of(mContext.getUserId() + 10);
        ComponentName c = ComponentName.unflattenFromString("package/Component");
        runAsSystem(() -> mBinderService.setNotificationPolicyAccessGrantedForUser(
                c.getPackageName(), user.getIdentifier(), true));

        verify(mContext, times(1)).sendBroadcastAsUser(any(), eq(user), any());
        verify(mConditionProviders, times(1)).setPackageOrComponentEnabled(
                c.getPackageName(), user.getIdentifier(), true, true);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetDndAccess() {
        ComponentName c = ComponentName.unflattenFromString("package/Component");

        runAsSystem(() ->
                mBinderService.setNotificationPolicyAccessGranted(c.getPackageName(), true));

        verify(mConditionProviders, times(1)).setPackageOrComponentEnabled(
                c.getPackageName(), mContext.getUserId(), true, true);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetDndAccess_onLowRam() {
        Mockito.clearInvocations(mConditionProviders);
        when(mActivityManager.isLowRamDevice()).thenReturn(true);
        ComponentName c = ComponentName.unflattenFromString("package/Component");
        runAsSystem(() ->
                mBinderService.setNotificationPolicyAccessGranted(c.getPackageName(), true));

        verify(mConditionProviders).setPackageOrComponentEnabled(
                anyString(), anyInt(), anyBoolean(), anyBoolean());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetDndAccess_doesNothingOnLowRam_exceptWatch() {
        when(mPackageManager.hasSystemFeature(FEATURE_WATCH)).thenReturn(true);
        when(mActivityManager.isLowRamDevice()).thenReturn(true);
        ComponentName c = ComponentName.unflattenFromString("package/Component");

        runAsSystem(() ->
                mBinderService.setNotificationPolicyAccessGranted(c.getPackageName(), true));

        verify(mConditionProviders, times(1)).setPackageOrComponentEnabled(
                c.getPackageName(), mContext.getUserId(), true, true);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetNotificationPolicy_preP_setOldFields() {
        NotificationManager.Policy userPolicy =
                new NotificationManager.Policy(0, 0, 0, SUPPRESSED_EFFECT_BADGE);
        mZenModeHelper.setNotificationPolicy(mUserHandle, userPolicy, ORIGIN_SYSTEM, mUid);

        NotificationManager.Policy appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_SCREEN_OFF);

        int expected = SUPPRESSED_EFFECT_BADGE
                | SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_SCREEN_OFF
                | SUPPRESSED_EFFECT_PEEK | SUPPRESSED_EFFECT_LIGHTS
                | SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
        int actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, O_MR1);

        assertEquals(expected, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetNotificationPolicy_preP_setNewFields() {
        NotificationManager.Policy userPolicy =
                new NotificationManager.Policy(0, 0, 0, SUPPRESSED_EFFECT_BADGE);
        mZenModeHelper.setNotificationPolicy(mUserHandle, userPolicy, ORIGIN_SYSTEM, mUid);

        NotificationManager.Policy appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_NOTIFICATION_LIST);

        int expected = SUPPRESSED_EFFECT_BADGE;
        int actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, O_MR1);

        assertEquals(expected, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetNotificationPolicy_preP_setOldNewFields() {
        NotificationManager.Policy userPolicy =
                new NotificationManager.Policy(0, 0, 0, SUPPRESSED_EFFECT_BADGE);
        mZenModeHelper.setNotificationPolicy(mUserHandle, userPolicy, ORIGIN_SYSTEM, mUid);

        NotificationManager.Policy appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_STATUS_BAR);

        int expected =
                SUPPRESSED_EFFECT_BADGE | SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_PEEK;
        int actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, O_MR1);

        assertEquals(expected, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetNotificationPolicy_P_setOldFields() {
        NotificationManager.Policy userPolicy =
                new NotificationManager.Policy(0, 0, 0, SUPPRESSED_EFFECT_BADGE);
        mZenModeHelper.setNotificationPolicy(mUserHandle, userPolicy, ORIGIN_SYSTEM, mUid);

        NotificationManager.Policy appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_SCREEN_OFF);

        int expected = SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_SCREEN_OFF
                | SUPPRESSED_EFFECT_PEEK | SUPPRESSED_EFFECT_AMBIENT
                | SUPPRESSED_EFFECT_LIGHTS | SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
        int actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, P);

        assertEquals(expected, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetNotificationPolicy_P_setNewFields() {
        NotificationManager.Policy userPolicy =
                new NotificationManager.Policy(0, 0, 0, SUPPRESSED_EFFECT_BADGE);
        mZenModeHelper.setNotificationPolicy(mUserHandle, userPolicy, ORIGIN_SYSTEM, mUid);

        NotificationManager.Policy appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_NOTIFICATION_LIST | SUPPRESSED_EFFECT_AMBIENT
                        | SUPPRESSED_EFFECT_LIGHTS | SUPPRESSED_EFFECT_FULL_SCREEN_INTENT);

        int expected = SUPPRESSED_EFFECT_NOTIFICATION_LIST | SUPPRESSED_EFFECT_SCREEN_OFF
                | SUPPRESSED_EFFECT_AMBIENT | SUPPRESSED_EFFECT_LIGHTS
                | SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
        int actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, P);

        assertEquals(expected, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testSetNotificationPolicy_P_setOldNewFields() {
        NotificationManager.Policy userPolicy =
                new NotificationManager.Policy(0, 0, 0, SUPPRESSED_EFFECT_BADGE);
        mZenModeHelper.setNotificationPolicy(mUserHandle, userPolicy, ORIGIN_SYSTEM, mUid);

        NotificationManager.Policy appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_STATUS_BAR);

        int expected =  SUPPRESSED_EFFECT_STATUS_BAR;
        int actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, P);

        assertEquals(expected, actual);

        appPolicy = new NotificationManager.Policy(0, 0, 0,
                SUPPRESSED_EFFECT_SCREEN_ON | SUPPRESSED_EFFECT_AMBIENT
                        | SUPPRESSED_EFFECT_LIGHTS | SUPPRESSED_EFFECT_FULL_SCREEN_INTENT);

        expected =  SUPPRESSED_EFFECT_SCREEN_OFF | SUPPRESSED_EFFECT_AMBIENT
                | SUPPRESSED_EFFECT_LIGHTS | SUPPRESSED_EFFECT_FULL_SCREEN_INTENT;
        actual = mService.calculateSuppressedVisualEffects(appPolicy, userPolicy, P);

        assertEquals(expected, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testClearData() {
        ArrayMap<Boolean, ArrayList<ComponentName>> changed = new ArrayMap<>();
        changed.put(true, new ArrayList<>());
        changed.put(false, new ArrayList<>());

        mInternalService.clearData("pkgName", 0);
        verify(mConditionProviders, times(1)).resetPackage(eq("pkgName"), eq(0));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAutomaticZenRuleValidation_policyFilterAgreement() throws Exception {
        ComponentName owner = new ComponentName(mPkg,
                AutomaticZenRuleActivity.class.getCanonicalName());
        ZenPolicy zenPolicy = new ZenPolicy.Builder().allowAlarms(true).build();
        boolean isEnabled = true;
        AutomaticZenRule badRule = new AutomaticZenRule("test", owner, owner, Uri.EMPTY,
                zenPolicy, NotificationManager.INTERRUPTION_FILTER_NONE, isEnabled);

        IllegalArgumentException expected = assertThrows(IllegalArgumentException.class,
                () -> mBinderService.addAutomaticZenRule(badRule, mContext.getPackageName(),
                        false));
        assertThat(expected).hasMessageThat().isEqualTo(
                "ZenPolicy is only applicable to INTERRUPTION_FILTER_PRIORITY filters");

        AutomaticZenRule goodRule = new AutomaticZenRule("test", null, owner, Uri.EMPTY,
                zenPolicy, NotificationManager.INTERRUPTION_FILTER_PRIORITY, isEnabled);
        mBinderService.addAutomaticZenRule(goodRule, mContext.getPackageName(), false);

        goodRule = new AutomaticZenRule("test", null, owner, Uri.EMPTY,
                null, NotificationManager.INTERRUPTION_FILTER_NONE, isEnabled);
        mBinderService.addAutomaticZenRule(goodRule, mContext.getPackageName(), false);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_systemAppIdCallTakesPackageFromOwner() throws Exception {
        // The multi-user case: where the calling uid doesn't match the system uid, but the calling
        // *appid* is the system.
        when(mPackageManagerInternal.isSameApp("com.android.settings", 0L, mUid, mUserId))
                .thenReturn(true);

        when(mService.isCallingAppIdSystem()).thenReturn(true);

        ComponentName owner = new ComponentName("android",
                AutomaticZenRuleActivity.class.getCanonicalName());
        ZenPolicy zenPolicy = new ZenPolicy.Builder().allowAlarms(true).build();
        boolean isEnabled = true;
        AutomaticZenRule rule = new AutomaticZenRule("test", owner, owner, Uri.EMPTY,
                zenPolicy, NotificationManager.INTERRUPTION_FILTER_PRIORITY, isEnabled);
        runAsSystemUi(() ->
                mBinderService.addAutomaticZenRule(rule, "com.android.settings", false));

        // verify that zen mode helper gets passed in a package name of "android"
        verify(mZenModeHelper).addAutomaticZenRule(any(), eq("android"), eq(rule),
                eq(ZenModeConfig.ORIGIN_SYSTEM), anyString(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_nonSystemCallTakesPackageFromArg() throws Exception {
        when(mPackageManagerInternal.isSameApp(eq("another.package"), anyLong(), eq(mUid),
                anyInt())).thenReturn(true);

        ComponentName owner = new ComponentName(mPkg,
                AutomaticZenRuleActivity.class.getCanonicalName());
        ZenPolicy zenPolicy = new ZenPolicy.Builder().allowAlarms(true).build();
        boolean isEnabled = true;
        AutomaticZenRule rule = new AutomaticZenRule("test", null, owner, Uri.EMPTY,
                zenPolicy, NotificationManager.INTERRUPTION_FILTER_PRIORITY, isEnabled);
        mBinderService.addAutomaticZenRule(rule, "another.package", false);

        // verify that zen mode helper gets passed in the package name from the arg, not the owner
        verify(mZenModeHelper).addAutomaticZenRule(any(), eq("another.package"), eq(rule),
                eq(ZenModeConfig.ORIGIN_APP), anyString(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_typeManagedCanBeUsedByDeviceOwners() throws Exception {
        when(mDevicePolicyManagerInternal.isActiveDeviceManagementApp(anyInt()))
                .thenReturn(true);

        addAutomaticZenRule_restrictedRuleTypeCanBeUsed(AutomaticZenRule.TYPE_MANAGED);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_typeManagedCanBeUsedBySystem() {
        runAsSystemUi(() ->
                addAutomaticZenRule_restrictedRuleTypeCanBeUsed(AutomaticZenRule.TYPE_MANAGED));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_typeManagedCannotBeUsedByRegularApps() {
        addAutomaticZenRule_restrictedRuleTypeCannotBeUsedByRegularApps(
                AutomaticZenRule.TYPE_MANAGED);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_typeBedtimeCanBeUsedByWellbeing() throws Exception {
        mContext.getOrCreateTestableResources().addOverride(R.string.config_systemWellbeing, mPkg);

        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", Uri.parse("uri"))
                .setType(AutomaticZenRule.TYPE_BEDTIME)
                .setConfigurationActivity(new ComponentName(mPkg,
                        AutomaticZenRuleActivity.class.getCanonicalName()))
                .build();

        mBinderService.addAutomaticZenRule(rule, mPkg, /* fromUser= */ false);

        verify(mZenModeHelper).addAutomaticZenRule(any(), eq(mPkg), eq(rule), anyInt(), any(),
                anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_typeBedtimeCanBeUsedBySystem() throws Exception {
        runAsSystemUi(() ->
                addAutomaticZenRule_restrictedRuleTypeCanBeUsed(AutomaticZenRule.TYPE_BEDTIME));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAddAutomaticZenRule_typeBedtimeCannotBeUsedByRegularApps() throws Exception {
        addAutomaticZenRule_restrictedRuleTypeCannotBeUsedByRegularApps(
                AutomaticZenRule.TYPE_BEDTIME);
    }

    private void addAutomaticZenRule_restrictedRuleTypeCanBeUsed(
            @AutomaticZenRule.Type int ruleType) throws Exception {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", Uri.parse("uri"))
                .setType(ruleType)
                .setConfigurationActivity(new ComponentName(mPkg,
                        AutomaticZenRuleActivity.class.getCanonicalName()))
                .build();

        mBinderService.addAutomaticZenRule(rule, mPkg, /* fromUser= */ false);

        verify(mZenModeHelper).addAutomaticZenRule(any(), eq(mPkg), eq(rule), anyInt(), any(),
                anyInt());
    }

    private void addAutomaticZenRule_restrictedRuleTypeCannotBeUsedByRegularApps(
            @AutomaticZenRule.Type int ruleType) {
        AutomaticZenRule rule = new AutomaticZenRule.Builder("rule", Uri.parse("uri"))
                .setType(ruleType)
                .setConfigurationActivity(new ComponentName(mPkg,
                        AutomaticZenRuleActivity.class.getCanonicalName()))
                .build();
        when(mDevicePolicyManagerInternal.isActiveDeviceManagementApp(anyInt()))
                .thenReturn(false);

        IllegalArgumentException expected = assertThrows(IllegalArgumentException.class,
                () -> mBinderService.addAutomaticZenRule(rule, mPkg, /* fromUser= */ false));
        assertThat(expected).hasMessageThat().contains("can use AutomaticZenRules with TYPE_");
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void addAutomaticZenRule_fromUser_mappedToOriginUser() {
        runAsSystemUi(() ->
                mBinderService.addAutomaticZenRule(SOME_ZEN_RULE, mPkg, /* fromUser= */ true));

        verify(mZenModeHelper).addAutomaticZenRule(any(), eq(mPkg), eq(SOME_ZEN_RULE),
                eq(ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI), anyString(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void addAutomaticZenRule_fromSystemNotUser_mappedToOriginSystem() throws Exception {
        runAsSystem(() ->
                mBinderService.addAutomaticZenRule(SOME_ZEN_RULE, mPkg, /* fromUser= */ false));

        verify(mZenModeHelper).addAutomaticZenRule(any(), eq(mPkg), eq(SOME_ZEN_RULE),
                eq(ZenModeConfig.ORIGIN_SYSTEM), anyString(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void addAutomaticZenRule_fromApp_mappedToOriginApp() throws Exception {
        mBinderService.addAutomaticZenRule(SOME_ZEN_RULE, mPkg, /* fromUser= */ false);

        verify(mZenModeHelper).addAutomaticZenRule(any(), eq(mPkg), eq(SOME_ZEN_RULE),
                eq(ZenModeConfig.ORIGIN_APP), anyString(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void addAutomaticZenRule_fromAppFromUser_blocked() {
       assertThrows(SecurityException.class, () ->
                mBinderService.addAutomaticZenRule(SOME_ZEN_RULE, mPkg, /* fromUser= */ true));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void updateAutomaticZenRule_fromUserFromSystem_allowed() throws Exception {
        String id = mBinderService.addAutomaticZenRule(SOME_ZEN_RULE, mPkg, /* fromUser= */ false);
        runAsSystem(() ->
                mBinderService.updateAutomaticZenRule(id, SOME_ZEN_RULE, /* fromUser= */ true));

        verify(mZenModeHelper).updateAutomaticZenRule(any(), eq(id),
                eq(SOME_ZEN_RULE), eq(ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI), anyString(),
                anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void updateAutomaticZenRule_fromUserFromApp_blocked() {
        assertThrows(SecurityException.class, () ->
                mBinderService.addAutomaticZenRule(SOME_ZEN_RULE, mPkg, /* fromUser= */ true));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void removeAutomaticZenRule_fromUserFromSystem_allowed() throws Exception {
        runAsSystem(() -> mBinderService.removeAutomaticZenRule("id", /* fromUser= */ true));

        verify(mZenModeHelper).removeAutomaticZenRule(any(), eq("id"),
                eq(ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI), anyString(), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void removeAutomaticZenRule_fromUserFromApp_blocked() {
        assertThrows(SecurityException.class, () ->
                mBinderService.removeAutomaticZenRule("id", /* fromUser= */ true));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setAutomaticZenRuleState_fromAppWithConditionFromUser_originUserInApp()
            throws Exception {
        Condition withSourceUser = new Condition(Uri.parse("uri"), "summary", STATE_TRUE,
                SOURCE_USER_ACTION);
        mBinderService.setAutomaticZenRuleState("id", withSourceUser);

        verify(mZenModeHelper).setAutomaticZenRuleState(any(), eq("id"), eq(withSourceUser),
                eq(ZenModeConfig.ORIGIN_USER_IN_APP), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setAutomaticZenRuleState_fromAppWithConditionNotFromUser_originApp()
            throws Exception {
        Condition withSourceContext = new Condition(Uri.parse("uri"), "summary", STATE_TRUE,
                SOURCE_CONTEXT);
        mBinderService.setAutomaticZenRuleState("id", withSourceContext);

        verify(mZenModeHelper).setAutomaticZenRuleState(any(), eq("id"), eq(withSourceContext),
                eq(ZenModeConfig.ORIGIN_APP), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setAutomaticZenRuleState_fromSystemWithConditionFromUser_originUserInSystemUi() {
        Condition withSourceContext = new Condition(Uri.parse("uri"), "summary", STATE_TRUE,
                SOURCE_USER_ACTION);
        runAsSystem(() -> mBinderService.setAutomaticZenRuleState("id", withSourceContext));


        verify(mZenModeHelper).setAutomaticZenRuleState(any(), eq("id"),
                eq(withSourceContext), eq(ZenModeConfig.ORIGIN_USER_IN_SYSTEMUI), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setAutomaticZenRuleState_fromSystemWithConditionNotFromUser_originSystem() {
        Condition withSourceContext = new Condition(Uri.parse("uri"), "summary", STATE_TRUE,
                SOURCE_CONTEXT);
        runAsSystem(() -> mBinderService.setAutomaticZenRuleState("id", withSourceContext));


        verify(mZenModeHelper).setAutomaticZenRuleState(any(), eq("id"),
                eq(withSourceContext), eq(ZenModeConfig.ORIGIN_SYSTEM), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void getAutomaticZenRules_fromSystem_readsWithCurrentUser() {
        // Representative used to verify getCallingZenUser().
        runAsSystem(() -> mBinderService.getAutomaticZenRules());


        verify(mZenModeHelper).getAutomaticZenRules(eq(UserHandle.CURRENT), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void getAutomaticZenRules_fromNormalPackage_readsWithBinderUser() throws Exception {
        // Representative used to verify getCallingZenUser().
        mBinderService.getAutomaticZenRules();

        verify(mZenModeHelper).getAutomaticZenRules(eq(Binder.getCallingUserHandle()), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void onZenModeChanged_sendsBroadcasts() throws Exception {
        when(mUserManagerInternal.getProfileIds(eq(mUserId), anyBoolean()))
                .thenReturn(new int[]{100, 101, 102});
        when(mConditionProviders.getAllowedPackages(anyInt())).then(
                (Answer<List<String>>) invocation -> {
                    int userId = invocation.getArgument(0);
                    switch (userId) {
                        case 100:
                            return Lists.newArrayList("a", "b", "c");
                        case 101:
                            return Lists.newArrayList();
                        case 102:
                            return Lists.newArrayList("b");
                        default:
                            throw new IllegalArgumentException(
                                    "Why would you ask for packages of userId " + userId + "?");
                    }
                });
        Context context100 = mock(Context.class);
        Mockito.doReturn(context100).when(mContext).createContextAsUser(eq(UserHandle.of(100)),
                anyInt());
        Context context101 = mock(Context.class);
        Mockito.doReturn(context101).when(mContext).createContextAsUser(eq(UserHandle.of(101)),
                anyInt());
        Context context102 = mock(Context.class);
        Mockito.doReturn(context102).when(mContext).createContextAsUser(eq(UserHandle.of(102)),
                anyInt());

        runAsSystem(() -> mService.getBinderService().setZenMode(ZEN_MODE_NO_INTERRUPTIONS, null,
                "testing!", false));
        waitForIdle();

        // Verify broadcasts per user: registered receivers first, then DND packages.
        InOrder inOrder = inOrder(context100, context101, context102);

        inOrder.verify(context100).sendBroadcastMultiplePermissions(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)),
                eq(new String[0]), eq(new String[0]), eq(new String[] {"a", "b", "c"}));
        inOrder.verify(context100).sendBroadcast(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setPackage("a")
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT)));
        inOrder.verify(context100).sendBroadcast(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setPackage("b")
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT)));
        inOrder.verify(context100).sendBroadcast(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setPackage("c")
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT)));

        inOrder.verify(context101).sendBroadcastMultiplePermissions(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)),
                eq(new String[0]), eq(new String[0]), eq(new String[] {}));

        inOrder.verify(context102).sendBroadcastMultiplePermissions(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)),
                eq(new String[0]), eq(new String[0]), eq(new String[] {"b"}));
        inOrder.verify(context102).sendBroadcast(
                eqIntent(new Intent(ACTION_INTERRUPTION_FILTER_CHANGED)
                        .setPackage("b")
                        .setFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT)));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void onAutomaticRuleStatusChanged_sendsBroadcastToRuleOwner() throws Exception {
        mZenModeHelper.getCallbacks().forEach(c -> c.onAutomaticRuleStatusChanged(
                mUserId, "rule.owner.pkg", "rule_id", AUTOMATIC_RULE_STATUS_ACTIVATED));

        Intent expected = new Intent(ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)
                .setPackage("rule.owner.pkg")
                .putExtra(EXTRA_AUTOMATIC_ZEN_RULE_ID, "rule_id")
                .putExtra(EXTRA_AUTOMATIC_ZEN_RULE_STATUS, AUTOMATIC_RULE_STATUS_ACTIVATED)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT);

        verify(mContext).sendBroadcastAsUser(eqIntent(expected), eq(UserHandle.of(mUserId)));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void onConfigApplied_sendsInternalZenChangedBroadcast() {
        Mockito.clearInvocations(mContext);
        mZenModeHelper.getCallbacks().forEach(c -> c.onConfigApplied());

        Intent expected = new Intent(NotificationManager.ACTION_ZEN_CONFIGURATION_CHANGED_INTERNAL)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY_BEFORE_BOOT);

        verify(mContext).sendBroadcastAsUser(eqIntent(expected), eq(UserHandle.ALL),
                eq(Manifest.permission.MANAGE_NOTIFICATIONS));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testLocaleChangedCallsUpdateDefaultZenModeRules() throws Exception {
        mService.mLocaleChangeReceiver.onReceive(mContext,
                new Intent(Intent.ACTION_LOCALE_CHANGED));

        verify(mZenModeHelper).updateZenRulesOnLocaleChange();
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void onUserSwitched_updatesZenModeAndChannelsBypassingDnd() {
       UserInfo prevUser = new UserInfo();
        prevUser.id = 10;
        UserInfo newUser = new UserInfo();
        newUser.id = 20;

        mService.onUserSwitching(new SystemService.TargetUser(prevUser),
                new SystemService.TargetUser(newUser));

        verify(mZenModeHelper).onUserSwitched(eq(20));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void onUserStopped_callBackToListeners() {
        Intent intent = new Intent(Intent.ACTION_USER_STOPPED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, 20);

        mUserIntentReceiver.onReceive(mContext, intent);

        verify(mConditionProviders).onUserStopped(eq(20));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void isNotificationPolicyAccessGranted_invalidPackage()
            throws Exception {
        mContext.getTestablePermissions().setPermission(
                permission.MANAGE_NOTIFICATIONS,
                PackageManager.PERMISSION_DENIED);
        final String notReal = "NOT REAL";

        when(mPackageManager.getPackageUidAsUser(eq(notReal), anyInt())).thenThrow(
                PackageManager.NameNotFoundException.class);

        assertThat(mBinderService.isNotificationPolicyAccessGranted(notReal)).isFalse();
        verify(mConditionProviders, never()).isPackageOrComponentAllowed(eq(notReal), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void isNotificationPolicyAccessGranted_hasManageNotificationsPermission() {
        doReturn(PERMISSION_GRANTED).when(() -> ActivityManager.checkComponentPermission(
                        eq(android.Manifest.permission.MANAGE_NOTIFICATIONS),
                        eq(mUid), eq(-1), eq(true)));
        runAsSystem(() ->
                assertThat(mBinderService.isNotificationPolicyAccessGranted(mPkg)).isTrue());
        verify(mConditionProviders, never()).isPackageOrComponentAllowed(eq(mPkg), anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void isNotificationPolicyAccessGranted_isConditionProvider()
            throws Exception {
        final String packageName = "target";
        final int uid = 123;

        when(mPackageManager.getPackageUidAsUser(eq(packageName), anyInt())).thenReturn(uid);
        when(mConditionProviders.isPackageOrComponentAllowed(eq(packageName), anyInt()))
                .thenReturn(true);

        assertThat(mBinderService.isNotificationPolicyAccessGranted(packageName)).isTrue();
        verify(mDevicePolicyManagerInternal, never()).isActiveDeviceManagementApp(anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void isNotificationPolicyAccessGranted_isDeviceOwner()
            throws Exception {
        final String packageName = "target";
        final int uid = 123;

        when(mPackageManager.getPackageUidAsUser(eq(packageName), anyInt())).thenReturn(uid);
        when(mDevicePolicyManagerInternal.isActiveDeviceManagementApp(uid)).thenReturn(true);

        assertThat(mBinderService.isNotificationPolicyAccessGranted(packageName)).isTrue();
        verify(mConditionProviders).isPackageOrComponentAllowed(eq(packageName), eq(mUserId));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void isNotificationPolicyAccessGranted_callerIsDeviceOwner()
            throws Exception {
        final String packageName = "target";
        final int uid = 123;
        final int callingUid = Binder.getCallingUid();

        when(mPackageManager.getPackageUidAsUser(eq(packageName), anyInt())).thenReturn(uid);
        when(mDevicePolicyManagerInternal.isActiveDeviceManagementApp(callingUid))
                .thenReturn(true);

        assertThat(mBinderService.isNotificationPolicyAccessGranted(packageName)).isFalse();
        verify(mConditionProviders).isPackageOrComponentAllowed(eq(packageName), eq(mUserId));
        verify(mDevicePolicyManagerInternal).isActiveDeviceManagementApp(uid);
        verify(mDevicePolicyManagerInternal, never()).isActiveDeviceManagementApp(callingUid);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void isNotificationPolicyAccessGranted_notGranted()
            throws Exception {
        runAsSystem(() -> mBinderService.setNotificationPolicyAccessGranted(mPkg, false));
        assertThat(mBinderService.isNotificationPolicyAccessGranted(mPkg)).isFalse();
        verify(mConditionProviders).isPackageOrComponentAllowed(eq(mPkg), eq(mUserId));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void getNotificationPolicy_mappedFromImplicitRule() throws RemoteException {
        mBinderService.getNotificationPolicy(mPkg);

        verify(mZenModeHelper).getNotificationPolicyFromImplicitZenRule(any(), eq(mPkg));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setInterruptionFilter_mappedToImplicitRule() throws RemoteException {
        mBinderService.setInterruptionFilter(mPkg, INTERRUPTION_FILTER_PRIORITY, false);

        verify(mZenModeHelper).applyGlobalZenModeAsImplicitZenRule(any(), eq(mPkg), anyInt(),
                eq(ZEN_MODE_IMPORTANT_INTERRUPTIONS));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setInterruptionFilter_systemCaller_setsGlobalPolicy() {
        runAsSystem(() -> mBinderService.setInterruptionFilter(
                "package", INTERRUPTION_FILTER_PRIORITY, false));

        verify(mZenModeHelper).setManualZenMode(any(), eq(ZEN_MODE_IMPORTANT_INTERRUPTIONS),
                eq(null), eq(ZenModeConfig.ORIGIN_SYSTEM), anyString(), eq("package") , anyInt());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setInterruptionFilter_watchCompanionApp_setsGlobalZen() throws RemoteException {
        setInterruptionFilter_dependingOnCompanionAppDevice_maySetGlobalZen(
                AssociationRequest.DEVICE_PROFILE_WATCH, true);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setInterruptionFilter_autoCompanionApp_setsGlobalZen() throws RemoteException {
        setInterruptionFilter_dependingOnCompanionAppDevice_maySetGlobalZen(
                AssociationRequest.DEVICE_PROFILE_AUTOMOTIVE_PROJECTION, true);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setInterruptionFilter_otherCompanionApp_doesNotSetGlobalZen()
            throws RemoteException {
        setInterruptionFilter_dependingOnCompanionAppDevice_maySetGlobalZen(
                AssociationRequest.DEVICE_PROFILE_NEARBY_DEVICE_STREAMING, false);
    }

    private void setInterruptionFilter_dependingOnCompanionAppDevice_maySetGlobalZen(
            @AssociationRequest.DeviceProfile String deviceProfile, boolean canSetGlobalPolicy)
            throws RemoteException {
        when(mCompanionDeviceManager.getAssociations(anyString(), anyInt()))
                .thenReturn(List.of(
                        new AssociationInfo.Builder(1, mUserId, mPkg)
                                .setDisplayName("My connected device")
                                .setDeviceProfile(deviceProfile)
                                .build()));

        mBinderService.setInterruptionFilter(mPkg, INTERRUPTION_FILTER_PRIORITY, false);

        if (canSetGlobalPolicy) {
            verify(mZenModeHelper).setManualZenMode(any(), eq(ZEN_MODE_IMPORTANT_INTERRUPTIONS),
                    eq(null), eq(ZenModeConfig.ORIGIN_APP), anyString(), eq(mPkg), anyInt());
        } else {
            verify(mZenModeHelper).applyGlobalZenModeAsImplicitZenRule(any(), anyString(), anyInt(),
                    eq(ZEN_MODE_IMPORTANT_INTERRUPTIONS));
        }
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void requestInterruptionFilterFromListener_fromApp_doesNotSetGlobalZen()
            throws Exception {
        ManagedServices.ManagedServiceInfo info = mock(ManagedServices.ManagedServiceInfo.class);
        info.component = new ComponentName(mPkg, "cls");
        when(mNotificationManagerInternal.checkNotificationListenerAccess(any()))
                .thenReturn(info.component);


        mBinderService.requestInterruptionFilterFromListener(mock(INotificationListener.class),
                INTERRUPTION_FILTER_PRIORITY);

        verify(mZenModeHelper).applyGlobalZenModeAsImplicitZenRule(any(), eq(mPkg),
                eq(mUid), eq(ZEN_MODE_IMPORTANT_INTERRUPTIONS));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void requestInterruptionFilterFromListener_fromSystem_setsGlobalZen() {
        ManagedServices.ManagedServiceInfo info = mock(ManagedServices.ManagedServiceInfo.class);
        info.component = new ComponentName("pkg", "cls");
        when(mNotificationManagerInternal.checkNotificationListenerAccess(any()))
                .thenReturn(info.component);

        runAsSystem(() -> mBinderService.requestInterruptionFilterFromListener(
                mock(INotificationListener.class), INTERRUPTION_FILTER_PRIORITY));

        verify(mZenModeHelper).setManualZenMode(any(),
                eq(ZEN_MODE_IMPORTANT_INTERRUPTIONS), eq(null), eq(ZenModeConfig.ORIGIN_SYSTEM),
                anyString(), eq("pkg"), eq(mUid));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void updateAutomaticZenRule_implicitRuleWithoutCPS_disallowedFromApp() throws Exception {
        assertThat(mBinderService.getAutomaticZenRules().getList()).isEmpty();

        // Create an implicit zen rule by calling setNotificationPolicy from an app.
        mBinderService.setNotificationPolicy(mPkg, new NotificationManager.Policy(0, 0, 0), false);
        assertThat(mBinderService.getAutomaticZenRules().getList()).hasSize(1);
        AutomaticZenRule.AzrWithId rule = getOnlyElement(
                (List<AutomaticZenRule.AzrWithId>) mBinderService.getAutomaticZenRules().getList());
        assertThat(rule.mRule.getOwner()).isNull();
        assertThat(rule.mRule.getConfigurationActivity()).isNull();

        // Now try to update said rule (e.g. disable it). Should fail.
        // We also validate the exception message because NPE could be thrown by all sorts of test
        // issues (e.g. misconfigured mocks).
        rule.mRule.setEnabled(false);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> mBinderService.updateAutomaticZenRule(rule.mId, rule.mRule, false));
        assertThat(e.getMessage()).isEqualTo(
                "Rule must have a ConditionProviderService and/or configuration activity");
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void updateAutomaticZenRule_implicitRuleWithoutCPS_allowedFromSystem() throws Exception {
        assertThat(mBinderService.getAutomaticZenRules().getList()).isEmpty();

        // Create an implicit zen rule by calling setNotificationPolicy from an app.
        mBinderService.setNotificationPolicy(mPkg, new NotificationManager.Policy(0, 0, 0), false);
        assertThat(mBinderService.getAutomaticZenRules().getList()).hasSize(1);
        AutomaticZenRule.AzrWithId rule = getOnlyElement(
                (List<AutomaticZenRule.AzrWithId>) mBinderService.getAutomaticZenRules().getList());
        assertThat(rule.mRule.getOwner()).isNull();
        assertThat(rule.mRule.getConfigurationActivity()).isNull();

        // Now update said rule from Settings (e.g. disable it). Should work!
        rule.mRule.setEnabled(false);
        runAsSystem(() -> mBinderService.updateAutomaticZenRule(rule.mId, rule.mRule, false));

        AutomaticZenRule.AzrWithId updatedRule = getOnlyElement(
                (List<AutomaticZenRule.AzrWithId>) mBinderService.getAutomaticZenRules().getList());
        assertThat(updatedRule.mRule.isEnabled()).isFalse();
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setNotificationPolicy_fromSystemApp_appliesPriorityChannelsAllowed()
            throws Exception {
        // Start with hasPriorityChannels=true, allowPriorityChannels=true ("default").
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT,
                new NotificationManager.Policy(0, 0, 0, 0,
                        NotificationManager.Policy.policyState(true, true), 0),
                ZenModeConfig.ORIGIN_SYSTEM, android.os.Process.SYSTEM_UID);

        // The caller will supply states with "wrong" hasPriorityChannels.
        int stateBlockingPriorityChannels = NotificationManager.Policy.policyState(false, false);
        runAsSystem(() ->
                mBinderService.setNotificationPolicy(mPkg,
                        new NotificationManager.Policy(1, 0, 0, 0,
                                stateBlockingPriorityChannels, 0), false));

        // hasPriorityChannels is untouched and allowPriorityChannels was updated.
        assertThat(mBinderService.getNotificationPolicy(mPkg).priorityCategories).isEqualTo(1);
        assertThat(mBinderService.getNotificationPolicy(mPkg).state).isEqualTo(
                NotificationManager.Policy.policyState(true, false));

        // Same but setting allowPriorityChannels to true.
        int stateAllowingPriorityChannels = NotificationManager.Policy.policyState(false, true);
        runAsSystem(() -> mBinderService.setNotificationPolicy(mPkg,
                new NotificationManager.Policy(2, 0, 0, 0,
                        stateAllowingPriorityChannels, 0), false));

        assertThat(mBinderService.getNotificationPolicy(mPkg).priorityCategories).isEqualTo(2);
        assertThat(mBinderService.getNotificationPolicy(mPkg).state).isEqualTo(
                NotificationManager.Policy.policyState(true, true));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @DisableCompatChanges(ContextualModeManagerService.MANAGE_GLOBAL_ZEN_VIA_IMPLICIT_RULES)
    public void setNotificationPolicy_fromRegularAppThatCanModifyPolicy_ignoresState()
            throws Exception {
        // Start with hasPriorityChannels=true, allowPriorityChannels=true ("default").
        mZenModeHelper.setNotificationPolicy(UserHandle.CURRENT,
                new NotificationManager.Policy(0, 0, 0, 0,
                        NotificationManager.Policy.policyState(true, true), 0),
                ZenModeConfig.ORIGIN_SYSTEM, Process.SYSTEM_UID);

        mBinderService.setNotificationPolicy(mPkg,
                new NotificationManager.Policy(1, 0, 0, 0,
                        NotificationManager.Policy.policyState(false, false), 0), false);

        // Policy was updated but the attempt to change state was ignored (it's a @hide API).
        assertThat(mBinderService.getNotificationPolicy(mPkg).priorityCategories).isEqualTo(1);
        assertThat(mBinderService.getNotificationPolicy(mPkg).state).isEqualTo(
                NotificationManager.Policy.policyState(true, true));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void setNotificationPolicy_splitSoundVibration_overwritesGranularSoundAndVibration()
            throws Exception {
        int priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_CALLS;
        // current policy -- only allow vibration for alarms
        NotificationManager.Policy currentUserPolicy = new NotificationManager.Policy(
                priorityCategories, 0, 0, 0, 0, 0,
                PRIORITY_CATEGORY_CALLS, priorityCategories);
        mZenModeHelper.setNotificationPolicy(mUserHandle, currentUserPolicy, ORIGIN_SYSTEM, mUid);
        Mockito.clearInvocations(mZenModeHelper);

        // new policy -- allow all breakthrough for both alarms and calls
        NotificationManager.Policy appPolicy = new NotificationManager.Policy(
                priorityCategories, 0, 0, 0, 0, 0,
                priorityCategories, priorityCategories);
        mBinderService.setNotificationPolicy(mPkg, appPolicy, false);

        NotificationManager.Policy resultingPolicy = mBinderService.getNotificationPolicy(mPkg);
        assertThat(resultingPolicy.allowSoundForPriorityCategory).isEqualTo(priorityCategories);
        assertThat(resultingPolicy.allowVibrationForPriorityCategory).isEqualTo(priorityCategories);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    setNotificationPolicy_splitSoundVibration_enable_preservesGranularSoundAndVibration()
            throws Exception {
        int priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_CALLS;
        // current policy -- only allow vibration for alarms
        NotificationManager.Policy currentUserPolicy = new NotificationManager.Policy(
                priorityCategories, 0, 0, 0, 0, 0,
                PRIORITY_CATEGORY_CALLS, priorityCategories);
        mZenModeHelper.setNotificationPolicy(mUserHandle, currentUserPolicy, ORIGIN_SYSTEM, mUid);
        Mockito.clearInvocations(mZenModeHelper);

        // new policy -- no granular settings
        NotificationManager.Policy appPolicy = new NotificationManager.Policy(
                priorityCategories, 0, 0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, appPolicy, false);

        NotificationManager.Policy resultingPolicy = mBinderService.getNotificationPolicy(mPkg);
        assertThat(resultingPolicy.allowSoundForPriorityCategory).isEqualTo(
                PRIORITY_CATEGORY_CALLS);
        assertThat(resultingPolicy.allowVibrationForPriorityCategory)
                .isEqualTo(priorityCategories);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    @EnableFlags(android.service.notification.Flags
            .FLAG_SPLIT_SOUND_VIBRATION_FOR_NOTIFICATION_BREAKTHROUGH)
    public void
    setNotificationPolicy_splitSoundVibration_disable_overwritesGranularSoundAndVibration()
            throws Exception {
        int priorityCategories = NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
                | PRIORITY_CATEGORY_CALLS;
        // current policy -- only allow vibration for calls and alarms, and only sound for alarms
        NotificationManager.Policy currentUserPolicy = new NotificationManager.Policy(
                priorityCategories, 0, 0, 0, 0, 0,
                NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS, priorityCategories);
        mZenModeHelper.setNotificationPolicy(mUserHandle, currentUserPolicy, ORIGIN_SYSTEM, mUid);
        Mockito.clearInvocations(mZenModeHelper);

        // new policy -- no granular settings
        int newPriorityCategories =
                PRIORITY_CATEGORY_CALLS
                        | NotificationManager.Policy.PRIORITY_CATEGORY_REMINDERS;
        NotificationManager.Policy appPolicy = new NotificationManager.Policy(
                newPriorityCategories, 0, 0, 0, 0);
        mBinderService.setNotificationPolicy(mPkg, appPolicy, false);

        NotificationManager.Policy resultingPolicy = mBinderService.getNotificationPolicy(mPkg);
        assertThat(resultingPolicy.allowSoundForPriorityCategory).isEqualTo(newPriorityCategories);
        assertThat(resultingPolicy.allowVibrationForPriorityCategory).isEqualTo(
                newPriorityCategories);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testCorrectCategory_systemOn_appCannotTurnOff() {
        int requested = 0;
        int system = PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS;

        int actual = mService.correctCategory(requested, PRIORITY_CATEGORY_CONVERSATIONS,
                system);

        assertEquals(PRIORITY_CATEGORY_CONVERSATIONS, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testCorrectCategory_systemOff_appTurnOff_noChanges() {
        int requested = PRIORITY_CATEGORY_CALLS;
        int system = PRIORITY_CATEGORY_CALLS;

        int actual = mService.correctCategory(requested, PRIORITY_CATEGORY_CONVERSATIONS,
                system);

        assertEquals(PRIORITY_CATEGORY_CALLS, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testCorrectCategory_systemOn_appTurnOn_noChanges() {
        int requested = PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS;
        int system = PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS;

        int actual = mService.correctCategory(requested, PRIORITY_CATEGORY_CONVERSATIONS,
                system);

        assertEquals(PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testCorrectCategory_systemOff_appCannotTurnOn() {
        int requested = PRIORITY_CATEGORY_CALLS | PRIORITY_CATEGORY_CONVERSATIONS;
        int system = PRIORITY_CATEGORY_CALLS;

        int actual = mService.correctCategory(requested, PRIORITY_CATEGORY_CONVERSATIONS,
                system);

        assertEquals(PRIORITY_CATEGORY_CALLS, actual);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testMatchesCallFilter_noPermissionShouldThrow() throws Exception {
        // make sure a caller without listener access or read_contacts permission can't call
        // matchesCallFilter.
        when(mNotificationManager.hasEnabledNotificationListener(anyString(), any()))
                 .thenReturn(false);
        doThrow(new SecurityException()).when(mContext).enforceCallingPermission(
                eq("android.permission.READ_CONTACTS"), anyString());

        try {
            // shouldn't matter what we're passing in, if we get past this line fail immediately
            mBinderService.matchesCallFilter(null);
            fail("call to matchesCallFilter with no permissions should fail");
        } catch (SecurityException e) {
            // pass
        }
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testMatchesCallFilter_hasSystemPermission() throws Exception {
        // make sure caller doesn't have listener access or read_contacts permission
        when(mNotificationManager.hasEnabledNotificationListener(anyString(), any()))
                .thenReturn(false);
        doThrow(new SecurityException()).when(mContext).enforceCallingPermission(
                eq("android.permission.READ_CONTACTS"), anyString());

        // should not throw an exception
        runAsSystem(() -> mBinderService.matchesCallFilter(null));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testMatchesCallFilter_hasListenerPermission() throws Exception {
        // make sure a caller with only listener access and not read_contacts permission can call
        // matchesCallFilter.
        when(mNotificationManager.hasEnabledNotificationListener(anyString(), any()))
                .thenReturn(true);
        doThrow(new SecurityException()).when(mContext).enforceCallingPermission(
                eq("android.permission.READ_CONTACTS"), anyString());

        // should not throw an exception
        mBinderService.matchesCallFilter(null);

        verify(mNotificationManager).hasEnabledNotificationListener(
                anyString(), eq(Binder.getCallingUserHandle()));
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testMatchesCallFilter_hasContactsPermission() throws Exception {
        // make sure a caller with only read_contacts permission and not listener access can call
        // matchesCallFilter.
        when(mNotificationManager.hasEnabledNotificationListener(anyString(), any()))
                .thenReturn(false);
        doNothing().when(mContext).enforceCallingPermission(
                eq("android.permission.READ_CONTACTS"), anyString());

        // should not throw an exception
        mBinderService.matchesCallFilter(null);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testMatchesCallFilter_nullPackageNames_hasContactsPermission() throws Exception {
        when(mPackageManager.getPackagesForUid(anyInt())).thenReturn(null);
        doNothing().when(mContext).enforceCallingPermission(
                eq("android.permission.READ_CONTACTS"), anyString());

        // should not throw NullPointerException
        mBinderService.matchesCallFilter(null);
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testAllowDefaultApprovedServices_emptyResources() {
        TestableResources tr = mContext.getOrCreateTestableResources();
        tr.addOverride(com.android.internal.R.string.config_defaultDndAccessPackages, "");

        mInternalService.stageDefaultModesAccessPackages();
        mInternalService.allowDefaultModesAccessPackages(USER_SYSTEM);

        verify(mConditionProviders, never()).addDefaultComponentOrPackage(anyString());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void testStageAndAllowDefaultApprovedServices_dnd() {
        TestableResources tr = mContext.getOrCreateTestableResources();
        tr.addOverride(com.android.internal.R.string.config_defaultDndAccessPackages, "test");

        mInternalService.stageDefaultModesAccessPackages();
        mInternalService.allowDefaultModesAccessPackages(USER_SYSTEM);

        verify(mConditionProviders, times(1)).loadDefaultsFromConfig();
        verify(mConditionProviders, times(1)).addDefaultComponentOrPackage("test");
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void doNotEnableConditionProvidersOnProfileAdded() throws Exception {
        final Intent intent = new Intent(Intent.ACTION_USER_ADDED);
        intent.putExtra(Intent.EXTRA_USER_HANDLE, mProfileUserId);
        mUserIntentReceiver.onReceive(mContext, intent);
        verify(mConditionProviders, times(0)).getDefaultComponents();
    }

    private static Intent isIntentWithAction(String wantedAction) {
        return argThat(
                intent -> intent != null && wantedAction.equals(intent.getAction())
        );
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setSuppressedEffects_changingEffectsButNotSuppressor_noBroadcast() {
        when(mUserManagerInternal.getProfileIds(anyInt(), anyBoolean())).thenReturn(
                new int[] {mUserId});
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                new ArrayList<>(), List.of(new ComponentName(mPkg, "me")),
                SUPPRESSED_EFFECT_CALLS));
        mTestableLooper.moveTimeForward(500); // more than ZEN_BROADCAST_DELAY
        waitForIdle();

        verify(mContext, times(1)).sendBroadcastMultiplePermissions(
                isIntentWithAction(ACTION_EFFECTS_SUPPRESSOR_CHANGED), any(), any(), any());

        // Same suppressor suppresses something else.
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                List.of(new ComponentName(mPkg, "me")), List.of(new ComponentName(mPkg, "me")),
                SUPPRESSED_EFFECT_NOTIFICATIONS));
        mTestableLooper.moveTimeForward(500); // more than ZEN_BROADCAST_DELAY
        waitForIdle();

        // Still 1 total calls (the previous one).
        verify(mContext, times(1)).sendBroadcastMultiplePermissions(
                isIntentWithAction(ACTION_EFFECTS_SUPPRESSOR_CHANGED), any(), any(), any());
    }

    @Test
    @EnableFlags(FLAG_REFACTOR_MODES_CODE)
    public void setSuppressedEffects_changingSuppressor_throttlesBroadcast() {
        Mockito.clearInvocations(mContext);
        when(mUserManagerInternal.getProfileIds(anyInt(), anyBoolean())).thenReturn(
                new int[] {mUserId});
        // Several updates in quick succession.
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                new ArrayList<>(), List.of(new ComponentName(mPkg, "me")),
                SUPPRESSED_EFFECT_CALLS));
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                List.of(new ComponentName(mPkg, "me")), new ArrayList<>(), 0));
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                new ArrayList<>(), List.of(new ComponentName(mPkg, "me")),
                SUPPRESSED_EFFECT_NOTIFICATIONS));
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                List.of(new ComponentName(mPkg, "me")), new ArrayList<>(), 0));
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                new ArrayList<>(), List.of(new ComponentName(mPkg, "me")),
                SUPPRESSED_EFFECT_CALLS));
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                List.of(new ComponentName(mPkg, "me")), new ArrayList<>(), 0));
        runAsSystem(() -> mInternalService.setSuppressedEffects(
                new ArrayList<>(), List.of(new ComponentName(mPkg, "me")),
                SUPPRESSED_EFFECT_NOTIFICATIONS));

        // No broadcasts yet!
        verify(mContext, never()).sendBroadcastMultiplePermissions(
                any(), any(), any(), any());

        mTestableLooper.moveTimeForward(500); // more than ZEN_BROADCAST_DELAY
        waitForIdle();

        // Only one broadcast after idle time.
        verify(mContext, times(1)).sendBroadcastMultiplePermissions(
                isIntentWithAction(ACTION_EFFECTS_SUPPRESSOR_CHANGED), any(), any(), any());
    }
}
