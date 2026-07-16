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

/** Unit tests for {@link IntKeyframeSet}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class IntKeyframeSetTest {

    @Test
    public void testOfIntAndEvaluate() {
        KeyframeSet set = KeyframeSet.ofInt(10, 50);
        assertNotNull(set);
        assertEquals(Integer.class, set.getType());
        assertEquals(Integer.valueOf(30), set.getValue(0.5f));
    }

    @Test
    public void testClone() {
        KeyframeSet set = KeyframeSet.ofInt(0, 100);
        KeyframeSet clone = set.clone();
        assertNotNull(clone);
        assertEquals(set.getType(), clone.getType());
    }

    @Test
    public void testGetIntValue() throws Exception {
        KeyframeSet set = KeyframeSet.ofInt(10, 50);
        java.lang.reflect.Method method = set.getClass().getMethod("getIntValue", float.class);
        method.setAccessible(true);
        assertEquals(30, ((Integer) method.invoke(set, 0.5f)).intValue());
    }
}
