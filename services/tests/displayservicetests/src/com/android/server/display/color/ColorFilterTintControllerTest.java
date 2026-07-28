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

import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ColorFilterTintControllerTest {

    private final ColorFilterTintController mTintController = new ColorFilterTintController();

    @Test
    public void getLevel_returnsColorFilterLevel() {
        assertThat(mTintController.getLevel())
                .isEqualTo(DisplayTransformManager.LEVEL_COLOR_MATRIX_COLOR_FILTER);
    }

    @Test
    public void returnsIdentityMatrixWhenNotActivated() {
        mTintController.setMatrix(0xFF0000);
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
    public void setAndGetMatrix_whenActivated() {
        mTintController.setMatrix(0xFF0000);
        mTintController.setActivated(true);
        assertThat(mTintController.getMatrix()).hasLength(16);
    }
}
