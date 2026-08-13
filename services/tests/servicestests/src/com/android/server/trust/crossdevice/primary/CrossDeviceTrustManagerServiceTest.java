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

import android.Manifest;
import android.app.trust.crossdevice.ICrossDeviceTrustManager;
import android.content.Context;
import android.os.IBinder;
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
        manager.enroll(100);
        manager.unenroll(100);
    }
}
