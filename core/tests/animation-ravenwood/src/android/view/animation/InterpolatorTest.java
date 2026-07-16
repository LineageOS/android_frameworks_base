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

package android.view.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.animation.TimeInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link Interpolator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class InterpolatorTest {

    @Test
    public void testGetInterpolation() {
        // Verify that a custom implementation of Interpolator correctly computes interpolation
        // values.
        Interpolator interpolator =
                new Interpolator() {
                    @Override
                    public float getInterpolation(float input) {
                        return input * 2.0f;
                    }
                };
        assertEquals(0.5f, interpolator.getInterpolation(0.25f), 0.001f);
        assertEquals(1.0f, interpolator.getInterpolation(0.5f), 0.001f);
        assertEquals(1.0f, interpolator.getInterpolation(0.5f), 0.001f);
    }

    @Test
    public void testTimeInterpolatorInheritance() {
        // Verify that Interpolator extends TimeInterpolator for Animator compatibility.
        assertTrue(TimeInterpolator.class.isAssignableFrom(Interpolator.class));
    }
}
