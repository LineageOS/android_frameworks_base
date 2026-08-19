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

package com.android.server.ondeviceintelligence;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ondeviceintelligence.IGatewaySession;
import android.app.ondeviceintelligence.IGatewaySessionCallback;
import android.app.ondeviceintelligence.GatewaySessionCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PersistableBundle;
import android.os.RemoteException;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayService;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayServiceCallback;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

@RunWith(AndroidJUnit4.class)
public class SessionConnectionTest {
    private static final String TEST_SERVICE_NAME = "com.test.package/.TestService";
    private static final ComponentName TEST_COMPONENT_NAME =
            ComponentName.unflattenFromString(TEST_SERVICE_NAME);

    private Context mMockContext;
    private PackageManager mMockPackageManager;
    private SessionConnection.SessionLifecycleCallback mMockLifecycleCallback;
    private IBinder mMockClientBinder;
    private IGatewaySessionCallback mMockCallback;
    private SessionConnection mSessionConnection;
    private HandlerThread mServiceThread;
    private Handler mHandler;

    @Before
    public void setUp() throws Exception {
        mMockContext = mock(Context.class);
        mMockPackageManager = mock(PackageManager.class);
        mMockLifecycleCallback = mock(SessionConnection.SessionLifecycleCallback.class);
        mMockClientBinder = mock(IBinder.class);
        mMockCallback = mock(IGatewaySessionCallback.class);
        when(mMockCallback.asBinder()).thenReturn(mMockClientBinder);

        mServiceThread = new HandlerThread("TestServiceThread");
        mServiceThread.start();
        mHandler = mServiceThread.getThreadHandler();

        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        when(mMockContext.getContentResolver())
                .thenReturn(
                        InstrumentationRegistry.getInstrumentation()
                                .getTargetContext()
                                .getContentResolver());
        when(mMockContext.createContextAsUser(any(), anyInt())).thenReturn(mMockContext);

        // Default mock behaviors
        when(mMockContext.bindService(
                        any(Intent.class),
                        anyInt(),
                        any(Executor.class),
                        any(ServiceConnection.class)))
                .thenReturn(true);

        ServiceInfo serviceInfo = new ServiceInfo();
        serviceInfo.packageName = TEST_COMPONENT_NAME.getPackageName();
        serviceInfo.name = TEST_COMPONENT_NAME.getClassName();
        when(mMockPackageManager.getServiceInfo(any(), anyInt())).thenReturn(serviceInfo);

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = serviceInfo;
        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));

        PriorityBindingManager<RemoteGatewayBackend> priorityManager =
                new PriorityBindingManager<>(
                        mMockContext,
                        flags -> new RemoteGatewayBackend(
                                mMockContext, TEST_COMPONENT_NAME, flags, mHandler));

        mSessionConnection = new SessionConnection(
                mMockContext,
                mMockLifecycleCallback,
                TEST_COMPONENT_NAME,
                mMockCallback,
                mMockClientBinder,
                mHandler,
                /* callerUid= */ 10001,
                priorityManager);
    }

    @After
    public void tearDown() {
        mServiceThread.quitSafely();
    }

    private void waitForServiceThread() {
        final CountDownLatch latch = new CountDownLatch(1);
        mHandler.post(latch::countDown);
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testSessionConnection_gatewayServiceDetailsFailure_notifiesFailureCallback()
            throws Exception {
        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        mSessionConnection.bind();

        waitForServiceThread();

        verify(mMockContext)
                .bindService(any(Intent.class), anyInt(), any(), serviceConnectionCaptor.capture());

        IBinder mockGatewayBinder = mock(IBinder.class);
        IOnDeviceIntelligenceGatewayService mockGatewayService =
                mock(IOnDeviceIntelligenceGatewayService.class);
        when(mockGatewayBinder.queryLocalInterface(anyString())).thenReturn(mockGatewayService);

        doThrow(new RemoteException("Failed to get details"))
                .when(mockGatewayService)
                .getServiceDetails(any());

        serviceConnectionCaptor
                .getValue()
                .onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);

        waitForServiceThread();

        verify(mMockCallback)
                .onSessionError(
                        eq(GatewaySessionCallback.SESSION_ERROR_NOT_AVAILABLE),
                        eq("Failed to request service details from gateway"));
    }

    @Test
    public void testSessionConnection_gatewayBindFailure_notifiesFailureCallback()
            throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(
                        invocation -> {
                            latch.countDown();
                            return null;
                        })
                .when(mMockCallback)
                .onSessionError(anyInt(), anyString());

        when(mMockContext.bindService(any(Intent.class), anyInt(), any(), any())).thenReturn(false);

        mSessionConnection.bind();

        assertTrue(
                "Callback onSessionError was not invoked in time",
                latch.await(5, TimeUnit.SECONDS));

        verify(mMockCallback)
                .onSessionError(
                        eq(GatewaySessionCallback.SESSION_ERROR_NOT_AVAILABLE),
                        eq("Failed to bind to gateway service"));
    }

    @Test
    public void testSessionConnection_gatewayServiceDied_notifiesFailureCallback()
            throws Exception {
        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        mSessionConnection.bind();

        waitForServiceThread();

        verify(mMockContext)
                .bindService(any(Intent.class), anyInt(), any(), serviceConnectionCaptor.capture());

        IBinder mockGatewayBinder = mock(IBinder.class);
        IOnDeviceIntelligenceGatewayService mockGatewayService =
                mock(IOnDeviceIntelligenceGatewayService.class);
        when(mockGatewayBinder.queryLocalInterface(anyString())).thenReturn(mockGatewayService);

        IBinder mockOemBinder = mock(IBinder.class);
        PersistableBundle mockMetadata = new PersistableBundle();

        doAnswer(
                        invocation -> {
                            IOnDeviceIntelligenceGatewayServiceCallback callback =
                                    invocation.getArgument(0);
                            callback.onServiceDetailsReceived(mockOemBinder, mockMetadata);
                            return null;
                        })
                .when(mockGatewayService)
                .getServiceDetails(any(IOnDeviceIntelligenceGatewayServiceCallback.class));

        serviceConnectionCaptor
                .getValue()
                .onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);

        waitForServiceThread();

        verify(mMockCallback).onSessionConnected(any(), eq(mockOemBinder), any());

        serviceConnectionCaptor.getValue().onServiceDisconnected(TEST_COMPONENT_NAME);

        waitForServiceThread();

        verify(mMockCallback)
                .onSessionError(
                        eq(GatewaySessionCallback.SESSION_ERROR_DISCONNECTED),
                        eq("Session disconnected"));
    }

    @Test
    public void testSessionConnection_closeSessionToken_cleansUpConnection() throws Exception {
        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        mSessionConnection.bind();

        waitForServiceThread();

        verify(mMockContext)
                .bindService(any(Intent.class), anyInt(), any(), serviceConnectionCaptor.capture());

        IBinder mockGatewayBinder = mock(IBinder.class);
        IOnDeviceIntelligenceGatewayService mockGatewayService =
                mock(IOnDeviceIntelligenceGatewayService.class);
        when(mockGatewayBinder.queryLocalInterface(anyString())).thenReturn(mockGatewayService);

        IBinder mockOemBinder = mock(IBinder.class);
        PersistableBundle mockMetadata = new PersistableBundle();

        doAnswer(
                        invocation -> {
                            IOnDeviceIntelligenceGatewayServiceCallback callback =
                                    invocation.getArgument(0);
                            callback.onServiceDetailsReceived(mockOemBinder, mockMetadata);
                            return null;
                        })
                .when(mockGatewayService)
                .getServiceDetails(any(IOnDeviceIntelligenceGatewayServiceCallback.class));

        serviceConnectionCaptor
                .getValue()
                .onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);

        waitForServiceThread();

        ArgumentCaptor<IGatewaySession> sessionCaptor =
                ArgumentCaptor.forClass(IGatewaySession.class);
        verify(mMockCallback).onSessionConnected(sessionCaptor.capture(), eq(mockOemBinder), any());

        IGatewaySession sessionToken = sessionCaptor.getValue();
        assertNotNull(sessionToken);

        sessionToken.close();

        waitForServiceThread();

        verify(mMockLifecycleCallback)
                .onSessionDisconnected(eq(sessionToken.asBinder()), eq(mSessionConnection));
        verify(mMockCallback).onSessionClosed();
    }

    @Test
    public void testSessionConnection_clientDeathLinkFailure_cleansUp() throws Exception {
        doThrow(new RemoteException("Simulated linkToDeath failure"))
                .when(mMockClientBinder)
                .linkToDeath(any(), anyInt());

        mSessionConnection.bind();

        waitForServiceThread();

        verify(mMockContext, never()).bindService(any(), anyInt(), any(), any());
    }
}
