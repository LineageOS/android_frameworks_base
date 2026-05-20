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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.companion.AssociationInfo;
import android.companion.CompanionDeviceManager;
import android.companion.DeviceId;
import android.companion.DevicePresenceEvent;
import android.companion.ICompanionDeviceManager;
import android.companion.IOnAssociationsChangedListener;
import android.companion.IOnDevicePresenceEventListener;
import android.companion.virtual.IVirtualDevice;
import android.companion.virtual.IVirtualDeviceManager;
import android.companion.virtual.VirtualDevice;
import android.companion.virtual.VirtualDeviceManager;
import android.companion.virtual.VirtualDeviceManager.VirtualDeviceListener;
import android.content.Context;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricRequestConstants;
import android.hardware.biometrics.BiometricSourceType;
import android.hardware.biometrics.Flags;
import android.hardware.biometrics.events.AuthenticationSucceededInfo;
import android.os.Handler;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.provider.Settings;
import android.test.mock.MockContentResolver;
import android.testing.AndroidTestingRunner;
import android.testing.TestableLooper;

import com.android.internal.util.test.FakeSettingsProvider;
import com.android.server.locksettings.LockSettingsInternal;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Presubmit
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
public class AgentAuthServiceTest {

    private static final int USER_ID = 10;
    private static final long AUTH_INTERVAL = TimeUnit.MINUTES.toMillis(30);

    @Rule
    public final MockitoRule mockito = MockitoJUnit.rule();

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private Context mMockContext;
    @Mock
    private ICompanionDeviceManager mMockCDMService;
    @Mock
    private BiometricManager mBiometricManager;
    @Mock
    private KeyguardManager mKeyguardManager;
    @Mock
    private LockSettingsInternal mLockSettings;
    private CompanionDeviceManager mCompanionDeviceManager;
    private Handler mHandler;
    private AgentAuthService mService;
    private FakeClock mClock;
    private MockContentResolver mContentResolver;

    private IOnAssociationsChangedListener mAssocListener;

    @Before
    public void setUp() throws Exception {
        mContentResolver = new MockContentResolver();
        mContentResolver.addProvider(Settings.AUTHORITY, new FakeSettingsProvider());
        when(mMockContext.getContentResolver()).thenReturn(mContentResolver);
        when(mMockContext.getUserId()).thenReturn(USER_ID);
        when(mMockContext.getSystemServiceName(CompanionDeviceManager.class))
                .thenReturn(Context.COMPANION_DEVICE_SERVICE);
        when(mMockContext.getSystemService(Context.COMPANION_DEVICE_SERVICE))
                .thenReturn(new CompanionDeviceManager(mMockCDMService, mMockContext));
        mCompanionDeviceManager = mMockContext.getSystemService(CompanionDeviceManager.class);

        mHandler = new Handler(TestableLooper.get(this).getLooper());
        mClock = new FakeClock();

        mService = new AgentAuthService(mMockContext, mHandler, mClock, AUTH_INTERVAL);

        mService.start(mLockSettings, mBiometricManager, mKeyguardManager, mCompanionDeviceManager,
                USER_ID);
        TestableLooper.get(this).processAllMessages();

        ArgumentCaptor<IOnAssociationsChangedListener> assocCaptor =
                ArgumentCaptor.forClass(IOnAssociationsChangedListener.class);
        // Verify exactly one call to addOnAssociationsChangedListener for USER_ID
        verify(mMockCDMService).addOnAssociationsChangedListener(assocCaptor.capture(), eq(USER_ID));
        mAssocListener = assocCaptor.getValue();
    }

    @After
    public void tearDown() {
        // Stop current user monitoring by switching to USER_NULL
        mService.initInBackgroundForUser(android.os.UserHandle.USER_NULL);
        TestableLooper.get(this).processAllMessages();

        FakeSettingsProvider.clearSettingsProvider();
    }

    @Test
    public void testStart_initializesMonitoringForInitialUser() throws Exception {
        // The service in setUp() already called start(..., USER_ID).
        // Verify that monitoring started for USER_ID.
        verify(mMockCDMService).addOnAssociationsChangedListener(any(), eq(USER_ID));
    }

    private static class FakeClock extends Clock {
        private long mNowMillis;

        void setNow(long millis) {
            mNowMillis = millis;
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.systemDefault();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(mNowMillis);
        }

        @Override
        public long millis() {
            return mNowMillis;
        }
    }
}
