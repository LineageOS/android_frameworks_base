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

    private final float[] mMatrix = new float[16];
    private int mDefaultIntensity = DEFAULT_INTENSITY_SCALE;

    @Override
    public void setUp(Context context, boolean needsLinear) {
        if (context != null) {
            mDefaultIntensity = ColorDisplayManager.getDefaultColorFilterIntensity(context);
        }

        // Reset to identity matrix by default
        Matrix.setIdentityM(mMatrix, 0);
    }

    @Override
    public void setMatrix(@ColorInt int color) {
        // Extract and normalize RGB channels to [0.0f, 1.0f]
        float r = ((color >> 16) & 0xFF) / 255.0f;
        float g = ((color >> 8) & 0xFF) / 255.0f;
        float b = (color & 0xFF) / 255.0f;

        // Extract Alpha channel intensity level percentage
        int rawIntensity = (color >> 24) & 0xFF;

        // If intensity is 0, default to 40% strength (or config default)
        int intensity = rawIntensity;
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
