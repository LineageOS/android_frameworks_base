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

import static com.android.server.display.color.DisplayTransformManager.LEVEL_COLOR_MATRIX_COLOR_FILTER;

import android.annotation.ColorInt;
import android.content.Context;
import android.graphics.Color;
import android.graphics.ColorSpace;
import android.hardware.display.ColorDisplayManager;
import android.opengl.Matrix;

import com.android.internal.annotations.VisibleForTesting;

import java.util.Arrays;

/**
 * Control the color transform for color filter accessibility.
 */
public class ColorFilterTintController extends TintController {

    @VisibleForTesting
    static final float MIN_TINT_COEFFICIENT = 0.2f;
    @VisibleForTesting
    static final float MAX_TINT_COEFFICIENT = 1.0f;
    // Tint strength modifier (kept at 1.0f for future flexibility/tuning)
    private static final float TINT_STRENGTH = 1.0f;
    private static final float INTENSITY_SCALE = 100.0f;
    private static final int DEFAULT_INTENSITY_SCALE = 40;

    // BT.709 relative luminance coefficients fallback
    private static final float FALLBACK_BT709_LUMINANCE_RED = 0.2126f;
    private static final float FALLBACK_BT709_LUMINANCE_GREEN = 0.7152f;
    private static final float FALLBACK_BT709_LUMINANCE_BLUE = 0.0722f;

    private static final float BT709_LUMINANCE_RED;
    private static final float BT709_LUMINANCE_GREEN;
    private static final float BT709_LUMINANCE_BLUE;

    static {
        ColorSpace colorSpace = ColorSpace.get(ColorSpace.Named.SRGB);
        if (colorSpace instanceof ColorSpace.Rgb) {
            float[] transform = ((ColorSpace.Rgb) colorSpace).getTransform();
            BT709_LUMINANCE_RED = transform[1];
            BT709_LUMINANCE_GREEN = transform[4];
            BT709_LUMINANCE_BLUE = transform[7];
        } else {
            BT709_LUMINANCE_RED = FALLBACK_BT709_LUMINANCE_RED;
            BT709_LUMINANCE_GREEN = FALLBACK_BT709_LUMINANCE_GREEN;
            BT709_LUMINANCE_BLUE = FALLBACK_BT709_LUMINANCE_BLUE;
        }
    }

    private final float[] mMatrix = new float[16];
    private int mDefaultIntensity;
    private int mDefaultColor;

    @Override
    public void setUp(Context context, boolean needsLinear) {
        mDefaultIntensity = ColorDisplayManager.getDefaultColorFilterIntensity(context);
        mDefaultColor = ColorDisplayManager.getDefaultColorFilterColor(context);

        // Reset to identity matrix by default
        Matrix.setIdentityM(mMatrix, 0);
    }

    @Override
    public void setMatrix(@ColorInt int color) {
        int finalColor = color;
        if (!isPureHueColor(finalColor)) {
            finalColor = ((mDefaultIntensity & 0xFF) << 24) | (mDefaultColor & 0xFFFFFF);
        }

        // Extract and normalize RGB channels to [0.0f, 1.0f]
        float r = ((finalColor >> 16) & 0xFF) / 255.0f;
        float g = ((finalColor >> 8) & 0xFF) / 255.0f;
        float b = (finalColor & 0xFF) / 255.0f;

        // Extract Alpha channel intensity level percentage
        // If intensity is 0, default to 40% strength (or config default)
        int intensity = (finalColor >> 24) & 0xFF;
        if (intensity == 0) {
            intensity = mDefaultIntensity;
        }
        float rawCoefficient = intensity / INTENSITY_SCALE;

        float tintCoefficient = Math.max(MIN_TINT_COEFFICIENT,
                Math.min(MAX_TINT_COEFFICIENT, rawCoefficient));
        float totalSuppression = tintCoefficient * TINT_STRENGTH;

        // Apply color filtering to the matrix diagonal
        mMatrix[0] = 1.0f - totalSuppression * (1.0f - r);  // Red channel
        mMatrix[5] = 1.0f - totalSuppression * (1.0f - g);  // Green channel
        mMatrix[10] = 1.0f - totalSuppression * (1.0f - b); // Blue channel
    }

    /**
     * Validates if the specified color is a pure hue selected from the 360-degree HSV spectrum.
     *
     * <p>
     * In HSV color space, all valid 360-degree spectrum colors (Red, Orange, Yellow, Green, Cyan,
     * Blue, Magenta, etc.) have ~100% Saturation and Brightness.
     * Only non-spectrum colors (like White, Black, Grey, or muddy dark browns) have
     * Saturation/Brightness < 0.95 and return false.
     *
     * @param color the ARGB/RGB color integer to validate
     * @return {@code true} if the color is a valid pure hue (Saturation and Brightness >= 0.95);
     *         {@code false} otherwise
     */
    private boolean isPureHueColor(@ColorInt int color) {
        if (color == 0) {
            return false;
        }

        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);

        boolean isFullySaturated = hsv[1] >= 0.95f;
        boolean isFullBrightness = hsv[2] >= 0.95f;
        return isFullySaturated && isFullBrightness;
    }

    /**
     * Get the relative luminance of the current color filter matrix or -1 if controller is not
     * activated.
     */
    public float getLuminance() {
        if (!isActivated()) {
            return -1f;
        }

        // Calculate relative luminance using BT.709 / sRGB linear luminance coefficients
        return BT709_LUMINANCE_RED * mMatrix[0] + BT709_LUMINANCE_GREEN * mMatrix[5]
                + BT709_LUMINANCE_BLUE * mMatrix[10];
    }

    @Override
    public float[] getMatrix() {
        return isActivated() ? Arrays.copyOf(mMatrix, mMatrix.length)
                : ColorDisplayService.MATRIX_IDENTITY;
    }

    @Override
    public int getLevel() {
        return LEVEL_COLOR_MATRIX_COLOR_FILTER;
    }

    @Override
    public boolean isAvailable(Context context) {
        return android.view.accessibility.Flags.enableColorFilter();
    }
}
