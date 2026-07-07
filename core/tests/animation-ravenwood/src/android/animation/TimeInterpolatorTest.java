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

package android.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import android.view.animation.LinearInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link TimeInterpolator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TimeInterpolatorTest {

    /** Tests evaluating the interpolation fraction using a LinearInterpolator. */
    @Test
    public void testGetInterpolation_linear() {
        TimeInterpolator interpolator = new LinearInterpolator();
        assertNotNull(interpolator);
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.001f);
        assertEquals(0.25f, interpolator.getInterpolation(0.25f), 0.001f);
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.001f);
        assertEquals(1.0f, interpolator.getInterpolation(1.0f), 0.001f);
    }

    /** Tests evaluating the interpolation fraction using a custom lambda implementation. */
    @Test
    public void testGetInterpolation_custom() {
        TimeInterpolator interpolator =
                new TimeInterpolator() {
                    @Override
                    public float getInterpolation(float input) {
                        return input * input;
                    }
                };
        assertEquals(0.25f, interpolator.getInterpolation(0.5f), 0.001f);
    }
}
