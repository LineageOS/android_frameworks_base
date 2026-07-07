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

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link FloatEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class FloatEvaluatorTest {

    @Test
    public void testConstructor() {
        // Verify that FloatEvaluator can be instantiated cleanly.
        FloatEvaluator evaluator = new FloatEvaluator();
        assertNotNull(evaluator);
    }

    @Test
    public void testEvaluate() {
        FloatEvaluator evaluator = new FloatEvaluator();
        float startValue = 10.0f;
        float endValue = 50.0f;

        // Verify linear interpolation at various fractions.
        assertEquals(10.0f, evaluator.evaluate(0.0f, startValue, endValue), 0.001f);
        assertEquals(30.0f, evaluator.evaluate(0.5f, startValue, endValue), 0.001f);
        assertEquals(50.0f, evaluator.evaluate(1.0f, startValue, endValue), 0.001f);

        // Verify extrapolation beyond 0 and 1 bounds.
        assertEquals(-10.0f, evaluator.evaluate(-0.5f, startValue, endValue), 0.001f);
        assertEquals(70.0f, evaluator.evaluate(1.5f, startValue, endValue), 0.001f);
    }
}
