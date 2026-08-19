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

package com.android.server.trust.crossdevice.primary;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.Manifest;
import android.app.trust.crossdevice.ICrossDeviceTrustManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.IBinder;
import android.os.UserHandle;
import android.os.test.FakePermissionEnforcer;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link CrossDeviceTrustManagerService}. */
@RunWith(AndroidJUnit4.class)
public class CrossDeviceTrustManagerServiceTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private FakePermissionEnforcer mFakePermissionEnforcer;
    private CrossDeviceTrustManagerService mService;

    @Before
    public void setUp() throws Exception {
        mContext = ApplicationProvider.getApplicationContext();
        mFakePermissionEnforcer = new FakePermissionEnforcer();
        mFakePermissionEnforcer.grant(Manifest.permission.MANAGE_CROSS_DEVICE_TRUST);
        mService = new CrossDeviceTrustManagerService(mContext, mFakePermissionEnforcer);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testEnrollAndUnenroll() throws Exception {
        IBinder binder = mService.getBinderService();
        assertNotNull(binder);
        ICrossDeviceTrustManager manager = ICrossDeviceTrustManager.Stub.asInterface(binder);
        manager.enroll(mContext.getUserId(), 100);
        manager.unenroll(mContext.getUserId(), 100);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testEnrollAndUnenroll_anotherUser_throwsSecurityException() throws Exception {
        IBinder binder = mService.getBinderService();
        assertNotNull(binder);
        ICrossDeviceTrustManager manager = ICrossDeviceTrustManager.Stub.asInterface(binder);
        int otherUserId = mContext.getUserId() + 10;

        assertThrows(SecurityException.class, () -> manager.enroll(otherUserId, 100));
        assertThrows(SecurityException.class, () -> manager.unenroll(otherUserId, 100));
    }

    // TODO(b/521418695): Miss a test case that the caller has the INTERACT_ACROSS_USERS_FULL
    // permission should be able to call enroll/unenroll for other users. Currently I don't
    // have a way to grant this permission to the caller in unit tests.

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testEnrollAndUnenroll_nullUser_throwsSecurityException() throws Exception {
        IBinder binder = mService.getBinderService();
        assertNotNull(binder);
        ICrossDeviceTrustManager manager = ICrossDeviceTrustManager.Stub.asInterface(binder);

        assertThrows(SecurityException.class, () -> manager.enroll(UserHandle.USER_NULL, 100));
        assertThrows(SecurityException.class, () -> manager.unenroll(UserHandle.USER_NULL, 100));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testEnrollAndUnenroll_withoutPermission_throwsSecurityException() throws Exception {
        mFakePermissionEnforcer.revoke(Manifest.permission.MANAGE_CROSS_DEVICE_TRUST);
        IBinder binder = mService.getBinderService();
        assertNotNull(binder);
        ICrossDeviceTrustManager manager = ICrossDeviceTrustManager.Stub.asInterface(binder);

        assertThrows(SecurityException.class, () -> manager.enroll(mContext.getUserId(), 100));
        assertThrows(SecurityException.class, () -> manager.unenroll(mContext.getUserId(), 100));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testEnroll_withoutPermission_throwsSecurityException() throws Exception {
        mFakePermissionEnforcer.revoke(Manifest.permission.MANAGE_CROSS_DEVICE_TRUST);
        IBinder binder = mService.getBinderService();
        ICrossDeviceTrustManager manager = ICrossDeviceTrustManager.Stub.asInterface(binder);
        assertThrows(SecurityException.class, () -> manager.enroll(mContext.getUserId(), 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testUnenroll_withoutPermission_throwsSecurityException() throws Exception {
        mFakePermissionEnforcer.revoke(Manifest.permission.MANAGE_CROSS_DEVICE_TRUST);
        IBinder binder = mService.getBinderService();
        ICrossDeviceTrustManager manager = ICrossDeviceTrustManager.Stub.asInterface(binder);
        assertThrows(SecurityException.class, () -> manager.unenroll(mContext.getUserId(), 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testEnroll_withoutSecureLockScreen_throwsIllegalStateException() throws Exception {
        Context mockContext = mock(Context.class);
        PackageManager mockPm = mock(PackageManager.class);
        when(mockContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.hasSystemFeature(PackageManager.FEATURE_SECURE_LOCK_SCREEN)).thenReturn(false);

        CrossDeviceTrustManagerService service =
                new CrossDeviceTrustManagerService(mockContext, mFakePermissionEnforcer);
        ICrossDeviceTrustManager manager =
                ICrossDeviceTrustManager.Stub.asInterface(service.getBinderService());

        assertThrows(IllegalStateException.class, () -> manager.enroll(mContext.getUserId(), 0));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testUnenroll_withoutSecureLockScreen_throwsIllegalStateException()
            throws Exception {
        Context mockContext = mock(Context.class);
        PackageManager mockPm = mock(PackageManager.class);
        when(mockContext.getPackageManager()).thenReturn(mockPm);
        when(mockPm.hasSystemFeature(PackageManager.FEATURE_SECURE_LOCK_SCREEN)).thenReturn(false);

        CrossDeviceTrustManagerService service =
                new CrossDeviceTrustManagerService(mockContext, mFakePermissionEnforcer);
        ICrossDeviceTrustManager manager =
                ICrossDeviceTrustManager.Stub.asInterface(service.getBinderService());

        assertThrows(IllegalStateException.class, () -> manager.unenroll(mContext.getUserId(), 0));
    }
}
