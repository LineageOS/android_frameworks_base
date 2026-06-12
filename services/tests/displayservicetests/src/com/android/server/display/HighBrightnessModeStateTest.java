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

import static android.hardware.display.BrightnessInfo.BRIGHTNESS_MAX_REASON_NONE;
import static android.hardware.display.BrightnessInfo.BRIGHTNESS_MAX_REASON_THERMAL;
import static android.hardware.display.BrightnessInfo.HIGH_BRIGHTNESS_MODE_HDR;
import static android.hardware.display.BrightnessInfo.HIGH_BRIGHTNESS_MODE_OFF;
import static android.hardware.display.BrightnessInfo.HIGH_BRIGHTNESS_MODE_SUNLIGHT;

import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_DISPLAY_OFF;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_HDR_PLAYING;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_LOW_REQUESTED_BRIGHTNESS;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_LUX_DROP;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_THERMAL_LIMIT;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_TIME_LIMIT;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_HDR;
import static com.android.internal.util.FrameworkStatsLog.DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.display.config.HighBrightnessModeData;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class HighBrightnessModeStateTest {
    private static final String DISPLAY_UNIQUE_ID = "unique_id";
    private static final int DISPLAY_STATS_ID = DISPLAY_UNIQUE_ID.hashCode();
    private static final int MINIMUM_LUX = 100;
    private static final float TRANSITION_POINT = 0.763f;
    private static final long TIME_WINDOW_MILLIS = 55 * 1000;
    private static final long TIME_ALLOWED_IN_WINDOW_MILLIS = 12 * 1000;
    private static final long TIME_MINIMUM_AVAILABLE_TO_ENABLE_MILLIS = 5 * 1000;
    private static final boolean ALLOW_IN_LOW_POWER_MODE = false;
    private static final float HDR_PERCENT_OF_SCREEN_REQUIRED_DEFAULT = 0.5f;

    private static final float HIGH_BRIGHTNESS = TRANSITION_POINT + 0.01f;
    private static final float NORMAL_BRIGHTNESS = TRANSITION_POINT - 0.01f;

    private static final float DEFAULT_BRIGHTNESS = 0.01f;
    private static final HighBrightnessModeData DEFAULT_HBM_DATA =
            new HighBrightnessModeData(MINIMUM_LUX, TRANSITION_POINT, TIME_WINDOW_MILLIS,
                    TIME_ALLOWED_IN_WINDOW_MILLIS, TIME_MINIMUM_AVAILABLE_TO_ENABLE_MILLIS,
                    ALLOW_IN_LOW_POWER_MODE, HDR_PERCENT_OF_SCREEN_REQUIRED_DEFAULT,
                    null, null, true);

    private final TestStatsReporter mStatsReporter = new TestStatsReporter();
    private final HighBrightnessModeState mState = new HighBrightnessModeState(mStatsReporter,
            DISPLAY_UNIQUE_ID, DEFAULT_BRIGHTNESS, DEFAULT_HBM_DATA);

    @Test
    public void reportHbmStateChange_hbmOnHdrWithNormalBrightness_ignored() {
        mState.setAutoBrightnessEnabled(true);
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_HDR);
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertThat(mStatsReporter.reportedStates).isEmpty();
    }

    @Test
    public void reportHbmStateChange_highLuxWithNormalBrightness_ignored() {
        mState.setAutoBrightnessEnabled(true);
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertThat(mStatsReporter.reportedStates).isEmpty();
    }

    @Test
    public void reportHbmStateChange_multipleReportSameState_ignored() {
        mState.setAutoBrightnessEnabled(true);
        // Ignore, state starts off
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        // Log HBM on HDR
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_HDR);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Ignore, state stays the same
        mState.setBrightness(HIGH_BRIGHTNESS + 0.01f, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS + 0.02f);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_HDR,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN));
    }

    @Test
    public void reportHbmStateChange_hbmOnHdr_reported() {
        mState.setAutoBrightnessEnabled(true);
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_HDR);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        assertLogs(
                expectedLog(
                    DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_HDR,
                    DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN));
    }

    @Test
    public void reportHbmStateChange_hbmOffLuxDropped_reported() {
        mState.setAutoBrightnessEnabled(true);
        // Log HBM on sunlight
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Log HBM off ambient lux changed
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(false);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN),
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_LUX_DROP));
    }

    @Test
    public void reportHbmStateChange_hbmOffThermalThrottling_reported() {
        mState.setAutoBrightnessEnabled(true);
        // Log HBM on sunlight
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Log HBM off thermal throttling
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.setBrightness(NORMAL_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_THERMAL);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN),
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_THERMAL_LIMIT));
    }

    @Test
    public void reportHbmStateChange_hbmOffTimeLimit_reported() {
        mState.setAutoBrightnessEnabled(true);
        // Log HBM on sunlight
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Log HBM off timeout
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.setTimeAvailable(false);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN),
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_TIME_LIMIT));
    }

    @Test
    public void reportHbmStateChange_hbmOffDisplayOff_reported() {
        mState.setAutoBrightnessEnabled(true);
        // Log HBM on sunlight
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Log HBM off due to display
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.setAutoBrightnessEnabled(false);
        mState.setAutoBrightnessOffByState(true);
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN),
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_DISPLAY_OFF));
    }

    @Test
    public void reportHbmStateChange_hbmOffHdrOnSunlight_reported() {
        mState.setAutoBrightnessEnabled(true);
        // Log HBM on sunlight
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Log HBM off with HDR layer
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.setHdrLayerPresent(true);
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN),
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_HDR_PLAYING));
    }

    @Test
    public void reportHbmStateChange_hbmOffLowBrightness_reported() {
        mState.setAutoBrightnessEnabled(true);
        // Log HBM on sunlight
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_SUNLIGHT);
        mState.setBrightness(HIGH_BRIGHTNESS, HIGH_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.setInAllowedAmbientRange(true);
        mState.setTimeAvailable(true);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ HIGH_BRIGHTNESS);
        // Log HBM off requested
        mState.setHbmMode(HIGH_BRIGHTNESS_MODE_OFF);
        mState.setBrightness(NORMAL_BRIGHTNESS, NORMAL_BRIGHTNESS, BRIGHTNESS_MAX_REASON_NONE);
        mState.reportHbmStateChange(/* hdrBrightnessValue= */ NORMAL_BRIGHTNESS);
        assertLogs(
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_ON_SUNLIGHT,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_TRANSITION_REASON_UNKNOWN),
                expectedLog(
                        DISPLAY_HBM_STATE_CHANGED__STATE__HBM_OFF,
                        DISPLAY_HBM_STATE_CHANGED__REASON__HBM_SV_OFF_LOW_REQUESTED_BRIGHTNESS));
    }

    private void assertLogs(HbmStateChanged... logs) {
        assertThat(mStatsReporter.reportedStates).containsExactlyElementsIn(logs).inOrder();
    }

    private static HbmStateChanged expectedLog(int state, int reason) {
        return new HbmStateChanged(DISPLAY_STATS_ID, state, reason);
    }

    private record HbmStateChanged(int displayId, int state, int reason) {}

    private final class TestStatsReporter implements HighBrightnessModeState.StatsReporter {
        public final List<HbmStateChanged> reportedStates = new ArrayList<>();

        @Override
        public void reportHbmStateChange(int display, int state, int reason) {
            reportedStates.add(new HbmStateChanged(display, state, reason));
        }
    }
}
