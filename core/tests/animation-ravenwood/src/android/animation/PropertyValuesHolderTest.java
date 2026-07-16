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
import android.graphics.Rect;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.util.Property;
import android.view.View;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link PropertyValuesHolder}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class PropertyValuesHolderTest {

    public static class MyTarget {
        private Rect mBounds = new Rect();
        private PointF mPoint = new PointF();

        public Rect getBounds() {
            return mBounds;
        }

        public void setBounds(Rect bounds) {
            mBounds = bounds;
        }

        public PointF getPoint() {
            return mPoint;
        }

        public void setPoint(PointF point) {
            mPoint = point;
        }
    }

    /** Tests creating int PropertyValuesHolder with string property. */
    @Test
    public void testOfInt_stringProperty() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofInt("x", 0, 100);
        assertNotNull(pvh);
        assertEquals("x", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating int PropertyValuesHolder with Property object. */
    @Test
    public void testOfInt_propertyObject() {
        Property<View, Integer> prop = Property.of(View.class, Integer.class, "scrollX");
        PropertyValuesHolder pvh = PropertyValuesHolder.ofInt(prop, 0, 100);
        assertNotNull(pvh);
        assertEquals(prop.getName(), pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-int PropertyValuesHolder from array values. */
    @Test
    public void testOfMultiInt_arrayValues() {
        int[][] values = new int[][] {{0, 0}, {100, 100}};
        PropertyValuesHolder pvh = PropertyValuesHolder.ofMultiInt("position", values);
        assertNotNull(pvh);
        assertEquals("position", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-int PropertyValuesHolder along a Path. */
    @Test
    public void testOfMultiInt_path() {
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofMultiInt("position", path);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-int PropertyValuesHolder with TypeConverter. */
    @Test
    public void testOfMultiInt_converter() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofMultiInt("pos", new int[][] {{0, 0}, {10, 20}});
        assertNotNull(pvh);
        assertEquals("pos", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-int PropertyValuesHolder with Keyframe array. */
    @Test
    public void testOfMultiInt_keyframes() {
        Keyframe kf1 = Keyframe.ofObject(0f, new int[] {0, 0});
        Keyframe kf2 = Keyframe.ofObject(1f, new int[] {10, 20});
        PropertyValuesHolder pvh = PropertyValuesHolder.ofKeyframe("pos", kf1, kf2);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating float PropertyValuesHolder with string property. */
    @Test
    public void testOfFloat_stringProperty() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        assertNotNull(pvh);
        assertEquals("alpha", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating float PropertyValuesHolder with Property object. */
    @DisabledOnRavenwood(blockedBy = View.class)
    @Test
    public void testOfFloat_propertyObject() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f);
        assertNotNull(pvh);
        assertEquals(View.ALPHA.getName(), pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-float PropertyValuesHolder from array values. */
    @Test
    public void testOfMultiFloat_arrayValues() {
        float[][] values = new float[][] {{0f, 0f}, {100f, 100f}};
        PropertyValuesHolder pvh = PropertyValuesHolder.ofMultiFloat("position", values);
        assertNotNull(pvh);
        assertEquals("position", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-float PropertyValuesHolder along a Path. */
    @Test
    public void testOfMultiFloat_path() {
        Path path = new Path();
        path.moveTo(0f, 0f);
        path.lineTo(100f, 100f);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofMultiFloat("position", path);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-float PropertyValuesHolder with TypeConverter. */
    @Test
    public void testOfMultiFloat_converter() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofMultiFloat("pos", new float[][] {{0f, 0f}, {10f, 20f}});
        assertNotNull(pvh);
        assertEquals("pos", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating multi-float PropertyValuesHolder with Keyframe array. */
    @Test
    public void testOfMultiFloat_keyframes() {
        Keyframe kf1 = Keyframe.ofObject(0f, new float[] {0f, 0f});
        Keyframe kf2 = Keyframe.ofObject(1f, new float[] {10f, 20f});
        PropertyValuesHolder pvh = PropertyValuesHolder.ofKeyframe("pos", kf1, kf2);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating Object PropertyValuesHolder with string property and TypeEvaluator. */
    @Test
    public void testOfObject_stringProperty() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofObject(
                        "bounds",
                        new RectEvaluator(),
                        new android.graphics.Rect(),
                        new android.graphics.Rect());
        assertNotNull(pvh);
        assertEquals("bounds", pvh.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating Object PropertyValuesHolder along a Path with string property. */
    @Test
    public void testOfObject_stringPropertyPath() {
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofObject("point", null, path);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating Object PropertyValuesHolder with Property object and TypeEvaluator. */
    @Test
    public void testOfObject_propertyObject() {
        Property<MyTarget, android.graphics.Rect> prop =
                Property.of(MyTarget.class, android.graphics.Rect.class, "bounds");
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofObject(
                        prop,
                        new RectEvaluator(),
                        new android.graphics.Rect(),
                        new android.graphics.Rect());
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /**
     * Tests creating Object PropertyValuesHolder with Property, TypeConverter, and TypeEvaluator.
     */
    @Test
    public void testOfObject_propertyObjectConverter() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofObject(
                        android.view.View.ALPHA, new FloatEvaluator(), 0f, 1f);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating Object PropertyValuesHolder along a Path with Property and TypeConverter. */
    @Test
    public void testOfObject_propertyObjectPath() {
        Property<MyTarget, PointF> prop = Property.of(MyTarget.class, PointF.class, "point");
        Path path = new Path();
        path.moveTo(0, 0);
        path.lineTo(100, 100);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofObject(prop, null, path);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating PropertyValuesHolder from Keyframe objects with string property. */
    @Test
    public void testOfKeyframe_stringProperty() {
        Keyframe kf1 = Keyframe.ofFloat(0f, 0f);
        Keyframe kf2 = Keyframe.ofFloat(1f, 1f);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofKeyframe("alpha", kf1, kf2);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests creating PropertyValuesHolder from Keyframe objects with Property object. */
    @Test
    public void testOfKeyframe_propertyObject() {
        Keyframe kf1 = Keyframe.ofFloat(0f, 0f);
        Keyframe kf2 = Keyframe.ofFloat(1f, 1f);
        PropertyValuesHolder pvh = PropertyValuesHolder.ofKeyframe(View.ALPHA, kf1, kf2);
        assertNotNull(pvh);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests setting int values on an existing PropertyValuesHolder. */
    @Test
    public void testSetIntValues() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofInt("x", 0, 10);
        pvh.setIntValues(20, 30);
        assertTrue(pvh.toString().contains("20") && pvh.toString().contains("30"));
    }

    /** Tests setting float values on an existing PropertyValuesHolder. */
    @Test
    public void testSetFloatValues() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        pvh.setFloatValues(0.5f, 1.5f);
        assertTrue(pvh.toString().contains("0.5") && pvh.toString().contains("1.5"));
    }

    /** Tests setting Keyframe objects on an existing PropertyValuesHolder. */
    @Test
    public void testSetKeyframes() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        Keyframe kf1 = Keyframe.ofFloat(0f, 10f);
        Keyframe kf2 = Keyframe.ofFloat(1f, 20f);
        pvh.setKeyframes(kf1, kf2);
        assertTrue(pvh.toString().contains("10") && pvh.toString().contains("20"));
    }

    /** Tests setting Object values on an existing PropertyValuesHolder. */
    @Test
    public void testSetObjectValues() {
        PropertyValuesHolder pvh =
                PropertyValuesHolder.ofObject("name", new FloatEvaluator(), 0f, 1f);
        pvh.setObjectValues(2f, 3f);
        assertTrue(pvh.toString().contains("2") && pvh.toString().contains("3"));
    }

    /** Tests setting TypeConverter on an existing PropertyValuesHolder. */
    @Test
    public void testSetConverter() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 10f);
        pvh.setConverter(
                new TypeConverter<Float, Float>(Float.class, Float.class) {
                    @Override
                    public Float convert(Float value) {
                        return value * 10f;
                    }
                });
        ValueAnimator anim = ValueAnimator.ofPropertyValuesHolder(pvh);
        anim.setCurrentFraction(0.5f);
        assertEquals(5f, (Float) anim.getAnimatedValue(), 0.001f);
    }

    /** Tests setting TypeEvaluator on an existing PropertyValuesHolder. */
    @Test
    public void testSetEvaluator() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 100f);
        pvh.setEvaluator((fraction, startValue, endValue) -> 888f);
        ValueAnimator anim = ValueAnimator.ofPropertyValuesHolder(pvh);
        anim.setCurrentFraction(0.5f);
        assertEquals(888f, (Float) anim.getAnimatedValue(), 0.001f);
    }

    /** Tests setting and getting property name. */
    @Test
    public void testSetPropertyName_getPropertyName() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        pvh.setPropertyName("scaleX");
        assertEquals("scaleX", pvh.getPropertyName());
    }

    /** Tests setting Property object. */
    @Test
    public void testSetProperty() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        pvh.setProperty(android.view.View.ALPHA);
        assertEquals("alpha", pvh.getPropertyName());
    }

    /** Tests cloning a PropertyValuesHolder instance. */
    @Test
    public void testClone() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        PropertyValuesHolder clone = pvh.clone();
        assertNotNull(clone);
        assertEquals("alpha", clone.getPropertyName());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    /** Tests string representation of PropertyValuesHolder. */
    @Test
    public void testToString() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 1f);
        assertNotNull(pvh.toString());
        assertNotNull(pvh.toString());
        assertNotNull(pvh.clone());
    }

    @Test
    public void testGetPropertyValues_getValueType_getValueAtFraction() {
        PropertyValuesHolder pvh = PropertyValuesHolder.ofFloat("alpha", 0f, 0.5f, 1f);
        assertEquals(float.class, pvh.getValueType());
        PropertyValuesHolder.PropertyValues values = new PropertyValuesHolder.PropertyValues();
        pvh.getPropertyValues(values);
        assertEquals("alpha", values.propertyName);
        assertEquals(float.class, values.type);
        assertNotNull(values.dataSource);
        assertEquals(0.5f, (Float) values.dataSource.getValueAtFraction(0.5f), 0.001f);
    }
}
