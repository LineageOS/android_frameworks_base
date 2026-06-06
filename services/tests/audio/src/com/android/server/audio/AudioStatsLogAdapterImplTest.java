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

package com.android.server.audio;

import static com.google.common.truth.Truth.assertWithMessage;

import android.os.IBinder;
import android.os.test.TestLooper;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class AudioStatsLogAdapterImplTest {
    private static final long TIMEOUT_MS = 3000;

    private TestLooper mTestLooper;
    private AudioStatsLogAdapterImpl mAdapter;

    @Before
    public void setUp() {
        mTestLooper = new TestLooper();
        mAdapter = new AudioStatsLogAdapterImpl(mTestLooper.getLooper());
    }

    @Test
    public void onModeChangeStart_timeoutExpires_automaticallyRemovesItem() {
        mAdapter.onModeChangeStart("testTag", 1000, 1);

        mTestLooper.moveTimeForward(TIMEOUT_MS + 100);
        mTestLooper.dispatchAll();
        assertWithMessage("Item should be automatically removed after timeout")
                .that(mAdapter.getPendingStatsLogItemsCount()).isEqualTo(0);
    }

    @Test
    public void onModeChangeEnd_beforeTimeout_removesItem() {
        IBinder token = mAdapter.onModeChangeStart("testTag", 1000, 1);

        mAdapter.onModeChangeEnd(token);

        assertWithMessage("Item should be removed immediately after manual end")
                .that(mAdapter.getPendingStatsLogItemsCount()).isEqualTo(0);
    }

    @Test
    public void onModeChangeCancel_beforeTimeout_removesItem() {
        IBinder token = mAdapter.onModeChangeStart("testTag", 1000, 1);

        mAdapter.onModeChangeCancel(token);

        assertWithMessage("Item should be removed immediately after manual cancel")
                .that(mAdapter.getPendingStatsLogItemsCount()).isEqualTo(0);
    }
}
