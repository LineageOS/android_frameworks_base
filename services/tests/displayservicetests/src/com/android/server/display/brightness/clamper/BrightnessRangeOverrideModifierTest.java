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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import android.hardware.display.BrightnessInfo;
import android.hardware.display.BrightnessRangeOverrideRequest;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.RemoteException;
import android.testing.TestableContext;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.server.display.DisplayBrightnessState;
import com.android.server.display.brightness.BrightnessRangeOverride;
import com.android.server.testutils.TestHandler;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.mockito.junit.MockitoJUnit;
import org.mockito.junit.MockitoRule;

@SmallTest
public class BrightnessRangeOverrideModifierTest {
    private static final int REASON = BrightnessRangeOverrideRequest.REASON_USER_AUTHENTICATION;

    @Rule
    public final TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getInstrumentation().getContext());
    @Rule public final MockitoRule mMockitoJUnit = MockitoJUnit.rule();

    @Mock private IBinder mToken;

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
        // Set valid override to check invalid overrides will not affect it.
        setBrightnessRange(0.1f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
        assertModifierBrightnessRange(0.1f, 0.7f);

        setBrightnessRange(-1f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);

        setBrightnessRange(0.1f, 10f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);

        setBrightnessRange(0.5f, 0.4f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);

        // Verify override is unchanged.
        assertModifierBrightnessRange(0.1f, 0.7f);
    }

    @Test
    public void setBrightnessRange_modifiesRange_notifiesListener() {
        int expectedChangeCount = 1;
        setBrightnessRange(0.5f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);
        assertModifierBrightnessRange(0.5f, 0.7f);

        setBrightnessRange(0.1f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);
        assertModifierBrightnessRange(0.1f, 0.7f);

        setBrightnessRange(0.1f, 0.4f, REASON);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);
        assertModifierBrightnessRange(0.1f, 0.4f);

        setBrightnessRange(0.2f, 0.5f, REASON + 1); // Different reason, smaller range
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(expectedChangeCount++);
        assertModifierBrightnessRange(0.2f, 0.4f); // Combined range
    }

    @Test
    public void setBrightnessRange_rangeUnchanged_doesNotNotifiesListener() {
        setBrightnessRange(0.5f, 0.7f);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
        assertModifierBrightnessRange(0.5f, 0.7f);

        setBrightnessRange(0.5f, 0.7f, REASON);
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);

        setBrightnessRange(0.1f, 0.9f, REASON + 1); // Different reason, wider range
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
    }

    @Test
    public void setBrightnessRange_sameTokenSameReason_updatesRangeAndLinksOnce()
            throws Exception {
        IBinder token = mock(IBinder.class);
        setBrightnessRange(0.5f, 0.7f, REASON, token);
        setBrightnessRange(0.4f, 0.6f, REASON, token);
        verify(token).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        verify(token, never()).unlinkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(2);
        assertModifierBrightnessRange(0.4f, 0.6f);
    }

    @Test
    public void setBrightnessRange_sameTokenDifferentReasons_keepsMultipleOverridesAndLinks()
            throws Exception {
        IBinder token = mock(IBinder.class);
        setBrightnessRange(0.5f, 0.7f, REASON, token);
        setBrightnessRange(0.4f, 0.6f, REASON + 1, token);
        verify(token, times(2)).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        verify(token, never()).unlinkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(2);
        assertModifierBrightnessRange(0.5f, 0.6f); // Combined range is [0.5, 0.6]
    }

    @Test
    public void setBrightnessRange_linkToDeathFails_ignoresOverride()
            throws Exception {
        IBinder token1 = mock(IBinder.class);
        IBinder token2 = mock(IBinder.class);
        doThrow(RemoteException.class).when(token2)
                .linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        setBrightnessRange(0.5f, 0.7f, REASON, token1);
        setBrightnessRange(0.4f, 0.6f, REASON, token2);
        verify(token1).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        verify(token1, never()).unlinkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        verify(token2).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
        assertModifierBrightnessRange(0.5f, 0.7f); // First override preserved.
    }

    @Test
    public void setBrightnessRange_sameReasonDifferentTokens_keepsLastOverrideAndUnlinksOldToken()
            throws Exception {
        IBinder token1 = mock(IBinder.class);
        IBinder token2 = mock(IBinder.class);

        setBrightnessRange(0.5f, 0.7f, REASON, token1);
        verify(token1).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
        assertModifierBrightnessRange(0.5f, 0.7f);

        setBrightnessRange(0.6f, 0.8f, REASON, token2);
        verify(token1).unlinkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        verify(token2).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(2);
        assertModifierBrightnessRange(0.6f, 0.8f);
    }

    @Test
    public void setBrightnessRange_fullRange_removesAndUnlinksToken() throws Exception {
        IBinder token = mock(IBinder.class);
        setBrightnessRange(0.5f, 0.7f, REASON, token);
        verify(token).linkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(1);
        assertModifierBrightnessRange(0.5f, 0.7f);

        setBrightnessRange(BRIGHTNESS_MIN, BRIGHTNESS_MAX, REASON, token);
        verify(token).unlinkToDeath(any(IBinder.DeathRecipient.class), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(2);
        assertModifierBrightnessRange(BRIGHTNESS_MIN, BRIGHTNESS_MAX);
    }

    @Test
    public void setBrightnessRange_binderDied_removesAllOverrides() throws Exception {
        ArgumentCaptor<IBinder.DeathRecipient> deathRecipientCaptor =
                ArgumentCaptor.forClass(IBinder.DeathRecipient.class);
        IBinder token = mock(IBinder.class);

        setBrightnessRange(0.5f, 0.7f, REASON, token);
        setBrightnessRange(0.6f, 0.8f, REASON + 1, token);
        verify(token, times(2)).linkToDeath(deathRecipientCaptor.capture(), anyInt());
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(2);
        assertModifierBrightnessRange(0.6f, 0.7f); // Combined range is [0.6, 0.7]

        deathRecipientCaptor.getAllValues().forEach(IBinder.DeathRecipient::binderDied);
        mTestHandler.flush();
        assertThat(mClamperChangeListener.getChangeCount()).isEqualTo(4);
        assertModifierBrightnessRange(BRIGHTNESS_MIN, BRIGHTNESS_MAX);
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
        setBrightnessRange(min, max, reason, mToken);
    }

    private void setBrightnessRange(float min, float max, int reason, IBinder token) {
        mModifier.setBrightnessRange(new BrightnessRangeOverride(min, max, reason, token));
        mTestHandler.flush();
    }

    private void assertModifierBrightnessRange(float min, float max) {
        BrightnessClamperController.ModifiersAggregatedState state =
                new BrightnessClamperController.ModifiersAggregatedState();
        mModifier.applyStateChange(state);
        assertThat(state.mMinOverrideBrightness).isEqualTo(min);
        assertThat(state.mMaxOverrideBrightness).isEqualTo(max);
    }
}
