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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.os.UserHandle;
import android.service.personalcontext.ui.IUserInterface;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.Executor;

@SmallTest
@RunWith(AndroidJUnit4.class)
public final class UserInterfaceConnectionManagerTest {
    private static final int USER_ID_1 = 10;
    private static final int USER_ID_2 = 11;

    private UserInterfaceConnectionManager mManager;
    private Executor mExecutor;

    @Mock private Context mMockContext;
    @Mock private Context mMockUserContext1;
    @Mock private Context mMockUserContext2;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mExecutor = Runnable::run;

        when(mMockContext.createContextAsUser(eq(UserHandle.of(USER_ID_1)), anyInt()))
                .thenReturn(mMockUserContext1);
        when(mMockContext.createContextAsUser(eq(UserHandle.of(USER_ID_2)), anyInt()))
                .thenReturn(mMockUserContext2);
        when(mMockContext.getMainLooper())
                .thenReturn(ApplicationProvider.getApplicationContext().getMainLooper());

        mManager = new UserInterfaceConnectionManager(mMockContext, mExecutor);
    }

    @Test
    public void testRegisterUserInterfaceService_bindsSuccessfully() throws Exception {
        when(mMockUserContext1.bindService(any(), anyInt(), any(), any())).thenReturn(true);
        final ComponentName serviceComponent = new ComponentName("test.ui", "test.ui.Service");

        mManager.registerUserInterfaceService(serviceComponent, USER_ID_1);

        verify(mMockUserContext1).bindService(
                any(Intent.class),
                eq(Context.BIND_AUTO_CREATE),
                eq(mExecutor),
                any(ServiceConnection.class)
        );
    }

    @Test
    public void testEnqueueRequest_serviceConnected_executesImmediately() throws Exception {
        when(mMockUserContext1.bindService(any(), anyInt(), any(), any())).thenReturn(true);
        final ComponentName serviceComponent = new ComponentName("test.ui", "test.ui.Service");

        mManager.registerUserInterfaceService(serviceComponent, USER_ID_1);

        // Capture connection
        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mMockUserContext1).bindService(
                any(Intent.class),
                eq(Context.BIND_AUTO_CREATE),
                eq(mExecutor),
                connectionCaptor.capture()
        );
        final ServiceConnection connection = connectionCaptor.getValue();

        // Connect binder
        final IBinder mockBinder = mock(IBinder.class);
        final IUserInterface mockUserInterface = mock(IUserInterface.class);
        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockUserInterface);
        connection.onServiceConnected(serviceComponent, mockBinder);

        // Enqueue request
        final UserInterfaceConnectionManager.UserInterfaceRequest mockRequest =
                mock(UserInterfaceConnectionManager.UserInterfaceRequest.class);
        mManager.enqueueRequest(mockRequest, USER_ID_1);

        verify(mockRequest).run(mockUserInterface);
    }

    @Test
    public void testEnqueueRequest_serviceNotConnected_queuesAndRunsOnConnect() throws Exception {
        when(mMockUserContext1.bindService(any(), anyInt(), any(), any())).thenReturn(true);
        final ComponentName serviceComponent = new ComponentName("test.ui", "test.ui.Service");

        mManager.registerUserInterfaceService(serviceComponent, USER_ID_1);

        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mMockUserContext1).bindService(
                any(Intent.class),
                eq(Context.BIND_AUTO_CREATE),
                eq(mExecutor),
                connectionCaptor.capture()
        );
        final ServiceConnection connection = connectionCaptor.getValue();

        // Enqueue request before connected (so it should be queued)
        final UserInterfaceConnectionManager.UserInterfaceRequest mockRequest =
                mock(UserInterfaceConnectionManager.UserInterfaceRequest.class);
        mManager.enqueueRequest(mockRequest, USER_ID_1);

        verify(mockRequest, never()).run(any());

        // Connect binder
        final IBinder mockBinder = mock(IBinder.class);
        final IUserInterface mockUserInterface = mock(IUserInterface.class);
        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockUserInterface);
        connection.onServiceConnected(serviceComponent, mockBinder);

        verify(mockRequest).run(mockUserInterface);
    }

    @Test
    public void testEnqueueRequest_unboundButRegistered_bindsAndQueues() throws Exception {
        // First bind fails
        when(mMockUserContext1.bindService(any(), anyInt(), any(), any()))
                .thenReturn(false)
                .thenReturn(true);

        final ComponentName serviceComponent = new ComponentName("test.ui", "test.ui.Service");
        mManager.registerUserInterfaceService(serviceComponent, USER_ID_1);

        verify(mMockUserContext1, times(1)).bindService(any(), anyInt(), any(), any());

        // Enqueue request. Since first bind failed (connection is null), it should auto-bind
        // and queue.
        final UserInterfaceConnectionManager.UserInterfaceRequest mockRequest =
                mock(UserInterfaceConnectionManager.UserInterfaceRequest.class);
        mManager.enqueueRequest(mockRequest, USER_ID_1);

        // Verify second bind was attempted
        verify(mMockUserContext1, times(2)).bindService(
                any(Intent.class),
                eq(Context.BIND_AUTO_CREATE),
                eq(mExecutor),
                any(ServiceConnection.class)
        );
    }

    @Test
    public void testQueuedRequests_clearedOnUserStopping() throws Exception {
        when(mMockUserContext1.bindService(any(), anyInt(), any(), any())).thenReturn(true);
        final ComponentName serviceComponent = new ComponentName("test.ui", "test.ui.Service");

        mManager.registerUserInterfaceService(serviceComponent, USER_ID_1);

        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mMockUserContext1).bindService(
                any(Intent.class),
                eq(Context.BIND_AUTO_CREATE),
                eq(mExecutor),
                connectionCaptor.capture()
        );
        final ServiceConnection connection = connectionCaptor.getValue();

        final UserInterfaceConnectionManager.UserInterfaceRequest mockRequest =
                mock(UserInterfaceConnectionManager.UserInterfaceRequest.class);
        mManager.enqueueRequest(mockRequest, USER_ID_1);

        // Stop user 1
        mManager.onUserStopping(USER_ID_1);

        // Connect connection
        final IBinder mockBinder = mock(IBinder.class);
        final IUserInterface mockUserInterface = mock(IUserInterface.class);
        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockUserInterface);
        connection.onServiceConnected(serviceComponent, mockBinder);

        // Verify request was NOT executed
        verify(mockRequest, never()).run(any());
    }

    @Test
    public void testQueuedRequests_processedOnlyForConnectedUser() throws Exception {
        when(mMockUserContext1.bindService(any(), anyInt(), any(), any())).thenReturn(true);
        final ComponentName serviceComponent = new ComponentName("test.ui", "test.ui.Service");

        mManager.registerUserInterfaceService(serviceComponent, USER_ID_1);

        final ArgumentCaptor<ServiceConnection> connectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);
        verify(mMockUserContext1).bindService(
                any(Intent.class),
                eq(Context.BIND_AUTO_CREATE),
                eq(mExecutor),
                connectionCaptor.capture()
        );
        final ServiceConnection connection = connectionCaptor.getValue();

        // Queue on user 1
        final UserInterfaceConnectionManager.UserInterfaceRequest mockRequest1 =
                mock(UserInterfaceConnectionManager.UserInterfaceRequest.class);
        mManager.enqueueRequest(mockRequest1, USER_ID_1);

        // Queue on user 2
        final UserInterfaceConnectionManager.UserInterfaceRequest mockRequest2 =
                mock(UserInterfaceConnectionManager.UserInterfaceRequest.class);
        mManager.enqueueRequest(mockRequest2, USER_ID_2);

        // Connect connection (for user 1)
        final IBinder mockBinder = mock(IBinder.class);
        final IUserInterface mockUserInterface = mock(IUserInterface.class);
        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockUserInterface);
        connection.onServiceConnected(serviceComponent, mockBinder);

        // Verify user 1 request is run
        verify(mockRequest1).run(mockUserInterface);

        // Verify user 2 request is NOT run
        verify(mockRequest2, never()).run(any());
    }
}
