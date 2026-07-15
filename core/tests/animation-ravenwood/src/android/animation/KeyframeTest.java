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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.animation.LinearInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link Keyframe}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class KeyframeTest {

    @Test
    public void testOfInt() {
        Keyframe kfVal = Keyframe.ofInt(0.5f, 100);
        assertNotNull(kfVal);
        assertEquals(0.5f, kfVal.getFraction(), 0.001f);
        assertTrue(kfVal.hasValue());
        assertEquals(Integer.valueOf(100), kfVal.getValue());
        assertEquals(int.class, kfVal.getType());

        Keyframe kfNoVal = Keyframe.ofInt(0.2f);
        assertNotNull(kfNoVal);
        assertEquals(0.2f, kfNoVal.getFraction(), 0.001f);
        assertFalse(kfNoVal.hasValue());
    }

    @Test
    public void testOfFloat() {
        Keyframe kfVal = Keyframe.ofFloat(0.5f, 10.0f);
        assertNotNull(kfVal);
        assertEquals(0.5f, kfVal.getFraction(), 0.001f);
        assertTrue(kfVal.hasValue());
        assertEquals(Float.valueOf(10.0f), kfVal.getValue());
        assertEquals(float.class, kfVal.getType());

        Keyframe kfNoVal = Keyframe.ofFloat(0.8f);
        assertNotNull(kfNoVal);
        assertEquals(0.8f, kfNoVal.getFraction(), 0.001f);
        assertFalse(kfNoVal.hasValue());
    }

    @Test
    public void testOfObject() {
        String obj = "test";
        Keyframe kfVal = Keyframe.ofObject(0.5f, obj);
        assertNotNull(kfVal);
        assertEquals(0.5f, kfVal.getFraction(), 0.001f);
        assertTrue(kfVal.hasValue());
        assertEquals(obj, kfVal.getValue());

        Keyframe kfNoVal = Keyframe.ofObject(0.3f);
        assertNotNull(kfNoVal);
        assertEquals(0.3f, kfNoVal.getFraction(), 0.001f);
        assertFalse(kfNoVal.hasValue());
        assertNull(kfNoVal.getValue());
    }

    @Test
    public void testSetAndGetValue() {
        Keyframe kf = Keyframe.ofFloat(0.0f);
        assertFalse(kf.hasValue());
        kf.setValue(25.0f);
        assertTrue(kf.hasValue());
        assertEquals(Float.valueOf(25.0f), kf.getValue());
    }

    @Test
    public void testSetAndGetFraction() {
        Keyframe kf = Keyframe.ofInt(0.0f, 10);
        assertEquals(0.0f, kf.getFraction(), 0.001f);
        kf.setFraction(0.75f);
        assertEquals(0.75f, kf.getFraction(), 0.001f);
    }

    @Test
    public void testSetAndGetInterpolator() {
        Keyframe kf = Keyframe.ofFloat(1.0f, 100f);
        assertNull(kf.getInterpolator());
        LinearInterpolator interpolator = new LinearInterpolator();
        kf.setInterpolator(interpolator);
        assertEquals(interpolator, kf.getInterpolator());
    }

    @Test
    public void testClone() {
        Keyframe kf = Keyframe.ofFloat(0.5f, 50f);
        LinearInterpolator interpolator = new LinearInterpolator();
        kf.setInterpolator(interpolator);

        Keyframe clone = kf.clone();
        assertNotNull(clone);
        assertNotSame(kf, clone);
        assertEquals(kf.getFraction(), clone.getFraction(), 0.001f);
        assertEquals(kf.getValue(), clone.getValue());
        assertEquals(kf.getInterpolator(), clone.getInterpolator());
        assertEquals(kf.getType(), clone.getType());
    }

    @Test
    public void testGetIntValue() throws Exception {
        Keyframe kf = Keyframe.ofInt(0.5f, 42);
        java.lang.reflect.Method method = kf.getClass().getMethod("getIntValue");
        method.setAccessible(true);
        assertEquals(42, ((Integer) method.invoke(kf)).intValue());
    }

    @Test
    public void testGetFloatValue() throws Exception {
        Keyframe kf = Keyframe.ofFloat(0.5f, 42.0f);
        java.lang.reflect.Method method = kf.getClass().getMethod("getFloatValue");
        method.setAccessible(true);
        assertEquals(42.0f, (Float) method.invoke(kf), 0.001f);
    }
}
