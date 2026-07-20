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

package com.android.server.accounts;

import static android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.accounts.Account;
import android.accounts.AccountManager;
import android.accounts.AuthenticatorDescription;
import android.accounts.IAccountAuthenticator;
import android.accounts.IAccountManagerResponse;
import android.app.AppOpsManager;
import android.app.BroadcastOptions;
import android.app.INotificationManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.RegisteredServicesCache;
import android.content.pm.RegisteredServicesCache.ServiceInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.Signature;
import android.content.pm.UserInfo;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.app.PropertyInvalidatedCache;
import android.os.RemoteException;
import android.os.UserHandle;
import android.os.UserManager;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.test.mock.MockContext;
import com.android.server.LocalServices;
import android.content.ContentResolver;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;


import android.accounts.AccountManagerInternal;
import android.content.ServiceConnection;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.io.File;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * JUnit 4 tests targeting cross-user checks in {@link AccountManagerService}
 * with {@link android.platform.test.flag.junit.SetFlagsRule}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AccountManagerServiceCrossUserTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final String TAG = AccountManagerServiceCrossUserTest.class.getSimpleName();

    private static final int LATCH_TIMEOUT_MS = 500;
    private static final String PREN_DB = "pren.db";
    private static final String DE_DB = "de.db";
    private static final String CE_DB = "ce.db";

    @Mock Context mMockContext;
    @Mock private AppOpsManager mMockAppOpsManager;
    @Mock private UserManager mMockUserManager;
    @Mock private PackageManager mMockPackageManager;

    @Mock private DevicePolicyManager mMockDevicePolicyManager;
    @Mock IAccountManagerResponse mMockAccountManagerResponse;
    @Mock private IBinder mMockBinder;
    @Mock private INotificationManager mMockNotificationManager;
    @Mock private PackageManagerInternal mMockPackageManagerInternal;


    @Captor ArgumentCaptor<Bundle> mBundleCaptor;

    private PackageInfo mPackageInfo;
    AccountManagerService mAms;
    private TestInjector mTestInjector;
    private Context mContext;

    @Before
    public void setUp() throws Exception {
        MockitoAnnotations.initMocks(this);

        PropertyInvalidatedCache.disableForTestMode();

        when(mMockPackageManager.checkSignatures(anyInt(), anyInt()))
                    .thenReturn(PackageManager.SIGNATURE_MATCH);
        final UserInfo ui = new UserInfo(UserHandle.USER_SYSTEM, "user0", 0);
        when(mMockUserManager.getUserInfo(eq(ui.id))).thenReturn(ui);
        when(mMockContext.createPackageContextAsUser(
                 anyString(), anyInt(), any(UserHandle.class))).thenReturn(mMockContext);
        when(mMockContext.getPackageManager()).thenReturn(mMockPackageManager);

        mPackageInfo = new PackageInfo();
        mPackageInfo.signatures = new Signature[1];
        mPackageInfo.signatures[0] = new Signature(new byte[] {'a', 'b', 'c', 'd'});
        mPackageInfo.applicationInfo = new ApplicationInfo();
        mPackageInfo.applicationInfo.privateFlags = ApplicationInfo.PRIVATE_FLAG_PRIVILEGED;
        when(mMockPackageManager.getPackageInfo(anyString(), anyInt())).thenReturn(mPackageInfo);
        when(mMockPackageManager.getPackageInfoAsUser(
                        anyString(), anyInt(), anyInt())).thenReturn(mPackageInfo);
        when(mMockContext.getSystemService(Context.APP_OPS_SERVICE)).thenReturn(mMockAppOpsManager);
        when(mMockContext.getSystemService(Context.USER_SERVICE)).thenReturn(mMockUserManager);
        when(mMockContext.getSystemServiceName(AppOpsManager.class)).thenReturn(
                Context.APP_OPS_SERVICE);
        when(mMockContext.checkCallingOrSelfPermission(anyString())).thenReturn(
                PackageManager.PERMISSION_GRANTED);
        Bundle bundle = new Bundle();
        when(mMockUserManager.getUserRestrictions(any(UserHandle.class))).thenReturn(bundle);
        when(mMockContext.getSystemService(Context.DEVICE_POLICY_SERVICE)).thenReturn(
                mMockDevicePolicyManager);
        when(mMockAccountManagerResponse.asBinder()).thenReturn(mMockBinder);
        when(mMockPackageManagerInternal.hasSignatureCapability(anyInt(), anyInt(), anyInt()))
                .thenReturn(true);
        LocalServices.addService(PackageManagerInternal.class, mMockPackageManagerInternal);

        Context realTestContext = InstrumentationRegistry.getInstrumentation().getTargetContext();
        MyMockContext mockContext = new MyMockContext(realTestContext, mMockContext);
        mContext = mockContext;
        mTestInjector = new TestInjector(realTestContext, mockContext, mMockNotificationManager);
        mAms = new AccountManagerService(mTestInjector);
        doAnswer(invocation -> {
            final Intent intent = invocation.getArgument(0);
            final Bundle options = invocation.getArgument(3);
            if (AccountManager.LOGIN_ACCOUNTS_CHANGED_ACTION.endsWith(intent.getAction())) {
                final BroadcastOptions bOptions = new BroadcastOptions(options);
                assertEquals(BroadcastOptions.DELIVERY_GROUP_POLICY_MOST_RECENT,
                        bOptions.getDeliveryGroupPolicy());
            } else if (AccountManager.ACTION_ACCOUNT_REMOVED.equals(intent.getAction())) {
                final BroadcastOptions bOptions = new BroadcastOptions(options);
                assertEquals(BroadcastOptions.DELIVERY_GROUP_POLICY_MOST_RECENT,
                        bOptions.getDeliveryGroupPolicy());
                assertEquals(AccountManager.ACTION_ACCOUNT_REMOVED,
                        bOptions.getDeliveryGroupMatchingNamespaceFragment());
                assertEquals(intent.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) + "/"
                                + intent.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE),
                        bOptions.getDeliveryGroupMatchingKeyFragment());
            }
            return null;
        }).when(mMockContext).sendBroadcastAsUser(any(Intent.class), any(UserHandle.class),
                anyString(), any(Bundle.class));

        // Also unlock the cross-user target user so AMS initializes its cache/DB for it
        mAms.onUserUnlocked(newIntentForUser(getTargetUserId()));
    }

    @After
    public void tearDown() throws Exception {
        disableMockBinding();
        // Let async logging tasks finish, otherwise they may crash due to db being removed
        CountDownLatch cdl = new CountDownLatch(1);
        mAms.mHandler.post(() -> {
            cdl.countDown();
        });
        cdl.await(5, TimeUnit.SECONDS);

        LocalServices.removeServiceForTest(PackageManagerInternal.class);
    }

    private Context getContext() {
        return mContext;
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testHasFeaturesCrossUserWithoutPermissionThrowsException() throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        final CountDownLatch latch = new CountDownLatch(1);
        Response response = new Response(latch, mMockAccountManagerResponse);
        try {
            mAms.hasFeatures(
                    response,
                    AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                    AccountManagerServiceTestFixtures.ACCOUNT_FEATURES,
                    getTargetUserId(), // cross user target
                    "testPackage");
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testHasFeaturesCrossUser_withSingletonFlagDisabled_throws() throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        final CountDownLatch latch = new CountDownLatch(1);
        Response response = new Response(latch, mMockAccountManagerResponse);
        try {
            mAms.hasFeatures(
                    response,
                    AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                    AccountManagerServiceTestFixtures.ACCOUNT_FEATURES,
                    getTargetUserId(), // cross user target
                    "testPackage");
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testHasFeaturesCrossUser_withSingletonFlagEnabled_succeeds() throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        IAccountAuthenticator.Stub mockBinder = mock(IAccountAuthenticator.Stub.class);
        // Stub queryLocalInterface to return the mock binder directly, avoiding Proxy
        // creation in asInterface
        when(mockBinder.queryLocalInterface(anyString())).thenReturn(mockBinder);
        doAnswer(invocation -> {
            android.accounts.IAccountAuthenticatorResponse response = invocation.getArgument(0);
            Bundle result = new Bundle();
            result.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, true);
            response.onResult(result);
            return null;
        }).when(mockBinder).hasFeatures(any(), any(), any());
        enableMockBinding(mockBinder);

        final CountDownLatch latch = new CountDownLatch(1);
        Response response = new Response(latch, mMockAccountManagerResponse);
        mAms.hasFeatures(
                response,
                AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                AccountManagerServiceTestFixtures.ACCOUNT_FEATURES,
                getTargetUserId(), // cross user target
                "testPackage");
        waitForLatch(latch);
        verify(mMockAccountManagerResponse).onResult(mBundleCaptor.capture());
        Bundle result = mBundleCaptor.getValue();
        boolean hasFeatures = result.getBoolean(AccountManager.KEY_BOOLEAN_RESULT);
        assertTrue(hasFeatures);
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testGetAccountsAsUserCrossUserWithoutPermissionThrowsException() throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        try {
            mAms.getAccountsAsUser(
                    AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1,
                    getTargetUserId(), // cross user target
                    "testPackage");
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testGetAccountsAsUserCrossUser_withSingletonDisabled_throws() throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        try {
            mAms.getAccountsAsUser(
                    AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1,
                    getTargetUserId(), // cross user target
                    "testPackage");
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testGetAccountsAsUserCrossUser_withSingleton_succeeds() throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        Account[] accounts = mAms.getAccountsAsUser(
                AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1,
                getTargetUserId(), // cross user target
                "testPackage");
        assertNotNull(accounts);
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testGetAuthenticatorTypesCrossUserWithoutPermissionThrowsException()
            throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        try {
            mAms.getAuthenticatorTypes(getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testGetAuthenticatorTypesCrossUser_withSingletonFlagDisabled_throws()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        try {
            mAms.getAuthenticatorTypes(getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testGetAuthenticatorTypesCrossUser_withSingletonFlagEnabled_succeeds()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        // Should not throw exception.
        mAms.getAuthenticatorTypes(getTargetUserId()); // cross user target
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testFinishSessionAsUserCrossUserWithoutPermissionThrowsException()
            throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        final CountDownLatch latch = new CountDownLatch(1);
        Response response = new Response(latch, mMockAccountManagerResponse);
        try {
            mAms.finishSessionAsUser(
                    response,
                    createEncryptedSessionBundle(
                            AccountManagerServiceTestFixtures.ACCOUNT_NAME_SUCCESS),
                    /* expectActivityLaunch= */ false,
                    createAppBundle(),
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testFinishSessionAsUserCrossUser_withSingletonFlagDisabled_throws()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        final CountDownLatch latch = new CountDownLatch(1);
        Response response = new Response(latch, mMockAccountManagerResponse);
        try {
            mAms.finishSessionAsUser(
                    response,
                    createEncryptedSessionBundle(
                            AccountManagerServiceTestFixtures.ACCOUNT_NAME_SUCCESS),
                    /* expectActivityLaunch= */ false,
                    createAppBundle(),
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testFinishSessionAsUserCrossUser_withSingletonFlagEnabled_succeeds()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        final CountDownLatch latch = new CountDownLatch(1);
        Response response = new Response(latch, mMockAccountManagerResponse);
        mAms.finishSessionAsUser(
                response,
                createEncryptedSessionBundle(
                        AccountManagerServiceTestFixtures.ACCOUNT_NAME_SUCCESS),
                /* expectActivityLaunch= */ false,
                createAppBundle(),
                getTargetUserId()); // cross user target
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testAddAccountAsUserCrossUserWithoutPermissionThrowsException()
            throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        try {
            mAms.addAccountAsUser(
                    mMockAccountManagerResponse,
                    AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1,
                    /* authTokenType= */ null,
                    /* requiredFeatures= */ null,
                    /* expectActivityLaunch= */ false,
                    /* optionsIn= */ null,
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testAddAccountAsUserCrossUser_withSingletonFlagDisabled_throws()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        try {
            mAms.addAccountAsUser(
                    mMockAccountManagerResponse,
                    AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1,
                    /* authTokenType= */ null,
                    /* requiredFeatures= */ null,
                    /* expectActivityLaunch= */ false,
                    /* optionsIn= */ null,
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testAddAccountAsUserCrossUser_withSingletonFlagEnabled_succeeds()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        mAms.addAccountAsUser(
                mMockAccountManagerResponse,
                AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1,
                /* authTokenType= */ null,
                /* requiredFeatures= */ null,
                /* expectActivityLaunch= */ false,
                /* optionsIn= */ null,
                getTargetUserId()); // cross user target
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testRemoveAccountAsUserCrossUserWithoutPermissionThrowsException()
            throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        try {
            mAms.removeAccountAsUser(
                    mMockAccountManagerResponse,
                    AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                    /* expectActivityLaunch= */ false,
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testRemoveAccountAsUserCrossUser_withSingletonFlagDisabled_throws()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        try {
            mAms.removeAccountAsUser(
                    mMockAccountManagerResponse,
                    AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                    /* expectActivityLaunch= */ false,
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testRemoveAccountAsUserCrossUser_withSingletonFlagEnabled_succeeds()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        mAms.removeAccountAsUser(
                mMockAccountManagerResponse,
                AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                /* expectActivityLaunch= */ false,
                getTargetUserId()); // cross user target
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testConfirmCredentialsAsUserCrossUserWithoutPermissionThrowsException()
            throws Exception {
        unlockSystemUser();
        stubDenyCrossUserPermissions();

        try {
            mAms.confirmCredentialsAsUser(
                    mMockAccountManagerResponse,
                    AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                    /* options= */ null,
                    /* expectActivityLaunch= */ false,
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @DisableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testConfirmCredentialsAsUserCrossUser_withSingletonFlagDisabled_throws()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        try {
            mAms.confirmCredentialsAsUser(
                    mMockAccountManagerResponse,
                    AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                    /* options= */ null,
                    /* expectActivityLaunch= */ false,
                    getTargetUserId()); // cross user target
            fail("SecurityException expected. But no exception was thrown.");
        } catch (SecurityException e) {
            // expected
        }
    }

    @Test
    @EnableFlags(FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testConfirmCredentialsAsUserCrossUser_withSingletonFlagEnabled_succeeds()
            throws Exception {
        unlockSystemUser();
        stubAllowSingletonFallbackDenyOthers();

        mAms.confirmCredentialsAsUser(
                mMockAccountManagerResponse,
                AccountManagerServiceTestFixtures.ACCOUNT_SUCCESS,
                /* options= */ null,
                /* expectActivityLaunch= */ false,
                getTargetUserId()); // cross user target
    }

    private void enableMockBinding(IBinder mockBinder) {
        Context context = getContext();
        if (context instanceof MyMockContext) {
            MyMockContext mockContext = (MyMockContext) context;
            mockContext.mMockBinding = true;
            mockContext.mMockServiceBinder = mockBinder;
        }
    }

    private void disableMockBinding() {
        Context context = getContext();
        if (context instanceof MyMockContext) {
            MyMockContext mockContext = (MyMockContext) context;
            mockContext.mMockBinding = false;
            mockContext.mMockServiceBinder = null;
        }
    }

    private int getTargetUserId() {
        return UserHandle.myUserId() == UserHandle.USER_SYSTEM ? 10 : UserHandle.USER_SYSTEM;
    }

    private void stubDenyCrossUserPermissions() {
        when(mMockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
    }

    private void stubAllowSingletonFallbackDenyOthers() {
        when(mMockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS_FULL)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS)))
                .thenReturn(PackageManager.PERMISSION_DENIED);
        when(mMockContext.checkCallingOrSelfPermission(
                eq(android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON)))
                .thenReturn(PackageManager.PERMISSION_GRANTED);
    }

    void waitForLatch(CountDownLatch latch) {
        try {
            latch.await(LATCH_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            throw new IllegalStateException("Should not throw an InterruptedException", e);
        }
    }

    Bundle createEncryptedSessionBundle(final String accountName) {
        Bundle sessionBundle = new Bundle();
        sessionBundle.putString(AccountManagerServiceTestFixtures.KEY_ACCOUNT_NAME, accountName);
        sessionBundle.putString(
                AccountManagerServiceTestFixtures.SESSION_DATA_NAME_1,
                AccountManagerServiceTestFixtures.SESSION_DATA_VALUE_1);
        sessionBundle.putString(AccountManager.KEY_ACCOUNT_TYPE,
                AccountManagerServiceTestFixtures.ACCOUNT_TYPE_1);
        sessionBundle.putString(AccountManager.KEY_ANDROID_PACKAGE_NAME, "APCT.session.package");
        return encryptBundleWithCryptoHelper(sessionBundle);
    }

    private Bundle encryptBundleWithCryptoHelper(Bundle sessionBundle) {
        Bundle encryptedBundle = null;
        try {
            CryptoHelper cryptoHelper = CryptoHelper.getInstance();
            encryptedBundle = cryptoHelper.encryptBundle(sessionBundle);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt session bundle.", e);
        }
        return encryptedBundle;
    }

    Bundle createAppBundle() {
        Bundle appBundle = new Bundle();
        appBundle.putString(AccountManager.KEY_ANDROID_PACKAGE_NAME, "APCT.package");
        return appBundle;
    }

    void unlockSystemUser() {
        mAms.onUserUnlocked(newIntentForUser(UserHandle.USER_SYSTEM));
    }

    static Intent newIntentForUser(int userId) {
        Intent intent = new Intent();
        intent.putExtra(Intent.EXTRA_USER_HANDLE, userId);
        return intent;
    }

    static class MyMockContext extends MockContext {
        private Context mTestContext;
        private Context mMockContext;
        boolean mMockBinding = false;
        IBinder mMockServiceBinder = null;

        MyMockContext(Context testContext, Context mockContext) {
            this.mTestContext = testContext;
            this.mMockContext = mockContext;
        }

        @Override
        public int checkCallingOrSelfPermission(final String permission) {
            return mMockContext.checkCallingOrSelfPermission(permission);
        }

        @Override
        public boolean bindServiceAsUser(Intent service, ServiceConnection conn, int flags,
                UserHandle user) {
            if (mMockBinding) {
                conn.onServiceConnected(service.getComponent(), mMockServiceBinder);
                return true;
            }
            return mTestContext.bindServiceAsUser(service, conn, flags, user);
        }

        @Override
        public boolean bindServiceAsUser(Intent service, ServiceConnection conn,
                Context.BindServiceFlags flags, UserHandle user) {
            if (mMockBinding) {
                conn.onServiceConnected(service.getComponent(), mMockServiceBinder);
                return true;
            }
            return mTestContext.bindServiceAsUser(service, conn, flags, user);
        }

        @Override
        public void unbindService(ServiceConnection conn) {
            if (mMockBinding) {
                return;
            }
            mTestContext.unbindService(conn);
        }

        @Override
        public PackageManager getPackageManager() {
            return mMockContext.getPackageManager();
        }

        @Override
        public String getPackageName() {
            return mTestContext.getPackageName();
        }

        @Override
        public Object getSystemService(String name) {
            return mMockContext.getSystemService(name);
        }

        @Override
        public String getSystemServiceName(Class<?> serviceClass) {
            return mMockContext.getSystemServiceName(serviceClass);
        }

        @Override
        public void startActivityAsUser(Intent intent, UserHandle user) {
            mMockContext.startActivityAsUser(intent, user);
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver, IntentFilter filter) {
            return mMockContext.registerReceiver(receiver, filter,
                    Context.RECEIVER_EXPORTED_UNAUDITED);
        }

        @Override
        public Intent registerReceiverAsUser(BroadcastReceiver receiver, UserHandle user,
                IntentFilter filter, String broadcastPermission, Handler scheduler) {
            return mMockContext.registerReceiverAsUser(
                    receiver, user, filter, broadcastPermission, scheduler);
        }

        @Override
        public SQLiteDatabase openOrCreateDatabase(String file, int mode,
                SQLiteDatabase.CursorFactory factory, DatabaseErrorHandler errorHandler) {
            return mTestContext.openOrCreateDatabase(file, mode, factory, errorHandler);
        }

        @Override
        public File getDatabasePath(String name) {
            return mTestContext.getDatabasePath(name);
        }

        @Override
        public Resources getResources() {
            Resources mockResources = mock(Resources.class);
            // config_canRemoveFirstAccount = true
            when(mockResources.getBoolean(anyInt())).thenReturn(true);
            return mockResources;
        }

        @Override
        public ContentResolver getContentResolver() {
            return mock(ContentResolver.class);
        }

        @Override
        public void sendBroadcastAsUser(Intent intent, UserHandle user) {
            sendBroadcastAsUser(intent, user, null, null);
        }

        @Override
        public void sendBroadcastAsUser(Intent intent, UserHandle user, String receiverPermission,
                Bundle options) {
            mMockContext.sendBroadcastAsUser(intent, user, receiverPermission, options);
        }

        @Override
        public Intent registerReceiver(BroadcastReceiver receiver,
                IntentFilter filter, String broadcastPermission, Handler scheduler) {
            return mMockContext.registerReceiver(receiver, filter, broadcastPermission, scheduler);
        }

        @Override
        public String getOpPackageName() {
            return mMockContext.getOpPackageName();
        }

        @Override
        public Context createPackageContextAsUser(String packageName, int flags, UserHandle user)
                throws PackageManager.NameNotFoundException {
            return mMockContext.createPackageContextAsUser(packageName, flags, user);
        }
    }

    static class TestAccountAuthenticatorCache extends AccountAuthenticatorCache {
        public TestAccountAuthenticatorCache(Context realContext) {
            super(realContext);
        }

        @Override
        protected List<ResolveInfo> queryIntentServices(int userId) {
            return super.queryIntentServices(0); // redirect to user 0
        }

        @Override
        protected File getUserSystemDirectory(int userId) {
            return new File(mContext.getCacheDir(), "authenticator");
        }
    }

    static class TestInjector extends AccountManagerService.Injector {
        private Context mRealContext;
        private INotificationManager mMockNotificationManager;
        TestInjector(Context realContext,
                Context mockContext,
                INotificationManager mockNotificationManager) {
            super(mockContext);
            mRealContext = realContext;
            mMockNotificationManager = mockNotificationManager;
        }

        @Override
        Looper getMessageHandlerLooper() {
            return Looper.getMainLooper();
        }

        @Override
        void addLocalService(AccountManagerInternal service) {
        }

        @Override
        IAccountAuthenticatorCache getAccountAuthenticatorCache() {
            return new TestAccountAuthenticatorCache(mRealContext);
        }

        @Override
        protected String getCeDatabaseName(int userId) {
            return new File(mRealContext.getCacheDir(), CE_DB).getPath();
        }

        @Override
        protected String getDeDatabaseName(int userId) {
            return new File(mRealContext.getCacheDir(), DE_DB).getPath();
        }

        @Override
        String getPreNDatabaseName(int userId) {
            return new File(mRealContext.getCacheDir(), PREN_DB).getPath();
        }

        @Override
        INotificationManager getNotificationManager() {
            return mMockNotificationManager;
        }
    }

    static class Response extends IAccountManagerResponse.Stub {
        private final CountDownLatch mLatch;
        private final IAccountManagerResponse mResponse;

        public Response(CountDownLatch latch, IAccountManagerResponse response) {
            mLatch = latch;
            mResponse = response;
        }

        @Override
        public void onResult(Bundle bundle) {
            try {
                mResponse.onResult(bundle);
            } catch (RemoteException e) {
                // Ignore
            } finally {
                mLatch.countDown();
            }
        }

        @Override
        public void onError(int errorCode, String errorMessage) {
            try {
                mResponse.onError(errorCode, errorMessage);
            } catch (RemoteException e) {
                // Ignore
            } finally {
                mLatch.countDown();
            }
        }
    }
}
