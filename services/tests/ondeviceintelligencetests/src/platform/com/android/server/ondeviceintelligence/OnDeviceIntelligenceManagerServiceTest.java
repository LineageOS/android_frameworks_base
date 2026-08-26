/*
 * Copyright (C) 2024 The Android Open Source Project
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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.UiAutomation;
import android.app.ondeviceintelligence.Feature;
import android.app.ondeviceintelligence.GatewaySessionCallback;
import android.app.ondeviceintelligence.IGatewaySession;
import android.app.ondeviceintelligence.IGatewaySessionCallback;
import android.app.ondeviceintelligence.IInferenceInfoListCallback;
import android.app.ondeviceintelligence.IOnDeviceIntelligenceManager;
import android.app.ondeviceintelligence.InferenceInfo;
import android.app.ondeviceintelligence.InferenceInfoList;
import android.app.ondeviceintelligence.contentprotection.ContentProtectionRequest;
import android.app.ondeviceintelligence.contentprotection.IContentProtectionCallback;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ServiceInfo;
import android.content.res.Resources;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.os.PersistableBundle;
import android.os.UserHandle;
import android.provider.DeviceConfig;
import android.provider.Settings;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayService;
import android.service.ondeviceintelligence.IOnDeviceIntelligenceGatewayServiceCallback;
import android.service.ondeviceintelligence.IOnDeviceSandboxedInferenceService;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.internal.content.PackageMonitor;
import com.android.internal.infra.AndroidFuture;
import com.android.server.FgThread;
import com.android.server.SystemService.TargetUser;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import android.app.ondeviceintelligence.flags.Flags;
import android.platform.test.flag.junit.SetFlagsRule;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@RunWith(AndroidJUnit4.class)
public class OnDeviceIntelligenceManagerServiceTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock Context mMockContext;
    @Mock ActivityManager mMockActivityManager;
    @Mock Resources mMockResources;
    @Mock PackageManager mMockPackageManager;
    @Mock ServiceInfo mMockServiceInfo;

    private OnDeviceIntelligenceManagerService mService;
    private ActivityManager.OnUidImportanceListener mUidImportanceListener;

    private static final long DEFAULT_BIND_TIMEOUT_MS = 5000L;
    private static final int TEST_UID_1 = 12345;
    private static final int TEST_UID_2 = 54321;
    private static final String TEST_SERVICE_NAME = "com.test.package/.TestService";
    private static final ComponentName TEST_COMPONENT_NAME =
            ComponentName.unflattenFromString(TEST_SERVICE_NAME);

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.openMocks(this);

        when(mMockContext.getSystemService(ActivityManager.class)).thenReturn(mMockActivityManager);
        when(mMockActivityManager.getUidImportance(anyInt()))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
        when(mMockContext.getResources()).thenReturn(mMockResources);
        when(mMockContext.getUser()).thenReturn(UserHandle.SYSTEM);
        when(mMockContext.getUserId()).thenReturn(0);
        when(mMockContext.getContentResolver())
                .thenReturn(
                        InstrumentationRegistry.getInstrumentation()
                                .getTargetContext()
                                .getContentResolver());
        when(mMockContext.bindServiceAsUser(any(), any(), anyInt(), any(UserHandle.class)))
                .thenReturn(true);
        when(mMockContext.bindService(
                        any(Intent.class),
                        anyInt(),
                        any(Executor.class),
                        any(ServiceConnection.class)))
                .thenReturn(true);
        when(mMockContext.createContextAsUser(any(UserHandle.class), anyInt()))
                .thenReturn(mMockContext);
        when(mMockResources.getString(
                        com.android.internal.R.string
                                .config_defaultOnDeviceSandboxedInferenceService))
                .thenReturn(TEST_SERVICE_NAME);
        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultOnDeviceIntelligenceService))
                .thenReturn(TEST_SERVICE_NAME);
        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(TEST_SERVICE_NAME);
        when(mMockResources.getString(
                        com.android.internal.R.string
                                .config_defaultOnDeviceIntelligenceDeviceConfigNamespace))
                .thenReturn("test_namespace");

        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);
        mMockServiceInfo = createSandboxServiceInfo(true);
        when(mMockPackageManager.getServiceInfo(any(), anyInt())).thenReturn(mMockServiceInfo);

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = TEST_COMPONENT_NAME.getPackageName();
        resolveInfo.serviceInfo.name = TEST_COMPONENT_NAME.getClassName();
        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));
        when(mMockPackageManager.checkPermission(
                        eq(Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE),
                        eq(TEST_COMPONENT_NAME.getPackageName())))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        when(mMockContext.bindService(any(), anyInt(), any(), any())).thenReturn(true);

        mService = createTestManagerService();
        assertTrue(mService.ensureRemoteInferenceServiceInitialized(true));

        ArgumentCaptor<ActivityManager.OnUidImportanceListener> listenerCaptor =
                ArgumentCaptor.forClass(ActivityManager.OnUidImportanceListener.class);
        verify(mMockActivityManager).addOnUidImportanceListener(listenerCaptor.capture(), anyInt());
        mUidImportanceListener = listenerCaptor.getValue();
        assertNotNull(mUidImportanceListener);

        waitForServiceThread();
        clearInvocations(mMockPackageManager);
        clearInvocations(mMockContext);
    }

    @After
    public void tearDown() throws Exception {
        if (mService != null) {
            mService.resetTemporaryServices();
        }
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testTrackJob_foregroundUid_createsHighPriorityBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        mService.trackJobElevated(TEST_UID_1);

        assertNotNull(mService.mInferencePriorityBindingManager.getTopAppConnection());
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().contains(TEST_UID_1));
        assertEquals(
                1,
                mService.mInferencePriorityBindingManager
                        .getJobCountsByUid().get(TEST_UID_1));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testTrackJob_backgroundUid_doesNotCreateHighPriorityBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        mService.trackJobElevated(TEST_UID_1);

        assertNull(mService.mInferencePriorityBindingManager.getTopAppConnection());
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().isEmpty());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUntrackJob_lastJob_releasesHighPriorityBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
        mService.trackJobElevated(TEST_UID_1);
        assertNotNull(mService.mInferencePriorityBindingManager.getTopAppConnection());

        mService.untrackJobElevated(TEST_UID_1);

        assertNull(mService.mInferencePriorityBindingManager.getTopAppConnection());
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().isEmpty());
        assertEquals(
                -1,
                mService.mInferencePriorityBindingManager
                        .getJobCountsByUid()
                        .indexOfKey(TEST_UID_1));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testMultipleUids_sharedHighPriorityBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
        when(mMockActivityManager.getUidImportance(TEST_UID_2))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        mService.trackJobElevated(TEST_UID_1);
        RemoteOnDeviceSandboxedInferenceService conn1 =
                mService.mInferencePriorityBindingManager.getTopAppConnection();
        assertNotNull(conn1);

        mService.trackJobElevated(TEST_UID_2);
        RemoteOnDeviceSandboxedInferenceService conn2 =
                mService.mInferencePriorityBindingManager.getTopAppConnection();
        assertNotNull(conn2);
        assertEquals(conn1, conn2); // Check it's the same shared connection

        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().contains(TEST_UID_1));
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().contains(TEST_UID_2));

        mService.untrackJobElevated(TEST_UID_1);
        assertNotNull(
                mService.mInferencePriorityBindingManager
                        .getTopAppConnection()); // Still should be alive

        mService.untrackJobElevated(TEST_UID_2);
        assertNull(
                mService.mInferencePriorityBindingManager
                        .getTopAppConnection()); // Now should be gone
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUidImportanceListener_toForeground_createsBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);
        mService.trackJobElevated(TEST_UID_1);
        assertNull(mService.mInferencePriorityBindingManager.getTopAppConnection());

        mUidImportanceListener.onUidImportance(
                TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        waitForForegroundThread();
        assertNotNull(mService.mInferencePriorityBindingManager.getTopAppConnection());
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().contains(TEST_UID_1));
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUidImportanceListener_toForeground_noJobs_doesNotCreateBinding()
            throws Exception {
        // Ensure no jobs are tracked for this UID
        assertEquals(0, mService.mInferencePriorityBindingManager.getJobCountsByUid().size());

        // Notify listener that UID is in foreground
        mUidImportanceListener.onUidImportance(
                TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        waitForForegroundThread();
        // Verify that no high-priority connection is created
        assertNull(mService.mInferencePriorityBindingManager.getTopAppConnection());
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().isEmpty());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testUidImportanceListener_toBackground_releasesBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
        mService.trackJobElevated(TEST_UID_1);
        assertNotNull(mService.mInferencePriorityBindingManager.getTopAppConnection());

        mUidImportanceListener.onUidImportance(
                TEST_UID_1, ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED);

        waitForForegroundThread();
        assertNull(mService.mInferencePriorityBindingManager.getTopAppConnection());
        assertTrue(mService.mInferencePriorityBindingManager.getTopAppUids().isEmpty());
    }

    private void waitForForegroundThread() throws InterruptedException, TimeoutException {
        final CountDownLatch latch = new CountDownLatch(1);
        FgThread.getHandler().post(latch::countDown);
        if (!latch.await(5, TimeUnit.SECONDS)) {
            throw new TimeoutException("Timed out waiting for foreground thread.");
        }
    }

    @Test
    public void testPackageMonitor_backendPackageUpdated_updatesCachedBackends() throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;

        String testBackendPackage = "com.test.backend";

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = testBackendPackage;
        resolveInfo.serviceInfo.name = "SomeService";
        // Mock queryIntentServices to return our package
        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));
        // Mock checkPermission so it actually gets added to the list in updateCachedBackends
        when(mMockPackageManager.checkPermission(
                        Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE, testBackendPackage))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        packageMonitor.onPackageModified(testBackendPackage);

        // It should call queryIntentServices 2 times (once to check, once inside
        // updateCachedBackends)
        verify(mMockPackageManager, times(2)).queryIntentServices(any(Intent.class), eq(0));
    }

    @Test
    public void testPackageMonitor_nonBackendPackageUpdated_doesNotUpdateCachedBackends()
            throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;

        String testNonBackendPackage = "com.test.notbackend";

        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.emptyList());

        packageMonitor.onPackageModified(testNonBackendPackage);

        // Should only be called 1 time (just the check, it doesn't trigger updateCachedBackends)
        verify(mMockPackageManager, times(1)).queryIntentServices(any(Intent.class), eq(0));
    }

    @Test
    @SuppressLint("GuardedBy") // only accessing for assertion
    public void testCreateSession_clientProcessDies_cleansUpSession() throws Exception {
        IBinder mockClientBinder = mock(IBinder.class);
        IGatewaySessionCallback mockCallback = mock(IGatewaySessionCallback.class);
        when(mockCallback.asBinder()).thenReturn(mockClientBinder);

        ArgumentCaptor<IBinder.DeathRecipient> deathRecipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback);

        verify(mockClientBinder).linkToDeath(deathRecipientCaptor.capture(), eq(0));
        deathRecipientCaptor.getValue().binderDied();

        assertTrue(mService.mActiveGatewaySessions.isEmpty());
        assertTrue(mService.mGatewayPriorityManagers.isEmpty());
    }

    private void waitForServiceThread() throws Exception {
        Handler serviceHandler = mService.mServiceThread.getThreadHandler();
        final CountDownLatch latch = new CountDownLatch(1);
        serviceHandler.post(latch::countDown);
        if (!latch.await(5, TimeUnit.SECONDS)) {
            throw new java.util.concurrent.TimeoutException(
                    "Timed out waiting for service thread.");
        }
    }

    @Test
    @SuppressLint("GuardedBy") // only accessing for assertion
    public void testCreateSession_gatewayServiceDisconnected_notifiesClient() throws Exception {
        IBinder mockClientBinder = mock(IBinder.class);
        IGatewaySessionCallback mockCallback = mock(IGatewaySessionCallback.class);
        when(mockCallback.asBinder()).thenReturn(mockClientBinder);

        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        clearInvocations(mMockContext);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback);

        waitForServiceThread();

        verify(mMockContext)
                .bindService(any(Intent.class), anyInt(), any(), serviceConnectionCaptor.capture());

        IBinder mockGatewayBinder = mock(IBinder.class);
        IOnDeviceIntelligenceGatewayService mockGatewayService =
                mock(IOnDeviceIntelligenceGatewayService.class);
        when(mockGatewayBinder.queryLocalInterface(anyString())).thenReturn(mockGatewayService);

        // Connect
        serviceConnectionCaptor.getValue()
                .onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);

        // Simulate disconnection
        serviceConnectionCaptor.getValue().onServiceDisconnected(TEST_COMPONENT_NAME);

        waitForServiceThread();

        // Verify client gets disconnected callback
        verify(mockCallback)
                .onSessionError(eq(GatewaySessionCallback.SESSION_ERROR_DISCONNECTED), anyString());

        assertTrue(mService.mActiveGatewaySessions.isEmpty());
        assertTrue(mService.mGatewayPriorityManagers.isEmpty());
    }

    @Test
    public void testGetAvailableAiGatewayBackends_returnsCachedList() throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;
        String testBackendPackage = "com.test.backend";

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = testBackendPackage;
        resolveInfo.serviceInfo.name = "SomeService";

        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));
        when(mMockPackageManager.checkPermission(
                        Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE, testBackendPackage))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        packageMonitor.onPackageModified(testBackendPackage);

        IOnDeviceIntelligenceManager manager =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());
        List<ComponentName> backends = manager.getAvailableAiGatewayBackends();

        assertNotNull(backends);
        assertEquals(1, backends.size());
        assertEquals(testBackendPackage, backends.get(0).getPackageName());
    }

    @Test
    @SuppressLint("GuardedBy") // only accessing for assertion
    public void testCreateSession_success_deliversSessionAndMetadata() throws Exception {
        IBinder mockClientBinder = mock(IBinder.class);
        IGatewaySessionCallback mockCallback = mock(IGatewaySessionCallback.class);
        when(mockCallback.asBinder()).thenReturn(mockClientBinder);

        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        clearInvocations(mMockContext);
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback);

        waitForServiceThread();

        verify(mMockContext)
                .bindService(any(Intent.class), anyInt(), any(), serviceConnectionCaptor.capture());

        IBinder mockGatewayBinder = mock(IBinder.class);
        IOnDeviceIntelligenceGatewayService mockGatewayService =
                mock(IOnDeviceIntelligenceGatewayService.class);
        when(mockGatewayBinder.queryLocalInterface(anyString())).thenReturn(mockGatewayService);

        IBinder mockOemBinder = mock(IBinder.class);
        PersistableBundle mockMetadata = new PersistableBundle();
        mockMetadata.putLong("android.service.ondeviceintelligence.key.SERVICE_VERSION", 42L);

        // Mock the async callback behavior
        doAnswer(
                        invocation -> {
                            IOnDeviceIntelligenceGatewayServiceCallback callback =
                                    invocation.getArgument(0);
                            callback.onServiceDetailsReceived(mockOemBinder, mockMetadata);
                            return null;
                        })
                .when(mockGatewayService)
                .getServiceDetails(any(IOnDeviceIntelligenceGatewayServiceCallback.class));

        // Connect
        serviceConnectionCaptor.getValue()
                .onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);

        waitForServiceThread();

        // Verify client gets connected callback with token, binder, and metadata
        ArgumentCaptor<PersistableBundle> metadataCaptor =
                ArgumentCaptor.forClass(PersistableBundle.class);
        verify(mockCallback).onSessionConnected(any(), eq(mockOemBinder), metadataCaptor.capture());

        assertEquals(
                42L,
                metadataCaptor
                        .getValue()
                        .getLong("android.service.ondeviceintelligence.key.SERVICE_VERSION"));
        assertEquals(1, mService.mActiveGatewaySessions.size());
    }

    @Test
    @SuppressLint("GuardedBy") // only accessing for assertion
    public void testGatewaySessionClose_closesSessionAndCleansUp() throws Exception {
        IBinder mockClientBinder = mock(IBinder.class);
        IGatewaySessionCallback mockCallback = mock(IGatewaySessionCallback.class);
        when(mockCallback.asBinder()).thenReturn(mockClientBinder);

        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        mService.mCachedAvailableBackends = Collections.singletonList(TEST_COMPONENT_NAME);

        clearInvocations(mMockContext);
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback);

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

        serviceConnectionCaptor.getValue()
                .onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);

        waitForServiceThread();

        ArgumentCaptor<IGatewaySession> sessionCaptor =
                ArgumentCaptor.forClass(IGatewaySession.class);
        verify(mockCallback).onSessionConnected(sessionCaptor.capture(), eq(mockOemBinder), any());

        IGatewaySession sessionToken = sessionCaptor.getValue();
        assertNotNull(sessionToken);
        assertEquals(1, mService.mActiveGatewaySessions.size());

        sessionToken.close();

        waitForServiceThread();

        assertTrue(mService.mActiveGatewaySessions.isEmpty());
        assertTrue(mService.mGatewayPriorityManagers.isEmpty());
    }

    @Test
    @SuppressLint("GuardedBy")
    public void testGatewaySessions_sharePriorityManager_andCleanupOnClose() throws Exception {
        IBinder mockClientBinder1 = mock(IBinder.class);
        IGatewaySessionCallback mockCallback1 = mock(IGatewaySessionCallback.class);
        when(mockCallback1.asBinder()).thenReturn(mockClientBinder1);

        IBinder mockClientBinder2 = mock(IBinder.class);
        IGatewaySessionCallback mockCallback2 = mock(IGatewaySessionCallback.class);
        when(mockCallback2.asBinder()).thenReturn(mockClientBinder2);

        ArgumentCaptor<ServiceConnection> serviceConnectionCaptor =
                ArgumentCaptor.forClass(ServiceConnection.class);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        mService.mCachedAvailableBackends = Collections.singletonList(TEST_COMPONENT_NAME);

        clearInvocations(mMockContext);

        // Create session 1
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback1);
        waitForServiceThread();

        assertEquals(1, mService.mGatewayPriorityManagers.size());
        PriorityBindingManager<RemoteGatewayBackend> manager =
                mService.mGatewayPriorityManagers.get(TEST_COMPONENT_NAME);
        assertNotNull(manager);

        // Create session 2 for same backend -> should share same manager
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback2);
        waitForServiceThread();

        assertEquals(1, mService.mGatewayPriorityManagers.size());
        assertSame(manager, mService.mGatewayPriorityManagers.get(TEST_COMPONENT_NAME));

        verify(mMockContext, times(2))
                .bindService(any(Intent.class), anyInt(), any(), serviceConnectionCaptor.capture());
        List<ServiceConnection> connections = serviceConnectionCaptor.getAllValues();
        assertEquals(2, connections.size());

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

        connections.get(0).onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);
        connections.get(1).onServiceConnected(TEST_COMPONENT_NAME, mockGatewayBinder);
        waitForServiceThread();

        ArgumentCaptor<IGatewaySession> sessionCaptor1 =
                ArgumentCaptor.forClass(IGatewaySession.class);
        verify(mockCallback1)
                .onSessionConnected(sessionCaptor1.capture(), eq(mockOemBinder), any());
        ArgumentCaptor<IGatewaySession> sessionCaptor2 =
                ArgumentCaptor.forClass(IGatewaySession.class);
        verify(mockCallback2)
                .onSessionConnected(sessionCaptor2.capture(), eq(mockOemBinder), any());

        assertEquals(2, mService.mActiveGatewaySessions.size());

        // Close session 1 -> session 2 is still active, manager should remain
        sessionCaptor1.getValue().close();
        waitForServiceThread();

        assertEquals(1, mService.mActiveGatewaySessions.size());
        assertEquals(1, mService.mGatewayPriorityManagers.size());
        assertSame(manager, mService.mGatewayPriorityManagers.get(TEST_COMPONENT_NAME));

        // Close session 2 -> all sessions closed, manager should be removed and shutdown
        sessionCaptor2.getValue().close();
        waitForServiceThread();

        assertTrue(mService.mActiveGatewaySessions.isEmpty());
        assertTrue(mService.mGatewayPriorityManagers.isEmpty());
    }

    @Test
    @SuppressLint("GuardedBy") // only accessing for assertion
    public void testCreateSession_packageNotAvailable_failsCallback() throws Exception {
        clearInvocations(mMockContext);
        IGatewaySessionCallback mockCallback = mock(IGatewaySessionCallback.class);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        mService.mCachedAvailableBackends = Collections.emptyList();

        service.createGatewaySession(
                new ComponentName("com.invalid.package", "InvalidService"), mockCallback);

        verify(mockCallback)
                .onSessionError(
                        eq(GatewaySessionCallback.SESSION_ERROR_NOT_AVAILABLE), anyString());
        assertTrue(mService.mActiveGatewaySessions.isEmpty());
        assertTrue(mService.mGatewayPriorityManagers.isEmpty());
    }

    @Test
    @SuppressLint("GuardedBy")
    public void testCreateSession_connectionFails_cleansUpPriorityManager() throws Exception {
        IBinder mockClientBinder = mock(IBinder.class);
        IGatewaySessionCallback mockCallback = mock(IGatewaySessionCallback.class);
        when(mockCallback.asBinder()).thenReturn(mockClientBinder);

        CountDownLatch latch = new CountDownLatch(1);
        doAnswer(
                        invocation -> {
                            latch.countDown();
                            return null;
                        })
                .when(mockCallback)
                .onSessionError(anyInt(), anyString());

        when(mMockContext.bindService(any(Intent.class), anyInt(), any(), any())).thenReturn(false);

        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());
        service.createGatewaySession(TEST_COMPONENT_NAME, mockCallback);

        assertTrue(
                "Callback onSessionError was not invoked in time",
                latch.await(5, TimeUnit.SECONDS));
        waitForServiceThread();

        verify(mockCallback)
                .onSessionError(
                        eq(GatewaySessionCallback.SESSION_ERROR_NOT_AVAILABLE), anyString());

        assertTrue(mService.mActiveGatewaySessions.isEmpty());
        assertTrue(mService.mGatewayPriorityManagers.isEmpty());
    }

    @Test
    public void testPackageMonitor_packageAdded_updatesCachedBackends() throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;
        String testBackendPackage = "com.test.backend.added";

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = testBackendPackage;
        resolveInfo.serviceInfo.name = "SomeService";

        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));
        when(mMockPackageManager.checkPermission(
                        Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE, testBackendPackage))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        packageMonitor.onPackageAdded(testBackendPackage, 0);

        verify(mMockPackageManager, times(2)).queryIntentServices(any(Intent.class), eq(0));
        assertTrue(
                mService.mCachedAvailableBackends.contains(
                        new ComponentName(testBackendPackage, "SomeService")));
    }

    @Test
    public void testPackageMonitor_packageRemoved_updatesCachedBackends() throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;
        String testBackendPackage = "com.test.backend.removed";

        mService.mCachedAvailableBackends =
                Collections.singletonList(new ComponentName(testBackendPackage, "SomeService"));

        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.emptyList());

        packageMonitor.onPackageRemoved(testBackendPackage, 0);

        verify(mMockPackageManager, times(1)).queryIntentServices(any(Intent.class), eq(0));
        assertTrue(mService.mCachedAvailableBackends.isEmpty());
    }

    @Test
    public void testPackageMonitor_packageUpdateFinished_updatesCachedBackends() throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;
        String testBackendPackage = "com.test.backend.updated";

        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = testBackendPackage;
        resolveInfo.serviceInfo.name = "SomeService";

        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));
        when(mMockPackageManager.checkPermission(
                        Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE, testBackendPackage))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        packageMonitor.onPackageUpdateFinished(testBackendPackage, 0);

        verify(mMockPackageManager, times(2)).queryIntentServices(any(Intent.class), eq(0));
        assertTrue(
                mService.mCachedAvailableBackends.contains(
                        new ComponentName(testBackendPackage, "SomeService")));
    }

    @Test
    public void testOnBootPhase_queriesIntentServices() throws Exception {
        String testBackendPackage = "com.test.backend.boot";
        ResolveInfo resolveInfo = new ResolveInfo();
        resolveInfo.serviceInfo = new ServiceInfo();
        resolveInfo.serviceInfo.packageName = testBackendPackage;
        resolveInfo.serviceInfo.name = "BootService";

        when(mMockPackageManager.queryIntentServices(any(Intent.class), eq(0)))
                .thenReturn(Collections.singletonList(resolveInfo));
        when(mMockPackageManager.checkPermission(
                        Manifest.permission.PROVIDE_ON_DEVICE_INTELLIGENCE, testBackendPackage))
                .thenReturn(PackageManager.PERMISSION_GRANTED);

        mService.mPackageMonitor.unregister();
        mService.onUserUnlocked(mock(TargetUser.class));

        verify(mMockPackageManager).queryIntentServices(any(Intent.class), eq(0));
        assertTrue(
                mService.mCachedAvailableBackends.contains(
                        new ComponentName(testBackendPackage, "BootService")));
    }

    @Test
    public void testEnsureRemoteInferenceService_usesIsolatedComponent() throws Exception {
        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn("");

        OnDeviceIntelligenceManagerService service =
                new OnDeviceIntelligenceManagerService(mMockContext);
        service.mIsServiceEnabled = true;

        clearInvocations(mMockContext);

        assertTrue(service.ensureRemoteInferenceServiceInitialized(true));

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        // DEFAULT_BIND_TIMEOUT_MS is used because ServiceConnector posts binding to a handler
        // thread
        verify(mMockContext, org.mockito.Mockito.timeout(DEFAULT_BIND_TIMEOUT_MS))
                .bindService(
                        intentCaptor.capture(),
                        anyInt(),
                        any(Executor.class),
                        any(ServiceConnection.class));

        Intent intent = intentCaptor.getValue();
        assertEquals(TEST_COMPONENT_NAME, intent.getComponent());
    }

    @Test
    public void testEnsureRemoteInferenceService_usesGatewayComponent() throws Exception {
        String testService2 = "com.test.package/.TestService2";
        ComponentName testComponent2 = ComponentName.unflattenFromString(testService2);

        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(testService2);

        ServiceInfo gatewayServiceInfo = createGatewayServiceInfo(true);

        // Return a valid ServiceInfo to indicate the gateway service is present and enabled
        when(mMockPackageManager.getServiceInfo(eq(testComponent2), anyInt()))
                .thenReturn(gatewayServiceInfo);

        OnDeviceIntelligenceManagerService service = createTestManagerService();

        clearInvocations(mMockContext);

        assertTrue(service.ensureRemoteInferenceServiceInitialized(true));

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        // DEFAULT_BIND_TIMEOUT_MS is used because ServiceConnector posts binding to a handler
        // thread
        verify(mMockContext, org.mockito.Mockito.timeout(DEFAULT_BIND_TIMEOUT_MS))
                .bindService(
                        intentCaptor.capture(),
                        anyInt(),
                        any(Executor.class),
                        any(ServiceConnection.class));

        Intent intent = intentCaptor.getValue();
        assertEquals(testComponent2, intent.getComponent());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testPackageMonitor_gatewayPackageUpdated_recomputesIsolatedProcess()
            throws Exception {
        PackageMonitor packageMonitor = mService.mPackageMonitor;

        String gatewayPackage = TEST_COMPONENT_NAME.getPackageName();

        // Initially compute it once to set it
        mService.computeShouldUseIsolatedProcessLocked();

        clearInvocations(mMockPackageManager);

        packageMonitor.onPackageModified(gatewayPackage);

        // After gateway package is modified, recomputeShouldUseIsolatedProcess is called
        // which calls computeShouldUseIsolatedProcessLocked, invoking getServiceInfo.
        verify(mMockPackageManager, atLeastOnce())
                .getServiceInfo(any(ComponentName.class), anyInt());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testComputeShouldUseIsolatedProcess_servicePresent_returnsFalse() throws Exception {
        // service present
        when(mMockPackageManager.getServiceInfo(
                        any(ComponentName.class), anyInt()))
                .thenReturn(createGatewayServiceInfo(true));

        // Reset mShouldUseIsolatedProcess to null directly
        mService.mShouldUseIsolatedProcess = null;

        boolean result = mService.computeShouldUseIsolatedProcessLocked();

        assertEquals(false, result);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testComputeShouldUseIsolatedProcess_serviceNotPresent_returnsTrue()
            throws Exception {
        // service not present
        when(mMockPackageManager.getServiceInfo(
                        any(ComponentName.class), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());

        // Reset mShouldUseIsolatedProcess to null directly
        mService.mShouldUseIsolatedProcess = null;

        boolean result = mService.computeShouldUseIsolatedProcessLocked();

        assertEquals(true, result);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testComputeShouldUseIsolatedProcess_systemServicesNotReady_returnsTrue()
            throws Exception {
        OnDeviceIntelligenceManagerService localService =
                new OnDeviceIntelligenceManagerService(mMockContext);
        assertTrue(localService.computeShouldUseIsolatedProcessLocked());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testComputeShouldUseIsolatedProcess_defaultGatewayNull_returnsTrue()
            throws Exception {
        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(null);
        OnDeviceIntelligenceManagerService localService =
                new OnDeviceIntelligenceManagerService(mMockContext);
        assertTrue(localService.computeShouldUseIsolatedProcessLocked());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testComputeShouldUseIsolatedProcess_securityException_returnsTrue()
            throws Exception {
        when(mMockPackageManager.getServiceInfo(any(), anyInt()))
                .thenThrow(new SecurityException());
        OnDeviceIntelligenceManagerService localService =
                new OnDeviceIntelligenceManagerService(mMockContext);
        assertTrue(localService.computeShouldUseIsolatedProcessLocked());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRegisterDeviceConfigChangeListener_nonIsolatedService_removesListener()
            throws Exception {
        DeviceConfig.OnPropertiesChangedListener mockListener =
                mock(DeviceConfig.OnPropertiesChangedListener.class);
        mService.mOnPropertiesChangedListener = mockListener;
        mService.mShouldUseIsolatedProcess = false;

        mService.registerDeviceConfigChangeListener();

        assertNull(mService.mOnPropertiesChangedListener);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRegisterDeviceConfigChangeListener_isolatedService_registersListener()
            throws Exception {
        mService.mOnPropertiesChangedListener = null;
        mService.mShouldUseIsolatedProcess = true;

        try {
            mService.registerDeviceConfigChangeListener();

            assertNotNull(mService.mOnPropertiesChangedListener);
        } finally {
            if (mService.mOnPropertiesChangedListener != null) {
                DeviceConfig.removeOnPropertiesChangedListener(
                        mService.mOnPropertiesChangedListener);
                mService.mOnPropertiesChangedListener = null;
            }
        }
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testSendUpdatedConfig_nonIsolatedService_skipsUpdate() throws Exception {
        RemoteOnDeviceSandboxedInferenceService mockRemoteService =
                mock(RemoteOnDeviceSandboxedInferenceService.class);
        mService.mRemoteInferenceService = mockRemoteService;
        mService.mShouldUseIsolatedProcess = false;

        mService.sendUpdatedConfig(mock(DeviceConfig.Properties.class));

        verify(mockRemoteService, never()).run(any());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testSendUpdatedConfig_isolatedService_sendsUpdate() throws Exception {
        RemoteOnDeviceSandboxedInferenceService mockRemoteService =
                mock(RemoteOnDeviceSandboxedInferenceService.class);
        when(mockRemoteService.getComponentName()).thenReturn(TEST_COMPONENT_NAME);
        mService.mRemoteInferenceService = mockRemoteService;
        mService.mShouldUseIsolatedProcess = true;

        DeviceConfig.Properties mockProps = mock(DeviceConfig.Properties.class);
        when(mockProps.getKeyset()).thenReturn(Collections.emptySet());

        mService.sendUpdatedConfig(mockProps);

        verify(mockRemoteService).run(any());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRecomputeShouldUseIsolatedProcess_notIsolated_removesListener()
            throws Exception {
        when(mMockPackageManager.getServiceInfo(any(ComponentName.class), eq(0)))
                .thenReturn(createGatewayServiceInfo(true));

        DeviceConfig.OnPropertiesChangedListener mockListener =
                mock(DeviceConfig.OnPropertiesChangedListener.class);
        mService.mOnPropertiesChangedListener = mockListener;

        mService.recomputeShouldUseIsolatedProcess();

        assertNull(mService.mOnPropertiesChangedListener);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testRecomputeShouldUseIsolatedProcess_isolated_keepsListener() throws Exception {
        when(mMockPackageManager.getServiceInfo(any(ComponentName.class), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());

        DeviceConfig.OnPropertiesChangedListener mockListener =
                mock(DeviceConfig.OnPropertiesChangedListener.class);
        mService.mOnPropertiesChangedListener = mockListener;

        mService.recomputeShouldUseIsolatedProcess();

        assertEquals(mockListener, mService.mOnPropertiesChangedListener);
    }

    @Test
    public void testScanContent_trackJobs() throws Exception {
        android.os.IBinder binder = mService.getOnDeviceIntelligenceManagerService();
        IOnDeviceIntelligenceManager service =
                IOnDeviceIntelligenceManager.Stub.asInterface(binder);

        int callingUid = android.os.Binder.getCallingUid();
        Feature feature = new Feature.Builder(1).build();
        android.app.ondeviceintelligence.Content content =
                new android.app.ondeviceintelligence.Content(java.util.List.of());
        ContentProtectionRequest request = new ContentProtectionRequest(content);
        AndroidFuture<Void> cancellationSignalFuture = new AndroidFuture<>();

        service.scanContent(
                feature, request, cancellationSignalFuture, mock(IContentProtectionCallback.class));

        assertEquals(
                "Jobs map: "
                        + mService.mInferencePriorityBindingManager.getJobCountsByUid()
                        + ", callingUid: "
                        + callingUid,
                1,
                mService
                        .mInferencePriorityBindingManager
                        .getJobCountsByUid()
                        .get(callingUid, 0));
        mService.mInferencePriorityBindingManager.resetForTesting();
    }

    @Test
    public void testGetLatestInferenceInfoAsync_q4FlagDisabled_returnsCachedData()
            throws Exception {
        mSetFlagsRule.disableFlags(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4);
        long testStartTime = System.currentTimeMillis();

        InferenceInfo info1 =
                new InferenceInfo.Builder(1)
                        .setStartTimeMillis(testStartTime)
                        .setEndTimeMillis(testStartTime + 500)
                        .build();
        InferenceInfo info2 =
                new InferenceInfo.Builder(2)
                        .setStartTimeMillis(testStartTime + 1000)
                        .setEndTimeMillis(testStartTime + 1500)
                        .build();
        mService.mInferenceInfoStore.add(info1);
        mService.mInferenceInfoStore.add(info2);

        IOnDeviceIntelligenceManager manager =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        CountDownLatch latch = new CountDownLatch(1);
        List<InferenceInfo> receivedInfos = new ArrayList<>();
        manager.getLatestInferenceInfoAsync(
                testStartTime - 500,
                new IInferenceInfoListCallback.Stub() {
                    @Override
                    public void onSuccess(InferenceInfoList result) {
                        receivedInfos.addAll(result.getInferenceInfos());
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(
                            int errorCode, String errorMessage, PersistableBundle errorParams) {
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertEquals(2, receivedInfos.size());
        assertEquals(testStartTime, receivedInfos.get(0).getStartTimeMillis());
        assertEquals(testStartTime + 1000, receivedInfos.get(1).getStartTimeMillis());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testGetLatestInferenceInfoAsync_q4FlagEnabled_routesToRemoteService()
            throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4);
            mService.mShouldUseIsolatedProcess = false;

        RemoteOnDeviceSandboxedInferenceService mockRemoteService =
                mock(RemoteOnDeviceSandboxedInferenceService.class);
        when(mockRemoteService.getComponentName()).thenReturn(TEST_COMPONENT_NAME);
            mService.mRemoteInferenceService = mockRemoteService;

        IOnDeviceSandboxedInferenceService mockInferenceService =
                mock(IOnDeviceSandboxedInferenceService.class);

        // Mock postAsync to run the job immediately
        doAnswer(
                        invocation -> {
                            ServiceConnector.Job<
                                            IOnDeviceSandboxedInferenceService,
                                            CompletableFuture<Object>>
                                    job = invocation.getArgument(0);
                            CompletableFuture<Object> result = job.run(mockInferenceService);
                            AndroidFuture<Object> future = new AndroidFuture<>();
                            result.whenComplete(
                                    (res, ex) -> {
                                        if (ex != null) {
                                            future.completeExceptionally(ex);
                                        } else {
                                            future.complete(res);
                                        }
                                    });
                            return future;
                        })
                .when(mockRemoteService)
                .postAsync(any());

        IOnDeviceIntelligenceManager manager =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        InferenceInfo info1 = new InferenceInfo.Builder(1).setStartTimeMillis(3000).build();
        InferenceInfoList resultList = new InferenceInfoList(List.of(info1));

        // Mock remote service call to return onSuccess
        doAnswer(
                        invocation -> {
                            int callerUid = invocation.getArgument(0);
                            long timeout = invocation.getArgument(1);
                            IInferenceInfoListCallback cb = invocation.getArgument(2);
                            cb.onSuccess(resultList);
                            return null;
                        })
                .when(mockInferenceService)
                .onGetLatestInferenceInfo(anyInt(), anyLong(), any());

        CountDownLatch latch = new CountDownLatch(1);
        List<InferenceInfo> receivedInfos = new ArrayList<>();
        manager.getLatestInferenceInfoAsync(
                500,
                new IInferenceInfoListCallback.Stub() {
                    @Override
                    public void onSuccess(InferenceInfoList result) {
                        receivedInfos.addAll(result.getInferenceInfos());
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(
                            int errorCode, String errorMessage, PersistableBundle errorParams) {
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        verify(mockInferenceService, times(1)).onGetLatestInferenceInfo(anyInt(), eq(500L), any());
        assertEquals(1, receivedInfos.size());
        assertEquals(3000, receivedInfos.get(0).getStartTimeMillis());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testGetLatestInferenceInfoAsync_q4FlagEnabled_isolated_returnsCachedData()
            throws Exception {
        mSetFlagsRule.enableFlags(Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4);
        mService.mShouldUseIsolatedProcess = true;
        long testStartTime = System.currentTimeMillis();

        InferenceInfo info1 =
                new InferenceInfo.Builder(1)
                        .setStartTimeMillis(testStartTime)
                        .setEndTimeMillis(testStartTime + 500)
                        .build();
        InferenceInfo info2 =
                new InferenceInfo.Builder(2)
                        .setStartTimeMillis(testStartTime + 1000)
                        .setEndTimeMillis(testStartTime + 1500)
                        .build();
        mService.mInferenceInfoStore.add(info1);
        mService.mInferenceInfoStore.add(info2);

        IOnDeviceIntelligenceManager manager =
                IOnDeviceIntelligenceManager.Stub.asInterface(
                        mService.getOnDeviceIntelligenceManagerService());

        CountDownLatch latch = new CountDownLatch(1);
        List<InferenceInfo> receivedInfos = new ArrayList<>();
        manager.getLatestInferenceInfoAsync(
                testStartTime - 500,
                new IInferenceInfoListCallback.Stub() {
                    @Override
                    public void onSuccess(InferenceInfoList result) {
                        receivedInfos.addAll(result.getInferenceInfos());
                        latch.countDown();
                    }

                    @Override
                    public void onFailure(
                            int errorCode, String errorMessage, PersistableBundle errorParams) {
                        latch.countDown();
                    }
                });

        assertTrue(latch.await(5, TimeUnit.SECONDS));
        assertEquals(2, receivedInfos.size());
        assertEquals(testStartTime, receivedInfos.get(0).getStartTimeMillis());
        assertEquals(testStartTime + 1000, receivedInfos.get(1).getStartTimeMillis());
    }

    @Test
    public void testInferenceInfoList_smallPayload_parcelsDirectly() {
        List<InferenceInfo> list = new ArrayList<>();
        list.add(new InferenceInfo.Builder(1).setStartTimeMillis(100).build());
        InferenceInfoList infoList = new InferenceInfoList(list);

        Parcel parcel = Parcel.obtain();
        infoList.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        InferenceInfoList result = InferenceInfoList.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertNotNull(result);
        assertEquals(1, result.getInferenceInfos().size());
        assertEquals(100, result.getInferenceInfos().get(0).getStartTimeMillis());
    }

    @Test
    public void testInferenceInfoList_largePayload_parcelsViaSharedMemory() {
        List<InferenceInfo> list = new ArrayList<>();
        for (int i = 0; i < 2000; i++) {
            list.add(
                    new InferenceInfo.Builder(i)
                            .setStartTimeMillis(i * 10)
                            .setEndTimeMillis(i * 10 + 5)
                            .build());
        }
        InferenceInfoList infoList = new InferenceInfoList(list);

        Parcel parcel = Parcel.obtain();
        infoList.writeToParcel(parcel, 0);
        parcel.setDataPosition(0);

        InferenceInfoList result = InferenceInfoList.CREATOR.createFromParcel(parcel);
        parcel.recycle();

        assertNotNull(result);
        assertEquals(2000, result.getInferenceInfos().size());
        assertEquals(1990, result.getInferenceInfos().get(199).getStartTimeMillis());
    }

    @Test
    public void testEnsureRemoteInferenceServiceInitialized_sameComponent_reusesService() {
        RemoteOnDeviceSandboxedInferenceService initialService =
                mService.getRemoteInferenceService();
        assertNotNull(initialService);

        boolean result = mService.ensureRemoteInferenceServiceInitialized(true);

        assertTrue(result);
        assertEquals(initialService, mService.getRemoteInferenceService());
    }

    @Test
    public void
            testEnsureRemoteInferenceServiceInitialized_serviceDisableStateChange_rebindsService()
                    throws Exception {
        // Setup different component names for gateway and sandbox
        String gatewayServiceName = "com.test.package/.GatewayService";
        ComponentName gatewayComponent = ComponentName.unflattenFromString(gatewayServiceName);
        String sandboxServiceName = "com.test.package/.SandboxService";
        ComponentName sandboxComponent = ComponentName.unflattenFromString(sandboxServiceName);

        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(gatewayServiceName);
        when(mMockResources.getString(
                        com.android.internal.R.string
                                .config_defaultOnDeviceSandboxedInferenceService))
                .thenReturn(sandboxServiceName);

        ServiceInfo sandboxServiceInfo = createSandboxServiceInfo(true);

        when(mMockPackageManager.getServiceInfo(eq(gatewayComponent), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());
        when(mMockPackageManager.getServiceInfo(eq(sandboxComponent), anyInt()))
                .thenReturn(sandboxServiceInfo);

        OnDeviceIntelligenceManagerService testService = createTestManagerService();

        // 1. Initial State: Gateway disabled -> Should use Sandbox
        boolean result = testService.ensureRemoteInferenceServiceInitialized(true);
        assertTrue(result);
        RemoteOnDeviceSandboxedInferenceService initialService =
                testService.getRemoteInferenceService();
        assertNotNull(initialService);
        assertEquals(sandboxComponent, initialService.getComponentName());

        // 2. Gateway becomes enabled
        when(mMockPackageManager.getServiceInfo(eq(gatewayComponent), anyInt()))
                .thenReturn(createGatewayServiceInfo(true));

        // Notify package monitor of the change
        testService.mPackageMonitor.onPackageChanged(
                gatewayComponent.getPackageName(),
                0,
                new String[] {gatewayComponent.getClassName()});

        // 3. Ensure again -> Should rebind to Gateway
        result = testService.ensureRemoteInferenceServiceInitialized(true);
        assertTrue(result);
        RemoteOnDeviceSandboxedInferenceService rebindService =
                testService.getRemoteInferenceService();
        assertNotNull(rebindService);
        assertEquals(gatewayComponent, rebindService.getComponentName());
        assertNotEquals(initialService, rebindService);
    }

    @Test
    public void testEnsureRemoteInferenceServiceInitialized_nullComponent_returnsFalse()
            throws Exception {
        when(mMockResources.getString(
                        com.android.internal.R.string
                                .config_defaultOnDeviceSandboxedInferenceService))
                .thenReturn(null);
        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(null);
        OnDeviceIntelligenceManagerService testService = createTestManagerService();

        boolean result = testService.ensureRemoteInferenceServiceInitialized(false);

        assertFalse(result);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testEnsureHighPriorityBinding_sameComponent_reusesBinding() throws Exception {
        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);
        mService.trackJobElevated(TEST_UID_1);

        RemoteOnDeviceSandboxedInferenceService initialConn =
                mService.mInferencePriorityBindingManager.getTopAppConnection();
        assertNotNull(initialConn);

        mService.trackJobElevated(TEST_UID_1);

        RemoteOnDeviceSandboxedInferenceService secondConn =
                mService.mInferencePriorityBindingManager.getTopAppConnection();
        assertEquals(initialConn, secondConn);
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testEnsureHighPriorityBinding_serviceDisableStateChange_rebinds() throws Exception {
        // Setup different component names for gateway and sandbox
        String gatewayServiceName = "com.test.package/.GatewayService";
        ComponentName gatewayComponent = ComponentName.unflattenFromString(gatewayServiceName);
        String sandboxServiceName = "com.test.package/.SandboxService";
        ComponentName sandboxComponent = ComponentName.unflattenFromString(sandboxServiceName);

        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(gatewayServiceName);
        when(mMockResources.getString(
                        com.android.internal.R.string
                                .config_defaultOnDeviceSandboxedInferenceService))
                .thenReturn(sandboxServiceName);

        ServiceInfo sandboxServiceInfo = createSandboxServiceInfo(true);

        when(mMockPackageManager.getServiceInfo(eq(gatewayComponent), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());
        when(mMockPackageManager.getServiceInfo(eq(sandboxComponent), anyInt()))
                .thenReturn(sandboxServiceInfo);

        OnDeviceIntelligenceManagerService testService = createTestManagerService();

        assertTrue(testService.ensureRemoteInferenceServiceInitialized(true));

        when(mMockActivityManager.getUidImportance(TEST_UID_1))
                .thenReturn(ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND);

        // 1. Trigger high priority binding -> should use Sandbox
        testService.trackJobElevated(TEST_UID_1);
        RemoteOnDeviceSandboxedInferenceService initialConn =
                testService.mInferencePriorityBindingManager.getTopAppConnection();
        assertNotNull(initialConn);
        assertEquals(sandboxComponent, initialConn.getComponentName());

        // 2. Gateway becomes enabled
        when(mMockPackageManager.getServiceInfo(eq(gatewayComponent), anyInt()))
                .thenReturn(createGatewayServiceInfo(true));

        // Notify package monitor of the change
        testService.mPackageMonitor.onPackageChanged(
                gatewayComponent.getPackageName(),
                0,
                new String[] {gatewayComponent.getClassName()});

        // 3. Trigger tracking again -> should rebind to Gateway
        testService.trackJobElevated(TEST_UID_1);

        RemoteOnDeviceSandboxedInferenceService newConn =
                testService.mInferencePriorityBindingManager.getTopAppConnection();
        assertNotNull(newConn);
        assertNotEquals(initialConn, newConn);
        assertEquals(gatewayComponent, newConn.getComponentName());
    }

    @Test
    @SuppressWarnings("GuardedBy")
    public void testOnUserUnlocked_recomputesShouldUseIsolatedProcess() throws Exception {
        String gatewayServiceName = "com.test.package/.GatewayService";
        ComponentName gatewayComponent = ComponentName.unflattenFromString(gatewayServiceName);
        String sandboxServiceName = "com.test.package/.SandboxService";
        ComponentName sandboxComponent = ComponentName.unflattenFromString(sandboxServiceName);

        when(mMockResources.getString(
                        com.android.internal.R.string.config_defaultGatewayInferenceService))
                .thenReturn(gatewayServiceName);
        when(mMockResources.getString(
                        com.android.internal.R.string
                                .config_defaultOnDeviceSandboxedInferenceService))
                .thenReturn(sandboxServiceName);

        // Before unlock: gateway service is not found (simulating locked credential storage)
        when(mMockPackageManager.getServiceInfo(eq(gatewayComponent), anyInt()))
                .thenThrow(new PackageManager.NameNotFoundException());
        when(mMockPackageManager.getServiceInfo(eq(sandboxComponent), anyInt()))
                .thenReturn(createSandboxServiceInfo(true));

        OnDeviceIntelligenceManagerService testService =
                new OnDeviceIntelligenceManagerService(mMockContext);
        testService.mIsServiceEnabled = true;
        testService.mActivityManager = mMockActivityManager;
        testService.onBootPhase(OnDeviceIntelligenceManagerService.PHASE_SYSTEM_SERVICES_READY);
        testService.onBootPhase(OnDeviceIntelligenceManagerService.PHASE_BOOT_COMPLETED);

        // After user unlock: gateway service becomes available
        when(mMockPackageManager.getServiceInfo(eq(gatewayComponent), anyInt()))
                .thenReturn(createGatewayServiceInfo(true));

        testService.onUserUnlocked(mock(TargetUser.class));

        // shouldUseIsolatedProcess should recompute to false
        assertFalse(testService.shouldUseIsolatedProcess());
    }

    @Test
    public void testScheduleNotifyInferenceServiceDisconnected_permanentlyBound_postsDelayedCallback() {
        long originalTimeout = Settings.Secure.getLongForUser(
                mMockContext.getContentResolver(),
                Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(30),
                0);
        UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_SECURE_SETTINGS);
        try {
            Settings.Secure.putLongForUser(
                    mMockContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                    -1L,
                    0);
            Handler serviceHandler = mService.mServiceThread.getThreadHandler();
            assertFalse(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));

            mService.scheduleNotifyInferenceServiceDisconnected();

            assertTrue(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));
        } finally {
            Settings.Secure.putLongForUser(
                    mMockContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                    originalTimeout,
                    0);
            uiAutomation.dropShellPermissionIdentity();
        }
    }

    @Test
    public void testScheduleNotifyInferenceServiceDisconnected_ephemeral_skipsDelayedCallback() {
        long originalTimeout = Settings.Secure.getLongForUser(
                mMockContext.getContentResolver(),
                Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(30),
                0);
        UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_SECURE_SETTINGS);
        try {
            Settings.Secure.putLongForUser(
                    mMockContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                    30000L,
                    0);
            Handler serviceHandler = mService.mServiceThread.getThreadHandler();
            assertFalse(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));

            mService.scheduleNotifyInferenceServiceDisconnected();

            assertFalse(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));
        } finally {
            Settings.Secure.putLongForUser(
                    mMockContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                    originalTimeout,
                    0);
            uiAutomation.dropShellPermissionIdentity();
        }
    }

    @Test
    public void testScheduleNotifyInferenceServiceDisconnected_debouncesConsecutiveCalls() {
        long originalTimeout = Settings.Secure.getLongForUser(
                mMockContext.getContentResolver(),
                Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                TimeUnit.SECONDS.toMillis(30),
                0);
        UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        uiAutomation.adoptShellPermissionIdentity(Manifest.permission.WRITE_SECURE_SETTINGS);
        try {
            Settings.Secure.putLongForUser(
                    mMockContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                    -1L,
                    0);
            Handler serviceHandler = mService.mServiceThread.getThreadHandler();

            mService.scheduleNotifyInferenceServiceDisconnected();
            assertTrue(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));

            // Schedule again immediately (simulating rapid onDisconnected and onBinderDied callbacks)
            mService.scheduleNotifyInferenceServiceDisconnected();

            assertTrue(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));
        } finally {
            Settings.Secure.putLongForUser(
                    mMockContext.getContentResolver(),
                    Settings.Secure.ON_DEVICE_INFERENCE_UNBIND_TIMEOUT_MS,
                    originalTimeout,
                    0);
            uiAutomation.dropShellPermissionIdentity();
        }
    }

    @Test
    public void testScheduleNotifyInferenceServiceDisconnected_nullService_skipsDelayedCallback() {
        mService.resetTemporaryServices();
        Handler serviceHandler = mService.mServiceThread.getThreadHandler();
        assertFalse(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));

        mService.scheduleNotifyInferenceServiceDisconnected();

        assertFalse(serviceHandler.hasCallbacks(mService.mNotifyInferenceDisconnectRunnable));
    }

    private OnDeviceIntelligenceManagerService createTestManagerService() {
        OnDeviceIntelligenceManagerService testService =
                new OnDeviceIntelligenceManagerService(mMockContext);
        testService.mIsServiceEnabled = true;
        testService.mActivityManager = mMockActivityManager;
        testService.onBootPhase(OnDeviceIntelligenceManagerService.PHASE_SYSTEM_SERVICES_READY);
        testService.onBootPhase(OnDeviceIntelligenceManagerService.PHASE_BOOT_COMPLETED);
        testService.onUserUnlocked(mock(TargetUser.class));
        return testService;
    }

    private ServiceInfo createGatewayServiceInfo(boolean enabled) {
        ServiceInfo info = new ServiceInfo();
        info.permission = Manifest.permission.BIND_ON_DEVICE_SANDBOXED_INFERENCE_SERVICE;
        info.flags = 0;
        info.enabled = enabled;
        info.applicationInfo = new android.content.pm.ApplicationInfo();
        info.applicationInfo.enabled = true;
        return info;
    }

    private ServiceInfo createSandboxServiceInfo(boolean enabled) {
        ServiceInfo info = new ServiceInfo();
        info.permission = Manifest.permission.BIND_ON_DEVICE_SANDBOXED_INFERENCE_SERVICE;
        info.flags = ServiceInfo.FLAG_ISOLATED_PROCESS;
        info.enabled = enabled;
        info.applicationInfo = new android.content.pm.ApplicationInfo();
        info.applicationInfo.enabled = true;
        return info;
    }
}
