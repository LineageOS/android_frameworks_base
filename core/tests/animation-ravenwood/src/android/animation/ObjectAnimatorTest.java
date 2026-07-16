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
import android.platform.test.annotations.DisabledOnRavenwood;
import android.util.Property;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link ObjectAnimator}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class ObjectAnimatorTest {

    public static class MyTarget {
        private int mColor;
        private android.graphics.Rect mBounds = new android.graphics.Rect();

        public int getColor() {
            return mColor;
        }

        public void setColor(int color) {
            mColor = color;
        }

        public android.graphics.Rect getBounds() {
            return mBounds;
        }

        public void setBounds(android.graphics.Rect bounds) {
            mBounds = bounds;
        }
    }

    /** Tests default constructor. */
    @Test
    public void testConstructor() {
        ObjectAnimator animator = new ObjectAnimator();
        assertNotNull(animator);
    }

    /** Tests setting and getting property name. */
    @Test
    public void testSetPropertyName_getPropertyName() {
        ObjectAnimator animator = new ObjectAnimator();
        animator.setPropertyName("alpha");
        assertEquals("alpha", animator.getPropertyName());
    }

    /** Tests setting property object. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testSetProperty() {
        ObjectAnimator animator = new ObjectAnimator();
        animator.setProperty(View.ALPHA);
        assertEquals(View.ALPHA.getName(), animator.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for int values with string property. */
    @Test
    public void testOfInt_stringProperty() {
        Object target = new Object();
        ObjectAnimator animator = ObjectAnimator.ofInt(target, "foo", 0, 100);
        assertNotNull(animator);
        assertEquals("foo", animator.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for int values along a Path. */
    @Test
    public void testOfInt_pathProperty() {
        Object target = new Object();
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        ObjectAnimator animator = ObjectAnimator.ofInt(target, "x", "y", path);
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator for int values with Property object. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testOfInt_propertyObject() {
        Property<View, Integer> prop = Property.of(View.class, Integer.class, "scrollX");
        ObjectAnimator animator =
                ObjectAnimator.ofInt(
                        new View(InstrumentationRegistry.getInstrumentation().getContext()),
                        prop,
                        0,
                        100);
        assertNotNull(animator);
        assertEquals(prop.getName(), animator.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for int values along a Path with Property objects. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testOfInt_propertyObjectPath() {
        Property<View, Integer> propX = Property.of(View.class, Integer.class, "scrollX");
        Property<View, Integer> propY = Property.of(View.class, Integer.class, "scrollY");
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        ObjectAnimator animator =
                ObjectAnimator.ofInt(
                        new View(InstrumentationRegistry.getInstrumentation().getContext()),
                        propX,
                        propY,
                        path);
        assertNotNull(animator);
    }

    /** Tests creating a multi-int ObjectAnimator from array values. */
    @Test
    public void testOfMultiInt_arrayValues() {
        Object target = new Object();
        int[][] values = new int[][] {{0, 0}, {100, 100}};
        ObjectAnimator animator = ObjectAnimator.ofMultiInt(target, "position", values);
        assertNotNull(animator);
    }

    /** Tests creating a multi-int ObjectAnimator along a Path. */
    @Test
    public void testOfMultiInt_path() {
        Object target = new Object();
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        ObjectAnimator animator = ObjectAnimator.ofMultiInt(target, "position", path);
        assertNotNull(animator);
    }

    /** Tests creating a multi-int ObjectAnimator with TypeConverter. */
    @Test
    public void testOfMultiInt_converter() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofMultiInt("pos", new int[][] {{0, 0}, {10, 20}});
        assertNotNull(pvh);
        assertEquals("pos", pvh.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for ARGB color values with string property. */
    @Test
    public void testOfArgb_stringProperty() {
        Object target = new Object();
        ObjectAnimator animator = ObjectAnimator.ofArgb(target, "color", 0xFF000000, 0xFFFFFFFF);
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator for ARGB color values with Property object. */
    @Test
    public void testOfArgb_propertyObject() {
        Property<MyTarget, Integer> prop = Property.of(MyTarget.class, Integer.class, "color");
        ObjectAnimator animator =
                ObjectAnimator.ofArgb(new MyTarget(), prop, 0xFF000000, 0xFFFFFFFF);
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator for float values with string property. */
    @Test
    public void testOfFloat_stringProperty() {
        Object target = new Object();
        ObjectAnimator animator = ObjectAnimator.ofFloat(target, "alpha", 0f, 1f);
        assertNotNull(animator);
        assertEquals("alpha", animator.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for float values along a Path. */
    @Test
    public void testOfFloat_pathProperty() {
        Object target = new Object();
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        ObjectAnimator animator = ObjectAnimator.ofFloat(target, "x", "y", path);
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator for float values with Property object. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testOfFloat_propertyObject() {
        ObjectAnimator animator =
                ObjectAnimator.ofFloat(
                        new View(InstrumentationRegistry.getInstrumentation().getContext()),
                        View.ALPHA,
                        0f,
                        1f);
        assertNotNull(animator);
        assertEquals(View.ALPHA.getName(), animator.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for float values along a Path with Property objects. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testOfFloat_propertyObjectPath() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        ObjectAnimator animator =
                ObjectAnimator.ofFloat(
                        new View(InstrumentationRegistry.getInstrumentation().getContext()),
                        View.SCALE_X,
                        View.SCALE_Y,
                        path);
        assertNotNull(animator);
    }

    /** Tests creating a multi-float ObjectAnimator from array values. */
    @Test
    public void testOfMultiFloat_arrayValues() {
        Object target = new Object();
        float[][] values = new float[][] {{0f, 0f}, {100f, 100f}};
        ObjectAnimator animator = ObjectAnimator.ofMultiFloat(target, "position", values);
        assertNotNull(animator);
    }

    /** Tests creating a multi-float ObjectAnimator along a Path. */
    @Test
    public void testOfMultiFloat_path() {
        Object target = new Object();
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        ObjectAnimator animator = ObjectAnimator.ofMultiFloat(target, "position", path);
        assertNotNull(animator);
    }

    /** Tests creating a multi-float ObjectAnimator with TypeConverter. */
    @Test
    public void testOfMultiFloat_converter() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofMultiFloat("pos", new float[][] {{0f, 0f}, {10f, 20f}});
        assertNotNull(pvh);
        assertEquals("pos", pvh.getPropertyName());
    }

    /** Tests creating an ObjectAnimator for arbitrary Object values with string property. */
    @Test
    public void testOfObject_stringProperty() {
        Object target = new Object();
        ObjectAnimator animator =
                ObjectAnimator.ofObject(
                        target,
                        "name",
                        new RectEvaluator(),
                        new android.graphics.Rect(),
                        new android.graphics.Rect());
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator along a Path with string property and TypeConverter. */
    @Test
    public void testOfObject_stringPropertyPath() {
        Object target = new Object();
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        ObjectAnimator animator = ObjectAnimator.ofObject(target, "point", null, path);
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator for Object values with Property object. */
    @Test
    public void testOfObject_propertyObject() {
        Property<MyTarget, android.graphics.Rect> prop =
                Property.of(MyTarget.class, android.graphics.Rect.class, "bounds");
        ObjectAnimator animator =
                ObjectAnimator.ofObject(
                        new MyTarget(),
                        prop,
                        new RectEvaluator(),
                        new android.graphics.Rect(),
                        new android.graphics.Rect());
        assertNotNull(animator);
    }

    /** Tests creating an ObjectAnimator with Property object and TypeConverter. */
    @Test
    public void testOfObject_propertyObjectConverter() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofObject(
                        android.view.View.ALPHA, new FloatEvaluator(), 0f, 1f);
        assertNotNull(pvh);
    }

    /** Tests creating an ObjectAnimator along a Path with Property object and TypeConverter. */
    @Test
    public void testOfObject_propertyObjectPath() {
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofObject(android.view.View.X, null, path);
        assertNotNull(pvh);
    }

    /** Tests creating an ObjectAnimator using PropertyValuesHolder objects. */
    @Test
    public void testOfPropertyValuesHolder() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        ObjectAnimator animator = ObjectAnimator.ofPropertyValuesHolder(new Object(), pvh);
        assertNotNull(animator);
    }

    /** Tests setting int values on an ObjectAnimator. */
    @Test
    public void testSetIntValues() {
        // assertNotNull(animator.getValues()) without checking array length or
        // content.
        ObjectAnimator animator = new ObjectAnimator();
        animator.setPropertyName("x");
        animator.setIntValues(10, 20);
        PropertyValuesHolder[] values = animator.getValues();
        assertNotNull(values);
        assertEquals(1, values.length);
        assertEquals("x", values[0].getPropertyName());
        assertTrue(values[0].toString().contains("10") && values[0].toString().contains("20"));
    }

    /** Tests setting float values on an ObjectAnimator. */
    @Test
    public void testSetFloatValues() {
        // assertNotNull(animator.getValues()) without checking array length or
        // content.
        ObjectAnimator animator = new ObjectAnimator();
        animator.setPropertyName("x");
        animator.setFloatValues(10f, 20f);
        PropertyValuesHolder[] values = animator.getValues();
        assertNotNull(values);
        assertEquals(1, values.length);
        assertEquals("x", values[0].getPropertyName());
        assertTrue(values[0].toString().contains("10") && values[0].toString().contains("20"));
    }

    /** Tests setting Object values on an ObjectAnimator. */
    @Test
    public void testSetObjectValues() {
        // assertNotNull(animator.getValues()) without checking array length or
        // content.
        ObjectAnimator animator = new ObjectAnimator();
        animator.setPropertyName("x");
        animator.setObjectValues("start", "end");
        PropertyValuesHolder[] values = animator.getValues();
        assertNotNull(values);
        assertEquals(1, values.length);
        assertEquals("x", values[0].getPropertyName());
        assertTrue(values[0].toString().contains("start") && values[0].toString().contains("end"));
    }

    /** Tests configuring auto-cancel behavior. */
    @Test
    public void testSetAutoCancel() {
        ObjectAnimator animator = new ObjectAnimator();
        // setAutoCancel modifies internal state; verify no exceptions are thrown.
        // setAutoCancel modifies internal state; call to verify no exceptions.
        animator.setAutoCancel(true);
    }

    /** Tests starting the ObjectAnimator. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testStart() {
        Object target = new Object();
        ObjectAnimator anim = ObjectAnimator.ofFloat(target, "alpha", 0f, 1f);
        anim.start();
        assertTrue(anim.isStarted());
        anim.cancel();
    }

    /** Tests setting and getting animation duration. */
    @Test
    public void testSetDuration() {
        ObjectAnimator animator = new ObjectAnimator();
        animator.setDuration(500L);
        assertEquals(500L, animator.getDuration());
    }

    /** Tests setting and getting target object. */
    @Test
    public void testSetTarget_getTarget() {
        ObjectAnimator animator = new ObjectAnimator();
        Object target = new Object();
        animator.setTarget(target);
        assertEquals(target, animator.getTarget());
    }

    /** Tests setting up start values from the target object. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetupStartValues() {
        Object target = new Object();
        ObjectAnimator anim = ObjectAnimator.ofFloat(target, "alpha", 0f, 1f);
        anim.setupStartValues();
        assertNotNull(anim.getValues());
    }

    /** Tests setting up end values from the target object. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testSetupEndValues() {
        Object target = new Object();
        ObjectAnimator anim = ObjectAnimator.ofFloat(target, "alpha", 0f, 1f);
        anim.setupEndValues();
        assertNotNull(anim.getValues());
    }

    /** Tests cloning an ObjectAnimator instance. */
    @Test
    public void testClone() {
        ObjectAnimator animator = ObjectAnimator.ofFloat(new Object(), "alpha", 0f, 1f);
        ObjectAnimator clone = animator.clone();
        assertNotNull(clone);
        assertEquals("alpha", clone.getPropertyName());
    }

    /** Tests string representation of the ObjectAnimator. */
    @Test
    public void testToString() {
        ObjectAnimator animator = ObjectAnimator.ofFloat(new Object(), "alpha", 0f, 1f);
        assertNotNull(animator.toString());
    }
}
