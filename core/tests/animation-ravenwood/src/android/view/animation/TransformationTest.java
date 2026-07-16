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

package android.view.animation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Insets;
import android.graphics.Matrix;
import android.graphics.Rect;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.PrintWriter;
import java.io.StringWriter;

/** Unit tests for {@link Transformation}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TransformationTest {

    @Test
    public void testConstructor_default() {
        // Verify initial default state of Transformation.
        Transformation t = new Transformation();
        assertNotNull(t.getMatrix());
        assertTrue(t.getMatrix().isIdentity());
        assertEquals(1.0f, t.getAlpha(), 0.0f);
        assertEquals(Transformation.TYPE_BOTH, t.getTransformationType());
        assertFalse(t.hasClipRect());
        assertEquals(Insets.NONE, t.getInsets());
    }

    @Test
    public void testClear() {
        // Verify that clear() resets modified properties back to defaults.
        Transformation t = new Transformation();
        t.setAlpha(0.5f);
        t.setTransformationType(Transformation.TYPE_ALPHA);
        t.getMatrix().setTranslate(10, 20);
        t.setClipRect(new Rect(0, 0, 100, 100));
        t.setInsets(Insets.of(1, 2, 3, 4));

        t.clear();

        assertTrue(t.getMatrix().isIdentity());
        assertEquals(1.0f, t.getAlpha(), 0.0f);
        assertEquals(Transformation.TYPE_BOTH, t.getTransformationType());
        assertFalse(t.hasClipRect());
        assertEquals(Insets.NONE, t.getInsets());
    }

    @Test
    public void testSetAndGetTransformationType() {
        // Verify setting and getting transformation type.
        Transformation t = new Transformation();
        t.setTransformationType(Transformation.TYPE_ALPHA);
        assertEquals(Transformation.TYPE_ALPHA, t.getTransformationType());
        t.setTransformationType(Transformation.TYPE_MATRIX);
        assertEquals(Transformation.TYPE_MATRIX, t.getTransformationType());
        t.setTransformationType(Transformation.TYPE_IDENTITY);
        assertEquals(Transformation.TYPE_IDENTITY, t.getTransformationType());
        t.setTransformationType(Transformation.TYPE_BOTH);
        assertEquals(Transformation.TYPE_BOTH, t.getTransformationType());
    }

    @Test
    public void testSetAndGetAlpha() {
        // Verify setting and getting transparency alpha value.
        Transformation t = new Transformation();
        t.setAlpha(0.25f);
        assertEquals(0.25f, t.getAlpha(), 0.0f);
        t.setAlpha(0.0f);
        assertEquals(0.0f, t.getAlpha(), 0.0f);
        t.setAlpha(1.0f);
        assertEquals(1.0f, t.getAlpha(), 0.0f);
    }

    @Test
    public void testGetMatrix() {
        // Verify matrix modification and retrieval.
        Transformation t = new Transformation();
        Matrix matrix = t.getMatrix();
        assertNotNull(matrix);
        matrix.setScale(2.0f, 3.0f);
        assertFalse(t.getMatrix().isIdentity());
    }

    @Test
    public void testSet_transformation() {
        // Verify copying properties from another transformation.
        Transformation source = new Transformation();
        source.setAlpha(0.8f);
        source.setTransformationType(Transformation.TYPE_MATRIX);
        source.getMatrix().setTranslate(5.0f, 10.0f);
        source.setClipRect(new Rect(10, 10, 50, 50));
        source.setInsets(Insets.of(5, 5, 5, 5));

        Transformation dest = new Transformation();
        dest.set(source);

        assertEquals(source.getAlpha(), dest.getAlpha(), 0.0f);
        assertEquals(source.getTransformationType(), dest.getTransformationType());
        assertEquals(source.getMatrix(), dest.getMatrix());
        assertTrue(dest.hasClipRect());
        assertEquals(source.getClipRect(), dest.getClipRect());
    }

    @Test
    public void testCompose() {
        // Verify composing two transformations (preConcat matrix, multiply alpha, add insets).
        Transformation t1 = new Transformation();
        t1.setAlpha(0.5f);
        t1.getMatrix().setTranslate(10.0f, 20.0f);
        t1.setInsets(Insets.of(1, 1, 1, 1));
        t1.setClipRect(0, 0, 100, 100);

        Transformation t2 = new Transformation();
        t2.setAlpha(0.5f);
        t2.getMatrix().setScale(2.0f, 2.0f);
        t2.setInsets(Insets.of(2, 2, 2, 2));
        t2.setClipRect(10, 10, 10, 10);

        t1.compose(t2);

        assertEquals(0.25f, t1.getAlpha(), 0.001f);
        assertEquals(Insets.of(3, 3, 3, 3), t1.getInsets());
        assertTrue(t1.hasClipRect());
        assertEquals(new Rect(10, 10, 110, 110), t1.getClipRect());
    }

    @Test
    public void testPostCompose() {
        // Verify postComposing two transformations (postConcat matrix, multiply alpha).
        Transformation t1 = new Transformation();
        t1.setAlpha(0.5f);
        t1.getMatrix().setTranslate(10.0f, 20.0f);

        Transformation t2 = new Transformation();
        t2.setAlpha(0.4f);
        t2.getMatrix().setScale(2.0f, 2.0f);

        t1.postCompose(t2);

        assertEquals(0.20f, t1.getAlpha(), 0.001f);
    }

    @Test
    public void testSetAndGetClipRect() {
        // Verify setting and getting clip rectangles.
        Transformation t = new Transformation();
        assertFalse(t.hasClipRect());

        Rect rect = new Rect(0, 0, 200, 300);
        t.setClipRect(rect);
        assertTrue(t.hasClipRect());
        assertEquals(rect, t.getClipRect());

        t.setClipRect(10, 20, 30, 40);
        assertTrue(t.hasClipRect());
        assertEquals(new Rect(10, 20, 30, 40), t.getClipRect());
    }

    @Test
    public void testSetAndGetInsets() {
        // Verify setting and getting insets.
        Transformation t = new Transformation();
        assertEquals(Insets.NONE, t.getInsets());

        Insets insets = Insets.of(10, 20, 30, 40);
        t.setInsets(insets);
        assertEquals(insets, t.getInsets());

        t.setInsets(1, 2, 3, 4);
        assertEquals(Insets.of(1, 2, 3, 4), t.getInsets());
    }

    @Test
    public void testToStringAndToShortString() {
        // Verify string representations formatting.
        Transformation t = new Transformation();
        assertNotNull(t.toString());
        assertNotNull(t.toShortString());

        StringBuilder sb = new StringBuilder();
        t.toShortString(sb);
        assertTrue(sb.length() > 0);

        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        t.printShortString(pw);
        pw.flush();
        assertTrue(sw.toString().length() > 0);
    }
}
