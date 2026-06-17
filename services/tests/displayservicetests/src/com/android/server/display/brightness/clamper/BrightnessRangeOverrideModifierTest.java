/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.display.brightness.clamper;

import static android.os.PowerManager.BRIGHTNESS_MAX;
import static android.os.PowerManager.BRIGHTNESS_MIN;
import static com.google.common.truth.Truth.assertThat;

import android.hardware.display.BrightnessInfo;
import android.os.PowerManager;
import android.testing.TestableContext;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.display.DisplayBrightnessState;
import com.android.server.testutils.TestHandler;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

@SmallTest
public class BrightnessRangeOverrideModifierTest {
    private static final int REASON = 1;

    @Rule
    public final TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getInstrumentation().getContext());

    private TestHandler mTestHandler;
    private TestClamperChangeListener mClamperChangeListener;
    private BrightnessRangeOverrideModifier mModifier;

    @Before
    public void setUp() {
        mTestHandler = new TestHandler(null);
        mClamperChangeListener = new TestClamperChangeListener();
        mModifier = new BrightnessRangeOverrideModifier(mTestHandler, mClamperChangeListener);
        mTestHandler.flush();
    }

    @Test
    public void setBrightnessRange_invalidRange_ignored() {
        setBrightnessRange(-1f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(0);

        setBrightnessRange(0.1f, 10f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(0);

        setBrightnessRange(0.5f, 0.4f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(0);
    }

    @Test
    public void setBrightnessRange_modifiesRange_notifiesListener() {
        int expectedChangeCount = 1;
        setBrightnessRange(0.5f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);

        setBrightnessRange(0.1f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);

        setBrightnessRange(0.1f, 0.9f, REASON);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);

        setBrightnessRange(0.4f, 0.5f, REASON + 1); // Different reason, smaller range
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);
    }

    @Test
    public void setBrightnessRange_rangeUnchanged_doesNotNotifiesListener() {
        setBrightnessRange(0.5f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);

        setBrightnessRange(0.5f, 0.7f, REASON);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);

        setBrightnessRange(0f, 1f, REASON + 1); // Different reason, wider range
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
    }

    @Test
    public void apply_brightnessWithinRange_doesNotApply() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        setBrightnessRange(0.2f, 0.8f);

        stateBuilder.setBrightness(0.5f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.5f);
    }

    @Test
    public void apply_brightnessBelowRange_appliesMin() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        setBrightnessRange(0.2f, 0.8f);

        stateBuilder.setBrightness(0.1f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.2f);
    }

    @Test
    public void apply_brightnessAboveRange_appliesMax() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        setBrightnessRange(0.2f, 0.8f);

        stateBuilder.setBrightness(0.9f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.8f);
    }

    @Test
    public void apply_multipleRanges_applyIntersection() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        // Combined range is [0.4, 0.7]
        setBrightnessRange(0.2f, 0.7f, REASON);
        setBrightnessRange(0.4f, 0.9f, REASON + 1);

        stateBuilder.setBrightness(0.3f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.4f);

        stateBuilder.setBrightness(0.8f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.7f);
    }

    @Test
    public void apply_multipleRangesEmptyIntersection_prioritizesMaxLimitAndCropMinLimit() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        // Combined range is [0.5, 0.5]
        setBrightnessRange(0.4f, 0.5f, REASON);
        setBrightnessRange(0.6f, 0.8f, REASON + 1);

        stateBuilder.setBrightness(0.1f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.5f);

        stateBuilder.setBrightness(0.9f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.5f);
    }

    @Test
    public void apply_afterRangeCleared_doesNotApply() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        setBrightnessRange(0.2f, 0.8f);

        stateBuilder.setBrightness(0.9f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.8f);

        setBrightnessRange(PowerManager.BRIGHTNESS_MIN, PowerManager.BRIGHTNESS_MAX);

        stateBuilder.setBrightness(0.9f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.9f);
    }

    @Test
    public void applyStateChange_updatesAggregatedState() {
        BrightnessClamperController.ModifiersAggregatedState state =
                new BrightnessClamperController.ModifiersAggregatedState();

        setBrightnessRange(0.2f, 0.8f, REASON);
        mModifier.applyStateChange(state);
        assertThat(state.mMinOverrideBrightness).isEqualTo(0.2f);
        assertThat(state.mMaxOverrideBrightness).isEqualTo(0.8f);

        // Combined range is [0.3, 0.8]
        setBrightnessRange(0.3f, 0.9f, REASON + 1);
        state = new BrightnessClamperController.ModifiersAggregatedState();
        mModifier.applyStateChange(state);
        assertThat(state.mMinOverrideBrightness).isEqualTo(0.3f);
        assertThat(state.mMaxOverrideBrightness).isEqualTo(0.8f);

        mModifier.stop(); // Modifier is stopped, should not apply
        setBrightnessRange(0.5f, 0.6f, REASON);
        state = new BrightnessClamperController.ModifiersAggregatedState();
        mModifier.applyStateChange(state);
        assertThat(state.mMinOverrideBrightness).isEqualTo(PowerManager.BRIGHTNESS_MIN);
        assertThat(state.mMaxOverrideBrightness).isEqualTo(PowerManager.BRIGHTNESS_MAX);
    }

    @Test
    public void stop_doesNotApplyOverride() {
        DisplayBrightnessState.Builder stateBuilder = DisplayBrightnessState.builder();
        setBrightnessRange(0.2f, 0.8f);

        stateBuilder.setBrightness(0.9f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.8f);

        mModifier.stop();

        stateBuilder.setBrightness(0.9f);
        mModifier.apply(/* request= */ null, stateBuilder);
        assertThat(stateBuilder.getBrightness()).isEqualTo(0.9f);
    }

    private void setBrightnessRange(float min, float max) {
        setBrightnessRange(min, max, REASON);
    }

    private void setBrightnessRange(float min, float max, int reason) {
        mModifier.setBrightnessRange(min, max, reason);
        mTestHandler.flush();
    }
}
