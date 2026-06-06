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
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import android.app.KeyguardManager;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricManager;
import android.os.Handler;
import android.os.Looper;
import android.security.authenticationpolicy.CrossDeviceAuthenticatedMessage;
import android.security.authenticationpolicy.CrossDeviceAuthenticationException;
import android.security.authenticationpolicy.CrossDeviceAuthenticationSourceDeviceInfo;
import android.security.authenticationpolicy.ICreateCrossDeviceAuthenticationCallback;
import android.security.authenticationpolicy.IParseCrossDeviceAuthenticationCallback;
import android.companion.CompanionDeviceManager;
import android.companion.ICompanionDeviceManager;
import android.companion.IOnAssociationsChangedListener;
import android.provider.Settings;
import android.test.mock.MockContentResolver;
import android.testing.TestableLooper;
import com.android.internal.util.test.FakeSettingsProvider;
import com.android.server.locksettings.LockSettingsInternal;

import androidx.test.filters.SmallTest;
import org.junit.After;
import org.mockito.ArgumentCaptor;
import static org.mockito.Mockito.verify;
import android.testing.AndroidTestingRunner;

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
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@SmallTest
@RunWith(AndroidTestingRunner.class)
@TestableLooper.RunWithLooper
public class AgentAuthServiceTest {

    private static final String TEST_PACKAGE = "com.example.test";
    private static final long TIMEOUT_MS = 1000L;

    @Rule public final MockitoRule mockito = MockitoJUnit.rule();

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
    private static final int USER_ID = 0;
    private static final long AUTH_INTERVAL = 10000L;

    private CompanionDeviceManager mCompanionDeviceManager;
    private Handler mHandler;
    private FakeClock mClock;
    private AgentAuthService mService;
    private MockContentResolver mContentResolver;

    @Mock
    private CrossDeviceAuthenticatedMessageParser mParser;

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
                mParser, USER_ID);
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
        if (mService != null) {
            mService.initInBackgroundForUser(android.os.UserHandle.USER_NULL);
        }
        try {
            TestableLooper.get(this).processAllMessages();
        } catch (Exception e) {
            // Ignore if looper not initialized
        }

        FakeSettingsProvider.clearSettingsProvider();
    }

    @Test
    public void testCreateRequest_success() throws Exception {
        final byte[] expectedPayload = new byte[]{1, 2, 3};
        when(mParser.serializeDeviceState(any(), eq(TEST_PACKAGE))).thenReturn(expectedPayload);

        final TestCreateCrossDeviceAuthenticationCallback callback =
                new TestCreateCrossDeviceAuthenticationCallback();

        mService.createCrossDeviceAuthenticationRequest(null, TEST_PACKAGE, callback);

        final byte[] result = callback.awaitOutcome();
        assertThat(result).isEqualTo(expectedPayload);
    }

    private static class FakeClock extends Clock {
        private long mNowMillis;

        FakeClock() {
            mNowMillis = System.currentTimeMillis();
        }

        void setNow(long millis) {
            mNowMillis = millis;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(mNowMillis);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.systemDefault();
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private static class TestCreateCrossDeviceAuthenticationCallback
            extends ICreateCrossDeviceAuthenticationCallback.Stub {
        private final CountDownLatch mLatch = new CountDownLatch(1);
        private final AtomicReference<byte[]> mResultRef = new AtomicReference<>();
        private final AtomicReference<CrossDeviceAuthenticationException> mExceptionRef =
                new AtomicReference<>();

        @Override
        public void onSuccess(byte[] result) {
            mResultRef.set(result);
            mLatch.countDown();
        }

        @Override
        public void onError(int errorCode, String errorMessage) {
            mExceptionRef.set(new CrossDeviceAuthenticationException(errorCode, errorMessage));
            mLatch.countDown();
        }

        public byte[] awaitOutcome()
                throws CrossDeviceAuthenticationException, InterruptedException {
            return awaitOutcome(TIMEOUT_MS);
        }

        public byte[] awaitOutcome(long timeoutMillis)
                throws CrossDeviceAuthenticationException, InterruptedException {
            if (mLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)) {
                if (mResultRef.get() != null) {
                    return mResultRef.get();
                }
                if (mExceptionRef.get() != null) {
                    throw mExceptionRef.get();
                }
                throw new IllegalStateException("No result or error received");
            }
            throw new IllegalStateException("Timeout waiting for callback");
        }
    }
}
