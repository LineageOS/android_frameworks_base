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

package com.android.server.companion.datatransfer.continuity;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.companion.datatransfer.continuity.IHandoffFeatureStateListener;
import android.companion.datatransfer.continuity.IHandoffRequestCallback;
import android.companion.datatransfer.continuity.IRemoteTaskListener;
import android.content.Context;
import android.os.PermissionEnforcer;
import android.os.test.FakePermissionEnforcer;
import android.testing.AndroidTestingRunner;

import com.android.server.companion.datatransfer.continuity.handoff.HandoffController;
import com.android.server.companion.datatransfer.continuity.handoff.HandoffControllerCache;
import com.android.server.companion.datatransfer.continuity.handoff.settings.HandoffSettingsManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidTestingRunner.class)
public class TaskContinuityManagerServiceImplTest {

    private static final int USER_ID = 10;
    private static final int ASSOCIATION_ID = 1;
    private static final int REMOTE_TASK_ID = 2;

    @Mock private Context mContext;
    @Mock private HandoffControllerCache mHandoffControllerCache;
    @Mock private HandoffSettingsManager mHandoffSettingsManager;
    @Mock private HandoffController mHandoffController;
    @Mock private IRemoteTaskListener mRemoteTaskListener;
    @Mock private IHandoffRequestCallback mHandoffRequestCallback;
    @Mock private IHandoffFeatureStateListener mHandoffFeatureStateListener;

    private final FakePermissionEnforcer mFakePermissionEnforcer = new FakePermissionEnforcer();

    private TaskContinuityManagerServiceImpl mServiceImpl;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mHandoffControllerCache.getOrCreateResource(anyInt())).thenReturn(mHandoffController);

        when(mContext.getSystemService(Context.PERMISSION_ENFORCER_SERVICE))
                .thenReturn(mFakePermissionEnforcer);

        mFakePermissionEnforcer.grant(android.Manifest.permission.READ_REMOTE_TASKS);
        mFakePermissionEnforcer.grant(android.Manifest.permission.REQUEST_TASK_HANDOFF);
        mFakePermissionEnforcer.grant(android.Manifest.permission.MODIFY_HANDOFF_SETTINGS);
        mFakePermissionEnforcer.grant(android.Manifest.permission.READ_HANDOFF_SETTINGS);

        mServiceImpl =
                new TaskContinuityManagerServiceImpl(
                        mContext, mHandoffControllerCache, mHandoffSettingsManager);
    }

    @Test
    public void testRegisterRemoteTaskListener() throws Exception {
        mServiceImpl.registerRemoteTaskListener(USER_ID, mRemoteTaskListener);

        verify(mHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mHandoffController).registerTaskListener(mRemoteTaskListener);
    }

    @Test
    public void testUnregisterRemoteTaskListener() throws Exception {
        mServiceImpl.unregisterRemoteTaskListener(USER_ID, mRemoteTaskListener);

        verify(mHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mHandoffController).unregisterTaskListener(mRemoteTaskListener);
    }

    @Test
    public void testRequestHandoff() throws Exception {
        mServiceImpl.requestHandoff(
                USER_ID, ASSOCIATION_ID, REMOTE_TASK_ID, mHandoffRequestCallback);

        verify(mHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mHandoffController)
                .requestHandoff(ASSOCIATION_ID, REMOTE_TASK_ID, mHandoffRequestCallback);
    }

    @Test
    public void testSetHandoffForDeviceEnabled_enabled() throws Exception {
        when(mHandoffSettingsManager.isHandoffActiveForUser(USER_ID)).thenReturn(true);

        mServiceImpl.setHandoffForDeviceEnabled(USER_ID, true);

        verify(mHandoffSettingsManager).setHandoffEnabledForUser(USER_ID, true);
        verify(mHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mHandoffController).enable();
    }

    @Test
    public void testSetHandoffForDeviceEnabled_disabled() throws Exception {
        when(mHandoffSettingsManager.isHandoffActiveForUser(USER_ID)).thenReturn(false);

        mServiceImpl.setHandoffForDeviceEnabled(USER_ID, false);

        verify(mHandoffSettingsManager).setHandoffEnabledForUser(USER_ID, false);
        verify(mHandoffControllerCache).getOrCreateResource(USER_ID);
        verify(mHandoffController).disable();
    }

    @Test
    public void testRegisterHandoffFeatureStateListener() throws Exception {
        mServiceImpl.registerHandoffFeatureStateListener(USER_ID, mHandoffFeatureStateListener);

        verify(mHandoffSettingsManager)
                .registerHandoffFeatureStateListener(USER_ID, mHandoffFeatureStateListener);
    }

    @Test
    public void testUnregisterHandoffFeatureStateListener() throws Exception {
        mServiceImpl.unregisterHandoffFeatureStateListener(USER_ID, mHandoffFeatureStateListener);

        verify(mHandoffSettingsManager)
                .unregisterHandoffFeatureStateListener(USER_ID, mHandoffFeatureStateListener);
    }
}
