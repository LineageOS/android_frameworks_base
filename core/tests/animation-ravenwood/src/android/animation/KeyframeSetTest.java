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
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link KeyframeSet}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class KeyframeSetTest {

    @Test
    public void testConstructorAndGetKeyframes() {
        Keyframe kf0 = Keyframe.ofFloat(0f, 0f);
        Keyframe kf1 = Keyframe.ofFloat(1f, 100f);
        KeyframeSet set = new KeyframeSet(kf0, kf1);
        assertNotNull(set.getKeyframes());
        assertEquals(2, set.getKeyframes().size());
    }

    @Test
    public void testOfInt() {
        KeyframeSet set = KeyframeSet.ofInt(0, 50, 100);
        assertNotNull(set);
        assertEquals(Integer.class, set.getType());
        assertEquals(3, set.getKeyframes().size());
        assertEquals(Integer.valueOf(50), set.getValue(0.5f));
    }

    @Test
    public void testOfFloat() {
        KeyframeSet set = KeyframeSet.ofFloat(0f, 10f, 20f);
        assertNotNull(set);
        assertEquals(Float.class, set.getType());
        assertEquals(3, set.getKeyframes().size());
        assertEquals(Float.valueOf(10f), set.getValue(0.5f));
    }

    @Test
    public void testOfKeyframe() {
        Keyframe kf0 = Keyframe.ofFloat(0f, 0f);
        Keyframe kf1 = Keyframe.ofFloat(1f, 100f);
        KeyframeSet set = KeyframeSet.ofKeyframe(kf0, kf1);
        assertNotNull(set);
        assertEquals(Float.class, set.getType());
        assertEquals(2, set.getKeyframes().size());
    }

    @Test
    public void testOfObject() {
        KeyframeSet set = KeyframeSet.ofObject("start", "middle", "end");
        assertNotNull(set);
        assertEquals(3, set.getKeyframes().size());
    }

    @Test
    public void testOfPath() {
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes pkf = KeyframeSet.ofPath(path);
        assertNotNull(pkf);
    }

    @Test
    public void testOfPathWithError() {
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes pkf = KeyframeSet.ofPath(path, 0.1f);
        assertNotNull(pkf);
    }

    @Test
    public void testSetEvaluatorAndGetValue() {
        Keyframe kf0 = Keyframe.ofObject(0f, "A");
        Keyframe kf1 = Keyframe.ofObject(1f, "B");
        KeyframeSet set = KeyframeSet.ofKeyframe(kf0, kf1);
        set.setEvaluator(
                (fraction, startValue, endValue) -> fraction < 0.5f ? startValue : endValue);
        assertEquals("A", set.getValue(0.2f));
        assertEquals("B", set.getValue(0.8f));
    }

    @Test
    public void testClone() {
        KeyframeSet set = KeyframeSet.ofFloat(0f, 100f);
        KeyframeSet clone = set.clone();
        assertNotNull(clone);
        assertNotSame(set, clone);
        assertEquals(set.getKeyframes().size(), clone.getKeyframes().size());
        assertEquals(set.getType(), clone.getType());
    }

    @Test
    public void testToString() {
        KeyframeSet set = KeyframeSet.ofInt(10, 20);
        String str = set.toString();
        assertNotNull(str);
        assertTrue(str.contains("10"));
        assertTrue(str.contains("20"));
    }
}
