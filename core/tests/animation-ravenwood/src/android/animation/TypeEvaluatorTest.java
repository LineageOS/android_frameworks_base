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

/** Unit tests for {@link TypeEvaluator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TypeEvaluatorTest {

    /** Tests evaluating interpolation using FloatEvaluator. */
    @Test
    public void testEvaluate_floatEvaluator() {
        FloatEvaluator evaluator = new FloatEvaluator();
        assertNotNull(evaluator);
        Float result = evaluator.evaluate(0.5f, 0f, 100f);
        assertEquals(50f, result, 0.01f);
    }

    /** Tests evaluating interpolation using IntEvaluator. */
    @Test
    public void testEvaluate_intEvaluator() {
        IntEvaluator evaluator = new IntEvaluator();
        assertNotNull(evaluator);
        Integer result = evaluator.evaluate(0.5f, 0, 100);
        assertEquals(Integer.valueOf(50), result);
    }

    /** Tests evaluating interpolation using a custom TypeEvaluator implementation. */
    @Test
    public void testEvaluate_customEvaluator() {
        TypeEvaluator<String> evaluator =
                new TypeEvaluator<String>() {
                    @Override
                    public String evaluate(float fraction, String startValue, String endValue) {
                        return fraction < 0.5f ? startValue : endValue;
                    }
                };
        assertEquals("start", evaluator.evaluate(0.2f, "start", "end"));
        assertEquals("end", evaluator.evaluate(0.8f, "start", "end"));
    }
}
