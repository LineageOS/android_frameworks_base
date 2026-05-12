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

package com.android.server.hid;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.PackageManagerInternal;
import android.hardware.hid.HidDeviceInfo;
import android.hardware.hid.HidPermissionResult;
import android.hardware.hid.IHidPermissionCallback;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import android.os.UserHandle;
import android.platform.test.flag.junit.SetFlagsRule;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.LocalServices;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tests for {@link HidPermissionManagerService}.
 *
 * Build/Run:
 *  atest FrameworksServicesTests:HidPermissionManagerServiceTest
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
public class HidPermissionManagerServiceTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private Context mContext;
    private PackageManager mPackageManager;
    private PackageManagerInternal mPackageManagerInternal;
    private TestHidPermissionManagerService mService;

    private static final String TEST_PACKAGE = "com.test.app";
    private static final int TEST_UID = 10226;
    private static final String TEST_APP_LABEL = "Test App Label";
    private static final String TEST_DEVICE_NAME = "Test HID Device";
    private static final long TIMEOUT_MS = 2000;

    @Before
    public void setUp() throws Exception {
        mContext = mock(Context.class);
        mPackageManager = mock(PackageManager.class);
        mPackageManagerInternal = mock(PackageManagerInternal.class);
        when(mContext.getPackageManager()).thenReturn(mPackageManager);
        when(mContext.getPackageName()).thenReturn("com.android.frameworks.servicestests");
        when(mContext.getUser()).thenReturn(UserHandle.SYSTEM);

        LocalServices.removeServiceForTest(PackageManagerInternal.class);
        LocalServices.addService(PackageManagerInternal.class, mPackageManagerInternal);

        int userId = UserHandle.getUserId(TEST_UID);
        when(mPackageManagerInternal.isSameApp(eq(TEST_PACKAGE), eq(TEST_UID), eq(userId)))
                .thenReturn(true);

        ActivityInfo activityInfo = mock(ActivityInfo.class);
        when(mPackageManagerInternal.getActivityInfo(
                any(ComponentName.class), anyLong(), anyInt(), anyInt()))
                .thenReturn(activityInfo);

        // Mock package name to app label resolution.
        ApplicationInfo appInfo = mock(ApplicationInfo.class);
        when(mPackageManagerInternal.getApplicationInfo(
                eq(TEST_PACKAGE), anyLong(), anyInt(), eq(userId)))
                .thenReturn(appInfo);
        when(mPackageManager.getApplicationLabel(appInfo)).thenReturn(TEST_APP_LABEL);

        mService = new TestHidPermissionManagerService(mContext);
    }

    @Test
    public void testRequestPermission_FeatureFlagDisabled_ReturnsDenied() throws Exception {
        mSetFlagsRule.disableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                assertEquals(HidPermissionResult.DENIED, result);
                latch.countDown();
            }
        };

        mService.requestPermission(info, TEST_PACKAGE, TEST_UID, callback);

        assertTrue("Timeout waiting for callback", latch.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_PackageNameMismatch_ThrowsSecurityException()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        int userId = UserHandle.getUserId(TEST_UID);
        when(mPackageManagerInternal.isSameApp(eq("com.fake.app"), eq(TEST_UID), eq(userId)))
                .thenReturn(false);

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        assertThrows(SecurityException.class,
                () -> mService.requestPermission(info, "com.fake.app", TEST_UID, callback));

        assertEquals(1, latch.getCount()); // Verify callback was not triggered
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_EmptyPackageName_ThrowsIllegalArgumentException()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        assertThrows(IllegalArgumentException.class,
                () -> mService.requestPermission(info, "", TEST_UID, callback));

        assertEquals(1, latch.getCount()); // Verify callback was not triggered
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_NullPackageName_ThrowsIllegalArgumentException()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        assertThrows(IllegalArgumentException.class,
                () -> mService.requestPermission(info, null, TEST_UID, callback));

        assertEquals(1, latch.getCount()); // Verify callback was not triggered
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_NullInfo_ThrowsNullPointerException()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        assertThrows(NullPointerException.class,
                () -> mService.requestPermission(null, TEST_PACKAGE, TEST_UID, callback));

        assertEquals(1, latch.getCount()); // Verify callback was not triggered
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_NullCallback_ThrowsNullPointerException()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        assertThrows(NullPointerException.class,
                () -> mService.requestPermission(info, TEST_PACKAGE, TEST_UID, null));

        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_NameNotFound_ThrowsIllegalArgumentException()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        int userId = UserHandle.getUserId(TEST_UID);
        when(mPackageManagerInternal.getApplicationInfo(
                eq(TEST_PACKAGE), anyLong(), anyInt(), eq(userId)))
                .thenReturn(null);

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        assertThrows(IllegalArgumentException.class,
                () -> mService.requestPermission(info, TEST_PACKAGE, TEST_UID, callback));

        assertEquals(1, latch.getCount()); // Verify callback was not triggered
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    @Test
    public void testRequestPermission_FeatureFlagEnabled_LaunchesSystemUIActivity()
            throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();

        // Will not fire since SystemUI isn't mocked to reply
        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        mService.requestPermission(info, TEST_PACKAGE, TEST_UID, callback);

        ArgumentCaptor<Intent> intentCaptor = ArgumentCaptor.forClass(Intent.class);
        ArgumentCaptor<UserHandle> userCaptor = ArgumentCaptor.forClass(UserHandle.class);

        verify(mContext, timeout(TIMEOUT_MS)).startActivityAsUser(
                intentCaptor.capture(), userCaptor.capture());

        Intent intent = intentCaptor.getValue();
        UserHandle user = userCaptor.getValue();

        assertEquals(UserHandle.getUserHandleForUid(TEST_UID), user);
        assertEquals("com.android.systemui", intent.getComponent().getPackageName());
        assertEquals("com.android.systemui.hid.HidPermissionActivity",
                intent.getComponent().getClassName());
        assertEquals(TEST_APP_LABEL, intent.getStringExtra("extra_app_name"));
        assertEquals(TEST_DEVICE_NAME, intent.getStringExtra("extra_device_name"));

        Bundle bundle = intent.getBundleExtra("extra_binder_bundle");
        assertNotNull("Missing extra_binder_bundle", bundle);
        IBinder callbackBinder = bundle.getBinder("extra_callback");
        assertEquals(callback.asBinder(), callbackBinder);
        assertEquals(1, latch.getCount()); // Verify callback was not triggered prematurely
    }


    @Test
    public void testRequestPermission_FromNonSystemUid_ThrowsSecurityException() throws Exception {
        mSetFlagsRule.enableFlags(com.android.hardware.input.Flags.FLAG_HID_API);
        HidDeviceInfo info = createSampleDeviceInfo();
        mService.setCallingUid(12345); // unauthorized app UID

        CountDownLatch latch = new CountDownLatch(1);
        IHidPermissionCallback callback = new IHidPermissionCallback.Stub() {
            @Override
            public void onPermissionResult(int result) {
                latch.countDown();
            }
        };

        assertThrows(SecurityException.class,
                () -> mService.requestPermission(info, TEST_PACKAGE, TEST_UID, callback));

        assertEquals(1, latch.getCount()); // Verify callback was not triggered
        verify(mContext, never()).startActivityAsUser(any(Intent.class), any(UserHandle.class));
    }

    private HidDeviceInfo createSampleDeviceInfo() {
        HidDeviceInfo info = new HidDeviceInfo();
        info.name = TEST_DEVICE_NAME;
        info.vendorId = 0x1234;
        info.productId = 0x5678;
        info.transport = 1; // USB
        return info;
    }

    private static class TestHidPermissionManagerService extends HidPermissionManagerService {
        private int mCallingUid = Process.SYSTEM_UID;

        TestHidPermissionManagerService(Context context) {
            super(context);
        }

        @Override
        protected int getBinderCallingUid() {
            return mCallingUid;
        }

        void setCallingUid(int uid) {
            mCallingUid = uid;
        }
    }
}
