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

package com.android.server.security.authenticationpolicy;

import static com.google.common.truth.Truth.assertThat;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES;
import static com.android.server.security.authenticationpolicy.AuthenticationPolicySettingsStore.DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES;

import android.content.Context;
import android.os.UserHandle;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.pm.UserInfo;
import com.android.server.SystemService.TargetUser;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.File;

/**
 * Tests for {@link AuthenticationPolicySettingsService}.
 */
@RunWith(AndroidJUnit4.class)
public class AuthenticationPolicySettingsServiceTest {
    private static final int USER_ID = 10;
    private static final UserHandle USER = UserHandle.of(USER_ID);
    private static final UserHandle NEW_USER = UserHandle.of(11);

    @Rule
    public final TemporaryFolder mTemporaryFolder = new TemporaryFolder();

    private AuthenticationPolicySettingsService mService;
    private AuthenticationPolicySettingsStore mStore;
    private Context mContext;

    @Before
    public void setUp() throws Exception {
        mContext = ApplicationProvider.getApplicationContext();
        mStore = new AuthenticationPolicySettingsStore(
                mTemporaryFolder.newFolder(), Runnable::run);
        mService = new AuthenticationPolicySettingsService(mContext, mStore);
    }

    @Test
    public void testGetCrossDeviceMessageValidityIntervalMinutes_default() {
        assertThat(mService.getCrossDeviceMessageValidityIntervalMinutes(USER))
                .isEqualTo(DEFAULT_CROSS_DEVICE_MESSAGE_VALIDITY_INTERVAL_MINUTES);
    }

    @Test
    public void testSetAndGetCrossDeviceMessageValidityIntervalMinutes() {
        mService.setCrossDeviceMessageValidityIntervalMinutes(USER, 11);
        assertThat(mService.getCrossDeviceMessageValidityIntervalMinutes(USER)).isEqualTo(11);
    }

    @Test
    public void testBackupAndRestore() {
        mService.setCrossDeviceMessageValidityIntervalMinutes(USER, 15);
        mService.setCrossDeviceLastStrongAuthenticationIntervalMinutes(USER, 25);
        final byte[] payload = mService.getBackupPayload(USER);

        mService.applyRestoredPayload(payload, NEW_USER);
        assertThat(mService.getCrossDeviceMessageValidityIntervalMinutes(NEW_USER)).isEqualTo(15);
        assertThat(mService.getCrossDeviceLastStrongAuthenticationIntervalMinutes(NEW_USER))
                .isEqualTo(25);
    }

    @Test
    public void testGetCrossDeviceLastStrongAuthenticationIntervalMinutes_default() {
        assertThat(mService.getCrossDeviceLastStrongAuthenticationIntervalMinutes(USER))
                .isEqualTo(DEFAULT_CROSS_DEVICE_LAST_STRONG_AUTHENTICATION_INTERVAL_MINUTES);
    }

    @Test
    public void testSetAndGetCrossDeviceLastStrongAuthenticationIntervalMinutes() {
        mService.setCrossDeviceLastStrongAuthenticationIntervalMinutes(USER, 20);
        assertThat(mService.getCrossDeviceLastStrongAuthenticationIntervalMinutes(USER))
                .isEqualTo(20);
    }

    @Test
    public void testOnUserStarting_preloadsData() {
        final AuthenticationPolicySettingsStore mockStore =
                mock(AuthenticationPolicySettingsStore.class);
        final AuthenticationPolicySettingsService service =
                new AuthenticationPolicySettingsService(mContext, mockStore);

        final UserInfo userInfo = new UserInfo();
        userInfo.id = USER_ID;
        service.onUserStarting(new TargetUser(userInfo));

        verify(mockStore).preloadData(USER_ID);
    }
}
