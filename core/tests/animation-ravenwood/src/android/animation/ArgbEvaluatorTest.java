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
import static org.junit.Assert.assertTrue;

import android.graphics.Color;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ArgbEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ArgbEvaluatorTest {

    @Test
    public void testGetInstance() {
        // Ensure getInstance() returns a non-null singleton instance.
        ArgbEvaluator instance1 = ArgbEvaluator.getInstance();
        ArgbEvaluator instance2 = ArgbEvaluator.getInstance();
        assertNotNull(instance1);
        assertSame(instance1, instance2);
    }

    @Test
    public void testEvaluate() {
        ArgbEvaluator evaluator = new ArgbEvaluator();
        int startColor = 0xFF000000; // Black
        int endColor = 0xFFFFFFFF; // White

        // At fraction 0, result should match startColor.
        Object result0 = evaluator.evaluate(0.0f, startColor, endColor);
        assertEquals(startColor, (int) result0);

        // At fraction 1, result should match endColor.
        Object result1 = evaluator.evaluate(1.0f, startColor, endColor);
        assertEquals(endColor, (int) result1);

        // At fraction 0.5, each channel should be interpolated in linear space and converted back.
        Object resultHalf = evaluator.evaluate(0.5f, startColor, endColor);
        assertNotNull(resultHalf);
        assertTrue((int) resultHalf != startColor && (int) resultHalf != endColor);
    }

    @Test
    public void testEvaluateColorLong() {
        long startColor = Color.pack(Color.RED);
        long endColor = Color.pack(Color.BLUE);

        // At fraction 0, result should match startColor.
        long result0 = ArgbEvaluator.evaluateColorLong(0.0f, startColor, endColor);
        assertEquals(startColor, result0);

        // At fraction 1, result should match endColor.
        long result1 = ArgbEvaluator.evaluateColorLong(1.0f, startColor, endColor);
        assertEquals(endColor, result1);

        // At fraction 0.5, result should be an interpolated ColorLong in OkLab space.
        long resultHalf = ArgbEvaluator.evaluateColorLong(0.5f, startColor, endColor);
        assertEquals(Color.colorSpace(startColor), Color.colorSpace(resultHalf));
        assertTrue(resultHalf != startColor && resultHalf != endColor);
    }
}
