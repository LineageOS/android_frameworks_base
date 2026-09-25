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

package com.android.server.personalcontext;

import static android.content.pm.PackageManager.PERMISSION_GRANTED;

import static androidx.test.platform.app.InstrumentationRegistry.getInstrumentation;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.intThat;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.app.assist.ActivityId;
import android.app.personalcontext.IUnderstanderCallback;
import android.app.personalcontext.destination.ContextDestination;
import android.app.personalcontext.insight.PromptRequest;
import android.app.personalcontext.insight.PromptResponse;
import android.app.personalcontext.understander.AttributionRequest;
import android.app.personalcontext.understander.FeedbackRequest;
import android.app.personalcontext.understander.RegistrationRequest;
import android.app.personalcontext.understander.RegistrationResponse;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.UserInfo;
import android.database.ContentObserver;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelUuid;
import android.os.ParcelableException;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.PersonalContextManagerMetadata;
import android.service.personalcontext.RenderToken;
import android.service.personalcontext.UnderstanderSettings;
import android.service.personalcontext.builtin.InlineAutofillData;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.hint.AutofillInlineRequestHint;
import android.service.personalcontext.hint.BundleHint;
import android.service.personalcontext.hint.ContentCaptureConversationEvent;
import android.service.personalcontext.hint.ContentCaptureConversationHint;
import android.service.personalcontext.hint.ContextHint;
import android.service.personalcontext.hint.ConversationData;
import android.service.personalcontext.hint.HintConversionUtils;
import android.service.personalcontext.hint.RecentViewHint;
import android.service.personalcontext.insight.BundleInsight;
import android.service.personalcontext.insight.ContextInsight;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.DisplayInsight;
import android.service.personalcontext.insight.InsightConversionUtils;
import android.service.personalcontext.insight.InsightDisplayDetails;
import android.service.personalcontext.insight.PromptInsight;
import android.service.personalcontext.insight.interaction.InsightEvent;
import android.testing.TestableContext;
import android.util.ArrayMap;
import android.util.Pair;
import android.view.autofill.AutofillId;

import androidx.test.filters.SmallTest;

import com.android.internal.R;
import com.android.internal.util.test.LocalServiceKeeperRule;
import com.android.modules.utils.testing.TestableDeviceConfig.TestableDeviceConfigRule;
import com.android.server.LocalServices;
import com.android.server.SystemService;
import com.android.server.contentcapture.ContentCaptureManagerInternal;
import com.android.server.personalcontext.PersonalContextManagerService.AccessControllerFactory;
import com.android.server.personalcontext.PersonalContextManagerService.BinderProxy;
import com.android.server.personalcontext.PersonalContextManagerService.EmbeddedInsightRendererFactory;
import com.android.server.personalcontext.PersonalContextManagerService.ShellInjector;
import com.android.server.personalcontext.PersonalContextManagerService.SurfaceEmbeddedInsightRendererFactory;
import com.android.server.personalcontext.PersonalContextManagerService.UnderstanderSettingsFactory;
import com.android.server.personalcontext.autofill.AugmentedAutofillRenderer;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.builtin.CatchAllRenderer;
import com.android.server.personalcontext.component.client.ServiceClientUnderstander;
import com.android.server.personalcontext.embedded.EmbeddedInsightRenderer;
import com.android.server.personalcontext.embedded.SurfaceEmbeddedInsightRenderer;
import com.android.server.personalcontext.util.TestExecutorUtil;
import com.android.server.statusbar.StatusBarManagerInternal;
import com.android.server.wm.ActivityAssistInfo;
import com.android.server.wm.ActivityTaskManagerInternal;

import org.junit.Before;
import org.junit.Ignore;
import org.junit.Rule;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatcher;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileDescriptor;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

@SmallTest
@RunWith(Parameterized.class)
public class PersonalContextManagerServiceTest {
    private static final int USER_ID_1 = 10;
    private static final int USER_ID_2 = 11;

    private static final String TEST_PACKAGE_NAME = "test.package";
    private static final String TEST_ASSISTANT_PACKAGE = "test.assistant";
    private static final String TEST_NOT_ASSISTANT_PACKAGE = "test.not.assistant";
    private static final String TEST_OEM_PACKAGE = "test.oem";
    private static final ParcelUuid TEST_COMPONENT_UUID = new ParcelUuid(UUID.randomUUID());

    private static final UserInfo USER_INFO_1 = new UserInfo(USER_ID_1, "user1", 0);
    private static final UserInfo USER_INFO_2 = new UserInfo(USER_ID_2, "user2", 0);
    private static final UserInfo SYSTEM_USER_INFO =
            new UserInfo(UserHandle.USER_SYSTEM, "system", 0);

    @Rule public LocalServiceKeeperRule mLocalServiceKeeperRule = new LocalServiceKeeperRule();
    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();
    @Rule public final TestableDeviceConfigRule mDeviceConfigRule = new TestableDeviceConfigRule();
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();

    @Rule
    public final PersonalContextTestableContext mContext =
            new PersonalContextTestableContext(getInstrumentation().getContext());

    @Mock private PackageManager mPackageManager;
    @Mock private ContentResolver mContentResolver;
    @Mock private PackageManagerInternal mPackageManagerInternal;
    @Mock private ContentCaptureManagerInternal mContentCaptureManagerInternal;
    @Mock private RoleManager mRoleManager;
    @Mock private OperatingModeProvider mOperatingModeProvider;
    @Mock private AccessController mAccessController;
    @Mock private EmbeddedInsightRenderer mEmbeddedInsightRenderer;
    @Mock private SurfaceEmbeddedInsightRenderer mSurfaceEmbeddedInsightRenderer;

    @Mock private PackageMonitorProxy mPackageMonitorProxy;
    @Mock private UnderstanderSettings mUnderstanderSettings;
    @Mock private OperationGovernor mOperationGovernor;
    @Mock private PersonalContextManagerService.ShellInjector mShellInjector;

    private final List<UnderstanderSettings.EnabledUnderstander> mEnabledUnderstanders =
            new ArrayList<>();
    private final List<UnderstanderSettings.EnabledUnderstander>
            mPreviouslyEnabledUnderstanders = new ArrayList<>();

    private FakePermissionEnforcer mFakePermissionEnforcer;

    private PersonalContextManagerService mService;
    private BinderService mBinderService;
    private AppBinderService mAppBinderService;
    private PersonalContextManagerInternal mLocalService;
    private SystemService.TargetUser mUser1;
    private SystemService.TargetUser mUser2;
    private SystemService.TargetUser mSystemUser;
    private PersonalContextManagerMetadata mMetadataUser1;
    private PersonalContextManagerMetadata mMetadataUser2;

