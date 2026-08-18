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

package com.android.server.display.color;

import static com.google.common.truth.Truth.assertThat;

import android.testing.TestableContext;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ColorFilterTintControllerTest {

    @Rule
    public final TestableContext mContext =
            new TestableContext(InstrumentationRegistry.getInstrumentation().getContext());

    private ColorFilterTintController mTintController;

    @Before
    public void setUp() {
        mTintController = new ColorFilterTintController();
        mTintController.setUp(mContext, /* needsLinear= */ false);
    }

    @Test
    public void getLevel_returnsColorFilterLevel() {
        assertThat(mTintController.getLevel())
                .isEqualTo(DisplayTransformManager.LEVEL_COLOR_MATRIX_COLOR_FILTER);
    }

    @Test
    public void returnsIdentityMatrixWhenNotActivated() {
        // Red color with 50% intensity (intensity = 50%, R = 255, G = 0, B = 0)
        final int redWith50PercentIntensity = makeColorFilterInt(
                /* intensityPercent= */ 50, /* r= */ 255, /* g= */ 0, /* b= */ 0);
        mTintController.setMatrix(redWith50PercentIntensity);
        mTintController.setActivated(false);
        assertThat(mTintController.getMatrix()).usingTolerance(0.00001f)
                .containsExactly(
                        1f, 0f, 0f, 0f,
                        0f, 1f, 0f, 0f,
                        0f, 0f, 1f, 0f,
                        0f, 0f, 0f, 1f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withColor_appliesColorMatrix() {
        // Red color with 50% intensity (intensity = 50%, R = 255, G = 0, B = 0)
        final int redWith50PercentIntensity = makeColorFilterInt(
                /* intensityPercent= */ 50, /* r= */ 255, /* g= */ 0, /* b= */ 0);
        mTintController.setMatrix(redWith50PercentIntensity);
        mTintController.setActivated(true);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        1.0f, 0.0f, 0.0f, 0.0f,
                        0.0f, 0.5f, 0.0f, 0.0f,
                        0.0f, 0.0f, 0.5f, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withYellowSpectrumHue_appliesColorMatrix() {
        // Yellow spectrum hue (60°) with 50% intensity (intensity = 50%, R = 255, G = 255, B = 0)
        final int yellowWith50PercentIntensity = makeColorFilterInt(
                /* intensityPercent= */ 50, /* r= */ 255, /* g= */ 255, /* b= */ 0);
        mTintController.setMatrix(yellowWith50PercentIntensity);
        mTintController.setActivated(true);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        1.0f, 0.0f, 0.0f, 0.0f,
                        0.0f, 1.0f, 0.0f, 0.0f,
                        0.0f, 0.0f, 0.5f, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withPureWhite_appliesDefaultColor() {
        // Pure White (R = 255, G = 255, B = 255) has saturation 0.0 < 0.95 and fails isPureHueColor
        final int whiteColor = makeColorFilterInt(
                /* intensityPercent= */ 100, /* r= */ 255, /* g= */ 255, /* b= */ 255);
        mTintController.setMatrix(whiteColor);
        mTintController.setActivated(true);

        final int defaultIntensity = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_colorFilterDefaultIntensity);
        final float expectedSuppression = 1.0f - (defaultIntensity / 100.0f);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        expectedSuppression, 0.0f, 0.0f, 0.0f,
                        0.0f, expectedSuppression, 0.0f, 0.0f,
                        0.0f, 0.0f, 1.0f, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withPureBlack_appliesDefaultColor() {
        // Pure Black (R = 0, G = 0, B = 0) has brightness 0.0 < 0.95 and fails isPureHueColor
        final int blackColor = makeColorFilterInt(
                /* intensityPercent= */ 100, /* r= */ 0, /* g= */ 0, /* b= */ 0);
        mTintController.setMatrix(blackColor);
        mTintController.setActivated(true);

        final int defaultIntensity = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_colorFilterDefaultIntensity);
        final float expectedSuppression = 1.0f - (defaultIntensity / 100.0f);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        expectedSuppression, 0.0f, 0.0f, 0.0f,
                        0.0f, expectedSuppression, 0.0f, 0.0f,
                        0.0f, 0.0f, 1.0f, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withZeroColor_appliesDefaultColorAndIntensity() {
        // When color is 0, fallback to default color (Blue, 0x0000FF) with default intensity (40%)
        mTintController.setMatrix(0);
        mTintController.setActivated(true);

        final int defaultIntensity = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_colorFilterDefaultIntensity);
        final float expectedSuppression = 1.0f - (defaultIntensity / 100.0f);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        expectedSuppression, 0.0f, 0.0f, 0.0f,
                        0.0f, expectedSuppression, 0.0f, 0.0f,
                        0.0f, 0.0f, 1.0f, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withZeroIntensity_appliesDefaultIntensity() {
        final int defaultIntensity = mContext.getResources().getInteger(
                com.android.internal.R.integer.config_colorFilterDefaultIntensity);
        final float expectedSuppression = 1.0f - (defaultIntensity / 100.0f);

        final int greenWithZeroIntensity = makeColorFilterInt(
                /* intensityPercent= */ 0, /* r= */ 0, /* g= */ 255, /* b= */ 0);
        mTintController.setMatrix(greenWithZeroIntensity);
        mTintController.setActivated(true);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        expectedSuppression, 0.0f, 0.0f, 0.0f,
                        0.0f, 1.0f, 0.0f, 0.0f,
                        0.0f, 0.0f, expectedSuppression, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withLowIntensity_clampsToMinCoefficient() {
        // Use an intensity (10%) lower than MIN_TINT_COEFFICIENT (20%), so the controller
        // clamps the coefficient to MIN_TINT_COEFFICIENT (0.2f), yielding suppression
        // 1.0f - MIN_TINT_COEFFICIENT = 0.8f for suppressed channels.
        final int minPct = (int) (ColorFilterTintController.MIN_TINT_COEFFICIENT * 100);
        final int intensityBelowMin = minPct - 10;
        final float expectedSuppression = 1.0f - ColorFilterTintController.MIN_TINT_COEFFICIENT;

        final int blueWithLowIntensity = makeColorFilterInt(
                /* intensityPercent= */ intensityBelowMin, /* r= */ 0, /* g= */ 0, /* b= */ 255);
        mTintController.setMatrix(blueWithLowIntensity);
        mTintController.setActivated(true);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        expectedSuppression, 0.0f, 0.0f, 0.0f,
                        0.0f, expectedSuppression, 0.0f, 0.0f,
                        0.0f, 0.0f, 1.0f, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void setAndGetMatrix_withHighIntensity_clampsToMaxCoefficient() {
        // Use an intensity higher than MAX_TINT_COEFFICIENT (200%), so the controller
        // clamps the coefficient to MAX_TINT_COEFFICIENT (1.0f), yielding suppression
        // 1.0f - MAX_TINT_COEFFICIENT = 0.0f for suppressed channels.
        final int maxPct = (int) (ColorFilterTintController.MAX_TINT_COEFFICIENT * 100);
        final int intensityAboveMax = maxPct + 100;
        final float expectedSuppression = 1.0f - ColorFilterTintController.MAX_TINT_COEFFICIENT;

        final int redWithHighIntensity = makeColorFilterInt(
                /* intensityPercent= */ intensityAboveMax, /* r= */ 255, /* g= */ 0, /* b= */ 0);
        mTintController.setMatrix(redWithHighIntensity);
        mTintController.setActivated(true);

        assertThat(mTintController.getMatrix()).usingTolerance(0.0001f)
                .containsExactly(
                        1.0f, 0.0f, 0.0f, 0.0f,
                        0.0f, expectedSuppression, 0.0f, 0.0f,
                        0.0f, 0.0f, expectedSuppression, 0.0f,
                        0.0f, 0.0f, 0.0f, 1.0f)
                .inOrder();
    }

    @Test
    public void getLuminance_whenNotActivated_returnsMinusOne() {
        // Given matrix is set with a color tint, but the controller is deactivated
        final int redWith50PercentIntensity = makeColorFilterInt(
                /* intensityPercent= */ 50, /* r= */ 255, /* g= */ 0, /* b= */ 0);
        mTintController.setMatrix(redWith50PercentIntensity);
        mTintController.setActivated(false);

        // Expect -1.0f when not activated
        assertThat(mTintController.getLuminance()).isEqualTo(-1.0f);
    }

    @Test
    public void getLuminance_whenActivated_returnsRelativeLuminance() {
        // Red hue with 50% intensity yields matrix diagonal: R = 1.0, G = 0.5, B = 0.5
        final int redWith50PercentIntensity = makeColorFilterInt(
                /* intensityPercent= */ 50, /* r= */ 255, /* g= */ 0, /* b= */ 0);
        mTintController.setMatrix(redWith50PercentIntensity);
        mTintController.setActivated(true);

        // Relative luminance = (0.2126 * 1.0) + (0.7152 * 0.5) + (0.0722 * 0.5) = 0.6063
        final float expectedLuminance = 0.2126f * 1.0f + 0.7152f * 0.5f + 0.0722f * 0.5f;

        assertThat(mTintController.getLuminance())
                .isWithin(0.001f)
                .of(expectedLuminance);
    }

    /**
     * Helper to construct a packed ARGB color integer.
     * Alpha byte stores intensity percentage (0-100), RGB store color channels (0-255).
     */
    private static int makeColorFilterInt(int intensityPercent, int r, int g, int b) {
        return ((intensityPercent & 0xFF) << 24)
                | ((r & 0xFF) << 16)
                | ((g & 0xFF) << 8)
                | (b & 0xFF);
    }
}
