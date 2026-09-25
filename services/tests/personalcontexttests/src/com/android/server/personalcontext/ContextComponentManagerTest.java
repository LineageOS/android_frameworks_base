/*
 * Copyright 2025 The Android Open Source Project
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

import static com.android.server.personalcontext.AccessController.ACCESS_BIND_CONTEXT_PERMISSION;
import static com.android.server.personalcontext.AccessController.ACCESS_PUBLISH_INSIGHTS_ALLOWLIST;
import static com.android.server.personalcontext.AccessController.ACCESS_RECEIVE_HINTS_ALLOWLIST;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.NotificationManager;
import android.app.personalcontext.IUnderstanderCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.service.personalcontext.Flags;
import android.service.personalcontext.PersonalContextManager;
import android.service.personalcontext.UnderstanderSettings;
import android.service.personalcontext.understander.ContextUnderstanderService;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.personalcontext.component.Refiner;
import com.android.server.personalcontext.component.Renderer;
import com.android.server.personalcontext.component.Understander;
import com.android.server.personalcontext.component.client.ServiceClientUnderstander;
import com.android.server.personalcontext.util.IntentMatcher;
import com.android.server.statusbar.StatusBarManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@SmallTest
@RunWith(AndroidJUnit4.class)
@EnableFlags(Flags.FLAG_SURFACE_BASED_WORKFLOWS)
public class ContextComponentManagerTest {
    private static final int TEST_USER_ID = 10;
    private static final String TEST_PACKAGE_NAME = "test.pkg";
    private static final String TEST_CLASS_NAME = "TestClass";
    private static final ComponentName TEST_COMPONENT_NAME =
            new ComponentName(TEST_PACKAGE_NAME, TEST_CLASS_NAME);

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private AccessController mAccessController;
    @Mock private Context mContext;
    @Mock private PackageManager mPackageManager;
    @Mock private UserHandle mUserHandle;
    @Mock private NotificationManager mNotificationManager;
    @Mock private UnderstanderSettings mUnderstanderSettings;
    @Mock private Resources mResources;

    private OperatingModeProvider mOperatingModeProvider = new OperatingModeProvider();

    @Before
    public void setup() {
        MockitoAnnotations.initMocks(this);
        mOperatingModeProvider.setMode(PersonalContextManager.OPERATING_MODE_DEFAULT);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getResources()).thenReturn(mResources);
        when(mResources.getBoolean(
                com.android.internal.R.bool
                        .config_personalContextAllowAgentCatchallFallback))
                .thenReturn(true);
        when(mContext.getSystemService(eq(NotificationManager.class)))
                .thenReturn(mNotificationManager);
        when(mContext.getSystemService(NotificationManager.class))
                .thenReturn(mNotificationManager);
        when(mUserHandle.getIdentifier()).thenReturn(TEST_USER_ID);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(StatusBarManagerInternal.class);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegistrationEmptyAtStart() {
        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);

        assertThat(manager.getRefiners()).isEmpty();
        assertThat(manager.getRenderers()).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterRefiner() {
        final Refiner refiner = mock(Refiner.class);
        when(refiner.getComponentId()).thenReturn(UUID.randomUUID());

        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.register(refiner);

        assertThat(manager.getRefiners()).containsExactly(refiner);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterRenderer() {
        final Renderer renderer = mock(Renderer.class);
        when(renderer.getComponentId()).thenReturn(UUID.randomUUID());

        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.register(renderer);

        assertThat(manager.getRenderers()).containsExactly(renderer);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRendererFilter() {
        final Renderer nonMatchingRenderer = mock(Renderer.class);
        when(nonMatchingRenderer
                .hasProperties(anyInt()))
                .thenReturn(false);

        final Renderer matchingRenderer = mock(Renderer.class);
        when(matchingRenderer
                .hasProperties(eq(Renderer.PROPERTY_CAN_RECEIVE_NOTIFICATION_INSIGHTS)))
                .thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.register(nonMatchingRenderer);
        manager.register(matchingRenderer);

        assertThat(manager.getRenderersWithProperties(
                Renderer.PROPERTY_CAN_RECEIVE_NOTIFICATION_INSIGHTS))
                .containsExactly(matchingRenderer);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterAllComponentsIntent() {
        new ContextComponentManager(mContext, mUserHandle, mOperatingModeProvider,
                mAccessController, mUnderstanderSettings)
                .registerComponentsForAllPackages();

        final ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mPackageManager, atLeastOnce()).queryIntentServices(intentCaptor.capture(),
                anyInt());

        assertThat(intentCaptor.getValue().getPackage()).isNull();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterPackageComponentsIntent() {
        final String packageName = "com.whatever";

        new ContextComponentManager(mContext, mUserHandle, mOperatingModeProvider,
                mAccessController, mUnderstanderSettings)
                .registerComponentsForPackage(packageName);

        final ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        verify(mPackageManager, atLeastOnce()).queryIntentServices(intentCaptor.capture(),
                anyInt());

        assertThat(intentCaptor.getValue().getPackage()).isEqualTo(packageName);
    }

    @Test
    public void testRegisterNonTestComponentsInTestMode() {
        final ResolveInfo resolve = createResolveInfo("com.whatever", "WhateverService");

        when(mPackageManager.queryIntentServices(any(), anyInt())).thenReturn(List.of(resolve));

        final OperatingModeProvider operatingModeProvider = new OperatingModeProvider();
        operatingModeProvider.setMode(PersonalContextManager.OPERATING_MODE_TEST);

        final ContextComponentManager manager = new ContextComponentManager(mContext, mUserHandle,
                operatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.registerComponentsForAllPackages();

        // Nothing should be registered as the test attribute should be missing.
        assertThat(manager.getRefiners()).isEmpty();
        assertThat(manager.getRenderers()).isEmpty();
    }

    @Test
    public void testRegisterTestComponentsInTestMode() {
        final ResolveInfo resolve = createTestResolveInfo("com.whatever", "WhateverService",
                Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);

        when(mPackageManager.queryIntentServices(any(), anyInt())).thenReturn(List.of(resolve));

        when(mAccessController.isServiceAllowed(eq(resolve.serviceInfo), anyInt()))
                .thenReturn(true);

        final OperatingModeProvider operatingModeProvider = new OperatingModeProvider();
        operatingModeProvider.setMode(PersonalContextManager.OPERATING_MODE_TEST);

        final ContextComponentManager manager = new ContextComponentManager(mContext, mUserHandle,
                operatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.registerComponentsForAllPackages();

        // The above code reports the same service for all requested service types.
        assertThat(manager.getRefiners().size()).isEqualTo(1);
        assertThat(manager.getUnderstanders().size()).isEqualTo(1);
        assertThat(manager.getRenderers().size()).isEqualTo(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    @DisableFlags({Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PERMISSIONS,
            Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL })
    public void testRegisterPackageComponentsIntentWithAccessControl() {
        final ResolveInfo resolve = createResolveInfo("com.whatever", "WhateverService");

        when(mPackageManager.queryIntentServices(any(), anyInt())).thenReturn(List.of(resolve));

        final ContextComponentManager manager = new ContextComponentManager(mContext, mUserHandle,
                mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.registerComponentsForAllPackages();

        assertThat(manager.getRefiners()).isEmpty();
        assertThat(manager.getRenderers()).isEmpty();

        doAnswer(invocation -> {
            final @AccessController.Access int flags = invocation.getArgument(1);

            if ((flags & ACCESS_RECEIVE_HINTS_ALLOWLIST) == ACCESS_RECEIVE_HINTS_ALLOWLIST) {
                return true;
            }

            if ((flags & ACCESS_PUBLISH_INSIGHTS_ALLOWLIST)
                    == ACCESS_PUBLISH_INSIGHTS_ALLOWLIST) {
                return true;
            }

            return false;
        }).when(mAccessController).isServiceAllowed(eq(resolve.serviceInfo), anyInt());


        when(mAccessController.isClientAllowed(any(), anyInt())).thenReturn(false);
        manager.registerComponentsForAllPackages();

        assertThat(manager.getRefiners()).hasSize(1);
        assertThat(manager.getUnderstanders()).hasSize(1);
        assertThat(manager.getRenderers()).isEmpty();

        doAnswer(invocation -> {
            final @AccessController.Access int flags = invocation.getArgument(1);

            if ((flags & ACCESS_BIND_CONTEXT_PERMISSION) == ACCESS_BIND_CONTEXT_PERMISSION) {
                return true;
            }

            return false;
        }).when(mAccessController).isServiceAllowed(eq(resolve.serviceInfo), anyInt());

        when(mAccessController.isServiceAllowed(
                        eq(resolve.serviceInfo),
                        eq(ACCESS_BIND_CONTEXT_PERMISSION)))
                .thenReturn(true);

        manager.registerComponentsForAllPackages();

        assertThat(manager.getRenderers()).hasSize(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterNewUnderstander_fromSetting() throws Exception {
        final ComponentName component =
                new ComponentName("com.whatever", "TestUnderstanderService");
        final ResolveInfo resolve = createResolveInfo("com.whatever", "TestUnderstanderService",
                Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        component, PersonalContextManager.UNDERSTANDER_TYPE_OEM)));

        when(mPackageManager.getServiceInfo(eq(component), anyInt()))
                .thenReturn(resolve.serviceInfo);

        when(mAccessController.isServiceAllowed(any(), anyInt())).thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(mContext, mUserHandle,
                mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.registerComponentsForAllPackages();

        assertThat(manager.getRefiners()).isEmpty();
        assertThat(manager.getUnderstanders()).hasSize(1);
        final Understander understander = manager.getUnderstanders().iterator().next();
        assertThat(understander).isInstanceOf(ServiceClientUnderstander.class);
        assertThat(manager.getRegisteredUnderstanders()).containsExactly(component);
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterNewUnderstander_notInSettings_notRegistered() {
        final ResolveInfo resolve = createResolveInfo("com.whatever", "TestUnderstanderService",
                Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);

        when(mPackageManager.queryIntentServices(
                argThat(IntentMatcher.action(ContextUnderstanderService.SERVICE_INTERFACE)),
                anyInt())).thenReturn(List.of(resolve));

        when(mUnderstanderSettings.getEnabledUnderstanders()).thenReturn(List.of());

        when(mAccessController.isServiceAllowed(any(), anyInt())).thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(mContext, mUserHandle,
                mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.registerComponentsForAllPackages();

        assertThat(manager.getUnderstanders()).isEmpty();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_ALLOWLIST_ACCESS_CONTROL)
    public void testRegisterUnderstanderWithLegacyActionUsesModernClient() {
        final ResolveInfo resolve = createResolveInfo("com.whatever", "TestUnderstanderService",
                Manifest.permission.BIND_CONTEXT_COMPONENT_SERVICE);

        // This understander is using the legacy action.
        when(mPackageManager.queryIntentServices(
                argThat(IntentMatcher.action(ContextComponentManager.ACTION_UNDERSTANDER_SERVICE)),
                anyInt())).thenReturn(List.of(resolve));

        when(mAccessController.isServiceAllowed(any(), anyInt())).thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(mContext, mUserHandle,
                mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        manager.registerComponentsForAllPackages();

        // Despite using the legacy action, it still gets registered.
        assertThat(manager.getRefiners()).isEmpty();
        assertThat(manager.getUnderstanders()).hasSize(1);
        final Understander understander = manager.getUnderstanders().iterator().next();
        assertThat(understander).isInstanceOf(ServiceClientUnderstander.class);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    public void testRegisterUnderstanders_additionalFromSetting_agentType_roleAssistantAllowed()
            throws Exception {
        final String packageName = "com.whatever";
        final ComponentName settingComponent =
                new ComponentName(packageName, "SettingUnderstander");

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        settingComponent, PersonalContextManager.UNDERSTANDER_TYPE_AGENT)));

        final ResolveInfo resolveSetting = createResolveInfo(packageName, "SettingUnderstander");
        when(mPackageManager.getServiceInfo(eq(settingComponent), anyInt()))
                .thenReturn(resolveSetting.serviceInfo);

        final int agentFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        when(mAccessController.isServiceAllowed(eq(resolveSetting.serviceInfo), eq(agentFlags)))
                .thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        manager.registerComponentsForPackage("com.different");

        assertThat(manager.getUnderstanders()).hasSize(1);
        final Understander understander = manager.getUnderstanders().iterator().next();
        assertThat(understander.getComponentName()).isEqualTo(settingComponent);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    public void testRegisterUnderstanders_additionalFromSetting_agentType_roleAssistantDenied()
            throws Exception {
        final String packageName = "com.whatever";
        final ComponentName settingComponent =
                new ComponentName(packageName, "SettingUnderstander");

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        settingComponent, PersonalContextManager.UNDERSTANDER_TYPE_AGENT)));

        final ResolveInfo resolveSetting = createResolveInfo(packageName, "SettingUnderstander");
        when(mPackageManager.getServiceInfo(eq(settingComponent), anyInt()))
                .thenReturn(resolveSetting.serviceInfo);

        final int agentFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        when(mAccessController.isServiceAllowed(eq(resolveSetting.serviceInfo), eq(agentFlags)))
                .thenReturn(false);

        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        manager.registerComponentsForPackage("com.different");

        assertThat(manager.getUnderstanders()).isEmpty();
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    public void testRegisterUnderstanders_additionalFromSetting_oemType_systemPackageAllowed()
            throws Exception {
        final String packageName = "com.whatever";
        final ComponentName settingComponent =
                new ComponentName(packageName, "SettingUnderstander");

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        settingComponent, PersonalContextManager.UNDERSTANDER_TYPE_OEM)));

        final ResolveInfo resolveSetting = createResolveInfo(packageName, "SettingUnderstander");
        when(mPackageManager.getServiceInfo(eq(settingComponent), anyInt()))
                .thenReturn(resolveSetting.serviceInfo);

        final int oemFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_OEM);
        when(mAccessController.isServiceAllowed(eq(resolveSetting.serviceInfo), eq(oemFlags)))
                .thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        manager.registerComponentsForPackage("com.different");

        assertThat(manager.getUnderstanders()).hasSize(1);
    }

    @Test
    @EnableFlags({
        Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION,
        Flags.FLAG_ENFORCE_PERSONAL_CONTEXT_PCC_ACCESS_CONTROL
    })
    public void testRegisterUnderstanders_additionalFromSetting_oemType_systemPackageDenied()
            throws Exception {
        final String packageName = "com.whatever";
        final ComponentName settingComponent =
                new ComponentName(packageName, "SettingUnderstander");

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        settingComponent, PersonalContextManager.UNDERSTANDER_TYPE_OEM)));

        final ResolveInfo resolveSetting = createResolveInfo(packageName, "SettingUnderstander");
        when(mPackageManager.getServiceInfo(eq(settingComponent), anyInt()))
                .thenReturn(resolveSetting.serviceInfo);

        final int oemFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_OEM);
        when(mAccessController.isServiceAllowed(eq(resolveSetting.serviceInfo), eq(oemFlags)))
                .thenReturn(false);

        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        manager.registerComponentsForPackage("com.different");

        assertThat(manager.getUnderstanders()).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testRegisterUnderstanders_additionalFromSetting_unknownType_skipped()
            throws Exception {
        final String packageName = "com.whatever";
        final ComponentName settingComponent =
                new ComponentName(packageName, "SettingUnderstander");

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        settingComponent, 999)));

        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        manager.registerComponentsForPackage("com.different");

        verify(mPackageManager, org.mockito.Mockito.never())
                .getServiceInfo(eq(settingComponent), anyInt());
        assertThat(manager.getUnderstanders()).isEmpty();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testUnderstanderCallback_registeredAndNotified() throws Exception {
        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        final IUnderstanderCallback callback = spy(new IUnderstanderCallback.Stub() {
            @Override
            public void onEnabledUnderstandersChanged() {}
        });

        manager.registerUnderstanderCallback(callback);
        verify(callback, never()).onEnabledUnderstandersChanged();

        manager.notifyUnderstanderCallbacks();
        verify(callback).onEnabledUnderstandersChanged();

        manager.unregisterUnderstanderCallback(callback);

        manager.notifyUnderstanderCallbacks();
        verify(callback, times(1)).onEnabledUnderstandersChanged();
    }

    @Test
    public void testCanSetAgentTask_noUnderstanders_returnsFalse() {
        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);

        assertThat(manager.canSetAgentTask()).isFalse();
    }

    @Test
    public void testCanSetAgentTask_nonAgentUnderstander_returnsFalse() {
        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        final Understander nonAgentUnderstander = mock(Understander.class);
        when(nonAgentUnderstander.isAgentUnderstander()).thenReturn(false);
        when(nonAgentUnderstander.getComponentName()).thenReturn(TEST_COMPONENT_NAME);
        manager.register(nonAgentUnderstander);

        final StatusBarManagerInternal statusBar = mock(StatusBarManagerInternal.class);
        when(statusBar.canSetAgentTask(eq(TEST_PACKAGE_NAME), anyInt())).thenReturn(true);
        LocalServices.addService(StatusBarManagerInternal.class, statusBar);

        assertThat(manager.canSetAgentTask()).isFalse();
    }

    @Test
    public void testCanSetAgentTask_hasAgentUnderstander_statusBarNull_returnsFalse() {
        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        final Understander agentUnderstander = mock(Understander.class);
        when(agentUnderstander.isAgentUnderstander()).thenReturn(true);
        when(agentUnderstander.getComponentName()).thenReturn(TEST_COMPONENT_NAME);
        manager.register(agentUnderstander);

        LocalServices.removeServiceForTest(StatusBarManagerInternal.class);

        assertThat(manager.canSetAgentTask()).isFalse();
    }

    @Test
    public void testCanSetAgentTask_hasAgentUnderstander_canSetAgentTaskFalse_returnsFalse() {
        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        final Understander agentUnderstander = mock(Understander.class);
        when(agentUnderstander.isAgentUnderstander()).thenReturn(true);
        when(agentUnderstander.getComponentName()).thenReturn(TEST_COMPONENT_NAME);
        manager.register(agentUnderstander);

        final StatusBarManagerInternal statusBar = mock(StatusBarManagerInternal.class);
        when(statusBar.canSetAgentTask(eq(TEST_PACKAGE_NAME), eq(TEST_USER_ID))).thenReturn(false);
        LocalServices.addService(StatusBarManagerInternal.class, statusBar);

        assertThat(manager.canSetAgentTask()).isFalse();
    }

    @Test
    public void testCanSetAgentTask_hasAgentUnderstander_canSetAgentTaskTrue_returnsTrue() {
        final ContextComponentManager manager = new ContextComponentManager(mContext,
                mUserHandle, mOperatingModeProvider, mAccessController, mUnderstanderSettings);
        final Understander agentUnderstander = mock(Understander.class);
        when(agentUnderstander.isAgentUnderstander()).thenReturn(true);
        when(agentUnderstander.getComponentName()).thenReturn(TEST_COMPONENT_NAME);
        manager.register(agentUnderstander);

        final StatusBarManagerInternal statusBar = mock(StatusBarManagerInternal.class);
        when(statusBar.canSetAgentTask(eq(TEST_PACKAGE_NAME), eq(TEST_USER_ID))).thenReturn(true);
        LocalServices.addService(StatusBarManagerInternal.class, statusBar);

        assertThat(manager.canSetAgentTask()).isTrue();
    }

    @Test
    @EnableFlags(Flags.FLAG_ALLOW_UNDERSTANDER_REGISTRATION)
    public void testGetUnderstandersByPackage_returnsUnderstandersForPackage() throws Exception {
        final String packageName = "com.test.understander";
        final ComponentName settingComponent =
                new ComponentName(packageName, "TestUnderstander");

        when(mUnderstanderSettings.getEnabledUnderstanders())
                .thenReturn(List.of(new UnderstanderSettings.EnabledUnderstander(
                        settingComponent, PersonalContextManager.UNDERSTANDER_TYPE_AGENT)));

        final ResolveInfo resolveSetting = createResolveInfo(packageName, "TestUnderstander");
        when(mPackageManager.getServiceInfo(eq(settingComponent), anyInt()))
                .thenReturn(resolveSetting.serviceInfo);

        final int agentFlags = AccessController.getUnderstanderAccessFlags(
                PersonalContextManager.UNDERSTANDER_TYPE_AGENT);
        when(mAccessController.isServiceAllowed(eq(resolveSetting.serviceInfo), eq(agentFlags)))
                .thenReturn(true);

        final ContextComponentManager manager = new ContextComponentManager(
                mContext, mUserHandle, mOperatingModeProvider, mAccessController,
                mUnderstanderSettings);

        manager.registerComponentsForPackage(packageName);

        final Set<Understander> understanders = manager.getUnderstandersByPackage(packageName);
        assertThat(understanders).hasSize(1);
        final Understander understander = understanders.iterator().next();
        assertThat(understander.getComponentName()).isEqualTo(settingComponent);

        assertThat(manager.getUnderstandersByPackage("com.nonexistent")).isEmpty();
    }

    private static ResolveInfo createResolveInfo(String packageName, String name) {
        final ResolveInfo resolve = new ResolveInfo();
        resolve.serviceInfo = new ServiceInfo();
        resolve.serviceInfo.packageName = packageName;
        resolve.serviceInfo.name = name;
        resolve.serviceInfo.applicationInfo = new ApplicationInfo();
        return resolve;
    }

    private static ResolveInfo createResolveInfo(
            String packageName, String name, String permission) {
        final ResolveInfo resolve = createResolveInfo(packageName, name);
        resolve.serviceInfo.permission = permission;
        return resolve;
    }

    private static ResolveInfo createTestResolveInfo(
            String packageName, String name, String permission) {
        final ResolveInfo resolve = createResolveInfo(packageName, name, permission);
        resolve.serviceInfo.applicationInfo.flags |= ApplicationInfo.FLAG_TEST_ONLY;
        return resolve;
    }
}
