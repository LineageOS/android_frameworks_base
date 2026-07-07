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
import static org.junit.Assert.assertTrue;

import android.graphics.Path;
import android.graphics.PointF;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link PathKeyframes}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PathKeyframesTest {

    /** Tests basic constructor initialization with a Path. */
    @Test
    public void testConstructor() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        assertNotNull(keyframes);
    }

    /** Tests constructor initialization with a Path and error tolerance. */
    @Test
    public void testConstructorWithError() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path, 0.1f);
        assertNotNull(keyframes);
    }

    /** Tests retrieving the list of Keyframe objects (expected to be empty in PathKeyframes). */
    @Test
    public void testGetKeyframes() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        assertNotNull(keyframes.getKeyframes());
        assertTrue(keyframes.getKeyframes().isEmpty());
    }

    /** Tests evaluating the PointF coordinate value along the Path at various fractions. */
    @Test
    public void testGetValue() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);

        PointF start = (PointF) keyframes.getValue(0f);
        assertNotNull(start);
        assertEquals(0f, start.x, 0.01f);
        assertEquals(0f, start.y, 0.01f);

        PointF mid = (PointF) keyframes.getValue(0.5f);
        assertNotNull(mid);
        assertEquals(50f, mid.x, 1f);
        assertEquals(50f, mid.y, 1f);

        PointF end = (PointF) keyframes.getValue(1f);
        assertNotNull(end);
        assertEquals(100f, end.x, 0.01f);
        assertEquals(100f, end.y, 0.01f);
    }

    /** Tests setting a TypeEvaluator (no-op in PathKeyframes). */
    @Test
    public void testSetEvaluator() {
        // additionally, setEvaluator is empty in PathKeyframes.
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        // setEvaluator is a no-op in PathKeyframes; call it to verify no exceptions are thrown.
        keyframes.setEvaluator(null);
        assertNotNull(keyframes);
    }

    /** Tests retrieving the value type contained by PathKeyframes. */
    @Test
    public void testGetType() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        assertEquals(PointF.class, keyframes.getType());
    }

    /** Tests cloning a PathKeyframes instance. */
    @Test
    public void testClone() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        Keyframes clone = keyframes.clone();
        assertNotNull(clone);
        assertEquals(PointF.class, clone.getType());
    }

    /** Tests creating float keyframes for the X coordinate and evaluating values. */
    @Test
    public void testCreateXFloatKeyframes() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        Keyframes.FloatKeyframes xKeyframes = keyframes.createXFloatKeyframes();
        assertNotNull(xKeyframes);
        assertEquals(Float.class, xKeyframes.getType());
        assertEquals(50f, xKeyframes.getFloatValue(0.5f), 1f);
    }

    /** Tests creating float keyframes for the Y coordinate and evaluating values. */
    @Test
    public void testCreateYFloatKeyframes() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        Keyframes.FloatKeyframes yKeyframes = keyframes.createYFloatKeyframes();
        assertNotNull(yKeyframes);
        assertEquals(Float.class, yKeyframes.getType());
        assertEquals(50f, yKeyframes.getFloatValue(0.5f), 1f);
    }

    /** Tests creating int keyframes for the X coordinate and evaluating values. */
    @Test
    public void testCreateXIntKeyframes() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        Keyframes.IntKeyframes xKeyframes = keyframes.createXIntKeyframes();
        assertNotNull(xKeyframes);
        assertEquals(Integer.class, xKeyframes.getType());
        assertEquals(50, xKeyframes.getIntValue(0.5f));
    }

    /** Tests creating int keyframes for the Y coordinate and evaluating values. */
    @Test
    public void testCreateYIntKeyframes() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PathKeyframes keyframes = new PathKeyframes(path);
        Keyframes.IntKeyframes yKeyframes = keyframes.createYIntKeyframes();
        assertNotNull(yKeyframes);
        assertEquals(Integer.class, yKeyframes.getType());
        assertEquals(50, yKeyframes.getIntValue(0.5f));
    }
}
