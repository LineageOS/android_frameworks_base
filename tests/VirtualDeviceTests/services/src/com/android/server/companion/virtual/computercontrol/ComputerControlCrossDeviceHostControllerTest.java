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

package com.android.server.companion.virtual.computercontrol;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.DeviceId;
import android.companion.virtual.computercontrol.LifecycleState;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.platform.test.annotations.Presubmit;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.util.ArraySet;
import android.util.proto.ProtoInputStream;
import android.util.proto.ProtoOutputStream;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@Presubmit
@RunWith(AndroidJUnit4.class)
public class ComputerControlCrossDeviceHostControllerTest {

    private static final int VIRTUAL_DEVICE_ID = 10;
    private static final int ASSOCIATION_ID = 20;
    private static final int OWNER_USER_ID = 0;
    private static final int OWNER_UID = 10000;
    private static final String OWNER_PACKAGE_NAME = "com.android.owner";
    private static final String TARGET_PACKAGE_NAME = "com.android.target";
    private static final String OWNER_APP_NAME = "Agent";
    private static final String TARGET_APP_NAME = "Target";

    @Mock
    private ComputerControlCdmMonitor mCdmMonitor;
    @Mock
    private ComputerControlSessionProcessor mProcessor;
    @Mock
    private PackageManager mPackageManager;
    @Mock
    private CrossDeviceAuthenticatedMessage mAuthenticatedMessage;

    @Captor
    private ArgumentCaptor<byte[]> mPayloadCaptor;

    private DeviceId mDeviceId;
    private ComputerControlCrossDeviceHostController mController;
    private AutoCloseable mMockitoSession;

    @Before
    public void setUp() throws Exception {
        mMockitoSession = MockitoAnnotations.openMocks(this);
        Context context = spy(new ContextWrapper(
                InstrumentationRegistry.getInstrumentation().getTargetContext()));
        doReturn(context).when(context).createContextAsUser(any(), anyInt());
        doReturn(mPackageManager).when(context).getPackageManager();
        mDeviceId = new DeviceId.Builder()
                .setCustomId("test_device_id")
                .build();
        when(mAuthenticatedMessage.getSourceDeviceId()).thenReturn(mDeviceId);
        when(mProcessor.getCrossDeviceAuthenticatedMessage(VIRTUAL_DEVICE_ID))
                .thenReturn(mAuthenticatedMessage);

        ApplicationInfo ownerAppInfo = new ApplicationInfo();
        ownerAppInfo.packageName = OWNER_PACKAGE_NAME;
        when(mPackageManager.getApplicationInfo(eq(OWNER_PACKAGE_NAME), any()))
                .thenReturn(ownerAppInfo);
        when(mPackageManager.getApplicationLabel(ownerAppInfo)).thenReturn(OWNER_APP_NAME);

        ApplicationInfo targetAppInfo = new ApplicationInfo();
        targetAppInfo.packageName = TARGET_PACKAGE_NAME;
        when(mPackageManager.getApplicationInfo(eq(TARGET_PACKAGE_NAME), any()))
                .thenReturn(targetAppInfo);
        when(mPackageManager.getApplicationLabel(targetAppInfo)).thenReturn(TARGET_APP_NAME);

        mController = new ComputerControlCrossDeviceHostController(context, mCdmMonitor,
                mProcessor);
    }

    @After
    public void tearDown() throws Exception {
        mMockitoSession.close();
    }

    @Test
    public void onSessionStateChanged_noDeviceId_doesNothing() {
        when(mProcessor.getCrossDeviceAuthenticatedMessage(VIRTUAL_DEVICE_ID)).thenReturn(null);

        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, LifecycleState.ACTIVE);

