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

/** Unit tests for {@link FloatKeyframeSet}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class FloatKeyframeSetTest {

    @Test
    public void testOfFloatAndEvaluate() {
        KeyframeSet set = KeyframeSet.ofFloat(10f, 50f);
        assertNotNull(set);
        assertEquals(Float.class, set.getType());
        assertEquals(Float.valueOf(30f), set.getValue(0.5f));
    }

    @Test
    public void testClone() {
        KeyframeSet set = KeyframeSet.ofFloat(0f, 100f);
        KeyframeSet clone = set.clone();
        assertNotNull(clone);
        assertEquals(set.getType(), clone.getType());
    }

    @Test
    public void testGetFloatValue() throws Exception {
        KeyframeSet set = KeyframeSet.ofFloat(10f, 50f);
        java.lang.reflect.Method method = set.getClass().getMethod("getFloatValue", float.class);
        method.setAccessible(true);
        assertEquals(30f, (Float) method.invoke(set, 0.5f), 0.001f);
    }
}
