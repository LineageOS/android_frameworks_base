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

package android.view;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link ViewPropertyAnimator}'s trace name generation.
 */
@android.platform.test.annotations.DisabledOnRavenwood
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ViewPropertyAnimatorTraceNameTest {

    @Test
    public void propertyMaskToString_singleProperty_alpha() {
        assertThat(ViewPropertyAnimator.propertyMaskToString(ViewPropertyAnimator.ALPHA))
                .isEqualTo("alpha");
    }

    @Test
    public void propertyMaskToString_singleProperty_translationX() {
        assertThat(ViewPropertyAnimator.propertyMaskToString(ViewPropertyAnimator.TRANSLATION_X))
                .isEqualTo("translationX");
    }

    @Test
    public void propertyMaskToString_singleProperty_scaleY() {
        assertThat(ViewPropertyAnimator.propertyMaskToString(ViewPropertyAnimator.SCALE_Y))
                .isEqualTo("scaleY");
    }

    @Test
    public void propertyMaskToString_multipleProperties() {
        int mask = ViewPropertyAnimator.ALPHA | ViewPropertyAnimator.TRANSLATION_Y;
        assertThat(ViewPropertyAnimator.propertyMaskToString(mask))
                .isEqualTo("translationY,alpha");
    }

    @Test
    public void propertyMaskToString_allProperties() {
        int mask = ViewPropertyAnimator.TRANSLATION_X | ViewPropertyAnimator.TRANSLATION_Y
                | ViewPropertyAnimator.TRANSLATION_Z | ViewPropertyAnimator.SCALE_X
                | ViewPropertyAnimator.SCALE_Y | ViewPropertyAnimator.ROTATION
                | ViewPropertyAnimator.ROTATION_X | ViewPropertyAnimator.ROTATION_Y
                | ViewPropertyAnimator.X | ViewPropertyAnimator.Y
                | ViewPropertyAnimator.Z | ViewPropertyAnimator.ALPHA;
        assertThat(ViewPropertyAnimator.propertyMaskToString(mask))
                .isEqualTo("translationX,translationY,translationZ,scaleX,scaleY,"
                        + "rotation,rotationX,rotationY,x,y,z,alpha");
    }

    @Test
    public void propertyMaskToString_emptyMask() {
        assertThat(ViewPropertyAnimator.propertyMaskToString(ViewPropertyAnimator.NONE))
                .isEqualTo("unknown");
    }

    @Test
    public void propertyMaskToString_unknownBits_ignored() {
        // Bits beyond the known 12 properties should be silently ignored
        int mask = ViewPropertyAnimator.ALPHA | (1 << 16);
        assertThat(ViewPropertyAnimator.propertyMaskToString(mask))
                .isEqualTo("alpha");
    }
}