        verify(mCdmMonitor, never()).sendPayload(any(), any());
    }

    @Test
    public void onSessionStateChanged_sessionInfoComplete_sendsPayload()
            throws Exception {
        ArraySet<String> targets = new ArraySet<>();
        targets.add(TARGET_PACKAGE_NAME);
        mController.onSessionTargetPackagesChanged(
                VIRTUAL_DEVICE_ID, OWNER_PACKAGE_NAME, OWNER_USER_ID, OWNER_UID, targets);

        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, LifecycleState.ACTIVE);

        verify(mCdmMonitor).sendPayload(eq(mDeviceId), mPayloadCaptor.capture());

        ProtoInputStream proto = new ProtoInputStream(mPayloadCaptor.getValue());
        int state = -1;
        while (proto.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            if (proto.getFieldNumber()
                    == (int) ComputerControlCrossDeviceNotificationProto.SESSION_STATE) {
                state = proto.readInt(ComputerControlCrossDeviceNotificationProto.SESSION_STATE);
            }
        }
        assertEquals(ComputerControlCrossDeviceNotificationProto.ACTIVE, state);
    }

    @Test
    public void onSessionTargetPackagesChanged_noDeviceId_doesNothing() {
        when(mProcessor.getCrossDeviceAuthenticatedMessage(VIRTUAL_DEVICE_ID)).thenReturn(null);

        ArraySet<String> targets = new ArraySet<>();
        targets.add(TARGET_PACKAGE_NAME);
        mController.onSessionTargetPackagesChanged(
                VIRTUAL_DEVICE_ID, OWNER_PACKAGE_NAME, OWNER_USER_ID, OWNER_UID, targets);

        verify(mCdmMonitor, never()).sendPayload(any(), any());
    }

    @Test
    public void onSessionTargetPackagesChanged_packageNotFound_doesNothing() throws Exception {
        when(mPackageManager.getApplicationInfo(eq(TARGET_PACKAGE_NAME), any()))
                .thenThrow(new PackageManager.NameNotFoundException());

        ArraySet<String> targets = new ArraySet<>();
        targets.add(TARGET_PACKAGE_NAME);

        mController.onSessionTargetPackagesChanged(
                VIRTUAL_DEVICE_ID, OWNER_PACKAGE_NAME, OWNER_USER_ID, OWNER_UID, targets);

        verify(mCdmMonitor, never()).sendPayload(any(), any());
    }

    @Test
    public void onSessionTargetPackagesChanged_sessionInfoComplete_sendsPayload()
            throws Exception {
        mController.onSessionStateChanged(VIRTUAL_DEVICE_ID, LifecycleState.ACTIVE);

        ArraySet<String> targets = new ArraySet<>();
        targets.add(TARGET_PACKAGE_NAME);

        mController.onSessionTargetPackagesChanged(
                VIRTUAL_DEVICE_ID, OWNER_PACKAGE_NAME, OWNER_USER_ID, OWNER_UID, targets);

        verify(mCdmMonitor).sendPayload(eq(mDeviceId), mPayloadCaptor.capture());

        ProtoInputStream proto = new ProtoInputStream(mPayloadCaptor.getValue());
        String ownerAppName = null;
        String targetAppName = null;
        while (proto.nextField() != ProtoInputStream.NO_MORE_FIELDS) {
            if (proto.getFieldNumber()
                    == (int) ComputerControlCrossDeviceNotificationProto.OWNER_APP_NAME) {
                ownerAppName = proto.readString(
                        ComputerControlCrossDeviceNotificationProto.OWNER_APP_NAME);
            } else if (proto.getFieldNumber()
                    == (int) ComputerControlCrossDeviceNotificationProto.TARGET_APP_NAMES) {
                targetAppName = proto.readString(
                        ComputerControlCrossDeviceNotificationProto.TARGET_APP_NAMES);
            }
        }

        assertEquals(OWNER_APP_NAME, ownerAppName);
        assertEquals(TARGET_APP_NAME, targetAppName);
    }

    @Test
    public void onMessageReceived_stopSessionAction_closesSession() {
        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDeviceActionProto.VIRTUAL_DEVICE_ID, VIRTUAL_DEVICE_ID);
        proto.write(ComputerControlCrossDeviceActionProto.ACTION,
                ComputerControlCrossDeviceActionProto.STOP_SESSION);

        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mProcessor).closeSessionAsRemoteUser(ASSOCIATION_ID, VIRTUAL_DEVICE_ID);
    }

    @Test
    public void onMessageReceived_unknownAction_doesNothing() {
        ProtoOutputStream proto = new ProtoOutputStream();
        proto.write(ComputerControlCrossDeviceActionProto.VIRTUAL_DEVICE_ID, VIRTUAL_DEVICE_ID);
        proto.write(ComputerControlCrossDeviceActionProto.ACTION,
                ComputerControlCrossDeviceActionProto.UNKNOWN);

        mController.onMessageReceived(ASSOCIATION_ID, proto.getBytes());

        verify(mProcessor, never()).closeSessionAsRemoteUser(anyInt(), anyInt());
    }
}
