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

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.personalcontext.PersonalContextManagerMetadata;
import android.app.personalcontext.Token;
import android.app.personalcontext.hint.PublishedContextHintWrapper;
import android.app.personalcontext.insight.BundleInsight;
import android.app.personalcontext.insight.ContextInsightWrapper;
import android.app.personalcontext.insight.interaction.InsightEvent;
import android.content.ComponentName;
import android.os.Binder;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.test.FakePermissionEnforcer;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.view.autofill.AutofillId;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.personalcontext.PersonalContextManagerService.BinderProxy;
import com.android.server.personalcontext.PersonalContextManagerService.ServiceInvocation;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.io.FileDescriptor;
import java.util.List;
import java.util.UUID;

@RunWith(AndroidJUnit4.class)
public class AppBinderServiceTest {
    private static final int TEST_USER_ID = 10;
    private static final String TEST_PACKAGE_NAME = "com.test.package";

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private BinderProxy mProxy;

    private FakePermissionEnforcer mFakePermissionEnforcer;
    private AppBinderService mAppBinderService;
    private PersonalContextManagerMetadata mMetadata;

    @Before
    public void setUp() {
        mFakePermissionEnforcer = new FakePermissionEnforcer();
        // Grant all permissions so that compiler permission enforcement checks pass
        mFakePermissionEnforcer.grant(Manifest.permission.INTERACT_ACROSS_USERS);
        mFakePermissionEnforcer.grant(Manifest.permission.CHANGE_PERSONAL_CONTEXT_MODE);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_HOST_INSIGHT_SURFACE);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_HINTS);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_READ_SETTINGS);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_WRITE_SETTINGS);
        mFakePermissionEnforcer.grant(Manifest.permission.PERSONAL_CONTEXT_PUBLISH_INSIGHTS);
        mFakePermissionEnforcer.grant(Manifest.permission.CHANGE_PERSONAL_CONTEXT_OPERATING_MODE);

        mAppBinderService = new AppBinderService(mProxy, mFakePermissionEnforcer);
        mMetadata = new PersonalContextManagerMetadata(TEST_USER_ID, TEST_PACKAGE_NAME);
    }

    @Test
    public void testIsPersonalContextModeEnabled_mapsMetadataAndDelegates() {
        when(mProxy.isPersonalContextModeEnabled(any(), eq(TEST_PACKAGE_NAME))).thenReturn(true);

        boolean result =
                mAppBinderService.isPersonalContextModeEnabled(mMetadata, TEST_PACKAGE_NAME);

        assertThat(result).isTrue();
        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).isPersonalContextModeEnabled(
                invocationCaptor.capture(), eq(TEST_PACKAGE_NAME));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testSetPersonalContextModeEnabled_delegatesToProxy() {
        mAppBinderService.setPersonalContextModeEnabled(mMetadata, TEST_PACKAGE_NAME, true);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).setPersonalContextModeEnabled(
                invocationCaptor.capture(), eq(TEST_PACKAGE_NAME), eq(true), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testIsEnabled_delegatesToProxy() {
        when(mProxy.isEnabled(any())).thenReturn(true);

        boolean result = mAppBinderService.isEnabled(mMetadata);

        assertThat(result).isTrue();
        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).isEnabled(invocationCaptor.capture());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testSetEnabled_delegatesToProxy() {
        mAppBinderService.setEnabled(mMetadata, true);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).setEnabled(invocationCaptor.capture(), eq(true), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testPublishTriggeringHint_delegatesToProxy() {
        mAppBinderService.publishTriggeringHint(mMetadata, List.of(), List.of(), List.of());

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).publishTriggeringHint(
                invocationCaptor.capture(), eq(List.of()), eq(List.of()), eq(List.of()));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testPublishRemoteAutofillHint_delegatesToProxy() {
        AutofillId autofillId = new AutofillId(1);
        IBinder activityToken = new Binder();
        mAppBinderService.publishRemoteAutofillHint(mMetadata, null, autofillId, activityToken, 5);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).publishRemoteAutofillHint(
                invocationCaptor.capture(), eq(null), eq(autofillId), eq(activityToken), eq(5));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testPublishInsight_mapsInsightsAndDelegates() {
        ContextInsightWrapper appInsight =
                new ContextInsightWrapper(new BundleInsight.Builder().build());
        ParcelUuid componentId = new ParcelUuid(UUID.randomUUID());
        mAppBinderService.publishInsight(mMetadata, List.of(appInsight), componentId);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        ArgumentCaptor<List<android.service.personalcontext.insight.ContextInsightWrapper>>
                insightsCaptor = ArgumentCaptor.forClass(List.class);

        verify(mProxy).publishInsight(
                invocationCaptor.capture(), insightsCaptor.capture(), eq(componentId));

        List<android.service.personalcontext.insight.ContextInsightWrapper> mappedInsights =
                insightsCaptor.getValue();
        assertThat(mappedInsights).hasSize(1);
        assertThat(mappedInsights.get(0)).isNotNull();
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testSignHint_delegatesToProxy() {
        PublishedContextHintWrapper mockPublishedHint = mock(PublishedContextHintWrapper.class);
        when(mProxy.signHint(any(), any(), any())).thenReturn(mockPublishedHint);

        PublishedContextHintWrapper result =
                mAppBinderService.signHint(mMetadata, null, List.of());

        assertThat(result).isEqualTo(mockPublishedHint);
        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).signHint(invocationCaptor.capture(), eq(null), eq(List.of()));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testRegisterInsightSurfaceClient_delegatesToProxy() {
        InsightSurfaceClientInfo clientInfo = mock(InsightSurfaceClientInfo.class);
        mAppBinderService.registerInsightSurfaceClient(mMetadata, clientInfo);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).registerInsightSurfaceClient(invocationCaptor.capture(), eq(clientInfo));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testMintToken_delegatesToProxy() {
        Token token = mock(Token.class);
        when(mProxy.mintToken()).thenReturn(token);

        Token result = mAppBinderService.mintToken();

        assertThat(result).isEqualTo(token);
        verify(mProxy).mintToken();
    }

    @Test
    public void testUnregisterInsightSurfaceClient_delegatesToProxy() {
        ParcelUuid id = new ParcelUuid(UUID.randomUUID());
        mAppBinderService.unregisterInsightSurfaceClient(mMetadata, id);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).unregisterInsightSurfaceClient(invocationCaptor.capture(), eq(id));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testPublishInsightSurfaceHints_delegatesToProxy() {
        InsightSurfaceClientInfo clientInfo = mock(InsightSurfaceClientInfo.class);
        mAppBinderService.publishInsightSurfaceHints(mMetadata, List.of(), clientInfo);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).publishInsightSurfaceHints(
                invocationCaptor.capture(), eq(List.of()), eq(clientInfo));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testReportEvent_mapsEventAndDelegates() {
        InsightEvent appEvent =
                new InsightEvent(
                        InsightEvent.EVENT_SHOW,
                        new BundleInsight.Builder().build(),
                        1L);
        ContextInsightWrapper parentInsight =
                new ContextInsightWrapper(new BundleInsight.Builder().build());
        mAppBinderService.reportEvent(mMetadata, parentInsight, appEvent);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        ArgumentCaptor<android.service.personalcontext.insight.ContextInsightWrapper>
                parentInsightCaptor = ArgumentCaptor.forClass(
                        android.service.personalcontext.insight.ContextInsightWrapper.class);
        ArgumentCaptor<android.service.personalcontext.insight.interaction.InsightEvent>
                eventCaptor = ArgumentCaptor.forClass(
                        android.service.personalcontext.insight.interaction.InsightEvent.class);

        verify(mProxy).reportEvent(
                invocationCaptor.capture(),
                parentInsightCaptor.capture(),
                eventCaptor.capture());

        android.service.personalcontext.insight.interaction.InsightEvent mappedEvent =
                eventCaptor.getValue();
        assertThat(mappedEvent).isNotNull();
        android.service.personalcontext.insight.ContextInsightWrapper mappedParentInsight =
                parentInsightCaptor.getValue();
        assertThat(mappedParentInsight).isNotNull();
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testShowAttribution_throwsUnsupportedOperationException() {
        ContextInsightWrapper appInsight =
                new ContextInsightWrapper(new BundleInsight.Builder().build());
        assertThrows(
                UnsupportedOperationException.class,
                () -> mAppBinderService.showAttribution(mMetadata, appInsight));
    }

    @Test
    public void testSetOperatingMode_delegatesToProxy() {
        mAppBinderService.setOperatingMode(mMetadata, 2);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).setOperatingMode(invocationCaptor.capture(), eq(2), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testUpdateEmbeddedClientInfo_delegatesToProxy() {
        InsightSurfaceClientInfo oldInfo = mock(InsightSurfaceClientInfo.class);
        InsightSurfaceClientInfo newInfo = mock(InsightSurfaceClientInfo.class);
        mAppBinderService.updateEmbeddedClientInfo(mMetadata, oldInfo, newInfo);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).updateEmbeddedClientInfo(
                invocationCaptor.capture(), eq(oldInfo), eq(newInfo));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testSetUnderstanderEnabled_delegatesToProxy() {
        ComponentName componentName = new ComponentName("pkg", "cls");
        mAppBinderService.setUnderstanderEnabled(mMetadata, componentName, 1, true);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).setUnderstanderEnabled(
                invocationCaptor.capture(), eq(componentName), eq(1), eq(true), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testRequestUnderstanderEnabled_delegatesToProxy() {
        ComponentName componentName = new ComponentName("pkg", "cls");
        mAppBinderService.requestUnderstanderEnabled(mMetadata, componentName, 1);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).requestUnderstanderEnabled(
                invocationCaptor.capture(), eq(componentName), eq(1), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testGetPersonalContextModeEnabledDefault_delegatesToProxy() {
        when(mProxy.getPersonalContextModeEnabledDefault(any())).thenReturn(1);

        int result = mAppBinderService.getPersonalContextModeEnabledDefault(mMetadata);

        assertThat(result).isEqualTo(1);
        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).getPersonalContextModeEnabledDefault(invocationCaptor.capture());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testSetPersonalContextModeEnabledDefault_delegatesToProxy() {
        mAppBinderService.setPersonalContextModeEnabledDefault(mMetadata, 1);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).setPersonalContextModeEnabledDefault(
                invocationCaptor.capture(), eq(1), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testGetEnabledUnderstanders_delegatesToProxy() {
        ComponentName componentName = new ComponentName("pkg", "cls");
        when(mProxy.getEnabledUnderstanders(any())).thenReturn(List.of(componentName));

        List<ComponentName> result = mAppBinderService.getEnabledUnderstanders(mMetadata);

        assertThat(result).containsExactly(componentName);
        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).getEnabledUnderstanders(invocationCaptor.capture());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testOnShellCommand_delegatesToProxy() throws Exception {
        FileDescriptor in = FileDescriptor.in;
        FileDescriptor out = FileDescriptor.out;
        FileDescriptor err = FileDescriptor.err;
        String[] args = new String[]{"set-test-mode", "enabled"};
        ShellCallback callback = mock(ShellCallback.class);
        ResultReceiver resultReceiver = mock(ResultReceiver.class);

        mAppBinderService.onShellCommand(in, out, err, args, callback, resultReceiver);

        verify(mProxy).onShellCommand(
                mAppBinderService, in, out, err, args, callback, resultReceiver);
    }

    @Test
    public void testMapMetadata_nullMetadata_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () -> mAppBinderService.isEnabled(null));
    }
}
