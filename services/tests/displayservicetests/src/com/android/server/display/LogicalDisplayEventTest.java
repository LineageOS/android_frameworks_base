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

package com.android.server.display;

import static android.view.Display.STATE_OFF;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED;
import static com.android.server.display.LogicalDisplayEvent.LOGICAL_DISPLAY_EVENT_STATE_CHANGED;
import static com.google.common.truth.Truth.assertThat;

import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.DisplayInfo;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.server.display.feature.flags.Flags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class LogicalDisplayEventTest {

    @Rule public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private static final DisplayInfo EMPTY_INFO = new DisplayInfo();

    @Test
    public void forNonBasicDisplayPropertyChanges_refreshRateChanges_refreshRateChanged() {
        DisplayInfo newInfo = new DisplayInfo();
        newInfo.refreshRateOverride = 30;
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED);

        newInfo = new DisplayInfo();
        newInfo.appVsyncOffsetNanos = 123;
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED);

        newInfo = new DisplayInfo();
        newInfo.presentationDeadlineNanos = 456;
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED);

        newInfo = new DisplayInfo();
        newInfo.supportedRefreshRates = new float[60];
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED);
    }

    @EnableFlags(Flags.FLAG_DISPLAY_LISTENER_PERFORMANCE_IMPROVEMENTS)
    @Test
    public void forNonBasicDisplayPropertyChanges_stateChanges_stateChanged() {
        DisplayInfo newInfo = new DisplayInfo();
        newInfo.state = STATE_OFF;
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_STATE_CHANGED);
    }

    @EnableFlags(Flags.FLAG_COMMITTED_STATE_SEPARATE_EVENT)
    @Test
    public void forNonBasicDisplayPropertyChanges_committedStateChanges_committedStateChanged() {
        DisplayInfo newInfo = new DisplayInfo();
        newInfo.committedState = STATE_OFF;
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED);
    }

    @Test
    public void forNonBasicDisplayPropertyChanges_withMultipleChanges_combineEvents() {
        DisplayInfo newInfo = new DisplayInfo();
        newInfo.refreshRateOverride = 30;
        newInfo.state = STATE_OFF;
        newInfo.committedState = STATE_OFF;
        assertThat(LogicalDisplayEvent.forNonBasicDisplayPropertyChanges(EMPTY_INFO, newInfo))
                .isEqualTo(LOGICAL_DISPLAY_EVENT_REFRESH_RATE_CHANGED
                        | LOGICAL_DISPLAY_EVENT_STATE_CHANGED
                        | LOGICAL_DISPLAY_EVENT_COMMITTED_STATE_CHANGED);
    }
}
