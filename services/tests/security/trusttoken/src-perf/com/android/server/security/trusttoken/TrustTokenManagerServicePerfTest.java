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

package com.android.server.security.trusttoken;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.notNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;

import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.security.trusttoken.ITrustTokenManager;
import android.security.trusttoken.TrustTokenManager;
import android.testing.TestableContext;

import androidx.test.InstrumentationRegistry;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.android.internal.os.Clock;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class TrustTokenManagerServicePerfTest {
    private static final String DATABASE_NAME = "trust_token_perf_test";
    private static final String MASTER_KEY_PREFIX = "trust_token_perf_test_";

    @Rule
    public TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getContext(), null);

    Clock mClock = Clock.SYSTEM_CLOCK;

    TrustTokenManager mManager;
    TrustTokenSqliteDatabase mDatabase;
    TrustTokenMasterKey mMasterKey;
    TrustTokenManagerService mService;
    TrustTokenManagerInternal mInternal;

    TrustTokenProvider mProvider = mock(TrustTokenProvider.class);
    OutcomeReceiver<Void, Throwable> mCallback = mock(OutcomeReceiver.class);

    @Before
    public void setUp() {
        mDatabase =
                TrustTokenSqliteDatabase.create(
                        mContext, mContext.getDatabasePath(DATABASE_NAME), mClock);
        mMasterKey = TrustTokenMasterKey.generateMasterKey(mContext, MASTER_KEY_PREFIX);
        mService = new TrustTokenManagerService(mContext, mMasterKey, mDatabase, mClock);
        mManager = new TrustTokenManager(ITrustTokenManager.Stub.asInterface(mService.getBinder()));
        mInternal = mService.getInternal();
    }

    @Test
    public void refill_1500_tokens() {
        doAnswer(
                invocation -> {
                    OutcomeReceiver callback = invocation.getArgument(2);
                    callback.onError(new RuntimeException("Test error"));
                    return null;
                })
                .when(mProvider)
                .requestVerifiedDeviceTokens(any(), any(), any());

        mInternal.refillTokens(mProvider, 1500, new CancellationSignal(), mCallback);
        verify(mProvider)
                .requestVerifiedDeviceTokens(
                        argThat((keys) -> keys.size() == 1500), notNull(), notNull());
        verify(mCallback, timeout(60000)).onError(any());
    }
}
