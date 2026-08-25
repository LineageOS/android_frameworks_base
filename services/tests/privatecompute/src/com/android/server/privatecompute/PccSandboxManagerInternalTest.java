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

package com.android.server.privatecompute;

import static android.app.ondeviceintelligence.flags.Flags.FLAG_ON_DEVICE_INTELLIGENCE_26Q4;

import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__INTRA_SANDBOX;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAME_UID;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TRUSTED_PROVIDER;
import static com.android.os.privatecompute.PrivateComputeAtomsLog.PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.privatecompute.IPccService;
import android.app.privatecompute.IResultCallback;
import android.app.privatecompute.flags.Flags;
import android.app.role.RoleManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.ParcelableException;
import android.os.PersistableBundle;
import android.os.Process;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.ShellCallback;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.am.ActivityManagerService;
import com.android.server.pm.pkg.AndroidPackage;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.FileDescriptor;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/**
 * Tests for {@link PccSandboxManagerServiceInternal}.
 */
@RunWith(AndroidJUnit4.class)
@SuppressWarnings("GuardedBy")
public class PccSandboxManagerInternalTest {

    private static final int USER_ID_1 = 1;
    private static final int USER_ID_2 = 2;
    private static final int NON_PCC_CLIENT_UID = 10001;
    private static final int PCC_CLIENT_UID = 30001;
    private static final int TRUSTED_PACKAGE_UID = 10002;
    private static final String TRUSTED_PACKAGE = "com.trusted.package";
    private static final String CORRECT_CALLING_PACKAGE = "com.example.client";
    private static final String WRONG_CALLING_PACKAGE = "com.wrong.package";
    // Example UIDs for different process types
    private static final int PCC_UID_1 = Process.FIRST_PCC_UID;
    private static final int PCC_UID_2 = Process.LAST_PCC_UID;
    private static final int PCS_UID = 10199;
    private static final int PCS_UID_2 = 10201;
    private static final int REGULAR_UID = 10200;
    private static final String PCC_PACKAGE_1 = "com.pcc.package1";
    private static final String PCC_PACKAGE_2 = "com.pcc.package2";
    private static final String PCS_PACKAGE = "com.pcs.package";
    private static final String REGULAR_PACKAGE = "com.regular.package";
    private static final int RESTRICTED_PCC_UID = Process.FIRST_PCC_UID + 10;
    private static final String RESTRICTED_PCC_PACKAGE = "com.pcc.restricted.package";

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private PccSandboxManagerServiceImpl mMockPccSandboxManagerService;
    @Mock
    private EgressReminderHandler mMockEgressReminderHandler;

    private PccSandboxManagerInternal mPccSandboxManagerInternal;
    private IBinder mRealBinder;
    private ComponentName mServiceName;
    private Intent mIntent;
    private Context mContext;

