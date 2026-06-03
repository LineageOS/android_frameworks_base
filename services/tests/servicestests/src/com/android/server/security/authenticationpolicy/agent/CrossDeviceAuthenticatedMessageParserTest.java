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

package com.android.server.security.authenticationpolicy.agent;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.SigningInfo;
import android.os.UserHandle;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class CrossDeviceAuthenticatedMessageParserTest {

    private static final String TEST_PACKAGE = "com.example.test";
    private static final int TEST_USER_ID = 10;
    private static final UserHandle TEST_USER = UserHandle.of(TEST_USER_ID);

    @Rule public final MockitoRule mockito = MockitoJUnit.rule();

    @Mock private PackageManager mPackageManager;
    @Mock private KeyguardManager mKeyguardManager;

    private Clock mClock;
    private CrossDeviceAuthenticatedMessageParser mParser;

    @Before
    public void setUp() throws Exception {
        mClock = Clock.fixed(Instant.now(), ZoneId.systemDefault());
        mParser = new CrossDeviceAuthenticatedMessageParser(
            mPackageManager, mKeyguardManager, mClock);

        final PackageInfo packageInfo = new PackageInfo();
        packageInfo.signingInfo = new SigningInfo();
        when(mPackageManager.getPackageInfo(
                eq(TEST_PACKAGE), any(PackageManager.PackageInfoFlags.class)))
            .thenReturn(packageInfo);
    }

    @Test
    public void testSerializeAndDeserialize_success() throws Exception {
        when(mKeyguardManager.isDeviceSecure(TEST_USER_ID)).thenReturn(true);
        when(mKeyguardManager.isDeviceLocked(TEST_USER_ID)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_PC)).thenReturn(false);
        when(mPackageManager.hasSystemFeature(PackageManager.FEATURE_WATCH)).thenReturn(true);

        final byte[] payload = mParser.serializeDeviceState(TEST_USER, TEST_PACKAGE);
        assertThat(payload).isNotNull();

        final CrossDeviceAuthenticationSourceDeviceInfo info =
            mParser.deserialize(payload);
        assertThat(info).isNotNull();
        assertThat(info.getPackageName()).isEqualTo(TEST_PACKAGE);
        assertThat(info.isDeviceSecure()).isTrue();
        assertThat(info.isDeviceLocked()).isFalse();
        assertThat(info.isDeviceWatch()).isTrue();
        assertThat(info.isDevicePc()).isFalse();
        assertThat(info.getTimestamp().toEpochMilli())
            .isEqualTo(Instant.now(mClock).toEpochMilli());
    }

    @Test
    public void testToMessage_mapsCorrectly() throws Exception {
        final CrossDeviceAuthenticationSourceDeviceInfo info =
            new CrossDeviceAuthenticationSourceDeviceInfo.Builder()
                .setPackageName(TEST_PACKAGE)
                .setSignatures(List.of())
                .setWasCallingPackageInForeground(true)
                .setTimestamp(Instant.now(mClock))
                .setDevicePc(false)
                .setDeviceWatch(true)
                .setDeviceAutomotive(false)
                .setDeviceXrPeripheral(false)
                .setDeviceSecure(true)
                .setDeviceLocked(false)
                .build();

        final CrossDeviceAuthenticatedMessage publicMsg = mParser.toMessage(info);
        assertThat(publicMsg).isNotNull();
        assertThat(publicMsg.getCallingPackage().getPackageName()).isEqualTo(TEST_PACKAGE);
        assertThat(publicMsg.isDeviceSecure()).isTrue();
        assertThat(publicMsg.isDeviceLocked()).isFalse();
        assertThat(publicMsg.getTimestamp()).isEqualTo(Instant.now(mClock));
        assertThat(publicMsg.getWasCallingPackageInForeground()).isTrue();
    }
}
