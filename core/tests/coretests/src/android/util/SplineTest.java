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

package android.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.test.filters.SmallTest;
import androidx.test.runner.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@SmallTest
@RunWith(AndroidJUnit4.class)
public class SplineTest {

    @Test
    public void testLinearSpline() {
        float[] x = new float[]{0.0f, 10.0f, 20.0f};
        float[] y = new float[]{0.0f, 100.0f, 200.0f};

        Spline spline = Spline.createLinearSpline(x, y);
        assertNotNull(spline);

        assertEquals(0.0f, spline.interpolate(0.0f), 0.001f);
        assertEquals(50.0f, spline.interpolate(5.0f), 0.001f);
        assertEquals(100.0f, spline.interpolate(10.0f), 0.001f);
        assertEquals(150.0f, spline.interpolate(15.0f), 0.001f);
        assertEquals(200.0f, spline.interpolate(20.0f), 0.001f);

        // Clamping check
        assertEquals(0.0f, spline.interpolate(-5.0f), 0.001f);
        assertEquals(200.0f, spline.interpolate(25.0f), 0.001f);
    }

    @Test
    public void testMonotoneCubicSpline() {
        float[] x = new float[]{0.0f, 1.0f, 2.0f};
        float[] y = new float[]{0.0f, 1.0f, 8.0f};

        Spline spline = Spline.createMonotoneCubicSpline(x, y);
        assertNotNull(spline);

        assertEquals(0.0f, spline.interpolate(0.0f), 0.001f);
        assertEquals(1.0f, spline.interpolate(1.0f), 0.001f);
        assertEquals(8.0f, spline.interpolate(2.0f), 0.001f);

        float mid = spline.interpolate(0.5f);
        assertTrue(mid > 0.0f && mid < 1.0f);
    }
}
