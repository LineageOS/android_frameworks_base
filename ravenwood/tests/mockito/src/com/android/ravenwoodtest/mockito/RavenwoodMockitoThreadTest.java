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
package com.android.ravenwoodtest.mockito;

import static com.google.common.truth.Truth.assertThat;

import android.app.ActivityManager;
import android.os.Looper;
import android.platform.test.ravenwood.RavenwoodRule;
import android.platform.test.ravenwood.RavenwoodUtils;

import com.android.dx.mockito.inline.extended.ExtendedMockito;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.quality.Strictness;

/**
 * Test for {@link RavenwoodRule#initExtendedMocksOnLooper(Looper)} and
 * {@link RavenwoodRule#cleanUpExtendedMocksOnCurrentThread(Looper)} -- to simulate
 * ExtendedMockito's threading behavior where static mocks are visible on all threads,
 * "propagate" them to other threads.
 */
public class RavenwoodMockitoThreadTest {
    @Rule public final RavenwoodRule mRavenwood = new RavenwoodRule();

    @Test
    public void testStaticMockPropagation() throws Exception {
        var mockingSession = ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(ActivityManager.class)
                .startMocking();
        try {
            ExtendedMockito.doReturn(true).when(ActivityManager::isUserAMonkey);

            assertThat(ActivityManager.isUserAMonkey()).isEqualTo(true);

            if (RavenwoodRule.isOnRavenwood()) {
                // By default, it's NOT visible on the main thread.
                RavenwoodUtils.runOnMainThreadAsAsyncAndWait(() -> {
                    assertThat(ActivityManager.isUserAMonkey()).isEqualTo(false);
                });
            }

            // Propagate the static mocks.
            mRavenwood.initExtendedMocksOnLooper(Looper.getMainLooper());

            try {
                // Now it SHOULD be visible on the main thread
                RavenwoodUtils.runOnMainThreadAsAsyncAndWait(() -> {
                    assertThat(ActivityManager.isUserAMonkey()).isEqualTo(true);
                });
            } finally {
                // Clean up mocks on the main thread
                mRavenwood.cleanUpExtendedMocksOnCurrentThread(Looper.getMainLooper());
            }

            if (RavenwoodRule.isOnRavenwood()) {
                // After cleanup, it should be back to default on the main thread
                RavenwoodUtils.runOnMainThreadAsAsyncAndWait(() -> {
                    assertThat(ActivityManager.isUserAMonkey()).isEqualTo(false);
                });
            }

        } finally {
            mockingSession.finishMocking();
        }
    }

    @Test
    public void testInitCleanUpWithEmptySession() {
        mRavenwood.initExtendedMocksOnLooper(Looper.getMainLooper());
        mRavenwood.cleanUpExtendedMocksOnCurrentThread(Looper.getMainLooper());
    }
}
