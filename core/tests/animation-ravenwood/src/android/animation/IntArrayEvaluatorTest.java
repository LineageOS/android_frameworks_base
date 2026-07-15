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

/** Unit tests for {@link IntArrayEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class IntArrayEvaluatorTest {

    @Test
    public void testDefaultConstructorAndEvaluate() {
        // Verify that the default constructor allocates a new array on evaluate().
        IntArrayEvaluator evaluator = new IntArrayEvaluator();
        int[] start = {0, 100};
        int[] end = {10, 200};

        int[] result0 = evaluator.evaluate(0f, start, end);
        assertArrayEquals(new int[] {0, 100}, result0);

        int[] resultHalf = evaluator.evaluate(0.5f, start, end);
        assertArrayEquals(new int[] {5, 150}, resultHalf);
        assertNotSame(result0, resultHalf);

        int[] result1 = evaluator.evaluate(1f, start, end);
        assertArrayEquals(new int[] {10, 200}, result1);
    }

    @Test
    public void testReuseArrayConstructorAndEvaluate() {
        // Verify that passing a reuseArray modifies and returns the exact same array instance.
        int[] reuseArray = new int[2];
        IntArrayEvaluator evaluator = new IntArrayEvaluator(reuseArray);
        int[] start = {10, 20};
        int[] end = {30, 60};

        int[] resultHalf = evaluator.evaluate(0.5f, start, end);
        assertSame(reuseArray, resultHalf);
        assertArrayEquals(new int[] {20, 40}, resultHalf);

        int[] result1 = evaluator.evaluate(1.0f, start, end);
        assertSame(reuseArray, result1);
        assertArrayEquals(new int[] {30, 60}, result1);
    }
}
