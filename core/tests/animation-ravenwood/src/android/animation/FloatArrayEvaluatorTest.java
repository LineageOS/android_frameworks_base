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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link FloatArrayEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class FloatArrayEvaluatorTest {

    @Test
    public void testDefaultConstructorAndEvaluate() {
        // Verify that the default constructor allocates a new array on evaluate().
        FloatArrayEvaluator evaluator = new FloatArrayEvaluator();
        float[] start = {0f, 100f};
        float[] end = {10f, 200f};

        float[] result0 = evaluator.evaluate(0f, start, end);
        assertArrayEquals(new float[] {0f, 100f}, result0, 0.001f);

        float[] resultHalf = evaluator.evaluate(0.5f, start, end);
        assertArrayEquals(new float[] {5f, 150f}, resultHalf, 0.001f);
        assertNotSame(result0, resultHalf);

        float[] result1 = evaluator.evaluate(1f, start, end);
        assertArrayEquals(new float[] {10f, 200f}, result1, 0.001f);
    }

    @Test
    public void testReuseArrayConstructorAndEvaluate() {
        // Verify that passing a reuseArray modifies and returns the exact same array instance.
        float[] reuseArray = new float[2];
        FloatArrayEvaluator evaluator = new FloatArrayEvaluator(reuseArray);
        float[] start = {10f, 20f};
        float[] end = {30f, 60f};

        float[] resultHalf = evaluator.evaluate(0.5f, start, end);
        assertSame(reuseArray, resultHalf);
        assertArrayEquals(new float[] {20f, 40f}, resultHalf, 0.001f);

        float[] result1 = evaluator.evaluate(1.0f, start, end);
        assertSame(reuseArray, result1);
        assertArrayEquals(new float[] {30f, 60f}, result1, 0.001f);
    }
}
