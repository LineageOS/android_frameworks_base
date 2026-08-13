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

import android.content.Context;
import android.os.Looper;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.security.Flags;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link CrossDeviceTrustAgentService}. */
@RunWith(AndroidJUnit4.class)
public class CrossDeviceTrustAgentServiceTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private CrossDeviceTrustAgentService mService;

    private static class TestCrossDeviceTrustAgentService extends CrossDeviceTrustAgentService {
        TestCrossDeviceTrustAgentService(Context context) {
            attachBaseContext(context);
        }
    }

    @Before
    public void setUp() throws Exception {
        if (Looper.myLooper() == null) {
            Looper.prepare();
        }
        mService =
                new TestCrossDeviceTrustAgentService(ApplicationProvider.getApplicationContext());
        mService.onCreate();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnDeviceLocked_flagEnabled() {
        mService.onDeviceLocked();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnDeviceLocked_flagDisabled() {
        mService.onDeviceLocked();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnDeviceUnlocked_flagEnabled() {
        mService.onDeviceUnlocked();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnDeviceUnlocked_flagDisabled() {
        mService.onDeviceUnlocked();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnUserMayRequestUnlock_flagEnabled() {
        mService.onUserMayRequestUnlock();
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnUserMayRequestUnlock_flagDisabled() {
        mService.onUserMayRequestUnlock();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnUserRequestedUnlock_flagEnabled() {
        mService.onUserRequestedUnlock(true);
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_CROSS_DEVICE_UNLOCK)
    public void testOnUserRequestedUnlock_flagDisabled() {
        mService.onUserRequestedUnlock(false);
    }
}
