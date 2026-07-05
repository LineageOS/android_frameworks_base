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
import android.opengl.Matrix;

import java.util.Arrays;

/**
 * Control the color transform for color filter accessibility.
 */
public class ColorFilterTintController extends TintController {

    private final float[] mMatrix = new float[16];

    @Override
    public void setUp(Context context, boolean needsLinear) {
        // Reset to identity matrix by default
        Matrix.setIdentityM(mMatrix, 0);
    }

    @Override
    public void setMatrix(@ColorInt int color) {
        // TODO(b/531454847): Implement 4x4 matrix derivation in applying color filtering to
        // matrix diagonal: M[channel] = 1.0 - k * S * (1.0 - BaseColor) with normalized
        // intensity coefficient clamping.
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