    @Parameterized.Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return FlagsParameterization.allCombinationsOf(Flags.FLAG_SERVICE_EXECUTOR);
    }

    public PersonalContextManagerServiceTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        setUpUnderstanderSettingsMock();

        when(mShellInjector.getCallingUid()).thenReturn(Process.SHELL_UID);
        when(mShellInjector.getCallingUserId()).thenReturn(USER_ID_1);

        mLocalServiceKeeperRule.overrideLocalService(
                PackageManagerInternal.class, mPackageManagerInternal);
        mLocalServiceKeeperRule.overrideLocalService(
                ContentCaptureManagerInternal.class, mContentCaptureManagerInternal);

        mContext.setMockPackageManager(mPackageManager);
        mContext.addMockSystemService(RoleManager.class, mRoleManager);

        mContext.addMockUserContext(UserHandle.of(USER_ID_1), mPackageManager);
        mContext.addMockUserContext(UserHandle.of(USER_ID_2), mPackageManager);
        mContext.addMockUserContext(UserHandle.SYSTEM, mPackageManager);

        // Set default per-app setting to enabled.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                1,
                USER_ID_1);

        // By Default, allow all behavior through
        when(mAccessController.isPackageAllowed(any(), anyInt())).thenReturn(true);
        when(mAccessController.isServiceAllowed(any(), anyInt())).thenReturn(true);
        when(mAccessController.isUnderstanderComponentAllowed(any(), anyInt())).thenReturn(true);
        when(mOperationGovernor.checkHintLimitAndRecord(anyInt())).thenReturn(true);

        mContext.getTestablePermissions()
                .setPermission(Manifest.permission.INTERACT_ACROSS_USERS, PERMISSION_GRANTED);
        mFakePermissionEnforcer = new FakePermissionEnforcer();
        mFakePermissionEnforcer.grant(Manifest.permission.INTERACT_ACROSS_USERS);
        mFakePermissionEnforcer.grant(Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        mFakePermissionEnforcer.grant(Manifest.permission.CHANGE_PERSONAL_CONTEXT_MODE);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_READ_SETTINGS);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS);
        mContext.addMockSystemService(Context.PERMISSION_ENFORCER_SERVICE, mFakePermissionEnforcer);

        when(mPackageManager.getServiceInfo(any(), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());

        mService =
                spy(
                        new PersonalContextManagerService(
                                mContext,
                                new PersonalContextManagerService.Injector() {
                                    @Override
                                    public ScheduledExecutorService getExecutor() {
                                        return TestExecutorUtil.buildInlineExecutor();
                                    }

                                    @Override
                                    public RoleManager getRoleManager() {
                                        return mRoleManager;
                                    }

                                    @Override
                                    public EmbeddedInsightRendererFactory
                                            getEmbeddedInsightRendererFactory() {
                                        return (userContext,
                                                operatingModeProvider,
                                                accessController,
                                                executor) -> mEmbeddedInsightRenderer;
                                    }

                                    @Override
                                    public SurfaceEmbeddedInsightRendererFactory
                                            getSurfaceEmbeddedInsightRendererFactory() {
                                        return (userContext, executor) ->
                                                mSurfaceEmbeddedInsightRenderer;
                                    }

                                    @Override
                                    public AccessControllerFactory getAccessControllerFactory() {
                                        return (context, eventListener, user,
                                                understanderAllowlistManager) -> mAccessController;
                                    }

                                    @Override
                                    public PackageMonitorProxy getPackageMonitorProxy() {
                                        return mPackageMonitorProxy;
                                    }

                                    @Override
                                    public UnderstanderSettingsFactory
                                            getUnderstanderSettingsFactory() {
                                        return userId -> mUnderstanderSettings;
                                    }

                                    @Override
                                    public UnderstanderAllowlistManager
                                            getUnderstanderAllowlistManager() {
                                        return new UnderstanderAllowlistManager(
                                                mContext, getExecutor());
                                    }

                                    @Override
                                    public OperationGovernor getOperationGovernor() {
                                        return mOperationGovernor;
                                    }

                                    @Override
                                    public ShellInjector getShellInjector() {
                                        return mShellInjector;
                                    }
                                }));


        mLocalService = mService.new LocalService();

        mBinderService =
                new BinderService(
                        new BinderProxy(mService, mPackageManagerInternal),
                        mFakePermissionEnforcer);
        mAppBinderService =
                new AppBinderService(
                        new BinderProxy(mService, mPackageManagerInternal),
                        mFakePermissionEnforcer);

        mUser1 = new SystemService.TargetUser(USER_INFO_1);
        mUser2 = new SystemService.TargetUser(USER_INFO_2);
        mSystemUser = new SystemService.TargetUser(SYSTEM_USER_INFO);

        mMetadataUser1 = new PersonalContextManagerMetadata(USER_ID_1, mContext.getPackageName());
        mMetadataUser2 = new PersonalContextManagerMetadata(USER_ID_2, mContext.getPackageName());

        mBinderService.setEnabled(mMetadataUser1, true);
        mBinderService.setEnabled(mMetadataUser2, true);
    }

    @Test
    public void testOnUserStarting_createsComponentManager() {
        mService.onUserStarting(mUser1);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNotNull();
    }

    @Test
    public void testOnUserStarting_registersSettingContentObserver() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        verify(mContentResolver)
                .registerContentObserver(
                        eq(Settings.Secure.getUriFor(Settings.Secure.PERSONAL_CONTEXT_ENABLED)),
                        eq(false),
                        any(ContentObserver.class),
                        eq(UserHandle.USER_ALL));
    }

    @Test
    public void testOnUserUnlocked_registersComponentsAndMonitor() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager user1Manager = mService.getComponentManagerForUser(USER_ID_1);
        assertThat(user1Manager).isNotNull();

        // Verify that it tried to register components.
        verify(mPackageManager, atLeast(3)).queryIntentServices(any(), anyInt());
    }

    @Test
    public void testOnUserUnlocked_systemUser_registersInternalComponents() {
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                1,
                UserHandle.USER_SYSTEM);

        mService.onUserStarting(mSystemUser);
        mService.onUserUnlocked(mSystemUser);

        ContextComponentManager systemManager =
                mService.getComponentManagerForUser(UserHandle.USER_SYSTEM);
        assertThat(systemManager).isNotNull();
        assertThat(systemManager.getRenderers()).isNotEmpty();

        // Catch all renderer is registered.
        assertThat(
                systemManager.getRenderers().stream()
                        .anyMatch(renderer -> renderer instanceof CatchAllRenderer))
                .isTrue();
    }

    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
            Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION
    })
    @Test
    public void testOnUserUnlocked_augmentedAutofillFlagEnabled_registersRenderer() {
        mockAutofillDestinationService();

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();

        // Verify AutofillRenderer is registered.
        assertThat(
                componentManager.getRenderers().stream()
                        .anyMatch(renderer -> renderer instanceof AugmentedAutofillRenderer))
                .isTrue();
    }

    @EnableFlags(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
    @DisableFlags(Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION)
    @Test
    public void testOnUserUnlocked_augmentedAutofillFlagDisabled_doesNotRegisterRenderer() {
        mockAutofillDestinationService();

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();

        // Verify AutofillRenderer is NOT registered.
        assertThat(
                componentManager.getRenderers().stream()
                        .anyMatch(renderer -> renderer instanceof AugmentedAutofillRenderer))
                .isFalse();
    }


    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
            Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION
    })
    @Test
    public void testOnUserUnlocked_configEmpty_doesNotRegisterRenderer() {
        Context context = mContext.getMockUserContext(UserHandle.of(USER_ID_1));
        when(context.getString(
                        R.string.config_autofillInsightConverterComponent))
                .thenReturn("");

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();

        // Verify AutofillRenderer is NOT registered.
        assertThat(
                componentManager.getRenderers().stream()
                        .anyMatch(renderer -> renderer instanceof AugmentedAutofillRenderer))
                .isFalse();
    }

    @Test
    public void testOnUserUnlocked_withoutStarting_isResilient() {
        // Should not crash, and should create the manager.
        mService.onUserUnlocked(mUser1);

        ContextComponentManager user1Manager = mService.getComponentManagerForUser(USER_ID_1);
        assertThat(user1Manager).isNotNull();
    }

    @Test
    public void testOnUserStopping_cleansUp() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNotNull();

        mService.onUserStopping(mUser1);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNull();
        verify(mContentResolver).unregisterContentObserver(any(ContentObserver.class));
    }

    @Test
    public void testMultipleUserLifecycle() {
        // Start and unlock user 1
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNotNull();
        assertThat(mService.getComponentManagerForUser(USER_ID_2)).isNull();

        // Start and unlock user 2
        mService.onUserStarting(mUser2);
        mService.onUserUnlocked(mUser2);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNotNull();
        assertThat(mService.getComponentManagerForUser(USER_ID_2)).isNotNull();

        // Stop user 1
        mService.onUserStopping(mUser1);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNull();
        assertThat(mService.getComponentManagerForUser(USER_ID_2)).isNotNull();

        // Stop user 2
        mService.onUserStopping(mUser2);

        assertThat(mService.getComponentManagerForUser(USER_ID_1)).isNull();
        assertThat(mService.getComponentManagerForUser(USER_ID_2)).isNull();
    }

    @Test
    public void testNotEnabled_doesNotRegisterClients() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);
        mBinderService.setEnabled(mMetadataUser1, false);

        final InsightSurfaceClientInfo clientInfo = mock(InsightSurfaceClientInfo.class);
        mBinderService.registerInsightSurfaceClient(mMetadataUser1, clientInfo);

        verify(mEmbeddedInsightRenderer, never()).registerInsightSurfaceClient(clientInfo);
    }

    @Test
    public void testBecomesEnabled_allowsRegisteringClients() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);
        mBinderService.setEnabled(mMetadataUser1, false);

        final InsightSurfaceClientInfo clientInfo = mock(InsightSurfaceClientInfo.class);
        mBinderService.registerInsightSurfaceClient(mMetadataUser1, clientInfo);
        verify(mEmbeddedInsightRenderer, never()).registerInsightSurfaceClient(clientInfo);

        mBinderService.setEnabled(mMetadataUser1, true);
        mBinderService.registerInsightSurfaceClient(mMetadataUser1, clientInfo);
        verify(mEmbeddedInsightRenderer).registerInsightSurfaceClient(clientInfo);

    }

    @Test
    public void testSetDisabled_unregistersComponents() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);
        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();
        assertThat(componentManager.getRenderers()).isNotEmpty();

        mBinderService.setEnabled(mMetadataUser1, false);
        mService.handleIsEnabledSettingChanged(USER_ID_1);

        assertThat(componentManager.getRenderers()).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_PER_APP_SETTING_RESOURCE_DEFAULT)
    public void testIsPersonalContextModeEnabled_modeUnset_returnsDefault() {
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_UNSET);

        // Set default to disabled.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                0,
                USER_ID_1);
        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isFalse();

        // Set default to enabled.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                1,
                USER_ID_1);

        result = mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_PER_APP_SETTING_RESOURCE_DEFAULT)
    public void testIsPersonalContextModeEnabled_flagEnabled_returnsResourceDefault() {
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_UNSET);

        // Resource value and secure settings are false.
        mContext.getOrCreateTestableResources()
                .addOverride(R.bool.config_personalContextPerAppSettingDefault, false);
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                0,
                USER_ID_1);

        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isFalse();

        // Resource value is true.
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.bool.config_personalContextPerAppSettingDefault,
                        true);

        result = mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_PER_APP_SETTING_RESOURCE_DEFAULT)
    public void testIsPersonalContextModeEnabled_resourceFalseSettingTrue_returnsTrue() {
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_UNSET);

        // Resource value is false.
        mContext.getOrCreateTestableResources()
                .addOverride(R.bool.config_personalContextPerAppSettingDefault, false);
        // Secure setting returns true.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                1,
                USER_ID_1);

        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isTrue();
    }

    @Test
    public void testGetWorkflowTimeoutMs_returnsConfiguredTimeoutWhenAboveMinimum() {
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.integer.config_personalContextHintProcessingWorkflowTimeoutMs,
                        10_000);

        assertThat(mService.getWorkflowTimeoutMs()).isEqualTo(10_000);
    }

    @Test
    public void testGetWorkflowTimeoutMs_sanitizesBelowMinimum() {
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.integer.config_personalContextHintProcessingWorkflowTimeoutMs,
                        1_000);

        assertThat(mService.getWorkflowTimeoutMs())
                .isEqualTo(PersonalContextManagerService.DEFAULT_MIN_WORKFLOW_TIMEOUT_MS);
    }

    @Test
    public void testGetWorkflowTimeoutMs_sanitizesNegative() {
        mContext.getOrCreateTestableResources()
                .addOverride(
                        R.integer.config_personalContextHintProcessingWorkflowTimeoutMs,
                        -500);

        assertThat(mService.getWorkflowTimeoutMs())
                .isEqualTo(PersonalContextManagerService.DEFAULT_MIN_WORKFLOW_TIMEOUT_MS);
    }

    @Test
    public void testIsPersonalContextModeEnabled_modeOn_returnsTrue() {
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_ON);

        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isTrue();

        verify(mPackageManagerInternal)
                .getPersonalContextMode(TEST_PACKAGE_NAME, Process.myUid(), USER_ID_1);
    }

    @Test
    public void testIsPersonalContextModeEnabled_modeOff_returnsFalse() {
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF);

        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isFalse();

        verify(mPackageManagerInternal)
                .getPersonalContextMode(TEST_PACKAGE_NAME, Process.myUid(), USER_ID_1);
    }

    @Test
    public void testIsPersonalContextModeEnabled_packageNotFound_returnsFalse() {
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenThrow(new ParcelableException(
                        new PackageManager.NameNotFoundException(TEST_PACKAGE_NAME)));

        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadataUser1, TEST_PACKAGE_NAME);
        assertThat(result).isFalse();

        verify(mPackageManagerInternal)
                .getPersonalContextMode(TEST_PACKAGE_NAME, Process.myUid(), USER_ID_1);
    }

    @Test
    public void testSetPersonalContextModeEnabled_enabled_sendsOn() {
        mBinderService.setPersonalContextModeEnabled(
                mMetadataUser1, TEST_PACKAGE_NAME, /* enabled= */ true);

        verify(mPackageManagerInternal)
                .setPersonalContextMode(
                        TEST_PACKAGE_NAME,
                        Process.myUid(),
                        USER_ID_1,
                        PackageManager.PERSONAL_CONTEXT_MODE_USER_ON);
    }

    @Test
    public void testSetPersonalContextModeEnabled_disabled_sendsOff() {
        mBinderService.setPersonalContextModeEnabled(
                mMetadataUser1, TEST_PACKAGE_NAME, /* enabled= */ false);

        verify(mPackageManagerInternal)
                .setPersonalContextMode(
                        TEST_PACKAGE_NAME,
                        Process.myUid(),
                        USER_ID_1,
                        PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testSetPersonalContextModeEnabled_permissionsDenied_throwsSecurityException() {
        mFakePermissionEnforcer.revoke(Manifest.permission.CHANGE_PERSONAL_CONTEXT_MODE);

        assertThrows(
                SecurityException.class,
                () ->
                        mBinderService.setPersonalContextModeEnabled(
                                mMetadataUser1, TEST_PACKAGE_NAME, /* enabled= */ false));

        verifyNoInteractions(mPackageManagerInternal);
    }

    @Test
    public void testGetPersonalContextModeEnabledDefault() {
        // Set default to disabled.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                0,
                USER_ID_1);
        assertThat(mBinderService.getPersonalContextModeEnabledDefault(mMetadataUser1))
                .isEqualTo(0);

        // Set default to enabled.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                1,
                USER_ID_1);
        assertThat(mBinderService.getPersonalContextModeEnabledDefault(mMetadataUser1))
                .isEqualTo(1);

        // Set default to unset.
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                -1,
                USER_ID_1);
        assertThat(mBinderService.getPersonalContextModeEnabledDefault(mMetadataUser1))
                .isEqualTo(-1);
    }

    @Test
    public void testSetPersonalContextModeEnabledDefault() {
        // Set default to disabled (0).
        mBinderService.setPersonalContextModeEnabledDefault(mMetadataUser1, 0);
        assertThat(Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                -2,
                USER_ID_1)).isEqualTo(0);

        // Set default to enabled (1).
        mBinderService.setPersonalContextModeEnabledDefault(mMetadataUser1, 1);
        assertThat(Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                -2,
                USER_ID_1)).isEqualTo(1);

        // Set default to unset (-1).
        mBinderService.setPersonalContextModeEnabledDefault(mMetadataUser1, -1);
        assertThat(Settings.Secure.getIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_MODE_ENABLED_DEFAULT,
                -2,
                USER_ID_1)).isEqualTo(-2);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testSetPersonalContextModeEnabledDefault_noPermission_throwsSecurityException() {
        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.setPersonalContextModeEnabledDefault(mMetadataUser1, 1));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL
    })
    public void testPublishTriggeringHint_enforcesPermissionsAndAllowlist() {
        mService.onUserStarting(mUser1);

        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

        final int expectedPermissionFlags = AccessController.ACCESS_PUBLISH_HINTS_PERMISSION;
        verify(mAccessController)
                .enforcePermissions(
                        eq(Binder.getCallingPid()),
                        eq(Binder.getCallingUid()),
                        intThat(flags ->
                                (flags & expectedPermissionFlags) == expectedPermissionFlags));

        final int expectedAllowlistFlags = AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST;
        verify(mAccessController)
                .isPackageAllowed(
                        eq(mMetadataUser1.getPackageName()),
                        intThat(flags ->
                                (flags & expectedAllowlistFlags) == expectedAllowlistFlags));
    }

    // Re-enable or fix test when we fix up error handling
    @Ignore("b/504908793")
    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testPublishTriggeringHint_packageDisabled_throwsIllegalStateException() {
        mService.onUserStarting(mUser1);

        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF);
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        assertThrows(
                IllegalStateException.class,
                () -> mBinderService.publishTriggeringHint(
                        mMetadataUser1,
                        hints,
                        List.of(),
                        List.of()));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testPublishTriggeringHint_deepPackageDisabled_throwsIllegalStateException() {
        mService.onUserStarting(mUser1);

        final String enabledPackageName = "com.android.cts.test";
        when(mPackageManagerInternal.getPersonalContextMode(
                        eq(enabledPackageName), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_ON);

        final String disabledPackageName = "com.android.cts.test2";
        when(mPackageManagerInternal.getPersonalContextMode(
                        eq(disabledPackageName), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF);

        // Source package has per-app setting enabled, publishing hint succeeds.
        ContextHint enabledHint = new RecentViewHint.Builder()
                .setSourceAppActivityComponentName(
                        new ComponentName(enabledPackageName, "ActivityClass"))
                .build();
        mBinderService.publishTriggeringHint(
                mMetadataUser1,
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(enabledHint))),
                List.of(),
                List.of());

        // Source package has per-app setting disabled, publishing hint throws an exception.
        ContextHint disabledHint = new RecentViewHint.Builder()
                .setSourceAppActivityComponentName(
                        new ComponentName(disabledPackageName, "ActivityClass"))
                .build();
        assertThrows(
                IllegalStateException.class,
                () ->
                        mBinderService.publishTriggeringHint(
                                mMetadataUser1,
                                List.of(
                                        new android.app.personalcontext.hint.ContextHintWrapper(
                                                HintConversionUtils.toApp(disabledHint))),
                                List.of(),
                                List.of()));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testPublishTriggeringHint_accessDenied_throwsSecurityException() {
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        when(mAccessController.isPackageAllowed(any(), anyInt())).thenReturn(false);
        mService.onUserStarting(mUser1);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.publishTriggeringHint(
                        mMetadataUser1,
                        hints,
                        List.of(),
                        List.of()));
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL
    })
    public void testRegisterInsightSurfaceClient_enforcesPermissionsAndAllowlist() {
        mService.onUserStarting(mUser1);

        mBinderService.registerInsightSurfaceClient(
                mMetadataUser1, mock(InsightSurfaceClientInfo.class));

        final int expectedPermissionFlags =
                AccessController.ACCESS_PUBLISH_HINTS_PERMISSION
                        | AccessController.ACCESS_RECEIVE_INSIGHTS_PERMISSION;
        verify(mAccessController)
                .enforcePermissions(
                        anyInt(),
                        anyInt(),
                        intThat(flags ->
                                (flags & expectedPermissionFlags) == expectedPermissionFlags));

        final int expectedAllowlistFlags =
                AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                        | AccessController.ACCESS_RECEIVE_INSIGHTS_ALLOWLIST;
        verify(mAccessController)
                .isPackageAllowed(
                        eq(mMetadataUser1.getPackageName()),
                        intThat(flags ->
                                (flags & expectedAllowlistFlags) == expectedAllowlistFlags));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testRegisterInsightSurfaceClient_permissionFlagDisabled() {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE);

        assertDoesNotThrow(
                () ->
                        mBinderService.registerInsightSurfaceClient(
                                mMetadataUser1, mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterInsightSurfaceClient_accessDenied_throwsSecurityException() {
        when(mAccessController.isPackageAllowed(any(), anyInt())).thenReturn(false);
        mService.onUserStarting(mUser1);
        assertThrows(
                SecurityException.class,
                () ->
                        mBinderService.registerInsightSurfaceClient(
                                mMetadataUser1, mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    public void testRegisterInsightSurfaceClient() {
        mService.onUserStarting(mUser1);
        assertDoesNotThrow(
                () ->
                        mBinderService.registerInsightSurfaceClient(
                                mMetadataUser1, mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testUpdateEmbeddedClientInfo_hostPermissionDenied_throwsSecurityException() {
        mService.onUserStarting(mUser1);
        doThrow(new SecurityException()).when(mAccessController).enforcePermissions(anyInt(),
                anyInt(), eq(AccessController.ACCESS_HOST_INSIGHT_SURFACE_PERMISSION));

        assertThrows(
                SecurityException.class,
                () ->
                        mBinderService.updateEmbeddedClientInfo(
                                mMetadataUser1,
                                mock(InsightSurfaceClientInfo.class),
                                mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testUpdateEmbeddedClientInfo_permissionFlagDisabled() {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE);

        assertDoesNotThrow(
                () ->
                        mBinderService.updateEmbeddedClientInfo(
                                mMetadataUser1,
                                mock(InsightSurfaceClientInfo.class),
                                mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testUpdateEmbeddedClientInfo_accessDenied_throwsSecurityException() {
        when(mAccessController.isPackageAllowed(any(), anyInt())).thenReturn(false);
        mService.onUserStarting(mUser1);
        assertThrows(
                SecurityException.class,
                () ->
                        mBinderService.updateEmbeddedClientInfo(
                                mMetadataUser1,
                                mock(InsightSurfaceClientInfo.class),
                                mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    public void testUpdateEmbeddedClientInfo() {
        mService.onUserStarting(mUser1);
        assertDoesNotThrow(
                () ->
                        mBinderService.updateEmbeddedClientInfo(
                                mMetadataUser1,
                                mock(InsightSurfaceClientInfo.class),
                                mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testPublishInsightSurfaceHints_accessDenied_throwsException() {
        when(mAccessController.isPackageAllowed(
                any(), eq(AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST))).thenReturn(false);
        doThrow(new SecurityException()).when(mAccessController).enforcePermissions(anyInt(),
                anyInt(), eq(AccessController.ACCESS_PUBLISH_HINTS_ALLOWLIST
                        | AccessController.ACCESS_PUBLISH_HINTS_PERMISSION));
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        // Set the operating mode to default
        mService.setOperatingMode(USER_ID_1, PersonalContextManager.OPERATING_MODE_DEFAULT);

        mService.onUserStarting(mUser1);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.publishInsightSurfaceHints(
                        mMetadataUser1, hints, mock(InsightSurfaceClientInfo.class)));
    }

    @Test
    public void testPublishInsightSurfaceHints() {
        mService.onUserStarting(mUser1);
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        mBinderService.publishInsightSurfaceHints(
                mMetadataUser1, hints, mock(InsightSurfaceClientInfo.class));

        verify(mService).publishInsightSurfaceHints(
                eq(USER_ID_1),
                anyInt(),
                eq(mMetadataUser1.getPackageName()),
                eq(Set.of(hint)),
                any());
    }

    @Test
    public void testPublishInsightSurfaceHints_surfaceVisualizerSession_skipsWorkflow() {
        mService.onUserStarting(mUser1);
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));
        final InsightSurfaceClientInfo mockClientInfo = mock(InsightSurfaceClientInfo.class);
        final UUID clientId = UUID.randomUUID();
        when(mockClientInfo.getId()).thenReturn(clientId);

        when(mEmbeddedInsightRenderer.getRenderTokenForClient(any()))
                .thenReturn(new RenderToken(clientId, null));

        when(mSurfaceEmbeddedInsightRenderer.routeHintsToVisualizerSession(
                        eq(clientId), eq(Set.of(hint))))
                .thenReturn(true);

        mBinderService.publishInsightSurfaceHints(mMetadataUser1, hints, mockClientInfo);

        verify(mSurfaceEmbeddedInsightRenderer)
                .routeHintsToVisualizerSession(eq(clientId), eq(Set.of(hint)));
        verify(mService, never())
                .startHintProcessingWorkflow(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @Test
    public void testPublishInsightSurfaceHints_noSurfaceVisualizerSession_startsWorkflow() {
        mService.onUserStarting(mUser1);
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));
        final InsightSurfaceClientInfo mockClientInfo = mock(InsightSurfaceClientInfo.class);
        final UUID clientId = UUID.randomUUID();
        when(mockClientInfo.getId()).thenReturn(clientId);

        when(mEmbeddedInsightRenderer.getRenderTokenForClient(any()))
                .thenReturn(new RenderToken(clientId, null));
        when(mSurfaceEmbeddedInsightRenderer.routeHintsToVisualizerSession(
                        eq(clientId), eq(Set.of(hint))))
                .thenReturn(false);

        mBinderService.publishInsightSurfaceHints(mMetadataUser1, hints, mockClientInfo);

        verify(mService)
                .startHintProcessingWorkflow(
                        eq(USER_ID_1),
                        anyInt(),
                        eq(mMetadataUser1.getPackageName()),
                        eq(Set.of(hint)),
                        any(),
                        any(),
                        any());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testPublishInsightSurfaceHints_permissionDenied_throwsSecurityException() {
        mService.onUserStarting(mUser1);
        doAnswer(invocation -> {
            final @AccessController.Access int flags = invocation.getArgument(2);

            if ((flags & AccessController.ACCESS_PUBLISH_HINTS_PERMISSION)
                    == AccessController.ACCESS_PUBLISH_HINTS_PERMISSION) {
                throw new SecurityException();
            }

            return null;
        }).when(mAccessController).enforcePermissions(anyInt(), anyInt(), anyInt());
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        assertThrows(
                SecurityException.class,
                () ->
                        mBinderService.publishInsightSurfaceHints(
                                mMetadataUser1,
                                hints,
                                mock(InsightSurfaceClientInfo.class)));
    }

    // TODO(b/495521356): remove test when permission is removed entirely.
    @Test
    public void testIsEnabled_doesNotEnforcePermission() {
        PersonalContextManagerMetadata metadata = new PersonalContextManagerMetadata(mContext);
        mBinderService.setEnabled(metadata, /* enabled= */ false);
        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_READ_SETTINGS);

        // Read succeeds.
        assertThat(mBinderService.isEnabled(metadata)).isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testSetEnabled_permissionsDenied_throwsSecurityException() {
        PersonalContextManagerMetadata metadata = new PersonalContextManagerMetadata(mContext);
        mBinderService.setEnabled(metadata, /* enabled= */ false);
        assertThat(mBinderService.isEnabled(metadata)).isFalse();

        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.setEnabled(metadata, /* enabled= */ true));

        assertThat(mBinderService.isEnabled(metadata)).isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testSetEnabled_permissionFlagDisabled() {
        PersonalContextManagerMetadata metadata = new PersonalContextManagerMetadata(mContext);
        mBinderService.setEnabled(metadata, /* enabled= */ false);
        assertThat(mBinderService.isEnabled(metadata)).isFalse();

        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);

        assertDoesNotThrow(
                () -> mBinderService.setEnabled(metadata, /* enabled= */ true));

        assertThat(mBinderService.isEnabled(metadata)).isTrue();
    }

    @Test
    public void testSetEnabled_enablesSetting() {
        mBinderService.setEnabled(
                new PersonalContextManagerMetadata(mContext), /* enabled= */ true);

        assertSecureSetting(mContext, Settings.Secure.PERSONAL_CONTEXT_ENABLED, 1);
    }

    @Test
    public void testSetEnabled_disablesSetting() {
        mBinderService.setEnabled(
                new PersonalContextManagerMetadata(mContext), /* enabled= */ false);

        assertSecureSetting(mContext, Settings.Secure.PERSONAL_CONTEXT_ENABLED, 0);
    }

    @Test
    public void testSetPersonalContextModeEnabled_valueChanged_sendsBroadcast() {
        when(mPackageManagerInternal.setPersonalContextMode(any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(true);

        final String contentCapturePackageName = "test.content.capture";
        when(mContentCaptureManagerInternal.getContentCaptureServicePackageNameForUser(anyInt()))
                .thenReturn(contentCapturePackageName);

        final String sysUiIntelligencePackageName1 = "test.sysui.intelligence1";
        final String sysUiIntelligencePackageName2 = "test.sysui.intelligence2";
        when(mRoleManager.getRoleHoldersAsUser(
                        eq(PersonalContextManagerService.ROLE_SYSTEM_UI_INTELLIGENCE), any()))
                .thenReturn(List.of(sysUiIntelligencePackageName1, sysUiIntelligencePackageName2));

        mBinderService.setPersonalContextModeEnabled(
                mMetadataUser1, TEST_PACKAGE_NAME, /* enabled= */ true);

        // Broadcast is sent to app, content capture service, and sysui intelligence service.
        final List<String> expectedBroadcastReceivers =
                List.of(
                        TEST_PACKAGE_NAME,
                        contentCapturePackageName,
                        sysUiIntelligencePackageName1,
                        sysUiIntelligencePackageName2);
        assertPersonalContextModeChangeBroadcasts(expectedBroadcastReceivers);
    }

    @Test
    public void testSetPersonalContextModeEnabled_samePackage_dedupesBroadcast() {
        when(mPackageManagerInternal.setPersonalContextMode(any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(true);

        // The configured content capture package and the system UI intelligence role are the same
        // package name.
        final String contentCapturePackageName = "test.content.capture";
        when(mContentCaptureManagerInternal.getContentCaptureServicePackageNameForUser(anyInt()))
                .thenReturn(contentCapturePackageName);
        when(mRoleManager.getRoleHoldersAsUser(
                        eq(PersonalContextManagerService.ROLE_SYSTEM_UI_INTELLIGENCE), any()))
                .thenReturn(List.of(contentCapturePackageName));

        mBinderService.setPersonalContextModeEnabled(
                mMetadataUser1, TEST_PACKAGE_NAME, /* enabled= */ true);

        // Only one broadcast is sent to the content cpature package, not two.
        final List<String> expectedBroadcastReceivers =
                List.of(TEST_PACKAGE_NAME, contentCapturePackageName);

        assertPersonalContextModeChangeBroadcasts(expectedBroadcastReceivers);
    }

    @Test
    public void testSetPersonalContextModeEnabled_valueNotChanged_doesNotSendBroadcast() {
        // Returning false indicates the setting value did not change.
        when(mPackageManagerInternal.setPersonalContextMode(any(), anyInt(), anyInt(), anyInt()))
                .thenReturn(false);

        mBinderService.setPersonalContextModeEnabled(
                mMetadataUser1, TEST_PACKAGE_NAME, /* enabled= */ true);

        assertThat(mContext.getBroadcastIntents()).isEmpty();
    }

    @Test
    public void testPublishTriggeringHint() {
        mService.onUserStarting(mUser1);
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));
        mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

        verify(mService).startHintProcessingWorkflow(
                eq(USER_ID_1),
                anyInt(),
                eq(mMetadataUser1.getPackageName()),
                eq(Set.of(hint)),
                any(),
                any(),
                any());
    }

    @Test
    public void testPublishTriggeringHint_nullRenderTokens() {
        mService.onUserStarting(mUser1);
        final BundleHint hint = new BundleHint.Builder().build();
        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));
        mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

        verify(mService).startHintProcessingWorkflow(
                eq(USER_ID_1),
                anyInt(),
                eq(mMetadataUser1.getPackageName()),
                eq(Set.of(hint)),
                any(),
                any(),
                any());
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void testPublishRemoteAutofillHint() throws Exception {
        mockScreenWhisperBridgeService();
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final BundleHint hint = new BundleHint.Builder().build();
        final android.app.personalcontext.hint.ContextHintWrapper hintWrapper =
                new android.app.personalcontext.hint.ContextHintWrapper(
                        HintConversionUtils.toApp(hint));
        AutofillId autofillId = new AutofillId(123);
        IBinder token = new Binder();

        mBinderService.publishRemoteAutofillHint(
                mMetadataUser1, hintWrapper, autofillId, token, 1);

        verify(mService)
                .startHintProcessingWorkflow(
                        eq(USER_ID_1),
                        anyInt(),
                        eq(mMetadataUser1.getPackageName()),
                        eq(Set.of(hint)),
                        eq(Collections.emptySet()),
                        argThat(surfaces -> surfaces.stream().anyMatch(
                                s -> s instanceof RemoteAutofillSurface autofillSurface
                                        && autofillSurface.getAutofillId().equals(autofillId)
                                        && autofillSurface.getActivityTaskInfo() != null
                                        && autofillSurface.getActivityTaskInfo().getTaskId() == 1
                                        && autofillSurface.getActivityTaskInfo().getActivityId()
                                                != null
                                        && autofillSurface.getActivityTaskInfo().getActivityId()
                                                .getToken().equals(token))),
                        eq(Collections.emptySet()));
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void
            testPublishTriggeringHint_conversationUpdateEvent_routesToRemoteAutofillDestination()
                    throws Exception {
        mockScreenWhisperBridgeService();
        final ComponentName agentComponent = new ComponentName("test.agent", "AgentService");
        mockStatusBarManagerInternal(agentComponent.getPackageName(), USER_ID_1, true);

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        Understander mockUnderstander = mock(Understander.class);
        when(mockUnderstander.isAgentUnderstander()).thenReturn(true);
        when(mockUnderstander.getComponentName()).thenReturn(agentComponent);
        when(mockUnderstander.getInterestedHintClusters(any()))
                .thenAnswer(inv -> inv.getArgument(0));
        componentManager.register(mockUnderstander);

        AutofillId autofillId = new AutofillId(123);
        ActivityId activityId = new ActivityId(1, new Binder());
        ConversationData conversationData =
                new ConversationData.Builder()
                        .setActivityId(activityId)
                        .setProcessingStartTimestamp(Instant.now())
                        .setProcessingEndTimestamp(Instant.now())
                        .setComponentName(new ComponentName("test.pkg", "TestClass"))
                        .setInputBoxAutofillId(autofillId)
                        .setInputBoxText("text")
                        .setConversationTitle("title")
                        .setKeyboardShown(false)
                        .setLastMessageFromTheUser(false)
                        .setHasNewMessage(false)
                        .setChatMessages(List.of())
                        .build();
        ContentCaptureConversationEvent.ConversationUpdateEvent event =
                new ContentCaptureConversationEvent.ConversationUpdateEvent(
                        "session_id", Instant.now(), Instant.now(), conversationData);
        ContentCaptureConversationHint hint =
                new ContentCaptureConversationHint.Builder(event).build();

        final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                List.of(
                        new android.app.personalcontext.hint.ContextHintWrapper(
                                HintConversionUtils.toApp(hint)));

        mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

        ArgumentCaptor<Set<ContextDestination>> destinationsCaptor =
                ArgumentCaptor.forClass(Set.class);
        verify(mockUnderstander)
                .understand(any(), destinationsCaptor.capture(), any());

        assertThat(
                destinationsCaptor.getValue().stream()
                        .anyMatch(d -> d.getDestinationType()
                                == PersonalContextManager.DESTINATION_REMOTE_AUTOFILL))
                .isTrue();
        assertThat(
                destinationsCaptor.getValue().stream()
                        .anyMatch(d -> d.getDestinationType()
                                == PersonalContextManager.DESTINATION_SCREEN_WHISPER))
                .isFalse();
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void
            testPublishTriggeringHint_recentViewHint_derivesTaskIdAndMintsScreenWhisperSurface()
                    throws Exception {
        mockScreenWhisperBridgeService();
        final ComponentName agentComponent = new ComponentName("test.agent", "AgentService");
        mockStatusBarManagerInternal(agentComponent.getPackageName(), USER_ID_1, true);

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        Understander mockUnderstander = mock(Understander.class);
        when(mockUnderstander.isAgentUnderstander()).thenReturn(true);
        when(mockUnderstander.getComponentName()).thenReturn(agentComponent);
        when(mockUnderstander.getInterestedHintClusters(any()))
                .thenAnswer(inv -> inv.getArgument(0));
        componentManager.register(mockUnderstander);

        final ComponentName testComponent = new ComponentName("com.test.app", "TestActivity");
        final ActivityTaskManagerInternal mockAtmInternal =
                mock(ActivityTaskManagerInternal.class);
        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getComponentName()).thenReturn(testComponent);
        when(mockAssistInfo.getTaskId()).thenReturn(42);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(mockAtmInternal.getTopVisibleActivities()).thenReturn(List.of(mockAssistInfo));
        LocalServices.addService(ActivityTaskManagerInternal.class, mockAtmInternal);

        try {
            final RecentViewHint hint =
                    new RecentViewHint.Builder()
                            .setSourceAppActivityComponentName(testComponent)
                            .build();

            final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                    List.of(
                            new android.app.personalcontext.hint.ContextHintWrapper(
                                    HintConversionUtils.toApp(hint)));

            mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

            ArgumentCaptor<Set<ContextDestination>> destinationsCaptor =
                    ArgumentCaptor.forClass(Set.class);
            verify(mockUnderstander)
                    .understand(any(), destinationsCaptor.capture(), any());

            assertThat(
                    destinationsCaptor.getValue().stream()
                            .anyMatch(
                                    d ->
                                            d.getDestinationType()
                                                    == PersonalContextManager
                                                            .DESTINATION_SCREEN_WHISPER))
                    .isTrue();
        } finally {
            LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        }
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void
            testPublishTriggeringHint_noAgentUnderstander_prunesScreenWhisperAndAutofillSurfaces()
            throws Exception {
        mockScreenWhisperBridgeService();
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        Understander mockUnderstander = mock(Understander.class);
        when(mockUnderstander.isAgentUnderstander()).thenReturn(false);
        when(mockUnderstander.getInterestedHintClusters(any()))
                .thenAnswer(inv -> inv.getArgument(0));
        componentManager.register(mockUnderstander);

        final ComponentName testComponent = new ComponentName("com.test.app", "TestActivity");
        final ActivityTaskManagerInternal mockAtmInternal =
                mock(ActivityTaskManagerInternal.class);
        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getComponentName()).thenReturn(testComponent);
        when(mockAssistInfo.getTaskId()).thenReturn(42);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(mockAtmInternal.getTopVisibleActivities()).thenReturn(List.of(mockAssistInfo));
        LocalServices.addService(ActivityTaskManagerInternal.class, mockAtmInternal);

        try {
            final RecentViewHint hint =
                    new RecentViewHint.Builder()
                            .setSourceAppActivityComponentName(testComponent)
                            .build();

            final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                    List.of(
                            new android.app.personalcontext.hint.ContextHintWrapper(
                                    HintConversionUtils.toApp(hint)));

            mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

            ArgumentCaptor<Set<ContextDestination>> destinationsCaptor =
                    ArgumentCaptor.forClass(Set.class);
            verify(mockUnderstander)
                    .understand(any(), destinationsCaptor.capture(), any());

            assertThat(
                    destinationsCaptor.getValue().stream()
                            .anyMatch(
                                    d ->
                                            d.getDestinationType()
                                                    == PersonalContextManager
                                                            .DESTINATION_SCREEN_WHISPER))
                    .isFalse();
            assertThat(
                    destinationsCaptor.getValue().stream()
                            .anyMatch(
                                    d ->
                                            d.getDestinationType()
                                                    == PersonalContextManager
                                                            .DESTINATION_REMOTE_AUTOFILL))
                    .isFalse();
        } finally {
            LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        }
    }

    @Test
    @EnableFlags(android.app.Flags.FLAG_STATUS_BAR_AGENT_ICON)
    public void
            testPublishTriggeringHint_canSetAgentTaskFalse_prunesScreenWhisperAndAutofillSurfaces()
            throws Exception {
        mockScreenWhisperBridgeService();
        final ComponentName agentComponent = new ComponentName("test.agent", "AgentService");
        mockStatusBarManagerInternal(agentComponent.getPackageName(), USER_ID_1, false);

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        ContextComponentManager componentManager = mService.getComponentManagerForUser(USER_ID_1);
        Understander mockUnderstander = mock(Understander.class);
        when(mockUnderstander.isAgentUnderstander()).thenReturn(true);
        when(mockUnderstander.getComponentName()).thenReturn(agentComponent);
        when(mockUnderstander.getInterestedHintClusters(any()))
                .thenAnswer(inv -> inv.getArgument(0));
        componentManager.register(mockUnderstander);

        final ComponentName testComponent = new ComponentName("com.test.app", "TestActivity");
        final ActivityTaskManagerInternal mockAtmInternal =
                mock(ActivityTaskManagerInternal.class);
        final ActivityAssistInfo mockAssistInfo = mock(ActivityAssistInfo.class);
        when(mockAssistInfo.getComponentName()).thenReturn(testComponent);
        when(mockAssistInfo.getTaskId()).thenReturn(42);
        when(mockAssistInfo.getShareableActivityToken()).thenReturn(new Binder());
        when(mockAtmInternal.getTopVisibleActivities()).thenReturn(List.of(mockAssistInfo));
        LocalServices.addService(ActivityTaskManagerInternal.class, mockAtmInternal);

        try {
            final RecentViewHint hint =
                    new RecentViewHint.Builder()
                            .setSourceAppActivityComponentName(testComponent)
                            .build();

            final List<android.app.personalcontext.hint.ContextHintWrapper> hints =
                    List.of(
                            new android.app.personalcontext.hint.ContextHintWrapper(
                                    HintConversionUtils.toApp(hint)));

            mBinderService.publishTriggeringHint(mMetadataUser1, hints, List.of(), List.of());

            ArgumentCaptor<Set<ContextDestination>> destinationsCaptor =
                    ArgumentCaptor.forClass(Set.class);
            verify(mockUnderstander)
                    .understand(any(), destinationsCaptor.capture(), any());

            assertThat(
                    destinationsCaptor.getValue().stream()
                            .anyMatch(
                                    d ->
                                            d.getDestinationType()
                                                    == PersonalContextManager
                                                            .DESTINATION_SCREEN_WHISPER))
                    .isFalse();
            assertThat(
                    destinationsCaptor.getValue().stream()
                            .anyMatch(
                                    d ->
                                            d.getDestinationType()
                                                    == PersonalContextManager
                                                            .DESTINATION_REMOTE_AUTOFILL))
                    .isFalse();
        } finally {
            LocalServices.removeServiceForTest(ActivityTaskManagerInternal.class);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS)
    public void testPublishInsight_permissionDenied_throwsSecurityException() {
        mService.onUserStarting(mUser1);
        doAnswer(invocation -> {
            @AccessController.Access int flags = invocation.getArgument(2);

            if ((flags & AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION)
                    == AccessController.ACCESS_PUBLISH_INSIGHTS_PERMISSION) {
                throw new SecurityException();
            }
            return null;
        }).when(mAccessController).enforcePermissions(anyInt(), anyInt(), anyInt());

        BundleInsight insight = new BundleInsight.Builder().build();
        ContextInsightWrapper wrapper = new ContextInsightWrapper(insight);
        List<ContextInsightWrapper> insights = List.of(wrapper);

        assertThrows(
                SecurityException.class,
                () -> mBinderService.publishInsight(
                        mMetadataUser1, insights, TEST_COMPONENT_UUID));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testPublishInsight_accessDenied_throwsException() {
        BundleInsight insight = new BundleInsight.Builder().build();
        ContextInsightWrapper wrapper = new ContextInsightWrapper(insight);
        List<ContextInsightWrapper> insights = List.of(wrapper);

        when(mAccessController.isPackageAllowed(any(), anyInt())).thenReturn(false);
        mService.onUserStarting(mUser1);

        assertThrows(
                Exception.class,
                () -> mBinderService.publishInsight(
                        mMetadataUser1, insights, TEST_COMPONENT_UUID));

        verify(mService, never())
                .startPublishedInsightWorkflow(
                        eq(USER_ID_1), eq(TEST_COMPONENT_UUID.getUuid()), eq(Set.of(insight)));
    }

    @Test
    public void testPublishInsight_accessGranted_succeeds() {
        BundleInsight insight = new BundleInsight.Builder().build();
        ContextInsightWrapper wrapper = new ContextInsightWrapper(insight);
        List<ContextInsightWrapper> insights = List.of(wrapper);

        mService.onUserStarting(mUser1);
        mBinderService.publishInsight(mMetadataUser1, insights, TEST_COMPONENT_UUID);

        verify(mService)
                .startPublishedInsightWorkflow(
                        eq(USER_ID_1), eq(TEST_COMPONENT_UUID.getUuid()), eq(Set.of(insight)));
    }

    @Test
    public void testLocalService_publishTriggeringHint() {
        Set<ContextHint> hints = new HashSet<>();
        hints.add(new BundleHint.Builder().build());
        mLocalService.publishTriggeringHint(hints, null, USER_ID_1);

        verify(mService).startHintProcessingWorkflow(
                eq(USER_ID_1),
                anyInt(),
                eq("android"),
                eq(hints),
                any(),
                any(),
                any());
    }

    @Test
    public void testLocalService_publishTriggeringHint_personalContextDisabled() {
        // Per-app personal context setting is disabled.
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF);

        Set<ContextHint> hints = new HashSet<>();
        hints.add(new BundleHint.Builder().build());
        mLocalService.publishTriggeringHint(hints, null, USER_ID_1);

        // startHintProcessingWorkflow runs but does not throw an exception.
        verify(mService).startHintProcessingWorkflow(
                eq(USER_ID_1), anyInt(), any(), eq(hints), any(), any(), any());
    }

    @Test
    public void testLocalService_publishTriggeringHint_exceptionCaught_doesNotThrow() {
        mService.onUserStarting(mUser1);
        doThrow(new RuntimeException("Test Exception"))
                .when(mService)
                .startHintProcessingWorkflow(
                        anyInt(), anyInt(), any(), any(), any(), any(), any());

        Set<ContextHint> hints = new HashSet<>();
        hints.add(new BundleHint.Builder().build());

        // Exception is caught inside runOnExecutor and does not throw
        mLocalService.publishTriggeringHint(hints, null, USER_ID_1);
    }

    @Test
    public void testLocalService_isPersonalContextServiceEnabledForPackage() {
        mService.onUserStarting(mUser1);
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenReturn(PackageManager.PERSONAL_CONTEXT_MODE_USER_ON);

        assertThat(
                mLocalService.isPersonalContextServiceEnabledForPackage(
                        mContext.getPackageName(), USER_ID_1))
                .isTrue();
    }

    @Test
    public void testLocalService_isPersonalContextServiceEnabledForPackage_serviceDisabled() {
        mService.onUserStarting(mUser1);
        mService.onUserStarting(mUser2);
        mBinderService.setEnabled(mMetadataUser1, false);
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt())).thenReturn(
                PackageManager.PERSONAL_CONTEXT_MODE_USER_ON);

        assertThat(
                mLocalService.isPersonalContextServiceEnabledForPackage(mContext.getPackageName(),
                        USER_ID_1)).isFalse();
        verify(mPackageManagerInternal, never()).getPersonalContextMode(any(), anyInt(),
                eq(USER_ID_1));

        assertThat(
                mLocalService.isPersonalContextServiceEnabledForPackage(mContext.getPackageName(),
                        USER_ID_2)).isTrue();
    }

    @Test
    public void testLocalService_isPersonalContextServiceEnabledForPackage_packageDisabled() {
        mService.onUserStarting(mUser1);
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt())).thenReturn(
                PackageManager.PERSONAL_CONTEXT_MODE_USER_OFF);

        assertThat(
                mLocalService.isPersonalContextServiceEnabledForPackage(mContext.getPackageName(),
                        USER_ID_1)).isFalse();
    }

    @Test
    public void testLocalService_isPersonalContextServiceEnabledForPackage_exceptionCaught() {
        mService.onUserStarting(mUser1);
        when(mPackageManagerInternal.getPersonalContextMode(any(), anyInt(), anyInt()))
                .thenThrow(new RuntimeException("Test Exception"));

        // Exception caught in runBlockingOnExecutorWithResult, logs and returns false
        assertThat(
                mLocalService.isPersonalContextServiceEnabledForPackage(
                        mContext.getPackageName(), USER_ID_1))
                .isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_updatesSetting() throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        mBinderService.setUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                true);

        // Verify that setUnderstanderEnabled was called on mUnderstanderSettings with true.
        verify(mUnderstanderSettings).setUnderstanderEnabled(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true);

        // Verify that it is enabled using the spy itself.
        assertThat(mUnderstanderSettings.isUnderstanderEnabled(componentName))
                .isTrue();
        assertThat(mUnderstanderSettings.isUnderstanderPreviouslyEnabled(componentName))
                .isTrue();

        // Now disable it
        mBinderService.setUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                false);

        // Verify that setUnderstanderEnabled was called on mUnderstanderSettings with false.
        verify(mUnderstanderSettings).setUnderstanderEnabled(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, false);

        // Verify that it is disabled using the spy itself.
        assertThat(mUnderstanderSettings.isUnderstanderEnabled(componentName))
                .isFalse();
        assertThat(mUnderstanderSettings.isUnderstanderPreviouslyEnabled(componentName))
                .isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_serviceDisabled_enablesService() throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        // Explicitly disable the service first for USER_ID_1
        mBinderService.setEnabled(mMetadataUser1, false);
        assertThat(mBinderService.isEnabled(mMetadataUser1)).isFalse();

        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        mBinderService.setUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                true);

        assertThat(mUnderstanderSettings.isUnderstanderEnabled(componentName)).isTrue();
        assertThat(mBinderService.isEnabled(mMetadataUser1)).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_accessDenied_doesNotEnable() throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());
        doReturn(false).when(mAccessController).isServiceAllowed(eq(serviceInfo), anyInt());

        mBinderService.setUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                true);

        verify(mUnderstanderSettings, never()).setUnderstanderEnabled(
                any(), anyInt(), any(Boolean.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_notAllowed_doesNotEnable() throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        doReturn(false).when(mService).isUnderstanderComponentAllowed(
                eq(USER_ID_1),
                eq(componentName),
                eq(PersonalContextManager.UNDERSTANDER_TYPE_AGENT));

        mBinderService.setUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                true);

        verify(mUnderstanderSettings, never()).setUnderstanderEnabled(
                any(), anyInt(), any(Boolean.class));
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_notAllowed_allowsDisabling() throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        doReturn(false).when(mService).isUnderstanderComponentAllowed(
                eq(USER_ID_1),
                eq(componentName),
                eq(PersonalContextManager.UNDERSTANDER_TYPE_AGENT));

        mBinderService.setUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                false);

        verify(mUnderstanderSettings).setUnderstanderEnabled(
                eq(componentName), eq(PersonalContextManager.UNDERSTANDER_TYPE_AGENT), eq(false));
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_secondaryUser_usesTargetUserPackageManager()
            throws Exception {
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();

        final PackageManager packageManagerUser2 = mock(PackageManager.class);
        doReturn(serviceInfo).when(packageManagerUser2).getServiceInfo(eq(componentName), anyInt());
        mContext.addMockUserContext(UserHandle.of(USER_ID_2), packageManagerUser2);

        mService.onUserStarting(mUser2);

        final PersonalContextManagerMetadata metadataUser2 =
                new PersonalContextManagerMetadata(USER_ID_2, mContext.getPackageName());
        mBinderService.setUnderstanderEnabled(
                metadataUser2, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT,
                true);

        verify(packageManagerUser2, atLeastOnce()).getServiceInfo(eq(componentName), anyInt());
        verify(mPackageManager, never()).getServiceInfo(eq(componentName), anyInt());
        verify(mUnderstanderSettings).setUnderstanderEnabled(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true);
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testGetEnabledUnderstanders_flagDisabled_throwsAndReturnsEmpty() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> mBinderService.getEnabledUnderstanders(mMetadataUser1));

        final List<ComponentName> serviceResult = mService.getEnabledUnderstanders(USER_ID_1);
        assertThat(serviceResult).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testGetEnabledUnderstanders_returnsEnabledComponents() throws Exception {
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                1,
                USER_ID_1);
        final ComponentName comp1 = new ComponentName("test.pkg1", "Service1");
        final ComponentName comp2 = new ComponentName("test.pkg2", "Service2");
        final ServiceInfo serviceInfo1 = new ServiceInfo();
        serviceInfo1.packageName = comp1.getPackageName();
        serviceInfo1.name = comp1.getClassName();
        serviceInfo1.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo1).when(mPackageManager).getServiceInfo(eq(comp1), anyInt());

        final ServiceInfo serviceInfo2 = new ServiceInfo();
        serviceInfo2.packageName = comp2.getPackageName();
        serviceInfo2.name = comp2.getClassName();
        serviceInfo2.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo2).when(mPackageManager).getServiceInfo(eq(comp2), anyInt());

        mEnabledUnderstanders.add(
                new UnderstanderSettings.EnabledUnderstander(
                        comp1, PersonalContextManager.UNDERSTANDER_TYPE_AGENT));
        mEnabledUnderstanders.add(
                new UnderstanderSettings.EnabledUnderstander(
                        comp2, PersonalContextManager.UNDERSTANDER_TYPE_OEM));
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        List<ComponentName> result = mBinderService.getEnabledUnderstanders(mMetadataUser1);

        assertThat(result).containsExactly(comp1, comp2);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testGetEnabledUnderstanders_noUnderstanders_returnsEmptyList() {
        mService.onUserStarting(mUser1);

        final List<ComponentName> result =
                mBinderService.getEnabledUnderstanders(mMetadataUser1);

        assertThat(result).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testIsUnderstanderComponentAllowed_binderCall() {
        mService.onUserStarting(mUser1);
        final ComponentName comp = new ComponentName(TEST_ASSISTANT_PACKAGE, "Service");

        doReturn(true).when(mService).isUnderstanderComponentAllowed(
                USER_ID_1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        assertThat(mBinderService.isUnderstanderComponentAllowed(
                mMetadataUser1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .isTrue();

        doReturn(false).when(mService).isUnderstanderComponentAllowed(
                USER_ID_1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        assertThat(mBinderService.isUnderstanderComponentAllowed(
                mMetadataUser1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .isFalse();
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testIsUnderstanderComponentAllowed_flagDisabled_throwsException() {
        final ComponentName comp = new ComponentName("test.pkg", "Service");
        assertThrows(UnsupportedOperationException.class,
                () -> mBinderService.isUnderstanderComponentAllowed(
                        mMetadataUser1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT));
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRegisterUnderstanderCallback_flagDisabled_throwsException() {
        IUnderstanderCallback callback = new IUnderstanderCallback.Stub() {
            @Override
            public void onEnabledUnderstandersChanged() {}
        };
        assertThrows(
                UnsupportedOperationException.class,
                () -> mBinderService.registerUnderstanderCallback(mMetadataUser1, callback));
        assertThrows(
                UnsupportedOperationException.class,
                () -> mBinderService.unregisterUnderstanderCallback(mMetadataUser1, callback));
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRegisterUnderstanderCallback_notifiedOnUnderstanderChanges() throws Exception {
        Settings.Secure.putIntForUser(
                mContext.getContentResolver(),
                Settings.Secure.PERSONAL_CONTEXT_ENABLED,
                1,
                USER_ID_1);
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final java.util.concurrent.atomic.AtomicInteger callCount =
                new java.util.concurrent.atomic.AtomicInteger(0);
        IUnderstanderCallback callback = new IUnderstanderCallback.Stub() {
            @Override
            public void onEnabledUnderstandersChanged() {
                callCount.incrementAndGet();
            }
        };
        mBinderService.registerUnderstanderCallback(mMetadataUser1, callback);

        assertThat(callCount.get()).isEqualTo(0);

        // Trigger change
        mService.handleIsEnabledSettingChanged(USER_ID_1);

        assertThat(callCount.get()).isEqualTo(1);

        // Unregister callback
        mBinderService.unregisterUnderstanderCallback(mMetadataUser1, callback);

        mService.handleIsEnabledSettingChanged(USER_ID_1);
        assertThat(callCount.get()).isEqualTo(1);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS
    })
    public void testSetUnderstanderEnabled_permissionsDenied_throwsSecurityException() {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);

        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        assertThrows(
                SecurityException.class,
                () -> mBinderService.setUnderstanderEnabled(
                        mMetadataUser1, componentName,
                        PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true));
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRequestUnderstanderEnabled_prevEnabled_enablesImmediately() {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");

        // Mock previously enabled
        UnderstanderSettings.EnabledUnderstander eu = new UnderstanderSettings.EnabledUnderstander(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        mPreviouslyEnabledUnderstanders.add(eu);

        mBinderService.requestUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);

        // Verify it was enabled directly without starting consent activity
        verify(mUnderstanderSettings).setUnderstanderEnabled(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true);
        assertThat(mContext.getStartedIntents()).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRequestUnderstanderEnabled_notPrevEnabled_startsConsent() throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");

        mBinderService.requestUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);

        // Verify it was NOT enabled directly
        verify(mUnderstanderSettings, never()).setUnderstanderEnabled(
                any(), anyInt(), any(Boolean.class));

        // Verify the consent activity was started
        List<Intent> startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(1);
        Intent startedIntent = startedIntents.get(0);
        assertThat(startedIntent.getAction()).isEqualTo(
                PersonalContextManager.ACTION_REQUEST_ENABLE_PERSONAL_CONTEXT_UNDERSTANDER);
        assertThat(startedIntent.getPackage()).isEqualTo(
                mContext.getString(R.string.config_systemUi));
        assertThat((ComponentName) startedIntent.getParcelableExtra(
                PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_COMPONENT))
                .isEqualTo(componentName);
        assertThat(startedIntent.getIntExtra(
                PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_TYPE, -1))
                .isEqualTo(PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        assertThat(startedIntent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class))
                .isEqualTo(mUser1.getUserHandle());
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRequestUnderstanderEnabled_notPrevEnabled_customConsentConfirmed()
            throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");

        // Mock custom consent activity exists
        final ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.activityInfo = new ActivityInfo();
        resolveInfo.activityInfo.packageName = componentName.getPackageName();
        resolveInfo.activityInfo.name = "ConsentIntroActivity";

        ArgumentMatcher<Intent> intentMatcher =
                intent -> PersonalContextManager
                        .ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO
                        .equals(intent.getAction())
                        && componentName.getPackageName().equals(intent.getPackage());

        when(mPackageManager.queryIntentActivitiesAsUser(
                        argThat(intentMatcher), any(), anyInt()))
                .thenReturn(List.of(resolveInfo));

        mBinderService.requestUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);

        // Verify it was NOT enabled directly
        verify(mUnderstanderSettings, never()).setUnderstanderEnabled(
                any(), anyInt(), any(Boolean.class));

        // Verify custom consent intro activity was started
        List<Intent> startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(1);
        Intent customConsentIntent = startedIntents.get(0);
        assertThat(customConsentIntent.getAction()).isEqualTo(
                PersonalContextManager.ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO);
        assertThat(customConsentIntent.getPackage()).isEqualTo(componentName.getPackageName());

        final RegistrationRequest request = customConsentIntent.getParcelableExtra(
                PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_REQUEST,
                RegistrationRequest.class);
        assertThat(request).isNotNull();
        final ResultReceiver resultReceiver = request.getResultReceiver();
        assertThat(resultReceiver).isNotNull();

        // Send confirmed response to ResultReceiver
        resultReceiver.send(RegistrationResponse.RESPONSE_PROCEED, null);

        // Verify the system UI's request-enable activity is now started
        startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(2);
        Intent startedIntent = startedIntents.get(1);
        assertThat(startedIntent.getAction()).isEqualTo(
                PersonalContextManager.ACTION_REQUEST_ENABLE_PERSONAL_CONTEXT_UNDERSTANDER);
        assertThat(startedIntent.getPackage()).isEqualTo(
                mContext.getString(com.android.internal.R.string.config_systemUi));
        assertThat(startedIntent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class))
                .isEqualTo(mUser1.getUserHandle());
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRequestUnderstanderEnabled_secondaryUser_passesTargetUserInConsentIntent()
            throws Exception {
        mService.onUserStarting(mUser2);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");

        mBinderService.requestUnderstanderEnabled(
                mMetadataUser2, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);

        List<Intent> startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(1);
        Intent startedIntent = startedIntents.get(0);
        assertThat(startedIntent.getAction()).isEqualTo(
                PersonalContextManager.ACTION_REQUEST_ENABLE_PERSONAL_CONTEXT_UNDERSTANDER);
        assertThat(startedIntent.getPackage()).isEqualTo(
                mContext.getString(R.string.config_systemUi));
        assertThat(startedIntent.getParcelableExtra(Intent.EXTRA_USER, UserHandle.class))
                .isEqualTo(mUser2.getUserHandle());
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRequestUnderstanderEnabled_notPrevEnabled_customConsentCancelled()
            throws Exception {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");

        // Mock custom consent activity exists
        final ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.activityInfo = new ActivityInfo();
        resolveInfo.activityInfo.packageName = componentName.getPackageName();
        resolveInfo.activityInfo.name = "ConsentIntroActivity";

        ArgumentMatcher<Intent> intentMatcher =
                intent -> PersonalContextManager
                        .ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO
                        .equals(intent.getAction())
                        && componentName.getPackageName().equals(intent.getPackage());

        when(mPackageManager.queryIntentActivitiesAsUser(
                        argThat(intentMatcher), any(), anyInt()))
                .thenReturn(List.of(resolveInfo));

        mBinderService.requestUnderstanderEnabled(
                mMetadataUser1, componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT);

        // Verify custom consent intro activity was started
        List<Intent> startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(1);
        Intent customConsentIntent = startedIntents.get(0);
        assertThat(customConsentIntent.getAction()).isEqualTo(
                PersonalContextManager.ACTION_LAUNCH_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO);

        final RegistrationRequest request = customConsentIntent.getParcelableExtra(
                PersonalContextManager.EXTRA_PERSONAL_CONTEXT_UNDERSTANDER_CONSENT_INTRO_REQUEST,
                RegistrationRequest.class);
        assertThat(request).isNotNull();
        final ResultReceiver resultReceiver = request.getResultReceiver();
        assertThat(resultReceiver).isNotNull();

        // Send cancelled response to ResultReceiver
        resultReceiver.send(RegistrationResponse.RESPONSE_CANCEL, null);

        // Verify the system UI's request-enable activity is NOT started
        startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(1);
    }

    @Test
    public void testRegistrationRequest_builderAndGetters() {
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final int type = PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
        final ResultReceiver resultReceiver = new ResultReceiver(null);

        final RegistrationRequest request =
                new RegistrationRequest(componentName, type, resultReceiver);

        assertThat(request.getComponentName()).isEqualTo(componentName);
        assertThat(request.getType()).isEqualTo(type);
        assertThat(request.getResultReceiver()).isEqualTo(resultReceiver);
    }

    @Test
    public void testRegistrationRequest_parcelable() {
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final int type = PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
        final ResultReceiver resultReceiver = new ResultReceiver(null);

        final RegistrationRequest request =
                new RegistrationRequest(componentName, type, resultReceiver);

        final Parcel parcel = Parcel.obtain();
        final RegistrationRequest outputRequest;
        try {
            request.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            outputRequest = RegistrationRequest.CREATOR.createFromParcel(parcel);
        } finally {
            parcel.recycle();
        }

        assertThat(outputRequest.getComponentName()).isEqualTo(componentName);
        assertThat(outputRequest.getType()).isEqualTo(type);
        assertThat(outputRequest.getResultReceiver()).isNotNull();
    }

    @Test
    public void testRegistrationResponse_getters() {
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        final int type = PersonalContextManager.UNDERSTANDER_TYPE_AGENT;
        final ResultReceiver resultReceiver = new ResultReceiver(null);
        final RegistrationRequest request =
                new RegistrationRequest(componentName, type, resultReceiver);

        final int responseCode = RegistrationResponse.RESPONSE_PROCEED;
        final RegistrationResponse response = new RegistrationResponse(request, responseCode);

        assertThat(response.getRequest()).isEqualTo(request);
        assertThat(response.getResponse()).isEqualTo(responseCode);
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS
    })
    public void testRequestUnderstanderEnabled_permissionsDenied_throwsSecurityException() {
        mService.onUserStarting(mUser1);
        mFakePermissionEnforcer.revoke(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");

        assertThrows(
                SecurityException.class,
                () -> mBinderService.requestUnderstanderEnabled(
                        mMetadataUser1, componentName,
                        PersonalContextManager.UNDERSTANDER_TYPE_AGENT));
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetUnderstanderEnabled_flagDisabled_throwsUnsupportedOperationException() {
        mService.onUserStarting(mUser1);
        final ComponentName componentName = new ComponentName("test.pkg", "TestService");
        assertThrows(
                UnsupportedOperationException.class,
                () -> mBinderService.setUnderstanderEnabled(
                        mMetadataUser1, componentName,
                        PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true));
    }
    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
            Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION
    })
    @Test
    public void testLocalService_publishAugmentedAutofillHint_destinationEnabled() {
        mockAutofillDestinationService();

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        AutofillInlineRequestHint mockHint = mock(AutofillInlineRequestHint.class);
        InlineAutofillData mockData = mock(InlineAutofillData.class);

        mLocalService.publishAugmentedAutofillHint(mockHint, mockData, USER_ID_1);

        verify(mService)
                .startHintProcessingWorkflow(
                        eq(USER_ID_1),
                        anyInt(),
                        eq("android"),
                        eq(Set.of(mockHint)),
                        any(),
                        any(),
                        any());
    }

    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
            Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION
    })
    @Test
    public void testLocalService_publishAugmentedAutofillHint_secondaryUser_destinationEnabled() {
        mockAutofillDestinationService();

        mService.onUserStarting(mUser2);
        mService.onUserUnlocked(mUser2);

        AutofillInlineRequestHint mockHint = mock(AutofillInlineRequestHint.class);
        InlineAutofillData mockData = mock(InlineAutofillData.class);

        mLocalService.publishAugmentedAutofillHint(mockHint, mockData, USER_ID_2);

        verify(mService)
                .startHintProcessingWorkflow(
                        eq(USER_ID_2),
                        anyInt(),
                        eq("android"),
                        eq(Set.of(mockHint)),
                        any(),
                        any(),
                        any());
    }

    @EnableFlags(Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE)
    @DisableFlags(Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION)
    @Test
    public void testLocalService_publishAugmentedAutofillHint_destinationDisabled() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        AutofillInlineRequestHint mockHint = mock(AutofillInlineRequestHint.class);
        InlineAutofillData mockData = mock(InlineAutofillData.class);

        mLocalService.publishAugmentedAutofillHint(mockHint, mockData, USER_ID_1);

        verify(mService, never())
                .startHintProcessingWorkflow(anyInt(), anyInt(), any(), any(), any(), any(), any());
    }

    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
            Flags.FLAG_ENABLE_AUGMENTED_AUTOFILL_DESTINATION
    })
    @Test
    public void testLocalService_publishAugmentedAutofillHint_exceptionCaught_doesNotThrow() {
        mockAutofillDestinationService();
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        doThrow(new RuntimeException("Test Exception"))
                .when(mService)
                .startHintProcessingWorkflow(
                        anyInt(), anyInt(), any(), any(), any(), any(), any());

        AutofillInlineRequestHint mockHint = mock(AutofillInlineRequestHint.class);
        InlineAutofillData mockData = mock(InlineAutofillData.class);

        // Exception is caught inside runOnExecutor and does not throw
        mLocalService.publishAugmentedAutofillHint(mockHint, mockData, USER_ID_1);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testLocalService_triggerFeedback_serviceNotEnabledForUser_doesNothing() {
        mBinderService.setEnabled(mMetadataUser1, false);

        PendingIntent feedbackIntent = mock(PendingIntent.class);
        when(feedbackIntent.getCreatorPackage()).thenReturn("com.example.app");

        mLocalService.triggerFeedback(USER_ID_1, feedbackIntent, /* feedbackRequest= */ null);

        assertThat(mContext.getStartedIntents()).isEmpty();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testLocalService_triggerFeedback_nullFeedbackActivity_doesNothing() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        mLocalService.triggerFeedback(USER_ID_1, null, /* feedbackRequest= */ null);

        assertThat(mContext.getStartedIntents()).isEmpty();
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testLocalService_triggerFeedback_validParams_launchesConfirmationActivity() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        PendingIntent feedbackIntent = mock(PendingIntent.class);
        when(feedbackIntent.getCreatorPackage()).thenReturn("com.example.app");

        mLocalService.triggerFeedback(USER_ID_1, feedbackIntent, /* feedbackRequest= */ null);

        assertThat(mContext.getStartedIntents()).hasSize(1);
        Intent intent = mContext.getStartedIntents().get(0);
        assertThat(intent.getAction())
                .isEqualTo(
                        android.app.personalcontext.PersonalContextManager
                                .ACTION_REQUEST_FEEDBACK_CONFIRMATION);
        assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME)).isEqualTo("com.example.app");
        assertThat(
                intent.getParcelableExtra(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_FEEDBACK_RESULT_RECEIVER,
                        ResultReceiver.class))
                .isNotNull();

        assertThat(mContext.getStartedActivityOptions()).hasSize(1);
        final ActivityOptions options =
                ActivityOptions.fromBundle(mContext.getStartedActivityOptions().get(0));
        assertThat(options.getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testLocalService_triggerFeedback_userAgrees_executesFeedbackActivity()
            throws Exception {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        PendingIntent feedbackIntent = mock(PendingIntent.class);
        when(feedbackIntent.getCreatorPackage()).thenReturn("com.example.app");

        mLocalService.triggerFeedback(USER_ID_1, feedbackIntent, /* feedbackRequest= */ null);

        assertThat(mContext.getStartedIntents()).hasSize(1);
        Intent intent = mContext.getStartedIntents().get(0);
        ResultReceiver receiver =
                intent.getParcelableExtra(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_FEEDBACK_RESULT_RECEIVER,
                        ResultReceiver.class);
        assertThat(receiver).isNotNull();

        receiver.send(Activity.RESULT_OK, null);

        ArgumentCaptor<Intent> fillInCaptor = ArgumentCaptor.forClass(Intent.class);
        ArgumentCaptor<Bundle> optionsCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(feedbackIntent).send(
                eq(mContext),
                eq(0),
                fillInCaptor.capture(),
                isNull(),
                isNull(),
                isNull(),
                optionsCaptor.capture());
        assertThat(
                fillInCaptor.getValue().getParcelableExtra(
                        PersonalContextManager.EXTRA_FEEDBACK_REQUEST,
                        FeedbackRequest.class))
                .isNull();
        assertThat(ActivityOptions.fromBundle(optionsCaptor.getValue())
                .getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testLocalService_triggerFeedback_withFeedbackRequest_userAgrees()
            throws Exception {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        PendingIntent feedbackIntent = mock(PendingIntent.class);
        when(feedbackIntent.getCreatorPackage()).thenReturn("com.example.app");
        FeedbackRequest feedbackRequest =
                new FeedbackRequest(
                        mock(android.app.personalcontext.insight.ContextInsight.class),
                        FeedbackRequest.FEEDBACK_PROPERTY_POSITIVE);

        mLocalService.triggerFeedback(USER_ID_1, feedbackIntent, feedbackRequest);

        assertThat(mContext.getStartedIntents()).hasSize(1);
        Intent intent = mContext.getStartedIntents().get(0);
        ResultReceiver receiver =
                intent.getParcelableExtra(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_FEEDBACK_RESULT_RECEIVER,
                        ResultReceiver.class);
        assertThat(receiver).isNotNull();

        receiver.send(Activity.RESULT_OK, null);

        ArgumentCaptor<Intent> fillInCaptor = ArgumentCaptor.forClass(Intent.class);
        ArgumentCaptor<Bundle> optionsCaptor = ArgumentCaptor.forClass(Bundle.class);
        verify(feedbackIntent).send(
                eq(mContext),
                eq(0),
                fillInCaptor.capture(),
                isNull(),
                isNull(),
                isNull(),
                optionsCaptor.capture());
        FeedbackRequest extra =
                fillInCaptor.getValue().getParcelableExtra(
                        PersonalContextManager.EXTRA_FEEDBACK_REQUEST,
                        FeedbackRequest.class);
        assertThat(extra).isEqualTo(feedbackRequest);
        assertThat(ActivityOptions.fromBundle(optionsCaptor.getValue())
                .getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
    public void testLocalService_triggerFeedback_userDeclines_doesNotExecuteFeedbackActivity()
            throws Exception {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        PendingIntent feedbackIntent = mock(PendingIntent.class);
        when(feedbackIntent.getCreatorPackage()).thenReturn("com.example.app");

        mLocalService.triggerFeedback(USER_ID_1, feedbackIntent, /* feedbackRequest= */ null);

        assertThat(mContext.getStartedIntents()).hasSize(1);
        Intent intent = mContext.getStartedIntents().get(0);
        ResultReceiver receiver =
                intent.getParcelableExtra(
                        android.app.personalcontext.PersonalContextManager
                                .EXTRA_FEEDBACK_RESULT_RECEIVER,
                        ResultReceiver.class);
        assertThat(receiver).isNotNull();

        receiver.send(Activity.RESULT_CANCELED, null);

        verify(feedbackIntent, never()).send();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRegisterAdditional_agentIsAssistant_registers() throws Exception {
        final ComponentName componentName = new ComponentName(
                TEST_ASSISTANT_PACKAGE, "AssistantUnderstander");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(TEST_ASSISTANT_PACKAGE));

        mEnabledUnderstanders.add(new UnderstanderSettings.EnabledUnderstander(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT));

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();
        final List<ComponentName> components = componentManager.getUnderstanders().stream()
                .map(Understander::getComponentName).toList();
        assertThat(components).contains(componentName);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    public void testRegisterAdditional_agentNotAssistant_doesNotRegister() throws Exception {
        final ComponentName componentName = new ComponentName(
                TEST_NOT_ASSISTANT_PACKAGE, "NotAssistantUnderstander");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(TEST_ASSISTANT_PACKAGE));
        doReturn(false).when(mAccessController).isServiceAllowed(
                argThat(info -> info != null
                        && TEST_NOT_ASSISTANT_PACKAGE.equals(info.packageName)),
                eq(AccessController.getUnderstanderAccessFlags(
                        PersonalContextManager.UNDERSTANDER_TYPE_AGENT)));

        mEnabledUnderstanders.add(new UnderstanderSettings.EnabledUnderstander(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT));

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();
        final List<ComponentName> components = componentManager.getUnderstanders().stream()
                .map(Understander::getComponentName).toList();
        assertThat(components).doesNotContain(componentName);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRegisterAdditional_oem_registers() throws Exception {
        final ComponentName componentName = new ComponentName(TEST_OEM_PACKAGE, "OemUnderstander");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(TEST_ASSISTANT_PACKAGE));

        mEnabledUnderstanders.add(new UnderstanderSettings.EnabledUnderstander(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_OEM));

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();
        final List<ComponentName> components = componentManager.getUnderstanders().stream()
                .map(Understander::getComponentName).toList();
        assertThat(components).contains(componentName);
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRegisterAdditional_flagDisabled_doesNotRegister() throws Exception {
        final ComponentName componentName = new ComponentName(TEST_OEM_PACKAGE, "OemUnderstander");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        mEnabledUnderstanders.add(new UnderstanderSettings.EnabledUnderstander(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_OEM));

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();
        final List<ComponentName> components = componentManager.getUnderstanders().stream()
                .map(Understander::getComponentName).toList();
        assertThat(components).doesNotContain(componentName);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testOnAllowedUnderstandersChanged_reloadsComponentsForUser() throws Exception {
        final ComponentName componentName = new ComponentName(
                TEST_ASSISTANT_PACKAGE, "AssistantUnderstander");
        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());

        when(mRoleManager.getRoleHoldersAsUser(eq(RoleManager.ROLE_ASSISTANT), any()))
                .thenReturn(List.of(TEST_ASSISTANT_PACKAGE));

        mEnabledUnderstanders.add(new UnderstanderSettings.EnabledUnderstander(
                componentName, PersonalContextManager.UNDERSTANDER_TYPE_AGENT));

        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();
        assertThat(componentManager.getUnderstanders().stream()
                .map(Understander::getComponentName).toList()).contains(componentName);

        // Clear enabled understanders so reload will update componentManager
        mEnabledUnderstanders.clear();

        mService.onAllowedUnderstandersChanged(USER_ID_1);

        assertThat(componentManager.getUnderstanders().stream()
                .map(Understander::getComponentName).toList()).doesNotContain(componentName);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testIsUnderstanderComponentAllowed_unknownUser_returnsFalse() {
        final ComponentName comp = new ComponentName(TEST_ASSISTANT_PACKAGE, "Service");
        assertThat(mService.isUnderstanderComponentAllowed(
                999, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .isFalse();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testIsUnderstanderComponentAllowed_delegatesToAccessController() {
        mService.onUserStarting(mUser1);
        final ComponentName comp = new ComponentName(TEST_ASSISTANT_PACKAGE, "Service");

        when(mAccessController.isUnderstanderComponentAllowed(
                comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .thenReturn(true);
        assertThat(mService.isUnderstanderComponentAllowed(
                USER_ID_1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .isTrue();

        when(mAccessController.isUnderstanderComponentAllowed(
                comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .thenReturn(false);
        assertThat(mService.isUnderstanderComponentAllowed(
                USER_ID_1, comp, PersonalContextManager.UNDERSTANDER_TYPE_AGENT))
                .isFalse();
    }

    private static void assertSecureSetting(Context context, String key, int value) {
        assertWithMessage("%s should be %s", key, value)
                .that(
                        Settings.Secure.getIntForUser(
                                context.getContentResolver(), key, 1, context.getUserId()))
                .isEqualTo(value);
    }

    private static void assertDoesNotThrow(ThrowingRunnable runnable) {
        try {
            runnable.run();
        } catch (Throwable e) {
            fail("Should not have thrown " + e);
        }
    }

    private void assertPersonalContextModeChangeBroadcasts(
            List<String> expectedBroadcastReceivers) {
        final List<Pair<Intent, UserHandle>> broadcasts = mContext.getBroadcastIntentsWithUser();
        assertThat(broadcasts).hasSize(expectedBroadcastReceivers.size());

        final List<String> actualBroadcastReceivers = new ArrayList<>();

        for (Pair<Intent, UserHandle> broadcast : broadcasts) {
            Intent intent = broadcast.first;
            UserHandle user = broadcast.second;
            assertThat(user).isEqualTo(UserHandle.of(USER_ID_1));
            assertThat(intent.getAction()).isEqualTo(Intent.ACTION_PERSONAL_CONTEXT_MODE_CHANGED);
            // This is the package for which the setting changed.
            assertThat(intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME))
                    .isEqualTo(TEST_PACKAGE_NAME);

            // This is the package to which the intent was broadcast.
            assertThat(intent.getPackage()).isNotNull();
            actualBroadcastReceivers.add(intent.getPackage());
        }

        assertThat(actualBroadcastReceivers).containsExactlyElementsIn(expectedBroadcastReceivers);
    }

    /** Mocks package manager returning a service for an IAutofillInsightConverterService. */
    private void mockAutofillDestinationService() {
        final ComponentName componentName =
                ComponentName.unflattenFromString("test.autofill.package/test.autofill.service");

        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();

        for (UserHandle user : List.of(UserHandle.of(USER_ID_1), UserHandle.of(USER_ID_2))) {
            Context context = mContext.getMockUserContext(user);
            if (context != null) {
                when(context.getString(
                                R.string.config_autofillInsightConverterComponent))
                        .thenReturn(componentName.flattenToString());
            }
        }

        try {
            doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());
        } catch (PackageManager.NameNotFoundException e) {
            // Unreachable with Mockito doReturn
        }
    }

    /** Mocks package manager returning a service for IScreenWhisperBridge. */
    private void mockScreenWhisperBridgeService() throws Exception {
        final ComponentName componentName =
                ComponentName.unflattenFromString("test.whisper.package/test.whisper.service");

        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = componentName.getPackageName();
        serviceInfo.name = componentName.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();

        for (UserHandle user : List.of(UserHandle.of(USER_ID_1), UserHandle.of(USER_ID_2))) {
            Context context = mContext.getMockUserContext(user);
            if (context != null) {
                when(context.getString(
                                R.string.config_screenWhisperBridgeComponent))
                        .thenReturn(componentName.flattenToString());
            }
        }

        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(componentName), anyInt());
    }

    private StatusBarManagerInternal mockStatusBarManagerInternal(
            String packageName, int userId, boolean allowed) {
        final StatusBarManagerInternal statusBar = mock(StatusBarManagerInternal.class);
        when(statusBar.canSetAgentTask(eq(packageName), eq(userId))).thenReturn(allowed);
        mLocalServiceKeeperRule.overrideLocalService(
                StatusBarManagerInternal.class, statusBar);
        return statusBar;
    }

    private final class PersonalContextTestableContext extends TestableContext {
        private final ArrayMap<UserHandle, Context> mMockUserContexts = new ArrayMap<>();
        private final List<Intent> mBroadcastIntents = new ArrayList<>();
        private final List<Pair<Intent, UserHandle>> mBroadcastIntentsWithUser = new ArrayList<>();

        PersonalContextTestableContext(Context base) {
            super(base);
        }

        private void addMockUserContext(UserHandle userHandle, PackageManager packageManager) {
            Context userContext = mock(Context.class);
            when(userContext.getPackageManager()).thenReturn(packageManager);
            when(userContext.getContentResolver()).thenReturn(mContentResolver);
            when(userContext.getUser()).thenReturn(userHandle);
            when(userContext.getSystemService(any(Class.class)))
                    .thenAnswer(invocation -> getSystemService(
                            (Class<?>) invocation.getArgument(0)));
            when(userContext.getSystemService(anyString()))
                    .thenAnswer(invocation -> getSystemService(
                            (String) invocation.getArgument(0)));
            mMockUserContexts.put(userHandle, userContext);
        }

        @Override
        public Context createContextAsUser(UserHandle user, int flags) {
            return mMockUserContexts.get(user);
        }

        public Context getMockUserContext(UserHandle user) {
            return mMockUserContexts.get(user);
        }

        private final List<Intent> mStartedIntents = new ArrayList<>();
        private final List<Bundle> mStartedActivityOptions = new ArrayList<>();

        @Override
        public void sendBroadcastAsUser(
                Intent intent, UserHandle user, String receiverPermission, Bundle options) {
            mBroadcastIntents.add(intent);
            mBroadcastIntentsWithUser.add(Pair.create(intent, user));
        }

        @Override
        public void startActivityAsUser(Intent intent, UserHandle user) {
            mStartedIntents.add(intent);
        }

        @Override
        public void startActivityAsUser(Intent intent, Bundle options, UserHandle user) {
            mStartedIntents.add(intent);
            mStartedActivityOptions.add(options);
        }

        public List<Bundle> getStartedActivityOptions() {
            return mStartedActivityOptions;
        }

        public List<Intent> getBroadcastIntents() {
            return mBroadcastIntents;
        }

        public List<Pair<Intent, UserHandle>> getBroadcastIntentsWithUser() {
            return mBroadcastIntentsWithUser;
        }

        public List<Intent> getStartedIntents() {
            return mStartedIntents;
        }
    }

    @Test
    public void testReportEvent_userAttributionRequested_launchesAttributionActivity() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        UUID componentId = UUID.randomUUID();
        ServiceClientUnderstander mockUnderstander = mock(ServiceClientUnderstander.class);
        when(mockUnderstander.getComponentId()).thenReturn(componentId);
        when(mockUnderstander.getType()).thenReturn(PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        mService.getComponentManagerForUser(USER_ID_1).register(mockUnderstander);

        ContextInsight insight =
                new BundleInsight.Builder().setDataBundle(new Bundle()).build()
                        .attachPublisherInfo(componentId);
        InsightEvent event = new InsightEvent(
                InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED,
                insight,
                System.currentTimeMillis());

        mBinderService.reportEvent(mMetadataUser1, /* parentInsightWrapper= */ null, event);

        List<Intent> startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).hasSize(1);
        Intent intent = startedIntents.get(0);
        assertThat(intent.getAction()).isEqualTo(
                android.app.personalcontext.PersonalContextManager
                        .ACTION_SHOW_PERSONAL_CONTEXT_ATTRIBUTION);
        assertThat(intent.getPackage()).isEqualTo(
                mContext.getString(com.android.internal.R.string.config_systemUi));
        assertThat(intent.getFlags()).isEqualTo(Intent.FLAG_ACTIVITY_NEW_TASK);

        AttributionRequest extraRequest = intent.getParcelableExtra(
                android.app.personalcontext.PersonalContextManager
                        .EXTRA_ATTRIBUTION_REQUEST,
                AttributionRequest.class);
        assertThat(extraRequest).isNotNull();
        assertThat(extraRequest.getSource()).isNotNull();
        verify(mockUnderstander).handleEvent(eq(mMetadataUser1.getPackageName()), eq(event));
    }

    @Test
    public void testReportEvent_legacyUnderstander_doesNotLaunchAttributionActivity() {
        mService.onUserStarting(mUser1);
        mService.onUserUnlocked(mUser1);

        UUID componentId = UUID.randomUUID();
        ServiceClientUnderstander mockUnderstander = mock(ServiceClientUnderstander.class);
        when(mockUnderstander.getComponentId()).thenReturn(componentId);
        when(mockUnderstander.getType())
                .thenReturn(PersonalContextManager.UNDERSTANDER_TYPE_UNKNOWN);
        mService.getComponentManagerForUser(USER_ID_1).register(mockUnderstander);

        ContextInsight insight =
                new BundleInsight.Builder().setDataBundle(new Bundle()).build()
                        .attachPublisherInfo(componentId);
        InsightEvent event = new InsightEvent(
                InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED,
                insight,
                System.currentTimeMillis());

        mBinderService.reportEvent(mMetadataUser1, /* parentInsightWrapper= */ null, event);

        List<Intent> startedIntents = mContext.getStartedIntents();
        assertThat(startedIntents).isEmpty();
        verify(mockUnderstander).handleEvent(eq(mMetadataUser1.getPackageName()), eq(event));
    }

    private void setUpUnderstanderSettingsMock() {
        mEnabledUnderstanders.clear();
        mPreviouslyEnabledUnderstanders.clear();

        when(mUnderstanderSettings.isUnderstanderEnabled(any()))
                .thenAnswer(invocation -> {
                    ComponentName comp = invocation.getArgument(0);
                    for (UnderstanderSettings.EnabledUnderstander eu : mEnabledUnderstanders) {
                        if (eu.getComponentName().equals(comp)) {
                            return true;
                        }
                    }
                    return false;
                });

        when(mUnderstanderSettings.isUnderstanderPreviouslyEnabled(any()))
                .thenAnswer(invocation -> {
                    ComponentName comp = invocation.getArgument(0);
                    for (UnderstanderSettings.EnabledUnderstander eu :
                            mPreviouslyEnabledUnderstanders) {
                        if (eu.getComponentName().equals(comp)) {
                            return true;
                        }
                    }
                    return false;
                });

        when(mUnderstanderSettings.getEnabledUnderstanders()).thenAnswer(invocation ->
                new ArrayList<>(mEnabledUnderstanders));

        when(mUnderstanderSettings.getEnabledUnderstanderComponentNames())
                .thenAnswer(
                        invocation -> {
                            final List<ComponentName> names =
                                    new ArrayList<>(mEnabledUnderstanders.size());
                            for (UnderstanderSettings.EnabledUnderstander eu :
                                    mEnabledUnderstanders) {
                                names.add(eu.getComponentName());
                            }
                            return Collections.unmodifiableList(names);
                        });

        when(mUnderstanderSettings.getPreviouslyEnabledUnderstanders())
                .thenAnswer(invocation -> new ArrayList<>(mPreviouslyEnabledUnderstanders));

        when(mUnderstanderSettings.setUnderstanderEnabled(
                any(), anyInt(), ArgumentMatchers.anyBoolean()))
                .thenAnswer(invocation -> {
                    ComponentName comp = invocation.getArgument(0);
                    int type = invocation.getArgument(1);
                    boolean enabled = invocation.getArgument(2);
                    if (enabled) {
                        boolean alreadyEnabled = false;
                        for (UnderstanderSettings.EnabledUnderstander eu : mEnabledUnderstanders) {
                            if (eu.getComponentName().equals(comp)) {
                                alreadyEnabled = true;
                                break;
                            }
                        }
                        if (!alreadyEnabled) {
                            mEnabledUnderstanders.add(
                                    new UnderstanderSettings.EnabledUnderstander(comp, type));
                        }
                        boolean alreadyPrevEnabled = false;
                        for (UnderstanderSettings.EnabledUnderstander eu :
                                mPreviouslyEnabledUnderstanders) {
                            if (eu.getComponentName().equals(comp)) {
                                alreadyPrevEnabled = true;
                                break;
                            }
                        }
                        if (!alreadyPrevEnabled) {
                            mPreviouslyEnabledUnderstanders.add(
                                    new UnderstanderSettings.EnabledUnderstander(comp, type));
                        }
                    } else {
                        mEnabledUnderstanders.removeIf(eu -> eu.getComponentName().equals(comp));
                    }
                    return true;
                });
    }

    @Test
    public void testTriggerPromptDisambiguation() {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final Intent[] capturedIntent = new Intent[1];
        final Bundle[] capturedOptions = new Bundle[1];
        final PendingIntent pendingIntent = mock(PendingIntent.class);
        try {
            doAnswer(invocation -> {
                Context context = invocation.getArgument(0);
                int code = invocation.getArgument(1);
                Intent fillInIntent = invocation.getArgument(2);
                capturedIntent[0] = fillInIntent;
                capturedOptions[0] = invocation.getArgument(6);
                return null;
            }).when(pendingIntent).send(
                    any(Context.class),
                    anyInt(),
                    any(Intent.class),
                    any(),
                    any(),
                    any(),
                    any());
        } catch (PendingIntent.CanceledException ignored) {
        }

        final PromptInsight promptInsight = new PromptInsight.Builder(displayDetails)
                .setCount(5)
                .setPromptIntent(pendingIntent)
                .build();

        final List<ContextInsight> receivedInsights = new ArrayList<>();
        mLocalService.triggerPromptDisambiguation(
                promptInsight,
                receivedInsights::add,
                USER_ID_1);

        assertThat(capturedIntent[0]).isNotNull();
        assertThat(capturedOptions[0]).isNotNull();
        final ActivityOptions activityOptions = ActivityOptions.fromBundle(capturedOptions[0]);
        assertThat(activityOptions.getPendingIntentBackgroundActivityStartMode())
                .isEqualTo(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS);

        final PromptRequest promptRequest =
                capturedIntent[0].getParcelableExtra(
                        android.app.personalcontext.PersonalContextManager.EXTRA_PROMPT_REQUEST,
                        PromptRequest.class);
        assertThat(promptRequest).isNotNull();
        assertThat(promptRequest.getPromptInsight())
                .isEqualTo(InsightConversionUtils.toApp(promptInsight));

        // Simulate Understander responding with chosen insight
        final android.app.personalcontext.insight.InsightDisplayDetails appDisplayDetails =
                new android.app.personalcontext.insight.InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();
        final android.app.personalcontext.insight.DisplayInsight chosenInsight =
                new android.app.personalcontext.insight.DisplayInsight.Builder(appDisplayDetails)
                        .build();
        final PromptResponse promptResponse =
                new PromptResponse(promptRequest, chosenInsight);

        final android.app.personalcontext.PersonalContextManager manager =
                new android.app.personalcontext.PersonalContextManager(
                        mContext, mAppBinderService);
        manager.respondToPrompt(promptResponse);

        assertThat(receivedInsights).hasSize(1);
        assertThat(receivedInsights.get(0).getInsightId())
                .isEqualTo(chosenInsight.getInsightId());
        assertThat(((DisplayInsight) receivedInsights.get(0)).getDetails())
                .isEqualTo(displayDetails);
    }

    @Test
    public void testTriggerPromptDisambiguation_promptIntentCanceled_invokesCallbackWithNull() {
        final InsightDisplayDetails displayDetails =
                new InsightDisplayDetails.Builder("title")
                        .setContentDescription("content description")
                        .build();

        final PendingIntent pendingIntent = mock(PendingIntent.class);
        try {
            doThrow(new PendingIntent.CanceledException())
                    .when(pendingIntent).send(
                            any(Context.class),
                            anyInt(),
                            any(Intent.class),
                            any(),
                            any(),
                            any(),
                            any());
        } catch (PendingIntent.CanceledException ignored) {
        }

        final PromptInsight promptInsight = new PromptInsight.Builder(displayDetails)
                .setCount(5)
                .setPromptIntent(pendingIntent)
                .build();

        final List<ContextInsight> receivedInsights = new ArrayList<>();
        mLocalService.triggerPromptDisambiguation(
                promptInsight,
                receivedInsights::add,
                USER_ID_1);

        assertThat(receivedInsights).containsExactly((ContextInsight) null);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL
    })
    public void testStartHintProcessingWorkflow_hintLimitAllowed_processesHints() {
        when(mOperationGovernor.checkHintLimitAndRecord(1)).thenReturn(true);
        mService.onUserStarting(mUser1);
        final ContextHint hint = new BundleHint.Builder().build();

        mService.startHintProcessingWorkflow(
                USER_ID_1,
                Process.myUid(),
                mContext.getPackageName(),
                Set.of(hint),
                Collections.emptySet(),
                Collections.emptySet(),
                Collections.emptySet());

        verify(mOperationGovernor).checkHintLimitAndRecord(1);
    }

    @Test
    public void testStartHintProcessingWorkflow_hintLimitExceeded_dropsHints() {
        when(mOperationGovernor.checkHintLimitAndRecord(1)).thenReturn(false);
        mService.onUserStarting(mUser1);
        final ContextHint hint = new BundleHint.Builder().build();

        mService.startHintProcessingWorkflow(
                USER_ID_1,
                Process.myUid(),
                mContext.getPackageName(),
                Set.of(hint),
                Collections.emptySet(),
                Collections.emptySet(),
                Collections.emptySet());

        verify(mOperationGovernor).checkHintLimitAndRecord(1);
        verify(mAccessController, never())
                .isPackageAllowed(any(), anyInt());
    }

    @Test
    public void testStartHintProcessingWorkflow_userDisabled_hintLimitIgnored() {
        mBinderService.setEnabled(mMetadataUser1, false);
        final ContextHint hint = new BundleHint.Builder().build();

        mService.startHintProcessingWorkflow(
                USER_ID_1,
                Process.myUid(),
                mContext.getPackageName(),
                Set.of(hint),
                Collections.emptySet(),
                Collections.emptySet(),
                Collections.emptySet());

        verify(mOperationGovernor, never()).checkHintLimitAndRecord(anyInt());
        verify(mAccessController, never()).isPackageAllowed(any(), anyInt());
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
    })
    public void testReportEvent_withParentInsight_forwardsToParentPublisherUnderstander() {
        mService.onUserStarting(mUser1);
        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();

        final UUID componentId = UUID.randomUUID();
        final Understander mockUnderstander = mock(Understander.class);
        when(mockUnderstander.getComponentId()).thenReturn(componentId);
        componentManager.register(mockUnderstander);

        final ContextInsight childInsight =
                new DisplayInsight.Builder(new InsightDisplayDetails.Builder("child").build())
                        .build();
        final ContextInsight parentInsight =
                new DisplayInsight.Builder(new InsightDisplayDetails.Builder("parent").build())
                        .build()
                        .attachPublisherInfo(componentId);
        final InsightEvent event =
                new InsightEvent(
                        InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED,
                        childInsight,
                        System.currentTimeMillis());

        mBinderService.reportEvent(mMetadataUser1, new ContextInsightWrapper(parentInsight), event);

        verify(mockUnderstander).handleEvent(eq(mMetadataUser1.getPackageName()), eq(event));
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ENABLE_PERSONAL_CONTEXT_SERVICE,
    })
    public void testReportEvent_withoutParentInsight_forwardsToChildPublisherUnderstander() {
        mService.onUserStarting(mUser1);
        final ContextComponentManager componentManager =
                mService.getComponentManagerForUser(USER_ID_1);
        assertThat(componentManager).isNotNull();

        final UUID componentId = UUID.randomUUID();
        final Understander mockUnderstander = mock(Understander.class);
        when(mockUnderstander.getComponentId()).thenReturn(componentId);
        componentManager.register(mockUnderstander);

        final ContextInsight insight =
                new DisplayInsight.Builder(new InsightDisplayDetails.Builder("insight").build())
                        .build()
                        .attachPublisherInfo(componentId);
        final InsightEvent event =
                new InsightEvent(
                        InsightEvent.EVENT_USER_ATTRIBUTION_REQUESTED,
                        insight,
                        System.currentTimeMillis());

        mBinderService.reportEvent(mMetadataUser1, /* parentInsightWrapper= */ null, event);

        verify(mockUnderstander).handleEvent(eq(mMetadataUser1.getPackageName()), eq(event));
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetEnableUnderstander_agent_callsSetUnderstanderEnabled() throws Exception {
        final ComponentName component =
                new ComponentName("com.test.agent", "com.test.agent.AgentService");
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = component.getPackageName();
        serviceInfo.name = component.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(component), anyInt());
        mService.onUserStarting(mUser1);

        mAppBinderService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"set-enable-understander",
                        component.flattenToString(), "agent", "true"},
                null, null);

        verify(mUnderstanderSettings).setUnderstanderEnabled(
                component, PersonalContextManager.UNDERSTANDER_TYPE_AGENT, true);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetEnableUnderstander_oem_callsSetUnderstanderEnabled() throws Exception {
        final ComponentName component =
                new ComponentName("com.test.oem", "com.test.oem.OemService");
        final ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = component.getPackageName();
        serviceInfo.name = component.getClassName();
        serviceInfo.applicationInfo = new ApplicationInfo();
        doReturn(serviceInfo).when(mPackageManager).getServiceInfo(eq(component), anyInt());
        mService.onUserStarting(mUser1);

        mAppBinderService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"set-enable-understander",
                        component.flattenToString(), "oem", "false"},
                null, null);

        verify(mUnderstanderSettings).setUnderstanderEnabled(
                component, PersonalContextManager.UNDERSTANDER_TYPE_OEM, false);
    }

    @Test
    @DisableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetEnableUnderstander_flagDisabled_doesNotCallSetUnderstanderEnabled()
            throws Exception {
        final ComponentName component =
                new ComponentName("com.test.agent", "com.test.agent.AgentService");

        mAppBinderService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"set-enable-understander",
                        component.flattenToString(), "agent", "true"},
                null, null);

        verify(mUnderstanderSettings, never())
                .setUnderstanderEnabled(any(), anyInt(), anyBoolean());
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testSetEnableUnderstander_nonShellCaller_doesNotCallSetUnderstanderEnabled()
            throws Exception {
        when(mShellInjector.getCallingUid()).thenReturn(10000);
        final ComponentName component =
                new ComponentName("com.test.agent", "com.test.agent.AgentService");

        mAppBinderService.onShellCommand(
                FileDescriptor.in, FileDescriptor.out, FileDescriptor.err,
                new String[]{"set-enable-understander",
                        component.flattenToString(), "agent", "true"},
                null, null);

        verify(mUnderstanderSettings, never())
                .setUnderstanderEnabled(any(), anyInt(), anyBoolean());
    }
}
