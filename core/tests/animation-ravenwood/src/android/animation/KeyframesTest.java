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

import java.util.List;

/**
 * Unit tests for {@link Keyframes}, {@link Keyframes.IntKeyframes}, and {@link
 * Keyframes.FloatKeyframes}.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class KeyframesTest {

    /** Tests setting the TypeEvaluator on a Keyframes instance. */
    @Test
    public void testSetEvaluator() {
        Keyframes keyframes = KeyframeSet.ofFloat(0f, 100f);
        keyframes.setEvaluator((fraction, startValue, endValue) -> 999f);
        assertEquals(999f, (Float) keyframes.getValue(0.5f), 0.001f);
    }

    /** Tests retrieving the value type contained by the Keyframes. */
    @Test
    public void testGetType() {
        Keyframes keyframes = KeyframeSet.ofFloat(0f, 1f);
        assertEquals(Float.class, keyframes.getType());
    }

    /** Tests evaluating the animated value at a given fraction. */
    @Test
    public void testGetValue() {
        Keyframes keyframes = KeyframeSet.ofFloat(0f, 100f);
        Float value = (Float) keyframes.getValue(0.5f);
        assertEquals(50f, value, 0.01f);
    }

    /** Tests retrieving the list of Keyframe objects contained in the Keyframes instance. */
    @Test
    public void testGetKeyframes() {
        Keyframes keyframes = KeyframeSet.ofFloat(0f, 50f, 100f);
        List<Keyframe> list = keyframes.getKeyframes();
        assertNotNull(list);
        assertEquals(3, list.size());
    }

    /** Tests cloning a Keyframes instance. */
    @Test
    public void testClone() {
        Keyframes keyframes = KeyframeSet.ofFloat(0f, 100f);
        Keyframes clone = keyframes.clone();
        assertNotNull(clone);
        assertEquals(keyframes.getType(), clone.getType());
    }

    /** Tests primitive integer value calculation on IntKeyframes. */
    @Test
    public void testGetIntValue() {
        Keyframes.IntKeyframes intKeyframes = (Keyframes.IntKeyframes) KeyframeSet.ofInt(0, 100);
        int value = intKeyframes.getIntValue(0.5f);
        assertEquals(50, value);
    }

    /** Tests primitive float value calculation on FloatKeyframes. */
    @Test
    public void testGetFloatValue() {
        Keyframes.FloatKeyframes floatKeyframes =
                (Keyframes.FloatKeyframes) KeyframeSet.ofFloat(0f, 100f);
        float value = floatKeyframes.getFloatValue(0.5f);
        assertEquals(50f, value, 0.01f);
    }
}
