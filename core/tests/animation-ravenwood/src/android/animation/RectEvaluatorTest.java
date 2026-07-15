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

import android.graphics.Rect;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link RectEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class RectEvaluatorTest {

    /** Tests default constructor initialization. */
    @Test
    public void testConstructor() {
        RectEvaluator evaluator = new RectEvaluator();
        assertNotNull(evaluator);
    }

    /** Tests constructor initialization with a reuse Rect object. */
    @Test
    public void testConstructorWithReuse() {
        Rect reuse = new Rect();
        RectEvaluator evaluator = new RectEvaluator(reuse);
        assertNotNull(evaluator);
    }

    /** Tests linear interpolation between start and end Rect values without a reuse object. */
    @Test
    public void testEvaluate() {
        RectEvaluator evaluator = new RectEvaluator();
        Rect start = new Rect(0, 0, 10, 10);
        Rect end = new Rect(100, 100, 110, 110);

        Rect result = evaluator.evaluate(0.5f, start, end);
        assertNotNull(result);
        assertEquals(50, result.left);
        assertEquals(50, result.top);
        assertEquals(60, result.right);
        assertEquals(60, result.bottom);
    }

    /** Tests linear interpolation between start and end Rect values with a reuse object. */
    @Test
    public void testEvaluateWithReuse() {
        Rect reuse = new Rect();
        RectEvaluator evaluator = new RectEvaluator(reuse);
        Rect start = new Rect(0, 0, 0, 0);
        Rect end = new Rect(100, 200, 300, 400);

        Rect result = evaluator.evaluate(0.25f, start, end);
        assertNotNull(result);
        assertSame(reuse, result);
        assertEquals(25, result.left);
        assertEquals(50, result.top);
        assertEquals(75, result.right);
        assertEquals(100, result.bottom);
    }
}
