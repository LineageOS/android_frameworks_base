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
import android.platform.test.ravenwood.RavenwoodRule;
import android.platform.test.ravenwood.RavenwoodUtils;

import com.android.dx.mockito.inline.extended.ExtendedMockito;

import org.junit.Rule;
import org.junit.Test;
import org.mockito.quality.Strictness;

public class RavenwoodMockitoDeviceOnlyTest {
    @Rule public final RavenwoodRule mRavenwood = new RavenwoodRule();

    @Test
    public void testStaticMockOnDevice() {
        var mockingSession = ExtendedMockito.mockitoSession()
                .strictness(Strictness.LENIENT)
                .mockStatic(ActivityManager.class)
                .startMocking();
        try {
            ExtendedMockito.doReturn(true).when(ActivityManager::isUserAMonkey);

            assertThat(ActivityManager.isUserAMonkey()).isEqualTo(true);

            // Extended mockito's static mocking works on any threads on a real device.
            // On Ravenwood, however, it's thread-local.
            RavenwoodUtils.runOnMainThreadAsAsyncAndWait(() -> {
                if (RavenwoodRule.isOnRavenwood()) {
                    assertThat(ActivityManager.isUserAMonkey()).isEqualTo(false);
                } else {
                    assertThat(ActivityManager.isUserAMonkey()).isEqualTo(true);
                }
            });
        } finally {
            mockingSession.finishMocking();
        }
    }
}