    @Mock
    private PackageManagerInternal mPackageManagerInternal;
    @Mock
    private android.app.ActivityManagerInternal mMockActivityManagerInternal;
    @Mock
    private android.app.IActivityManager mMockActivityManager;
    @Mock
    private RoleManager mMockRoleManager;
    @Mock
    private UserManager mMockUserManager;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);
        mContext = spy(InstrumentationRegistry.getInstrumentation().getContext());
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);
        LocalServices.removeServiceForTest(android.app.ActivityManagerInternal.class);
        LocalServices.addService(android.app.ActivityManagerInternal.class,
                mMockActivityManagerInternal);

        int testUid = android.os.Process.myUid();
        when(mPackageManagerInternal.isSameApp(CORRECT_CALLING_PACKAGE, testUid,
                UserHandle.getUserId(testUid))).thenReturn(true);
        when(mPackageManagerInternal.isSameApp(WRONG_CALLING_PACKAGE, testUid,
                UserHandle.getUserId(testUid))).thenReturn(false);

        when(mMockPccSandboxManagerService.getExecutorService())
                .thenReturn(Executors.newSingleThreadExecutor());
        when(mMockPccSandboxManagerService.getEgressReminderHandler())
                .thenReturn(mMockEgressReminderHandler);
        when(mContext.getSystemService(RoleManager.class)).thenReturn(mMockRoleManager);
        when(mContext.getSystemService(UserManager.class)).thenReturn(mMockUserManager);

        // Mock UserManager to return some users
        when(mMockUserManager.getUserHandles(anyBoolean())).thenReturn(
                Arrays.asList(UserHandle.of(USER_ID_1), UserHandle.of(USER_ID_2)));

        PccSandboxManagerInternal realInstance = new PccSandboxManagerInternal(
                mContext, mMockPccSandboxManagerService) {
            @Override
            protected android.app.IActivityManager getActivityManager() {
                return mMockActivityManager;
            }
        };
        mPccSandboxManagerInternal = spy(realInstance);
        mRealBinder = new IPccService.Stub() {
            @Override
            public void sendData(Bundle data, String packageName, IResultCallback callback) {
                try {
                    if (callback != null) {
                        callback.onSuccess();
                    }
                } catch (RemoteException e) {
                    // Ignore
                }
            }
        };
        mServiceName = new ComponentName("com.example.test", "com.example.test.MyPccService");
        mIntent = new Intent().setComponent(mServiceName);
        mPccSandboxManagerInternal.awaitPccInitialization();
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.removeServiceForTest(android.app.ActivityManagerInternal.class);
    }

    @Test
    public void createPccProxyIfNeeded_asInstrumentedClient_trustDisabled_returnsProxyBinder() {
        int instrumentedUid = 12345;
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(instrumentedUid))
                .thenReturn(67890);
        mPccSandboxManagerInternal.setTrustInstrumentedClients(false);

        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, instrumentedUid,
                false /* hasSysConfigExemption */);

        assertNotEquals("Should return a proxy binder when trust is disabled", mRealBinder,
                returnedBinder);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void createPccProxyIfNeeded_asInstrumentedClient_trustEnabled_returnsDirectBinder() {
        int instrumentedUid = 12345;
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(instrumentedUid))
                .thenReturn(67890);
        mPccSandboxManagerInternal.setTrustInstrumentedClients(true);

        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, instrumentedUid,
                false /* hasSysConfigExemption */);

        assertEquals("Should return a direct binder when trust is enabled", mRealBinder,
                returnedBinder);
    }

    @Test
    public void createPccProxyIfNeeded_asNonInstrumentedClient_trustEnabled_returnsProxyBinder() {
        int nonInstrumentedUid = 12345;
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(nonInstrumentedUid))
                .thenReturn(Process.INVALID_UID);
        mPccSandboxManagerInternal.setTrustInstrumentedClients(true);

        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, nonInstrumentedUid,
                false /* hasSysConfigExemption */);

        assertNotEquals("Should return a proxy binder for non-instrumented client even if trust is "
                        + "enabled", mRealBinder, returnedBinder);
    }

    @Test
    public void createPccProxyIfNeeded_asRegularClient_returnsProxyBinder() {
        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);

        assertNotEquals("Should return a proxy binder", mRealBinder, returnedBinder);
    }

    @Test
    public void createPccProxyIfNeeded_asTrustedPackage_returnsDirectBinder() {
        mPccSandboxManagerInternal.mPccTrustedPackages.add(TRUSTED_PACKAGE);
        AndroidPackage mockAndroidPackage = mock(AndroidPackage.class);
        when(mockAndroidPackage.getPackageName()).thenReturn(TRUSTED_PACKAGE);
        when(mPackageManagerInternal.getPackage(TRUSTED_PACKAGE_UID)).thenReturn(
                mockAndroidPackage);
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);

        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, TRUSTED_PACKAGE_UID,
                false /* hasSysConfigExemption */);

        assertEquals("Should return a direct binder for trusted package", mRealBinder,
                returnedBinder);
        assertEquals("Connection should be tracked for trusted package", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    public void createPccProxyIfNeeded_asPccClient_returnsDirectBinder() {
        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);

        assertEquals("Should return a direct binder", mRealBinder, returnedBinder);
        assertEquals("Connection should be tracked for pcc client", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    public void createPccProxyIfNeeded_asSystemService_returnsDirectBinder() {
        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, Process.SYSTEM_UID,
                false /* hasSysConfigExemption */);

        assertEquals("Should return a direct binder", mRealBinder, returnedBinder);
        assertEquals("Connection should be tracked for system service", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    public void createPccProxyIfNeeded_asTrustedPackage_noProxyInitialized() {
        mPccSandboxManagerInternal.mPccTrustedPackages.add(TRUSTED_PACKAGE);
        AndroidPackage mockAndroidPackage = mock(AndroidPackage.class);
        when(mockAndroidPackage.getPackageName()).thenReturn(TRUSTED_PACKAGE);
        when(mPackageManagerInternal.getPackage(TRUSTED_PACKAGE_UID)).thenReturn(
                mockAndroidPackage);
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);

        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0,
                mIntent, mRealBinder, TRUSTED_PACKAGE_UID,
                false /* hasSysConfigExemption */);

        PccSandboxManagerInternal.PccServiceInfo serviceInfo =
                mPccSandboxManagerInternal.mPccServiceConnections.get(mRealBinder);
        assertNull("Proxy should NOT be initialized for trusted clients",
                serviceInfo.getPccServiceProxy());
    }

    @Test
    public void createPccProxyIfNeeded_asPccClient_noProxyInitialized() {
        IBinder unusedReturnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, 0, mIntent, mRealBinder, PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);

        PccSandboxManagerInternal.PccServiceInfo serviceInfo =
                mPccSandboxManagerInternal.mPccServiceConnections.get(mRealBinder);
        assertNull("Proxy should NOT be initialized for PCC clients",
                serviceInfo.getPccServiceProxy());
    }

    @Test
    public void createPccProxyIfNeeded_asSystemService_noProxyInitialized() {
        IBinder unusedReturnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, 0, mIntent, mRealBinder, Process.SYSTEM_UID,
                false /* hasSysConfigExemption */);

        PccSandboxManagerInternal.PccServiceInfo serviceInfo =
                mPccSandboxManagerInternal.mPccServiceConnections.get(mRealBinder);
        assertNull("Proxy should NOT be initialized for system server as client",
                serviceInfo.getPccServiceProxy());
    }

    @Test
    public void fetchPccProxyIfNeeded_afterTrustedClientBinds_returnsProxy() {
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                PCC_CLIENT_UID, false /* hasSysConfigExemption */);

        IBinder proxy = mPccSandboxManagerInternal.fetchPccProxyIfNeeded(mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);

        assertNotNull("Proxy should be found even if only trusted clients are bound", proxy);
        assertNotEquals("Fetched binder should be a proxy, not the real binder", mRealBinder,
                proxy);
    }

    @Test
    public void fetchPccProxyIfNeeded_triggersLazyInitialization() {
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                PCC_CLIENT_UID, false /* hasSysConfigExemption */);
        PccSandboxManagerInternal.PccServiceInfo serviceInfo =
                mPccSandboxManagerInternal.mPccServiceConnections.get(mRealBinder);
        assertNull(serviceInfo.getPccServiceProxy());

        IBinder proxy = mPccSandboxManagerInternal.fetchPccProxyIfNeeded(mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);

        assertNotNull("Proxy should be created on first untrusted access", proxy);
        assertNotNull("Internal proxy field should now be populated",
                serviceInfo.getPccServiceProxy());
    }

    @Test
    public void multipleClientsBind_singleServiceInstance() {
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);

        assertEquals("Should only have one service connection info", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
        assertEquals("Should have two clients for the service", 2,
                mPccSandboxManagerInternal.mPccServiceConnections.get(
                        mRealBinder).getConnectionCount());
    }

    @Test
    public void allClientsUnbind_serviceDestroyed() {
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);
        PccSandboxManagerInternal.PccServiceInfo serviceInfo =
                mPccSandboxManagerInternal.mPccServiceConnections.get(mRealBinder);
        assertNotNull(serviceInfo);
        PccSandboxManagerInternal.PccServiceProxy proxy = serviceInfo.getWrappedBinder();

        mPccSandboxManagerInternal.removePccProxyIfNeeded(
                mServiceName, 0, mIntent, mRealBinder, NON_PCC_CLIENT_UID);

        assertNull("realBinder should be null after destroy()", proxy.getRealBinder());
        assertEquals(0, mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    public void removePccProxy_oneOfMultipleClients() {
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);

        // Unbind one client
        mPccSandboxManagerInternal.removePccProxyIfNeeded(
                mServiceName, 0, mIntent, mRealBinder, NON_PCC_CLIENT_UID);

        assertEquals("Should still have one service connection info", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
        assertEquals("Should have one client remaining", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.get(
                        mRealBinder).getConnectionCount());
    }

    @Test
    public void singleClientUnbinds_thenRebinds_newProxyCreated() {
        IBinder proxyBinder1 = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName,
                USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);
        mPccSandboxManagerInternal.removePccProxyIfNeeded(mServiceName, USER_ID_1, mIntent,
                mRealBinder, NON_PCC_CLIENT_UID);
        assertNotNull(proxyBinder1);

        IBinder proxyBinder2 = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName,
                USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);

        assertNotNull(proxyBinder2);
        assertNotEquals(proxyBinder1, proxyBinder2);
    }

    @Test
    public void multipleClients_oneUnbindsAndRebinds_sameProxyReturned() {
        IBinder proxyBinder1 = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName,
                USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, USER_ID_2, mIntent,
                mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);
        assertNotNull(proxyBinder1);

        mPccSandboxManagerInternal.removePccProxyIfNeeded(mServiceName, USER_ID_1, mIntent,
                mRealBinder, NON_PCC_CLIENT_UID);
        IBinder proxyBinder2 = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName,
                USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);
        assertNotNull(proxyBinder2);

        assertEquals(proxyBinder1, proxyBinder2);
    }

    @Test
    public void removePccProxyIfNeeded_asTrustedClient_removesConnection() {
        mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, 0, mIntent, mRealBinder,
                PCC_CLIENT_UID, false /* hasSysConfigExemption */);
        assertEquals(1, mPccSandboxManagerInternal.mPccServiceConnections.size());

        mPccSandboxManagerInternal.removePccProxyIfNeeded(
                mServiceName, 0, mIntent, mRealBinder, PCC_CLIENT_UID);

        assertEquals("Connection should be removed for trusted client", 0,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    public void bindWithInvalidServiceBinder_returnsNullBinder() {
        IBinder nullBinder = null;
        IBinder invalidBinder = createInvalidBinder();

        IBinder binder1 = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, USER_ID_1,
                mIntent, nullBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);
        IBinder binder2 = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, USER_ID_1,
                mIntent, invalidBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);

        assertNull(binder1);
        assertNull(binder2);
    }

    @Test
    public void binderDied_removesConnectionAndDestroysProxy() throws Exception {
        IBinder binder = mPccSandboxManagerInternal.createPccProxyIfNeeded(mServiceName, USER_ID_1,
                mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                false /* hasSysConfigExemption */);
        assertEquals("Should have one active connection", 1,
                mPccSandboxManagerInternal.mPccServiceConnections.size());

        IBinder.DeathRecipient deathRecipient =
                mPccSandboxManagerInternal.mPccServiceConnections.get(
                        mRealBinder).getDeathRecipient();
        deathRecipient.binderDied();

        assertEquals("Connection should be removed after binder death", 0,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
        assertNull("Proxy should be destroyed after binder death",
                ((PccSandboxManagerInternal.PccServiceProxy) binder).getRealBinder());
    }

    @Test
    public void sendData_packageNameVerificationSuccess() throws Exception {
        PccSandboxManagerInternal.PccServiceProxy proxy =
                mPccSandboxManagerInternal.new PccServiceProxy(mRealBinder);

        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Binder.withCleanCallingIdentity(() -> {
            try {
                proxy.sendData(new Bundle(), CORRECT_CALLING_PACKAGE, new IResultCallback.Stub() {
                    @Override
                    public void onSuccess() {
                        result.complete(true);
                    }

                    @Override
                    public void onFailure(ParcelableException e) {
                        result.complete(false);
                    }
                });
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
        });

        assertTrue(result.get());
    }

    @Test
    public void sendData_packageNameVerificationFailure() throws Exception {
        PccSandboxManagerInternal.PccServiceProxy proxy =
                mPccSandboxManagerInternal.new PccServiceProxy(mRealBinder);

        CompletableFuture<Boolean> result = new CompletableFuture<>();
        Binder.withCleanCallingIdentity(() -> {
            try {
                proxy.sendData(new Bundle(), WRONG_CALLING_PACKAGE, new IResultCallback.Stub() {
                    @Override
                    public void onSuccess() {
                        result.complete(true);
                    }

                    @Override
                    public void onFailure(ParcelableException e) {
                        result.complete(false);
                    }
                });
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
        });

        assertFalse(result.get());
    }

    private IBinder createInvalidBinder() {
        return new IBinder() {
            @Override
            public String getInterfaceDescriptor() {
                return "";
            }

            @Override
            public boolean pingBinder() {
                return false;
            }

            @Override
            public boolean isBinderAlive() {
                return false;
            }

            @Nullable
            @Override
            public IInterface queryLocalInterface(@NonNull String descriptor) {
                return null;
            }

            @Override
            public void dump(@NonNull FileDescriptor fd, @Nullable String[] args) {

            }

            @Override
            public void dumpAsync(@NonNull FileDescriptor fd, @Nullable String[] args) {

            }

            @Override
            public void shellCommand(@Nullable FileDescriptor in, @Nullable FileDescriptor out,
                    @Nullable FileDescriptor err, @NonNull String[] args,
                    @Nullable ShellCallback shellCallback, @NonNull ResultReceiver resultReceiver) {

            }


            @Override
            public boolean transact(int code, @NonNull Parcel data, @Nullable Parcel reply,
                    int flags) {
                return false;
            }

            @Override
            public void linkToDeath(@NonNull DeathRecipient recipient, int flags) {

            }

            @Override
            public boolean unlinkToDeath(@NonNull DeathRecipient recipient, int flags) {
                return false;
            }
        };
    }

    @Test
    public void testValidateAssociationAllowed_pccToPcc_isAllowed() {
        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                PCC_UID_1, PCC_PACKAGE_1, PCC_UID_2, PCC_PACKAGE_2,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());

        assertTrue("Association between two PCC UIDs should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__INTRA_SANDBOX,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    public void testValidateAssociationAllowed_sameUid_isAllowed() {
        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                PCC_UID_1, PCC_PACKAGE_1, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());

        assertTrue("Same UID association should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAME_UID,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    public void testValidateAssociationAllowed_pccAndPcs_isAllowed()
            throws android.os.RemoteException {
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(PCS_UID)).thenReturn(true);
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(PCC_UID_1,
                PCC_PACKAGE_1, PCS_UID, PCS_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertTrue("Association between a PCC UID and a PCS UID should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                PCS_UID, PCS_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertTrue("Association between a PCS UID and PCC UID should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    public void testValidateAssociationAllowed_pccToRegular_isDenied()
            throws android.os.RemoteException {
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(REGULAR_UID))
                .thenReturn(false);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(PCC_UID_1,
                PCC_PACKAGE_1, REGULAR_UID, REGULAR_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());

        assertFalse("Association between a PCC UID and a regular UID should be denied",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    public void testValidateAssociationAllowed_regularToPcc_isAllowed()
            throws android.os.RemoteException {
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(REGULAR_UID))
                .thenReturn(false);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());

        assertTrue("Association between a regular UID and a PCC UID should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    public void testValidateAssociationAllowed_pccToTrustedUid_isAllowed() {
        int decision;
        for (int trustedUid : PccSandboxManagerInternal.TRUSTED_UIDS) {
            decision = mPccSandboxManagerInternal.validateAssociationAllowed(PCC_UID_1,
                    PCC_PACKAGE_1, trustedUid, REGULAR_PACKAGE,
                    ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
            assertTrue("Association between a PCC UID and a trusted UID should be"
                    + " allowed", PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
            assertEquals(
                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                    PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));

            int trustedUidUser2 = UserHandle.getUid(USER_ID_2, trustedUid);
            decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                    PCC_UID_1, PCC_PACKAGE_1, trustedUidUser2, REGULAR_PACKAGE,
                    ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
            assertTrue("Association between a PCC UID and a trusted UID (user 2) should be"
                    + " allowed", PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
            assertEquals(
                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                    PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
        }
    }

    @Test
    public void testValidateAssociationAllowed_pccToTrustedPackage_isAllowed() {
        mPccSandboxManagerInternal.populatePccTrustedPackages();
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);
        for (String trustedPackage : mPccSandboxManagerInternal.mPccTrustedPackages) {
            int decision = mPccSandboxManagerInternal.validateAssociationAllowed(PCC_UID_1,
                    PCC_PACKAGE_1, REGULAR_UID, trustedPackage,
                    ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
            assertTrue("Association between a PCC UID and a trusted package should be allowed",
                    PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
            assertEquals(
                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                    PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
        }
    }

    @Test
    public void testValidateAssociationAllowed_regularToPcc_Provider_isDenied()
            throws android.os.RemoteException {
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(REGULAR_UID))
                .thenReturn(false);
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());

        assertFalse("Provider association between a regular UID and a PCC UID should be denied",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    public void testValidateAssociationAllowed_trustedToPcc_Provider_isAllowed() {
        mPccSandboxManagerInternal.populatePccTrustedPackages();
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);
        for (String trustedPackage : mPccSandboxManagerInternal.mPccTrustedPackages) {
            int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                    TRUSTED_PACKAGE_UID,
                    trustedPackage, PCC_UID_1, PCC_PACKAGE_1,
                    ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
            assertTrue("Provider association between a trusted package and a PCC UID "
                            + "should be allowed",
                    PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
            assertEquals(
                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TRUSTED_PROVIDER,
                    PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
        }
    }

    @Test
    public void testValidateAssociationAllowed_receiver_bundleWithBinder_isDenied() {
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);
        Bundle extras = new Bundle();
        extras.putBinder("binder", new Binder());

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_RECEIVER, extras);

        assertFalse("Association with a Bundle containing a Binder should be denied",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(REGULAR_UID);
    }

    @Test
    public void testValidateAssociationAllowed_service_bundleWithBinder_isDenied() {
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);
        Bundle extras = new Bundle();
        extras.putBinder("binder", new Binder());

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(REGULAR_UID,
                REGULAR_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, extras);

        assertFalse("Service association with a Bundle containing a Binder should be denied",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TYPE_UNKNOWN,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(REGULAR_UID);
    }

    @Test
    public void testValidateAssociationAllowed_service_pccToTrustedPkg_binderBundle_isAllowed() {
        // Reset the mock to clear any previous stubs
        reset(mPackageManagerInternal);
        // Mock isSameApp for trusted packages used in tests
        when(mPackageManagerInternal.isSameApp(any(), anyInt(), anyInt())).thenReturn(true);

        mPccSandboxManagerInternal.populatePccTrustedPackages();
        Bundle bundle = new Bundle();
        bundle.putBinder("binder", new Binder());

        for (String trustedPackage : mPccSandboxManagerInternal.mPccTrustedPackages) {
            int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                    PCC_UID_1, PCC_PACKAGE_1, REGULAR_UID, trustedPackage,
                    ActivityManagerService.ASSOCIATION_TYPE_SERVICE, bundle);
            assertTrue(
                    "Association between a PCC UID and a trusted package with binders should be "
                            + "allowed",
                    PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
            assertEquals(
                    PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                    PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
            verify(mMockPccSandboxManagerService, times(0)).isPrivateComputeServicesUid(PCC_UID_1);
        }
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_restrictedPccToNonTrusted_disallowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, REGULAR_UID, REGULAR_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertFalse("Association from restricted PCC to non-trusted should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, REGULAR_UID, REGULAR_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertFalse("Association from restricted PCC to non-trusted should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_restrictedPccToTrusted_allowed() {
        mPccSandboxManagerInternal.mPccTrustedPackages.add(TRUSTED_PACKAGE);
        when(mPackageManagerInternal.isSameApp(TRUSTED_PACKAGE, TRUSTED_PACKAGE_UID,
                UserHandle.getUserId(TRUSTED_PACKAGE_UID))).thenReturn(true);
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, TRUSTED_PACKAGE_UID, TRUSTED_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertTrue("Association from restricted PCC to trusted should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, TRUSTED_PACKAGE_UID, TRUSTED_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertTrue("Association from restricted PCC to trusted should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__PCC_TO_TRUSTED_COMPONENT,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_nonTrustedToRestrictedPcc_disallowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertFalse("Association from non-trusted to restricted PCC should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertFalse("Association from non-trusted to restricted PCC should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_trustedToRestrictedPcc_allowed() {
        mPccSandboxManagerInternal.mPccTrustedPackages.add(TRUSTED_PACKAGE);
        when(mPackageManagerInternal.isSameApp(TRUSTED_PACKAGE, TRUSTED_PACKAGE_UID,
                UserHandle.getUserId(TRUSTED_PACKAGE_UID))).thenReturn(true);
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                TRUSTED_PACKAGE_UID, TRUSTED_PACKAGE, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertTrue("Association from trusted to restricted PCC should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__TRUSTED_PROVIDER,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                TRUSTED_PACKAGE_UID, TRUSTED_PACKAGE, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertTrue("Association from trusted to restricted PCC should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_restrictedPccToRestrictedPcc_disallowed() {
        int restrictedUid2 = RESTRICTED_PCC_UID + 1;
        String restrictedPackage2 = RESTRICTED_PCC_PACKAGE + "2";
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(restrictedUid2), eq(restrictedPackage2)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, restrictedUid2, restrictedPackage2,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertFalse("Association between two restricted PCCs should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, restrictedUid2, restrictedPackage2,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertFalse("Association between two restricted PCCs should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_restrictedPccSelf_service_allowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertTrue("Self-association for restricted PCC (SERVICE) should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAME_UID,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_restrictedPccSelf_receiver_allowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_RECEIVER, new Bundle());
        assertTrue("Self-association for restricted PCC (RECEIVER) should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAME_UID,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_nonTrustedToRestrictedPcc_receiver_allowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_RECEIVER, new Bundle());
        assertTrue("Association from non-trusted to restricted PCC (RECEIVER) should be allowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    @DisableFlags({Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS,
            android.permission.flags.Flags.FLAG_CONTENT_RESTRICTION_ROLE_ENABLED})
    public void testValidateAssociationAllowed_nonTrustedToRestrictedPcc_service_flagOff_allowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                REGULAR_UID, REGULAR_PACKAGE, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertTrue(
                "Association from non-trusted to restricted PCC (SERVICE) "
                        + "should be allowed when flags are disabled",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
        assertEquals(
                PCC_ASSOCIATION_DECISION_REPORTED__SYSTEM_DECISION_ASSOCIATION_TYPE__SAFE_BUNDLE,
                PrivateComputeStatsLogUtil.getAssociationDecisionReason(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_restrictedPccToNormalPcc_disallowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertFalse("Association from restricted PCC to normal PCC should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE, PCC_UID_1, PCC_PACKAGE_1,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertFalse("Association from restricted PCC to normal PCC should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testValidateAssociationAllowed_normalPccToRestrictedPcc_disallowed() {
        when(mPccSandboxManagerInternal.isRestrictedPccUid(
                eq(RESTRICTED_PCC_UID), eq(RESTRICTED_PCC_PACKAGE)))
                .thenReturn(true);

        int decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                PCC_UID_1, PCC_PACKAGE_1, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_PROVIDER, new Bundle());
        assertFalse("Association from normal PCC to restricted PCC should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));

        decision = mPccSandboxManagerInternal.validateAssociationAllowed(
                PCC_UID_1, PCC_PACKAGE_1, RESTRICTED_PCC_UID, RESTRICTED_PCC_PACKAGE,
                ActivityManagerService.ASSOCIATION_TYPE_SERVICE, new Bundle());
        assertFalse("Association from normal PCC to restricted PCC should be disallowed",
                PrivateComputeStatsLogUtil.isAssociationAllowed(decision));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testIsRestrictedPccUid_flagDisabled_returnsFalse() {
        String testPackage = "com.example.pcc";
        int testUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID + 10);
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(testPackage));
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertFalse(mPccSandboxManagerInternal.isRestrictedPccUid(testUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testIsRestrictedPccUid_notPccUid_returnsFalse() {
        String testPackage = "com.example.pcc";
        int nonPccUid = UserHandle.getUid(USER_ID_1, 12345);
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(testPackage));
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertFalse(mPccSandboxManagerInternal.isRestrictedPccUid(nonPccUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testIsRestrictedPccUid_assistantRole_returnsTrue() {
        String testPackage = "com.example.pcc";
        int testUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID + 10);
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(testPackage));
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertTrue(mPccSandboxManagerInternal.isRestrictedPccUid(testUid, testPackage));
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_CONTENT_RESTRICTION_ROLE_ENABLED)
    public void testIsRestrictedPccUid_contentSafetyRole_returnsTrue() {
        String testPackage = "com.example.pcc";
        int testUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID + 10);
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_CONTENT_SAFETY), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(testPackage));
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertTrue(mPccSandboxManagerInternal.isRestrictedPccUid(testUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testIsRestrictedPccUid_nonRestrictedRole_returnsFalse() {
        String testPackage = "com.example.pcc";
        int testUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID + 10);
        String nonRestrictedRole = "android.app.role.SYSTEM_TEXT_INTELLIGENCE";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(nonRestrictedRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(testPackage));
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertFalse(mPccSandboxManagerInternal.isRestrictedPccUid(testUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testIsRestrictedPccUid_nullPackageName_resolvesPackageName() {
        String testPackage = "com.example.pcc";
        int testUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID + 10);
        when(mPackageManagerInternal.getNameForUid(testUid)).thenReturn(testPackage);
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(RoleManager.ROLE_ASSISTANT), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(testPackage));
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertTrue(mPccSandboxManagerInternal.isRestrictedPccUid(testUid, null));
    }

    @Test
    public void testPopulatePccAllowedPackages_populatesCorrectly() {
        // Setup mocks
        String rolePackage = "com.example.role";
        String testRole = "android.app.role.ASSISTANT";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), any(UserHandle.class)))
                .thenReturn(Collections.singletonList(rolePackage));

        when(mPccSandboxManagerInternal.checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                eq(rolePackage),
                anyInt())).thenReturn(android.content.pm.PackageManager.PERMISSION_GRANTED);

        // Call populate
        mPccSandboxManagerInternal.populatePccAllowedPackages();

        // Verify
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_2));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage("com.other.package", USER_ID_1));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_updatesAllowedPackages_flagEnabled() throws Exception {
        // Setup initial state
        String rolePackage = "com.example.role";
        String testRole = "android.app.role.ASSISTANT";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        when(mPccSandboxManagerInternal.checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                anyString(),
                anyInt())).thenReturn(android.content.pm.PackageManager.PERMISSION_GRANTED);

        int mockPccUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID);
        when(mPackageManagerInternal.getPccUidForPackage(
                eq(rolePackage), anyLong(), eq(USER_ID_1)))
                .thenReturn(mockPccUid);

        // Initial populate
        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Change role holder
        String newRolePackage = "com.example.newrole";
        // Resetting mock to ensure no interference
        reset(mMockRoleManager);
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(newRolePackage));

        // Trigger change
        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        // Verify update
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(newRolePackage, USER_ID_1));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Verify killUid
        verify(mMockActivityManager, times(1)).killUid(
                eq(UserHandle.getAppId(mockPccUid)),
                eq(UserHandle.getUserId(mockPccUid)),
                eq(PccSandboxManagerInternal.REASON_PCC_ROLE_REVOKED));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_updatesAllowedPackages_flagDisabled() throws Exception {
        // Setup initial state
        String rolePackage = "com.example.role";
        String testRole = "android.app.role.ASSISTANT";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        when(mPccSandboxManagerInternal.checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                anyString(),
                anyInt())).thenReturn(android.content.pm.PackageManager.PERMISSION_GRANTED);

        int mockPccUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID);
        when(mPackageManagerInternal.getPccUidForPackage(
                eq(rolePackage), anyLong(), eq(USER_ID_1)))
                .thenReturn(mockPccUid);

        // Initial populate
        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Change role holder
        String newRolePackage = "com.example.newrole";
        // Resetting mock to ensure no interference
        reset(mMockRoleManager);
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(newRolePackage));

        // Trigger change
        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        // Verify update
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(newRolePackage, USER_ID_1));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Verify killUid is NOT called because flag is disabled
        verify(mMockActivityManager, never()).killUid(anyInt(), anyInt(), anyString());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_differentUser_doesNotAffectCurrentUser() throws Exception {
        // Setup initial state for USER_ID_1
        String rolePackage = "com.example.role";
        String testRole = "android.app.role.ASSISTANT";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        // Setup initial state for USER_ID_2
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_2))))
                .thenReturn(Collections.singletonList(rolePackage));

        when(mPccSandboxManagerInternal.checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                anyString(),
                anyInt())).thenReturn(android.content.pm.PackageManager.PERMISSION_GRANTED);

        int mockPccUid1 = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID);
        when(mPackageManagerInternal.getPccUidForPackage(
                eq(rolePackage), anyLong(), eq(USER_ID_1)))
                .thenReturn(mockPccUid1);

        int mockPccUid2 = UserHandle.getUid(USER_ID_2, Process.FIRST_PCC_UID);
        when(mPackageManagerInternal.getPccUidForPackage(
                eq(rolePackage), anyLong(), eq(USER_ID_2)))
                .thenReturn(mockPccUid2);

        // Initial populate for both users
        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);
        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_2);
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_2));

        // Change role holder for USER_ID_2 only
        String newRolePackage = "com.example.newrole";
        reset(mMockRoleManager);
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_2))))
                .thenReturn(Collections.singletonList(newRolePackage));

        // Trigger change for USER_ID_2
        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_2));

        // Verify update: USER_ID_2 changed, USER_ID_1 did NOT change
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(newRolePackage, USER_ID_2));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_2));

        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(newRolePackage, USER_ID_1));

        // Verify killUid is called for USER_ID_2's pccUid, but NOT USER_ID_1's
        verify(mMockActivityManager, times(1)).killUid(
                eq(UserHandle.getAppId(mockPccUid2)),
                eq(UserHandle.getUserId(mockPccUid2)),
                eq(PccSandboxManagerInternal.REASON_PCC_ROLE_REVOKED));
        verify(mMockActivityManager, never()).killUid(
                eq(UserHandle.getAppId(mockPccUid1)),
                eq(UserHandle.getUserId(mockPccUid1)),
                anyString());
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_CONTENT_RESTRICTION_ROLE_ENABLED)
    public void testUpdateAllowedPackages_contentSafetyRoleEnabled_addsRoleHolder() {
        String rolePackage = "com.example.contentsafety";
        String testRole = "android.app.role.CONTENT_SAFETY";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);

        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));
    }

    @Test
    @DisableFlags(android.permission.flags.Flags.FLAG_CONTENT_RESTRICTION_ROLE_ENABLED)
    public void testUpdateAllowedPackages_contentSafetyRoleDisabled_doesNotAddRoleHolder() {
        String rolePackage = "com.example.contentsafety";
        String testRole = "android.app.role.CONTENT_SAFETY";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);

        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));
    }

    @Test
    @EnableFlags({
            Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS,
            android.permission.flags.Flags.FLAG_CONTENT_RESTRICTION_ROLE_ENABLED
    })
    public void testOnRoleHoldersChanged_contentSafety_flagEnabled_killsPreviousHolder()
            throws Exception {
        String rolePackage = "com.example.contentsafety";
        String testRole = "android.app.role.CONTENT_SAFETY";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        int mockPccUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID);
        when(mPackageManagerInternal.getPccUidForPackage(
                eq(rolePackage), anyLong(), eq(USER_ID_1)))
                .thenReturn(mockPccUid);

        // Initial populate
        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Change role holder
        String newRolePackage = "com.example.new.contentsafety";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(newRolePackage));

        // Trigger change
        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        // Verify update
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(newRolePackage, USER_ID_1));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Verify killUid
        verify(mMockActivityManager, times(1)).killUid(
                eq(UserHandle.getAppId(mockPccUid)),
                eq(UserHandle.getUserId(mockPccUid)),
                eq(PccSandboxManagerInternal.REASON_PCC_ROLE_REVOKED));
    }

    @Test
    @EnableFlags(android.permission.flags.Flags.FLAG_CONTENT_RESTRICTION_ROLE_ENABLED)
    @DisableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_contentSafety_egressDisabled_doesNotKillPreviousHolder()
            throws Exception {
        String rolePackage = "com.example.contentsafety";
        String testRole = "android.app.role.CONTENT_SAFETY";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(rolePackage));

        int mockPccUid = UserHandle.getUid(USER_ID_1, Process.FIRST_PCC_UID);
        when(mPackageManagerInternal.getPccUidForPackage(
                eq(rolePackage), anyLong(), eq(USER_ID_1)))
                .thenReturn(mockPccUid);

        // Initial populate
        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Change role holder
        String newRolePackage = "com.example.new.contentsafety";
        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList(newRolePackage));

        // Trigger change
        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        // Verify update
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(newRolePackage, USER_ID_1));
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(rolePackage, USER_ID_1));

        // Verify killUid is NOT called
        verify(mMockActivityManager, never()).killUid(anyInt(), anyInt(), anyString());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_assistantRole_notifiesEgressReminderHandler() {
        String testRole = "android.app.role.ASSISTANT";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList("com.example.assistant"));

        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        verify(mMockEgressReminderHandler, times(1)).onAssistantRoleChanged(USER_ID_1);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_assistantRole_flagDisabled_doesNotNotify() {
        String testRole = "android.app.role.ASSISTANT";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList("com.example.assistant"));

        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        verify(mMockEgressReminderHandler, never()).onAssistantRoleChanged(anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testOnRoleHoldersChanged_nonAssistantRole_doesNotNotifyEgressReminderHandler() {
        String testRole = "android.app.role.SYSTEM_UI_INTELLIGENCE";
        when(mMockRoleManager.getRoleHoldersAsUser(eq(testRole), eq(UserHandle.of(USER_ID_1))))
                .thenReturn(Collections.singletonList("com.example.sysui"));

        mPccSandboxManagerInternal.onRoleHoldersChanged(testRole, UserHandle.of(USER_ID_1));

        verify(mMockEgressReminderHandler, never()).onAssistantRoleChanged(anyInt());
    }

    @Test
    public void testIsPccAllowedPackage_respectsTestList() {
        String testPackage = "com.test.package";
        mPccSandboxManagerInternal.addTestAllowedPackage(testPackage);
        assertTrue(mPccSandboxManagerInternal.isPccAllowedPackage(testPackage, USER_ID_1));

        mPccSandboxManagerInternal.removeTestAllowedPackage(testPackage);
        assertFalse(mPccSandboxManagerInternal.isPccAllowedPackage(testPackage, USER_ID_1));
    }

    @Test
    public void testPopulatePcsUids_populatesCacheCorrectly() {
        PackageInfo mockPackageInfo1 = new PackageInfo();
        mockPackageInfo1.applicationInfo = new ApplicationInfo();
        mockPackageInfo1.applicationInfo.uid = PCS_UID;
        PackageInfo mockPackageInfo2 = new PackageInfo();
        mockPackageInfo2.applicationInfo = new ApplicationInfo();
        mockPackageInfo2.applicationInfo.uid = PCS_UID_2;
        Context mockContext = mock(Context.class);
        PackageManager mockPackageManager = mock(PackageManager.class);
        when(mockContext.getPackageManager()).thenReturn(mockPackageManager);
        when(mockPackageManager.getPackagesHoldingPermissions(
                eq(new String[]{Manifest.permission.PROVIDE_PRIVATE_COMPUTE_SERVICES}),
                anyInt()))
                .thenReturn(Arrays.asList(mockPackageInfo1, mockPackageInfo2));
        PccSandboxManagerInternal pccSandboxManagerInternal = new PccSandboxManagerInternal(
                mockContext, mMockPccSandboxManagerService);

        pccSandboxManagerInternal.populatePcsUids();

        assertTrue(pccSandboxManagerInternal.isPrivateComputeServicesUid(PCS_UID));
        assertTrue(pccSandboxManagerInternal.isPrivateComputeServicesUid(PCS_UID_2));
    }

    @Test
    public void testIsPrivateComputeServicesUid_cachesPcsUidResult() {
        int testUid = PCS_UID;
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(testUid)).thenReturn(true);

        // First call should trigger a call to the service
        assertTrue(mPccSandboxManagerInternal.isPrivateComputeServicesUid(testUid));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(testUid);

        // Second call should use the cache and not call the service again
        assertTrue(mPccSandboxManagerInternal.isPrivateComputeServicesUid(testUid));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(testUid);
    }

    @Test
    public void testIsPrivateComputeServicesUid_cachesNonPcsUidResult() {
        int testUid = REGULAR_UID;
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(testUid)).thenReturn(false);

        // First call should trigger a call to the service
        assertFalse(mPccSandboxManagerInternal.isPrivateComputeServicesUid(testUid));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(testUid);

        // Second call should use the cache and not call the service again
        assertFalse(mPccSandboxManagerInternal.isPrivateComputeServicesUid(testUid));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(testUid);
    }

    @Test
    public void testIsPrivateComputeServicesUid_doesNotCacheShellUidResult() {
        int shellUid = Process.SHELL_UID;
        when(mMockPccSandboxManagerService.isPrivateComputeServicesUid(shellUid))
                .thenReturn(true)
                .thenReturn(false);

        // First call should trigger a call to the service
        assertTrue(mPccSandboxManagerInternal.isPrivateComputeServicesUid(shellUid));
        verify(mMockPccSandboxManagerService, times(1)).isPrivateComputeServicesUid(shellUid);

        // Second call should NOT use the cache and call the service again
        assertFalse(mPccSandboxManagerInternal.isPrivateComputeServicesUid(shellUid));
        verify(mMockPccSandboxManagerService, times(2)).isPrivateComputeServicesUid(shellUid);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testPopulatePccAllowedPackages_AssistantRole_WithPerm_IsAllowed_FlagDisabled() {
        String assistantPackage = "com.example.assistant";

        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(android.app.role.RoleManager.ROLE_ASSISTANT), any(UserHandle.class)))
                .thenReturn(Collections.singletonList(assistantPackage));

        when(mPccSandboxManagerInternal.checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                eq(assistantPackage),
                eq(USER_ID_1))).thenReturn(android.content.pm.PackageManager.PERMISSION_GRANTED);

        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertTrue("Assistant package with permission should be allowed when flag disabled",
                mPccSandboxManagerInternal.isPccAllowedPackage(assistantPackage, USER_ID_1));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testPopulatePccAllowedPackages_AssistantRole_NoPermission_IsDenied_FlagDisabled() {
        String assistantPackage = "com.example.assistant.noperm";

        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(android.app.role.RoleManager.ROLE_ASSISTANT), any(UserHandle.class)))
                .thenReturn(Collections.singletonList(assistantPackage));

        when(mPccSandboxManagerInternal.checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                eq(assistantPackage),
                eq(USER_ID_1))).thenReturn(android.content.pm.PackageManager.PERMISSION_DENIED);

        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertFalse("Assistant package without permission should be denied when flag disabled",
                mPccSandboxManagerInternal.isPccAllowedPackage(assistantPackage, USER_ID_1));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
    public void testPopulatePccAllowedPackages_AssistantRole_NoPermission_IsAllowed_FlagEnabled() {
        String assistantPackage = "com.example.assistant.noperm";

        when(mMockRoleManager.getRoleHoldersAsUser(
                eq(android.app.role.RoleManager.ROLE_ASSISTANT), any(UserHandle.class)))
                .thenReturn(Collections.singletonList(assistantPackage));

        mPccSandboxManagerInternal.populatePccAllowedPackages();

        assertTrue("Assistant package without permission should be allowed when flag enabled",
                mPccSandboxManagerInternal.isPccAllowedPackage(assistantPackage, USER_ID_1));

        verify(mPccSandboxManagerInternal, never()).checkPermission(
                eq(android.Manifest.permission.MANAGE_HOTWORD_DETECTION),
                eq(assistantPackage),
                eq(USER_ID_1));
    }

    @Test
    public void createPccProxyIfNeeded_sysConfigExemption_returnsDirectBinderAndTracksConnection() {
        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                true /* hasSysConfigExemption */);

        assertEquals("Should return direct binder for exempted client", mRealBinder,
                returnedBinder);

        PccSandboxManagerInternal.PccServiceInfo serviceInfo =
                mPccSandboxManagerInternal.mPccServiceConnections.get(mRealBinder);
        assertNotNull("Connection should be tracked", serviceInfo);
        assertNull("Proxy should not be eagerly initialized for exempted connections",
                serviceInfo.getPccServiceProxy());
    }

    @Test
    public void fetchPccProxyIfNeeded_withSysConfigExemption_returnsDirectBinder() {
        // Arrange: Bind the exempted client
        mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                true /* hasSysConfigExemption */);

        // Act: Simulate a peekService call
        IBinder fetchedBinder = mPccSandboxManagerInternal.fetchPccProxyIfNeeded(
                mRealBinder, NON_PCC_CLIENT_UID, true /* hasSysConfigExemption */);

        // Assert: Return the raw binder
        assertEquals("fetchPccProxyIfNeeded should return the raw binder",
                mRealBinder, fetchedBinder);
    }


    @Test
    public void removePccProxyIfNeeded_withSysConfigExemption_removesSafelyWithoutNPE() {
        // Arrange: Create an exempted connection (which means mProxy is null inside PccServiceInfo)
        mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID,
                true /* hasSysConfigExemption */);

        // Act: Simulate the client unbinding
        mPccSandboxManagerInternal.removePccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, mRealBinder, NON_PCC_CLIENT_UID);

        // Assert: Safely removed, no NPE on destroy()
        assertEquals("Connection should be removed from the map", 0,
                mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    public void createPccProxyIfNeeded_sysConfigExemption_skipsValidationForInvalidBinder() {
        IBinder nonPccBinder = new Binder(); // Not an IPccService

        IBinder returnedBinder = mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, nonPccBinder, NON_PCC_CLIENT_UID,
                true /* hasSysConfigExemption */);

        // If validation was NOT bypassed, this would return null
        assertEquals("Should bypass validation and return the raw invalid binder",
                nonPccBinder, returnedBinder);
    }

    @Test
    public void fetchPccProxyIfNeeded_invalidBinderCachedByExemptedClient_returnsNull() {
        // Arrange: An exempted client binds to an INVALID service. Validation is skipped.
        IBinder invalidBinder = createInvalidBinder();
        mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, invalidBinder, NON_PCC_CLIENT_UID,
                true /* hasSysConfigExemption */);

        // Act: A non-exempted client peeks at that same invalid service.
        IBinder fetchedBinder = mPccSandboxManagerInternal.fetchPccProxyIfNeeded(
                invalidBinder, NON_PCC_CLIENT_UID, false /* hasSysConfigExemption */);

        // Assert: It must return null rather than attempting to wrap an invalid binder.
        assertNull("Should validate and reject the invalid cached binder", fetchedBinder);
    }

    @Test
    public void removePccProxyIfNeeded_clientUidPreventsTeardownCollisions() {
        IBinder invalidBinder = createInvalidBinder(); // Not an IPccService
        int exemptedUid = NON_PCC_CLIENT_UID;
        int nonExemptedUid = NON_PCC_CLIENT_UID + 1; // Different client

        // 1. Exempted client binds (bypasses validation, connection is tracked)
        mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, invalidBinder, exemptedUid,
                true /* hasSysConfigExemption */);
        assertEquals("Exempted connection should be tracked",
                1, mPccSandboxManagerInternal.mPccServiceConnections.size());

        // 2. Non-exempted client attempts to bind (fails validation, tracking size stays 1)
        mPccSandboxManagerInternal.createPccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, invalidBinder, nonExemptedUid,
                false /* hasSysConfigExemption */);
        assertEquals("Failed non-exempted connection should not increase tracking size",
                1, mPccSandboxManagerInternal.mPccServiceConnections.size());

        // 3. Non-exempted client unbinds (triggering removePccProxyIfNeeded)
        mPccSandboxManagerInternal.removePccProxyIfNeeded(
                mServiceName, USER_ID_1, mIntent, invalidBinder, nonExemptedUid);

        // 4. Assert: Because of the clientUid check, the exempted client's connection MUST survive
        assertEquals(
                "Exempted client's connection should not be removed by another client's unbind",
                1, mPccSandboxManagerInternal.mPccServiceConnections.size());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccTrustedSystemComponent_packageExplicitlyTrusted_returnsTrue() {
        String testPackage = "com.example.test";
        int testUid = 10051;
        int sourceUid = 12345;

        // Setup trusted packages
        mPccSandboxManagerInternal.addTrustedInstrumentedPackage(testPackage);

        reset(mPackageManagerInternal);
        when(mPackageManagerInternal.isSameApp(testPackage, testUid, UserHandle.getUserId(testUid)))
                .thenReturn(true);

        // Mock that testUid has active instrumentation source
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(testUid))
                .thenReturn(sourceUid);

        assertTrue(mPccSandboxManagerInternal.isPccTrustedSystemComponent(testUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccTrustedSystemComponent_nonInstrumentedExplicitlyTrusted_returnsFalse() {
        String testPackage = "com.example.test";
        int testUid = 10051;

        // Setup trusted packages
        mPccSandboxManagerInternal.addTrustedInstrumentedPackage(testPackage);

        reset(mPackageManagerInternal);
        when(mPackageManagerInternal.isSameApp(testPackage, testUid, UserHandle.getUserId(testUid)))
                .thenReturn(true);

        // Mock no active instrumentation (returns -1)
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(testUid))
                .thenReturn(Process.INVALID_UID);

        assertFalse(mPccSandboxManagerInternal.isPccTrustedSystemComponent(testUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccTrustedSystemComponent_packageNotTrusted_returnsFalse() {
        String testPackage = "com.example.test";
        int testUid = 10051;

        // Test package is NOT added to trusted packages

        reset(mPackageManagerInternal);
        when(mPackageManagerInternal.isSameApp(testPackage, testUid, UserHandle.getUserId(testUid)))
                .thenReturn(true);

        assertFalse(mPccSandboxManagerInternal.isPccTrustedSystemComponent(testUid, testPackage));
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccTrustedSystemComponent_trustAllInstrumentedClients_returnsTrue() {
        String testPackage = "com.example.test";
        int testUid = 10051;
        int sourceUid = 12345;

        // Global trust is enabled
        mPccSandboxManagerInternal.setTrustInstrumentedClients(true);

        // Mock that testUid is the instrumented target (has active sourceUid)
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(testUid))
                .thenReturn(sourceUid);

        assertTrue(mPccSandboxManagerInternal.isPccTrustedSystemComponent(testUid, testPackage));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_PCC_FRAMEWORK_SUPPORT_V2)
    public void testIsPccTrustedSystemComponent_trustAllInstrumentedClients_flagEnabled_retFalse() {
        String testPackage = "com.example.test";
        int testUid = 10051;
        int sourceUid = 12345;

        // Global trust is enabled
        mPccSandboxManagerInternal.setTrustInstrumentedClients(true);

        // Mock that testUid is the instrumented target (has active sourceUid)
        when(mMockActivityManagerInternal.getInstrumentationSourceUid(testUid))
                .thenReturn(sourceUid);

        // Should return false because 26q4 flag is enabled and package is not explicitly trusted
        assertFalse(mPccSandboxManagerInternal.isPccTrustedSystemComponent(testUid, testPackage));
    }

    @Test
    public void testWriteToAuditLog_returnsTrue() {
        PersistableBundle bundle = new PersistableBundle();
        when(mMockPccSandboxManagerService.writeToAuditLogInternal(
                bundle, CORRECT_CALLING_PACKAGE, USER_ID_1, Process.SYSTEM_UID))
                .thenReturn(true);

        assertTrue(mPccSandboxManagerInternal.writeToAuditLog(
                bundle, CORRECT_CALLING_PACKAGE, USER_ID_1));
    }

    @Test
    @DisableFlags(FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public void testPopulatePccAllowedPackages_onDeviceIntelligence_flagDisabled_isAllowed() {
        String testPackage = "com.example.ondeviceintelligence";
        String componentName = testPackage + "/.Service";
        doReturn(componentName).when(mContext).getString(
                com.android.internal.R.string.config_defaultOnDeviceIntelligenceService);

        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);

        assertTrue(
                "OnDeviceIntelligence package should be allowed when 26q4 flag is disabled",
                mPccSandboxManagerInternal.isPccAllowedPackage(testPackage, USER_ID_1));
    }

    @Test
    @EnableFlags(FLAG_ON_DEVICE_INTELLIGENCE_26Q4)
    public void testPopulatePccAllowedPackages_onDeviceIntelligence_flagEnabled_isDenied() {
        String testPackage = "com.example.ondeviceintelligence";
        String componentName = testPackage + "/.Service";
        doReturn(componentName).when(mContext).getString(
                com.android.internal.R.string.config_defaultOnDeviceIntelligenceService);

        mPccSandboxManagerInternal.updateAllowedPackagesForUser(USER_ID_1);

        assertFalse(
                "OnDeviceIntelligence package should be denied when 26q4 flag is enabled",
                mPccSandboxManagerInternal.isPccAllowedPackage(testPackage, USER_ID_1));
    }
}

