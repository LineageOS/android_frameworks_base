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

package com.android.server.content;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import static org.junit.Assert.assertEquals;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import android.accounts.AccountManagerInternal;
import android.app.ActivityManagerInternal;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.database.IContentObserver;
import android.net.Uri;
import android.os.UserHandle;

import android.util.StatsEvent;
import android.util.StatsLog;
import android.util.StatsEventTestUtils;
import com.android.internal.util.FrameworkStatsLog;

import com.android.modules.utils.testing.ExtendedMockitoRule;
import com.android.os.AtomsProto.Atom;
import org.mockito.ArgumentCaptor;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;
import com.android.server.pm.permission.LegacyPermissionManagerInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ContentServiceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Rule
    public ExtendedMockitoRule mExtendedMockitoRule =
            new ExtendedMockitoRule.Builder(this).mockStatic(StatsLog.class).build();

    private Context mContext;
    private ContentService mContentService;
    private LegacyPermissionManagerInternal mLegacyPermissionManagerInternal;
    private AccountManagerInternal mAccountManagerInternal;
    private ActivityManagerInternal mActivityManagerInternal;

    @Before
    public void setUp() {
        mContext = spy(InstrumentationRegistry.getContext());

        mLegacyPermissionManagerInternal = mock(LegacyPermissionManagerInternal.class);
        mAccountManagerInternal = mock(AccountManagerInternal.class);
        mActivityManagerInternal = mock(ActivityManagerInternal.class);

        LocalServices.removeServiceForTest(LegacyPermissionManagerInternal.class);
        LocalServices.addService(
                LegacyPermissionManagerInternal.class, mLegacyPermissionManagerInternal);

        LocalServices.removeServiceForTest(AccountManagerInternal.class);
        LocalServices.addService(AccountManagerInternal.class, mAccountManagerInternal);

        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
        LocalServices.addService(ActivityManagerInternal.class, mActivityManagerInternal);

        mContentService = new ContentService(mContext, false);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(LegacyPermissionManagerInternal.class);
        LocalServices.removeServiceForTest(AccountManagerInternal.class);
        LocalServices.removeServiceForTest(ActivityManagerInternal.class);
    }

    @Test
    @DisableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testRegisterContentObserver_userAll_flagDisabled_iauSingletonDenied() {
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);

        IContentObserver observer = mock(IContentObserver.class);
        try {
            mContentService.registerContentObserver(
                    Uri.parse("content://authority"), true, observer, UserHandle.USER_ALL, 0);
            org.junit.Assert.fail("Expected SecurityException");
        } catch (SecurityException expected) {
            // expected
        }
    }

    @Test
    @EnableFlags(android.multiuser.Flags.FLAG_SINGLETON_PROCESS_PERMISSION_FEATURE)
    public void testRegisterContentObserver_userAll_flagEnabled_iauSingletonGranted() {
        doReturn(PackageManager.PERMISSION_DENIED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_FULL);
        doReturn(PackageManager.PERMISSION_GRANTED).when(mContext)
                .checkCallingOrSelfPermission(
                        android.Manifest.permission.INTERACT_ACROSS_USERS_SINGLETON);

        IContentObserver observer = mock(IContentObserver.class);
        try {
            mContentService.registerContentObserver(
                    Uri.parse("content://authority"), true, observer, UserHandle.USER_ALL, 0);
        } catch (SecurityException e) {
            org.junit.Assert.fail("Should not throw SecurityException: " + e.getMessage());
        } catch (NullPointerException | IllegalArgumentException e) {
            // Accept other downstream exceptions as long as permission check was bypassed
        }
    }

    @Test
    @EnableFlags(com.android.server.signalcollector.flags.Flags
            .FLAG_CONTENT_OBSERVER_SIGNAL_COLLECTOR)
    public void testNotifyChange_logsNotifyChangeCallReportedAtom() throws Exception {
        PackageManager pm = mock(PackageManager.class);
        doReturn(pm).when(mContext).getPackageManager();

        ProviderInfo providerInfo = new ProviderInfo();
        providerInfo.packageName = "com.mock.package";
        doReturn(providerInfo).when(pm).resolveContentProviderAsUser(
                anyString(), anyInt(), anyInt());

        SyncManager syncManager = mock(SyncManager.class);
        mContentService.setSyncManager(syncManager);

        registerContentObserverForTest("content://authority/foo/bar",
                /* notifyForDescendants= */ false);
        registerContentObserverForTest("content://authority/foo",
                /* notifyForDescendants= */ true);
        registerContentObserverForTest("content://authority/foo",
                /* notifyForDescendants= */ false);
        registerContentObserverForTest("content://authority/bar",
                /* notifyForDescendants= */ true);

        Uri[] uris = new Uri[]{Uri.parse("content://authority/foo/bar")};

        mContentService.notifyChange(
                uris,
                /* observer= */ null,
                /* observerWantsSelfNotifications= */ false,
                /* flags= */ 0,
                UserHandle.getCallingUserId(),
                /* targetSdkVersion= */ 30,
                "packageName"
        );

        ArgumentCaptor<StatsEvent> statsEventCaptor =
                ArgumentCaptor.forClass(StatsEvent.class);
        verify(() -> StatsLog.write(statsEventCaptor.capture()));

        StatsEvent expectedEvent = StatsEvent.newBuilder()
                .setAtomId(FrameworkStatsLog.NOTIFY_CHANGE_CALL_REPORTED)
                .writeInt(android.os.Binder.getCallingUid())
                .writeInt(1) // num_uris
                .writeInt(2) // observer_count
                .build();

        Atom expectedAtom = StatsEventTestUtils.convertToAtom(expectedEvent);
        Atom actualAtom = StatsEventTestUtils.convertToAtom(statsEventCaptor.getValue());

        assertEquals(expectedAtom, actualAtom);
    }

    private void registerContentObserverForTest(String uriStr, boolean notifyForDescendants) {
        Uri uri = Uri.parse(uriStr);

        IContentObserver observer = mock(IContentObserver.class);
        android.os.IBinder binder = mock(android.os.IBinder.class);
        doReturn(binder).when(observer).asBinder();

        mContentService.registerContentObserver(
                uri,
                notifyForDescendants,
                observer,
                UserHandle.getCallingUserId(),
                /* targetSdkVersion= */ 30
        );
    }
}
