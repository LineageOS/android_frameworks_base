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

package com.android.server.privatecompute;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.privatecompute.flags.Flags;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.CheckFlagsRule;
import android.platform.test.flag.junit.DeviceFlagsValueProvider;

import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Unit tests for {@link AssistantQueryEgressRateLimiter}.
 */
@RunWith(AndroidJUnit4.class)
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_PCC_ASSISTANT_EGRESS)
public class AssistantQueryEgressRateLimiterTest {
    @Rule
    public final CheckFlagsRule mCheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule();
    private static final int USER_ID_1 = 0;
    private static final int USER_ID_2 = 10;
    private static final String PACKAGE_1 = "com.example.package1";
    private static final String PACKAGE_2 = "com.example.package2";
    private static final long ONE_HOUR_MS = 60 * 60 * 1000L;

    private AtomicLong mCurrentTime;
    private AssistantQueryEgressRateLimiter mLimiter;

    @Before
    public void setUp() {
        mCurrentTime = new AtomicLong(1000000000L); // Some start timestamp
        mLimiter = new AssistantQueryEgressRateLimiter(mCurrentTime::get);
    }

    @Test
    public void testRateLimitNotExceededByDefault() {
        assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
    }

    @Test
    public void testRateLimitExceeded_afterMaxAttempts() {
        // Limit is 200 attempts.
        for (int i = 0; i < 200; i++) {
            assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
        }
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
    }

    @Test
    public void testRateLimitExceeded_afterMaxSuccesses() {
        // Limit is 100 successes.
        for (int i = 0; i < 100; i++) {
            assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
            mLimiter.logSuccess(USER_ID_1, PACKAGE_1);
        }
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
    }

    @Test
    public void testPruning_restoresRateLimit() {
        for (int i = 0; i < 200; i++) {
            mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1);
        }
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));

        // Advance clock by 24 hours plus 1 millisecond
        mCurrentTime.addAndGet(24 * ONE_HOUR_MS + 1);

        // Limit should be restored
        assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
    }

    @Test
    public void testMemoryContainment_attemptsCappedAtMax() {
        mCurrentTime.set(1000000000L);
        mLimiter = new AssistantQueryEgressRateLimiter(mCurrentTime::get);
        for (int i = 0; i < 200; i++) {
            mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1);
        }
        mCurrentTime.addAndGet(ONE_HOUR_MS);
        // 201st attempt, should be ignored (returns true because already exceeded)
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));

        mCurrentTime.addAndGet(23 * ONE_HOUR_MS + 1); // 24 hours + 1 ms from t=0.
        // First 200 are pruned. The 201st (logged at t=1h) should have been ignored.
        // If it was ignored, we have 0 attempts now, so we can log 200 attempts.
        for (int i = 0; i < 200; i++) {
            assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
        }
        // 201st should exceed.
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));
    }

    @Test
    public void testMultiUserIsolation() {
        // Exceed limits for USER_1
        for (int i = 0; i < 200; i++) {
            mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1);
        }
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));

        // USER_2 should not be affected
        assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_2, PACKAGE_1));
    }

    @Test
    public void testMultiPackageIsolation() {
        // Exceed limits for PACKAGE_1
        for (int i = 0; i < 200; i++) {
            mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1);
        }
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_1));

        // PACKAGE_2 should not be affected
        assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, PACKAGE_2));
    }

    @Test
    public void testLRUEviction_capsCacheAt100Entries() {
        // Exceed limit for pkg_0.
        for (int i = 0; i < 200; i++) {
            mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, "pkg_0");
        }
        assertTrue(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, "pkg_0"));

        // Log one attempt to 100 other packages to evict "pkg_0".
        for (int i = 1; i <= 100; i++) {
            mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, "pkg_" + i);
        }

        // "pkg_0" should have been evicted, so checking it again should return false
        assertFalse(mLimiter.getExceededStatusAndMaybeLogAttempt(USER_ID_1, "pkg_0"));
    }
}
