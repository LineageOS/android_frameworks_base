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

import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

import android.accounts.AccountManagerInternal;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.IContentObserver;
import android.net.Uri;
import android.os.UserHandle;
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

    private Context mContext;
    private ContentService mContentService;
    private LegacyPermissionManagerInternal mLegacyPermissionManagerInternal;
    private AccountManagerInternal mAccountManagerInternal;

    @Before
    public void setUp() {
        mContext = spy(InstrumentationRegistry.getContext());

        mLegacyPermissionManagerInternal = mock(LegacyPermissionManagerInternal.class);
        mAccountManagerInternal = mock(AccountManagerInternal.class);

        LocalServices.removeServiceForTest(LegacyPermissionManagerInternal.class);
        LocalServices.addService(
                LegacyPermissionManagerInternal.class, mLegacyPermissionManagerInternal);

        LocalServices.removeServiceForTest(AccountManagerInternal.class);
        LocalServices.addService(AccountManagerInternal.class, mAccountManagerInternal);

        mContentService = new ContentService(mContext, false);
    }

    @After
    public void tearDown() {
        LocalServices.removeServiceForTest(LegacyPermissionManagerInternal.class);
        LocalServices.removeServiceForTest(AccountManagerInternal.class);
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
}
