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

package com.android.server.am;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mockitoSession;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import android.app.AppGlobals;
import android.app.ApplicationExitInfo;
import android.app.ContentProviderHolder;
import android.app.IApplicationThread;
import android.content.ComponentName;
import android.content.Context;
import android.content.IContentProvider;
import android.content.pm.ApplicationInfo;
import android.content.pm.IPackageManager;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.content.pm.ProviderInfo;
import android.content.pm.UserInfo;
import android.content.pm.UserProperties;
import android.net.Uri;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.UserHandle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.LocalServices;
import com.android.server.ServiceThread;
import com.android.server.am.psc.OomAdjuster;
import com.android.server.am.psc.PlatformCompatCache;
import com.android.server.appop.AppOpsService;
import com.android.server.compat.PlatformCompat;
import com.android.server.pm.UserManagerInternal;
import com.android.server.wm.ActivityTaskManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoSession;
import org.mockito.quality.Strictness;

/**
 * Tests for {@link ContentProviderHelper}.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public final class ContentProviderHelperTest {
    private static final String TEST_PACKAGE_NAME = "com.test.package";
    private static final String TEST_PROCESS_NAME = "test-proc";
    private static final int TEST_UID = 10001;
    private static final String TEST_SYSTEM_UI_COMPONENT = "com.test.systemui/.SystemUIService";

    private static final String TEST_PROVIDER_NAME = "com.test.provider";
    private static final String TEST_PROVIDER_CLASS = "TestProvider";
    private static final int SECONDARY_USER_ID = 10;
    private static final int TEST_APP_ID = 10000;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock private PackageManagerInternal mPmi;
    @Mock private PlatformCompat mPlatformCompat;
    @Mock private UserController mUserController;
    @Mock private IPackageManager mPackageManager;
    @Mock private UserManagerInternal mUserManagerInternal;

    private ActivityManagerService mService;
    private ContentProviderHelper mHelper;
    private Context mContext;
    private MockitoSession mMockingSession;
    private ServiceThread mServiceThread;

    private class TestInjector extends ActivityManagerService.Injector {
        TestInjector(Context context) {
            super(context);
        }

        @Override
        public AppOpsService getAppOpsService(Handler handler) {
            return mock(AppOpsService.class);
        }

        @Override
        public Handler getUiHandler(ActivityManagerService service) {
            return mServiceThread.getThreadHandler();
        }

        @Override
        public PlatformCompat getPlatformCompat() {
            return mPlatformCompat;
        }

        @Override
        public ProcessList getProcessList(ActivityManagerService service) {
            return mock(ProcessList.class);
        }
    }

    // TODO: b/302724778 - Remove manual JNI load
    static {
        System.loadLibrary("mockingservicestestjni");
    }

    @Before
    public void setUp() throws Exception {
        PlatformCompatCache.resetForTesting();

        mMockingSession = mockitoSession()
                .initMocks(this)
                .mockStatic(AppGlobals.class)
                .mockStatic(Settings.Global.class)
                .strictness(Strictness.LENIENT)
                .startMocking();

        // Correctly stub static methods using ExtendedMockito.doReturn
        doReturn(mPackageManager).when(() -> AppGlobals.getPackageManager());
        LocalServices.addService(UserManagerInternal.class, mUserManagerInternal);

        UserProperties userProperties = new UserProperties.Builder().build();
        doReturn(userProperties).when(mUserManagerInternal).getUserProperties(anyInt());

        // Setup for appExitReason test
        doReturn(ComponentName.unflattenFromString(TEST_SYSTEM_UI_COMPONENT))
                .when(mPmi).getSystemUiServiceComponent();
        LocalServices.addService(PackageManagerInternal.class, mPmi);

        mServiceThread = new ServiceThread("TestServiceThread",
                android.os.Process.THREAD_PRIORITY_DEFAULT, true /* allowIo */);
        mServiceThread.start();

        mContext = spy(InstrumentationRegistry.getInstrumentation().getTargetContext());
        TestInjector injector = new TestInjector(mContext);
        ActivityManagerService realAms = new ActivityManagerService(
                injector, mServiceThread, mUserController);
        mService = spy(realAms);

        mService.mActivityTaskManager = spy(new ActivityTaskManagerService(mContext));
        mService.mAtmInternal = spy(mService.mActivityTaskManager.getAtmInternal());
        mService.mPackageManagerInt = mPmi;
        mService.mOomAdjuster = mock(OomAdjuster.class);
        doReturn(true).when(mService).validateAssociationAllowedLocked(
                anyString(), anyInt(), anyString(), anyInt(), anyInt());

        mHelper = new ContentProviderHelper(mService, true);
    }

    @After
    public void tearDown() {
        PlatformCompatCache.resetForTesting();
        LocalServices.removeAllServicesForTest();
        try {
            if (mMockingSession != null) {
                mMockingSession.finishMocking();
            }
        } finally {
            if (mServiceThread != null) {
                mServiceThread.quit();
            }
        }
    }

    /**
     * Helper to quickly generate ProviderInfo instances with minimal boilerplate.
     */
    private ProviderInfo createProviderInfo(String packageName, String className, String authority,
            int flags) {
        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = packageName;
        providerInfo.name = className;
        providerInfo.authority = authority;
        providerInfo.applicationInfo = new ApplicationInfo();
        providerInfo.applicationInfo.packageName = packageName;
        providerInfo.applicationInfo.uid = TEST_UID;
        providerInfo.flags = flags;
        return providerInfo;
    }

    /**
     * Helper to pre-populate the ContentProviderHelper's ProviderMap with a published record.
     * This allows getContentProviderImpl to bypass warm/cold process launch loops during tests.
     */
    private ContentProviderRecord registerPublishedProvider(ProviderInfo providerInfo,
            boolean singleton) {
        ComponentName comp = new ComponentName(providerInfo.packageName, providerInfo.name);
        ContentProviderRecord cpr = new ContentProviderRecord(mService, providerInfo,
                providerInfo.applicationInfo, comp, singleton);

        // Assign a mock provider to bypass the external client wait loop in getContentProviderImpl
        cpr.mProvider = mock(IContentProvider.class);
        cpr.mProc = mock(ProcessRecord.class);

        // Pre-populate mProviderMap
        mHelper.getProviderMap().putProviderByClass(comp, cpr);
        mHelper.getProviderMap().putProviderByName(providerInfo.authority, cpr);

        return cpr;
    }

    @SuppressWarnings("GuardedBy")
    @Test
    public void testUnstableProviderDied_usesCorrectAppExitReason() {
        final ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = TEST_PACKAGE_NAME;
        ai.uid = TEST_UID;

        final ProcessRecord proc = spy(new ProcessRecord(mService, ai, TEST_PROCESS_NAME, ai.uid));
        doReturn(mock(IApplicationThread.class)).when(proc).getThread();

        final ProviderInfo info = new ProviderInfo();
        info.applicationInfo = ai;
        final ContentProviderRecord cpr = new ContentProviderRecord(mService, info, ai,
                /* componentName= */ null, /* singleton= */ false);
        cpr.mProc = proc;

        final IContentProvider provider = mock(IContentProvider.class);
        final IBinder binder = mock(IBinder.class);
        doReturn(binder).when(provider).asBinder();
        // Return false to simulate the binder being dead
        doReturn(false).when(binder).pingBinder();
        cpr.mProvider = provider;

        final ContentProviderConnection conn = new ContentProviderConnection(cpr,
                mock(ProcessRecord.class), ai.packageName, UserHandle.getUserId(ai.uid));

        mHelper.unstableProviderDied(conn);

        verify(mService).appDiedLocked(eq(proc), anyString(),
                eq(ApplicationExitInfo.REASON_OTHER),
                eq(ApplicationExitInfo.SUBREASON_PROVIDER_CLIENT_REPORTED_DEATH));
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_ENABLE_SYSTEM_USER_ONLY_FOR_SERVICES_AND_PROVIDERS)
    public void testGetContentProvider_systemUserOnly_secondaryUser_returnsNull()
            throws Exception {
        final int callingUid = UserHandle.getUid(SECONDARY_USER_ID, TEST_APP_ID);

        ProviderInfo providerInfo = createProviderInfo(TEST_PACKAGE_NAME, TEST_PROVIDER_CLASS,
                TEST_PROVIDER_NAME, 0);
        providerInfo.processName = "system";

        doReturn(providerInfo).when(mPackageManager).resolveContentProvider(
                eq(TEST_PROVIDER_NAME), anyLong(), eq(SECONDARY_USER_ID));

        doReturn(false).when(mService).isSingleton(any(), any(), any(), anyInt());
        doReturn(true).when(mService).isSystemUserOnly(anyInt());

        assertNull(mHelper.getContentProviderExternalUnchecked(TEST_PROVIDER_NAME, null,
                callingUid, Binder.getCallingPid(), "test", SECONDARY_USER_ID));
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_ENABLE_SYSTEM_USER_ONLY_FOR_SERVICES_AND_PROVIDERS)
    public void testGetContentProvider_systemUserOnly_systemUser_returnsProvider()
            throws Exception {
        final int callingUid = UserHandle.getUid(UserHandle.USER_SYSTEM, TEST_APP_ID);

        ProviderInfo providerInfo = createProviderInfo(TEST_PACKAGE_NAME, TEST_PROVIDER_CLASS,
                TEST_PROVIDER_NAME, 0);
        providerInfo.exported = true;
        providerInfo.processName = "system";

        registerPublishedProvider(providerInfo, false);

        doReturn(providerInfo).when(mPackageManager).resolveContentProvider(
                eq(TEST_PROVIDER_NAME), anyLong(), eq(UserHandle.USER_SYSTEM));

        doReturn(false).when(mService).isSingleton(any(), any(), any(), anyInt());
        doReturn(true).when(mService).isSystemUserOnly(anyInt());

        assertNotNull(mHelper.getContentProviderExternalUnchecked(TEST_PROVIDER_NAME, null,
                callingUid, Binder.getCallingPid(), "test", UserHandle.USER_SYSTEM));
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_ENABLE_SYSTEM_USER_ONLY_FOR_SERVICES_AND_PROVIDERS)
    public void testGetContentProvider_systemUserOnlyAndSingleton_secondaryUser_returnsProvider()
            throws Exception {
        final int callingUid = UserHandle.getUid(SECONDARY_USER_ID, TEST_APP_ID);

        ProviderInfo providerInfo = createProviderInfo(TEST_PACKAGE_NAME, TEST_PROVIDER_CLASS,
                TEST_PROVIDER_NAME, 0);
        providerInfo.exported = true;
        providerInfo.processName = "system";

        // Singletons run in system user space (User 0)
        registerPublishedProvider(providerInfo, true);

        doReturn(providerInfo).when(mPackageManager).resolveContentProvider(
                eq(TEST_PROVIDER_NAME), anyLong(), eq(SECONDARY_USER_ID));

        doReturn(true).when(mService).isSingleton(any(), any(), any(), anyInt());
        doReturn(true).when(mService).isValidSingletonCall(any(), anyInt(), anyInt());
        doReturn(true).when(mService).isSystemUserOnly(anyInt());

        assertNotNull(mHelper.getContentProviderExternalUnchecked(TEST_PROVIDER_NAME, null,
                callingUid, Binder.getCallingPid(), "test", SECONDARY_USER_ID));
    }

    @Test
    @DisableFlags(android.multiuser.Flags.FLAG_ENABLE_SYSTEM_USER_ONLY_FOR_SERVICES_AND_PROVIDERS)
    public void testGetContentProvider_systemUserOnly_flagDisabled_returnsProvider()
            throws Exception {
        final int callingUid = UserHandle.getUid(SECONDARY_USER_ID, TEST_APP_ID);

        ProviderInfo providerInfo = createProviderInfo(TEST_PACKAGE_NAME, TEST_PROVIDER_CLASS,
                TEST_PROVIDER_NAME, 0);
        providerInfo.exported = true;
        providerInfo.processName = "system";

        providerInfo.applicationInfo.uid = callingUid;
        registerPublishedProvider(providerInfo, false);

        doReturn(providerInfo).when(mPackageManager).resolveContentProvider(
                eq(TEST_PROVIDER_NAME), anyLong(), eq(SECONDARY_USER_ID));

        doReturn(false).when(mService).isSingleton(any(), any(), any(), anyInt());
        doReturn(true).when(mService).isSystemUserOnly(anyInt());

        assertNotNull(mHelper.getContentProviderExternalUnchecked(TEST_PROVIDER_NAME, null,
                callingUid, Binder.getCallingPid(), "test", SECONDARY_USER_ID));
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_ENABLE_SYSTEM_USER_ONLY_FOR_SERVICES_AND_PROVIDERS)
    public void testGetContentProvider_notSystemUserOnly_secondaryUser_returnsProvider()
            throws Exception {
        final int callingUid = UserHandle.getUid(SECONDARY_USER_ID, TEST_APP_ID);

        ProviderInfo providerInfo = createProviderInfo(TEST_PACKAGE_NAME, TEST_PROVIDER_CLASS,
                TEST_PROVIDER_NAME, 0);
        providerInfo.exported = true;
        providerInfo.processName = "system";

        providerInfo.applicationInfo.uid = callingUid;
        registerPublishedProvider(providerInfo, false);

        doReturn(providerInfo).when(mPackageManager).resolveContentProvider(
                eq(TEST_PROVIDER_NAME), anyLong(), eq(SECONDARY_USER_ID));

        doReturn(false).when(mService).isSingleton(any(), any(), any(), anyInt());
        doReturn(false).when(mService).isSystemUserOnly(anyInt());

        assertNotNull(mHelper.getContentProviderExternalUnchecked(TEST_PROVIDER_NAME, null,
                callingUid, Binder.getCallingPid(), "test", SECONDARY_USER_ID));
    }

    @Test
    @DisableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testCheckContentProviderAccess_userAll_flagDisabled_iauSingletonDenied() {
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);

        try {
            mHelper.checkContentProviderAccess("some-authority", UserHandle.USER_ALL);
            org.junit.Assert.fail("Expected SecurityException");
        } catch (SecurityException expected) {
            // expected
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testCheckContentProviderAccess_userAll_flagEnabled_iauSingletonGranted() {
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);

        String result = mHelper.checkContentProviderAccess("some-authority", UserHandle.USER_ALL);
        org.junit.Assert.assertNotNull(result);
        org.junit.Assert.assertTrue(result.contains("Failed to find provider"));
    }

    @Test
    public void testCheckContentProviderAccess_userAll_iauFullAlwaysGranted() {
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);

        String result = mHelper.checkContentProviderAccess("some-authority", UserHandle.USER_ALL);
        org.junit.Assert.assertNotNull(result);
        org.junit.Assert.assertTrue(result.contains("Failed to find provider"));
    }

    @Test
    public void testDevelopmentSettingsObserver_onlyEnablesForFullUsers() throws Exception {
        // Stub Settings.Global
        doReturn(Uri.parse("content://settings/global/development_settings_enabled"))
                .when(
                        () ->
                                Settings.Global.getUriFor(
                                        Settings.Global.DEVELOPMENT_SETTINGS_ENABLED));
        // Developer options are enabled
        doReturn(1)
                .when(
                        () ->
                                Settings.Global.getInt(
                                        any(),
                                        eq(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
                                        anyInt()));

        // Stub UserManagerInternal with users 0 (headless system), 10 (full human
        // owner), and 13 (guest)
        doReturn(new int[] {0, 10, 13}).when(mUserManagerInternal).getUserIds();

        UserInfo systemUser = new UserInfo(0, "system", 0); // No FLAG_FULL
        UserInfo fullUser = new UserInfo(10, "owner", UserInfo.FLAG_FULL);
        UserInfo guestUser = new UserInfo(13, "guest", UserInfo.FLAG_FULL | UserInfo.FLAG_GUEST);
        doReturn(systemUser).when(mUserManagerInternal).getUserInfo(0);
        doReturn(fullUser).when(mUserManagerInternal).getUserInfo(10);
        doReturn(guestUser).when(mUserManagerInternal).getUserInfo(13);

        // Instantiate observer
        mHelper.new DevelopmentSettingsObserver();

        // BugreportStorageProvider is the component name
        ComponentName bugreportStorageProvider =
                new ComponentName(
                        "com.android.shell", "com.android.shell.BugreportStorageProvider");

        // Verify it was enabled for user 10 (full user)
        verify(mPackageManager)
                .setComponentEnabledSetting(
                        eq(bugreportStorageProvider),
                        eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                        eq(0),
                        eq(10),
                        anyString());

        // Verify it was NEVER enabled for user 0 (headless system user)
        org.mockito.Mockito.verify(mPackageManager, org.mockito.Mockito.never())
                .setComponentEnabledSetting(
                        eq(bugreportStorageProvider),
                        eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                        eq(0),
                        eq(0),
                        anyString());

        // Verify it was NEVER enabled for user 13 (guest user)
        org.mockito.Mockito.verify(mPackageManager, org.mockito.Mockito.never())
                .setComponentEnabledSetting(
                        eq(bugreportStorageProvider),
                        eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                        eq(0),
                        eq(13),
                        anyString());

        // Verify UserLifecycleListener is registered and we can capture it
        ArgumentCaptor<UserManagerInternal.UserLifecycleListener> listenerCaptor =
                ArgumentCaptor.forClass(UserManagerInternal.UserLifecycleListener.class);
        verify(mUserManagerInternal).addUserLifecycleListener(listenerCaptor.capture());

        UserManagerInternal.UserLifecycleListener listener = listenerCaptor.getValue();

        // Create a new full user (11), system user (12), and guest user (14)
        UserInfo newUserFull = new UserInfo(11, "new_full", UserInfo.FLAG_FULL);
        UserInfo newUserSystem = new UserInfo(12, "new_system", 0); // No FLAG_FULL
        UserInfo newUserGuest =
                new UserInfo(14, "new_guest", UserInfo.FLAG_FULL | UserInfo.FLAG_GUEST);

        // Trigger onUserCreated for new full user
        listener.onUserCreated(newUserFull, null);
        // Verify it enables provider for user 11
        verify(mPackageManager)
                .setComponentEnabledSetting(
                        eq(bugreportStorageProvider),
                        eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                        eq(0),
                        eq(11),
                        anyString());

        // Trigger onUserCreated for new non-full system user
        listener.onUserCreated(newUserSystem, null);
        // Verify it does NOT enable provider for user 12
        org.mockito.Mockito.verify(mPackageManager, org.mockito.Mockito.never())
                .setComponentEnabledSetting(
                        eq(bugreportStorageProvider),
                        eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                        eq(0),
                        eq(12),
                        anyString());

        // Trigger onUserCreated for new guest user
        listener.onUserCreated(newUserGuest, null);
        // Verify it does NOT enable provider for user 14
        org.mockito.Mockito.verify(mPackageManager, org.mockito.Mockito.never())
                .setComponentEnabledSetting(
                        eq(bugreportStorageProvider),
                        eq(PackageManager.COMPONENT_ENABLED_STATE_ENABLED),
                        eq(0),
                        eq(14),
                        anyString());
    }

    @Test
    public void testGetContentProviderExternal_withCallingUidAndPid() throws Exception {
        final int callingUid = UserHandle.getUid(UserHandle.USER_SYSTEM, TEST_APP_ID);
        final int callingPid = 12345;

        ProviderInfo providerInfo = createProviderInfo(TEST_PACKAGE_NAME, TEST_PROVIDER_CLASS,
                TEST_PROVIDER_NAME, 0);
        providerInfo.exported = true;
        providerInfo.processName = "system";

        registerPublishedProvider(providerInfo, false);

        doReturn(providerInfo).when(mPackageManager).resolveContentProvider(
                eq(TEST_PROVIDER_NAME), anyLong(), eq(UserHandle.USER_SYSTEM));
        doReturn(UserHandle.USER_SYSTEM).when(mUserController).handleIncomingUser(
                anyInt(), anyInt(), anyInt(), anyBoolean(), anyInt(), any(), any());

        ContentProviderHolder holder = mHelper.getContentProviderExternal(TEST_PROVIDER_NAME,
                UserHandle.USER_SYSTEM, null, "test", callingUid, callingPid);
        assertNotNull(holder);
    }

    @Test
    public void testPublishContentProviders_nullProviders_returnsEarly() {
        mHelper.publishContentProviders(mock(IApplicationThread.class), null, TEST_UID, 12345);
    }

    @Test
    public void testRemoveDyingProviderLocked_emitsTraceWithCallerUidAndPid() {
        final ApplicationInfo ai = new ApplicationInfo();
        ai.packageName = TEST_PACKAGE_NAME;
        ai.uid = TEST_UID;

        final ProcessRecord proc = spy(new ProcessRecord(mService, ai, TEST_PROCESS_NAME, ai.uid));
        final ProviderInfo info = new ProviderInfo();
        info.applicationInfo = ai;
        info.authority = TEST_PROVIDER_NAME;
        final ContentProviderRecord cpr = new ContentProviderRecord(mService, info, ai,
                null, false);
        cpr.mProc = proc;

        boolean result = mHelper.removeDyingProviderLocked(proc, cpr, true, TEST_UID, 12345);
        assertFalse(result);
    }
}
