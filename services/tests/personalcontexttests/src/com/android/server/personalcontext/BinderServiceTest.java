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
import android.content.ComponentName;
import android.os.Binder;
import android.os.IBinder;
import android.os.ParcelUuid;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.test.FakePermissionEnforcer;
import android.service.personalcontext.PersonalContextManagerMetadata;
import android.service.personalcontext.embedded.InsightSurfaceClientInfo;
import android.service.personalcontext.insight.ContextInsightWrapper;
import android.service.personalcontext.insight.interaction.InsightEvent;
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

@RunWith(AndroidJUnit4.class)
public class BinderServiceTest {
    private static final int TEST_USER_ID = 10;
    private static final String TEST_PACKAGE_NAME = "com.test.package";

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock
    private BinderProxy mProxy;

    private FakePermissionEnforcer mFakePermissionEnforcer;
    private BinderService mBinderService;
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

        mBinderService = new BinderService(mProxy, mFakePermissionEnforcer);
        mMetadata = new PersonalContextManagerMetadata(TEST_USER_ID, TEST_PACKAGE_NAME);
    }

    @Test
    public void testIsPersonalContextModeEnabled_delegatesToProxy() {
        when(mProxy.isPersonalContextModeEnabled(any(), eq(TEST_PACKAGE_NAME))).thenReturn(true);

        boolean result =
                mBinderService.isPersonalContextModeEnabled(mMetadata, TEST_PACKAGE_NAME);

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
        mBinderService.setPersonalContextModeEnabled(mMetadata, TEST_PACKAGE_NAME, true);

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

        boolean result = mBinderService.isEnabled(mMetadata);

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
        mBinderService.setEnabled(mMetadata, true);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).setEnabled(invocationCaptor.capture(), eq(true), any());
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testPublishTriggeringHint_delegatesToProxy() {
        mBinderService.publishTriggeringHint(mMetadata, List.of(), List.of(), List.of());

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
        mBinderService.publishRemoteAutofillHint(mMetadata, null, autofillId, activityToken, 5);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).publishRemoteAutofillHint(
                invocationCaptor.capture(), eq(null), eq(autofillId), eq(activityToken), eq(5));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testPublishInsight_delegatesToProxy() {
        ParcelUuid componentId = new ParcelUuid(java.util.UUID.randomUUID());
        mBinderService.publishInsight(mMetadata, List.of(), componentId);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).publishInsight(
                invocationCaptor.capture(), eq(List.of()), eq(componentId));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testSignHint_delegatesToProxy() {
        android.app.personalcontext.hint.PublishedContextHintWrapper mockHint =
                mock(android.app.personalcontext.hint.PublishedContextHintWrapper.class);
        when(mProxy.signHint(any(), any(), any())).thenReturn(mockHint);

        android.app.personalcontext.hint.PublishedContextHintWrapper result =
                mBinderService.signHint(mMetadata, null, List.of());

        assertThat(result).isEqualTo(mockHint);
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
        mBinderService.registerInsightSurfaceClient(mMetadata, clientInfo);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).registerInsightSurfaceClient(invocationCaptor.capture(), eq(clientInfo));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testMintToken_delegatesToProxy() {
        android.app.personalcontext.Token token = mock(android.app.personalcontext.Token.class);
        when(mProxy.mintToken()).thenReturn(token);

        android.app.personalcontext.Token result = mBinderService.mintToken();

        assertThat(result).isEqualTo(token);
        verify(mProxy).mintToken();
    }

    @Test
    public void testUnregisterInsightSurfaceClient_delegatesToProxy() {
        ParcelUuid id = new ParcelUuid(java.util.UUID.randomUUID());
        mBinderService.unregisterInsightSurfaceClient(mMetadata, id);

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
        mBinderService.publishInsightSurfaceHints(mMetadata, List.of(), clientInfo);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).publishInsightSurfaceHints(
                invocationCaptor.capture(), eq(List.of()), eq(clientInfo));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testReportEvent_delegatesToProxy() {
        InsightEvent event = mock(InsightEvent.class);
        ContextInsightWrapper parentInsight = mock(ContextInsightWrapper.class);
        mBinderService.reportEvent(mMetadata, parentInsight, event);

        ArgumentCaptor<ServiceInvocation> invocationCaptor =
                ArgumentCaptor.forClass(ServiceInvocation.class);
        verify(mProxy).reportEvent(invocationCaptor.capture(), eq(parentInsight), eq(event));
        ServiceInvocation invocation = invocationCaptor.getValue();
        assertThat(invocation.getUserId()).isEqualTo(TEST_USER_ID);
        assertThat(invocation.getPackageName()).isEqualTo(TEST_PACKAGE_NAME);
    }

    @Test
    public void testShowAttribution_throwsUnsupportedOperationException() {
        ContextInsightWrapper insight = mock(ContextInsightWrapper.class);
        assertThrows(
                UnsupportedOperationException.class,
                () -> mBinderService.showAttribution(mMetadata, insight));
    }

    @Test
    public void testSetOperatingMode_delegatesToProxy() {
        mBinderService.setOperatingMode(mMetadata, 2);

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
        mBinderService.updateEmbeddedClientInfo(mMetadata, oldInfo, newInfo);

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
        mBinderService.setUnderstanderEnabled(mMetadata, componentName, 1, true);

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
        mBinderService.requestUnderstanderEnabled(mMetadata, componentName, 1);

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

        int result = mBinderService.getPersonalContextModeEnabledDefault(mMetadata);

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
        mBinderService.setPersonalContextModeEnabledDefault(mMetadata, 1);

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

        List<ComponentName> result = mBinderService.getEnabledUnderstanders(mMetadata);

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

        mBinderService.onShellCommand(in, out, err, args, callback, resultReceiver);

        verify(mProxy).onShellCommand(
                mBinderService, in, out, err, args, callback, resultReceiver);
    }

    @Test
    public void testCreateInvocation_nullMetadata_throwsNullPointerException() {
        assertThrows(
                NullPointerException.class,
                () -> mBinderService.isEnabled(null));
    }
}
