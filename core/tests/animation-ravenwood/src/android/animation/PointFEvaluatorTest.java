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
import static org.junit.Assert.assertSame;

import android.graphics.PointF;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link PointFEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PointFEvaluatorTest {

    /** Tests default constructor initialization. */
    @Test
    public void testConstructor() {
        PointFEvaluator evaluator = new PointFEvaluator();
        assertNotNull(evaluator);
    }

    /** Tests constructor initialization with a reuse PointF object. */
    @Test
    public void testConstructorWithReuse() {
        PointF reuse = new PointF();
        PointFEvaluator evaluator = new PointFEvaluator(reuse);
        assertNotNull(evaluator);
    }

    /** Tests linear interpolation between start and end PointF values without a reuse object. */
    @Test
    public void testEvaluate() {
        PointFEvaluator evaluator = new PointFEvaluator();
        PointF start = new PointF(0f, 10f);
        PointF end = new PointF(100f, 200f);

        PointF result = evaluator.evaluate(0.5f, start, end);
        assertNotNull(result);
        assertEquals(50f, result.x, 0.01f);
        assertEquals(105f, result.y, 0.01f);
    }

    /** Tests linear interpolation between start and end PointF values with a reuse object. */
    @Test
    public void testEvaluateWithReuse() {
        PointF reuse = new PointF();
        PointFEvaluator evaluator = new PointFEvaluator(reuse);
        PointF start = new PointF(0f, 0f);
        PointF end = new PointF(100f, 100f);

        PointF result = evaluator.evaluate(0.25f, start, end);
        assertNotNull(result);
        assertSame(reuse, result);
        assertEquals(25f, result.x, 0.01f);
        assertEquals(25f, result.y, 0.01f);
    }
}
