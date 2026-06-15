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

package com.android.server.companion;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.IOnMessageReceivedListener;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.server.companion.association.AssociationStore;
import com.android.server.companion.transport.CompanionTransportManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@RunWith(AndroidJUnit4.class)
public class CompanionMessageProcessorTest {

    private static final int TEST_ASSOCIATION_ID = 42;
    private static final int TEST_USER_ID = 0;
    private static final String TEST_PACKAGE_NAME = "com.test.app";
    private static final String TEST_SERVICE_NAME = "com.test.app.MyMessageService";
    private static final int PERMITTED_MESSAGE_TYPE = CompanionDeviceManager.MESSAGE_ONEWAY_PCC;
    private static final int FORBIDDEN_MESSAGE_TYPE = CompanionDeviceManager.MESSAGE_REQUEST_PING;

    private Context mMockContext;
    private CompanionTransportManager mMockTransportManager;
    private PackageManager mMockPackageManager;
    private CompanionMessageServiceCatalog mCatalog;
    private AssociationStore mMockAssociationStore;
    private AssociationInfo mAssociationInfo;

    private CompanionMessageProcessor mProcessor;
    private IOnMessageReceivedListener mCapturedListener;

    @Before
    public void setUp() {
        mMockContext = mock(Context.class);
        mMockTransportManager = mock(CompanionTransportManager.class);
        mMockPackageManager = mock(PackageManager.class);
        mMockAssociationStore = mock(AssociationStore.class);

        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockContext.createContextAsUser(any(), anyInt())).thenReturn(mMockContext);

        when(mMockPackageManager.checkPermission(any(String.class), any(String.class)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mCatalog = new CompanionMessageServiceCatalog(mMockContext);

        mAssociationInfo =
                new AssociationInfo.Builder(TEST_ASSOCIATION_ID, TEST_USER_ID, TEST_PACKAGE_NAME)
                        .setDisplayName("Test Device")
                        .build();

        when(mMockAssociationStore.getAssociationById(TEST_ASSOCIATION_ID))
                .thenReturn(mAssociationInfo);

        when(mMockPackageManager.queryIntentServices(any(android.content.Intent.class), anyInt()))
                .thenReturn(java.util.Collections.emptyList());

        mProcessor =
                new CompanionMessageProcessor(
                        mMockContext, mMockTransportManager, mCatalog, mMockAssociationStore);
        mProcessor.init();

        ArgumentCaptor<IOnMessageReceivedListener> listenerCaptor =
                ArgumentCaptor.forClass(IOnMessageReceivedListener.class);
        verify(mMockTransportManager)
                .addListener(eq(PERMITTED_MESSAGE_TYPE), listenerCaptor.capture());
        mCapturedListener = listenerCaptor.getValue();
    }

    @Test
    public void testConstructor_doesNotRegisterForNonPermittedTypes() {
        verify(mMockTransportManager, never())
                .addListener(eq(FORBIDDEN_MESSAGE_TYPE), any(IOnMessageReceivedListener.class));
    }

    @Test
    public void testOnMessageReceived_noRegisteredServices_doesNothing() throws Exception {
        byte[] payload = new byte[] {0x1, 0x2};
        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);

        verifyNoInteractions(mMockAssociationStore);
    }

    @Test
    public void testOnMessageReceived_registeredService_queriesAssociationAndDelivers()
            throws Exception {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        android.Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        "MESSAGE_ONEWAY_PCC");

        when(mMockPackageManager.queryIntentServices(any(android.content.Intent.class), anyInt()))
                .thenReturn(java.util.Arrays.asList(resolveInfo));

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        byte[] payload = new byte[] {0x1, 0x2};
        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);

        verify(mMockAssociationStore).getAssociationById(TEST_ASSOCIATION_ID);
    }

    @Test
    public void testOnMessageReceived_burstMessages_reusesConnectorCache() throws Exception {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        android.Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        "MESSAGE_ONEWAY_PCC");

        when(mMockPackageManager.queryIntentServices(any(android.content.Intent.class), anyInt()))
                .thenReturn(java.util.Arrays.asList(resolveInfo));

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        byte[] payload = new byte[] {0x1, 0x2};

        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);
        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);
        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);

        assertThat(mProcessor.getCacheSizeForTesting()).isEqualTo(1);
    }

    @Test
    public void testOnUserStopped_clearsCache() throws Exception {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        android.Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        "MESSAGE_ONEWAY_PCC");

        when(mMockPackageManager.queryIntentServices(any(android.content.Intent.class), anyInt()))
                .thenReturn(java.util.Arrays.asList(resolveInfo));

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        byte[] payload = new byte[] {0x1, 0x2};
        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);

        assertThat(mProcessor.getCacheSizeForTesting()).isEqualTo(1);

        mProcessor.onUserStopped(TEST_USER_ID);

        assertThat(mProcessor.getCacheSizeForTesting()).isEqualTo(0);
    }

    @Test
    public void testOnPackageRemoved_clearsCache() throws Exception {
        ResolveInfo resolveInfo =
                CompanionMessageTestUtils.createResolveInfo(
                        TEST_PACKAGE_NAME,
                        TEST_SERVICE_NAME,
                        android.Manifest.permission.BIND_COMPANION_MESSAGE_SERVICE,
                        "MESSAGE_ONEWAY_PCC");

        when(mMockPackageManager.queryIntentServices(any(android.content.Intent.class), anyInt()))
                .thenReturn(java.util.Arrays.asList(resolveInfo));

        mCatalog.registerComponentsForPackage(TEST_PACKAGE_NAME);

        byte[] payload = new byte[] {0x1, 0x2};
        mCapturedListener.onMessageReceived(TEST_ASSOCIATION_ID, payload);

        assertThat(mProcessor.getCacheSizeForTesting()).isEqualTo(1);

        mProcessor.onPackageRemoved(TEST_USER_ID, TEST_PACKAGE_NAME);

        assertThat(mProcessor.getCacheSizeForTesting()).isEqualTo(0);
    }
}
