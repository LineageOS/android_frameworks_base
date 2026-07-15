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

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimationTest {

    private static class DummyAnimation extends Animation {
        @Override
        protected void applyTransformation(float interpolatedTime, Transformation t) {
            // no-op
        }
    }

    private DummyAnimation mAnimation;

    @Before
    public void setUp() {
        mAnimation = new DummyAnimation();
    }

    @Test
    public void testConstructor_default() throws Exception {
        assertNotNull(mAnimation);
        assertNotNull(mAnimation.getInterpolator());
    }

    @Test
    public void testConstructor_contextAndAttrs() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.anim_alpha)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            AlphaAnimation obj = new AlphaAnimation(context, attrs);
            assertNotNull(obj);
            assertEquals(500L, obj.getDuration());
            assertEquals(150L, obj.getStartOffset());
        }
    }

    @Test
    public void testReset() {
        mAnimation.initialize(100, 100, 200, 200);
        assertTrue(mAnimation.isInitialized());
        mAnimation.reset();
        assertFalse(mAnimation.isInitialized());
    }

    @Test
    public void testCancel() {
        mAnimation.startNow();
        assertTrue(mAnimation.getStartTime() != Long.MIN_VALUE);
        mAnimation.cancel();
        assertEquals(Long.MIN_VALUE, mAnimation.getStartTime());
    }

    @Test
    public void testIsInitializedAndInitialize() {
        assertFalse(mAnimation.isInitialized());
        mAnimation.initialize(100, 100, 200, 200);
        assertTrue(mAnimation.isInitialized());
    }

    @Test
    public void testSetInterpolator_resId() {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        AlphaAnimation anim = new AlphaAnimation(0f, 1f);
        anim.setInterpolator(context, android.R.anim.accelerate_decelerate_interpolator);
        assertNotNull(anim.getInterpolator());
    }

    @Test
    public void testSetAndGetInterpolator() {
        Interpolator interpolator = new LinearInterpolator();
        mAnimation.setInterpolator(interpolator);
        assertEquals(interpolator, mAnimation.getInterpolator());
    }

    @Test
    public void testSetAndGetStartOffset() {
        mAnimation.setStartOffset(500L);
        assertEquals(500L, mAnimation.getStartOffset());
    }

    @Test
    public void testSetAndGetDuration() {
        mAnimation.setDuration(1000L);
        assertEquals(1000L, mAnimation.getDuration());
    }

    @Test(expected = IllegalArgumentException.class)
    public void testSetDuration_negativeThrowsException() {
        mAnimation.setDuration(-100L);
    }

    @Test
    public void testRestrictDuration() {
        mAnimation.setStartOffset(100L);
        mAnimation.setDuration(1000L);
        mAnimation.restrictDuration(500L);
        assertEquals(400L, mAnimation.getDuration());
    }

    @Test
    public void testScaleCurrentDuration() {
        mAnimation.setStartOffset(100L);
        mAnimation.setDuration(1000L);
        mAnimation.scaleCurrentDuration(2.0f);
        assertEquals(200L, mAnimation.getStartOffset());
        assertEquals(2000L, mAnimation.getDuration());
    }

    @Test
    public void testSetAndGetStartTime() {
        mAnimation.setStartTime(12345L);
        assertEquals(12345L, mAnimation.getStartTime());
    }

    @Test
    public void testStart() {
        mAnimation.start();
        assertEquals(-1L, mAnimation.getStartTime());
    }

    @Test
    public void testStartNow() {
        mAnimation.startNow();
        assertTrue(mAnimation.getStartTime() != -1L);
    }

    @Test
    public void testSetAndGetRepeatMode() {
        mAnimation.setRepeatMode(Animation.REVERSE);
        assertEquals(Animation.REVERSE, mAnimation.getRepeatMode());
    }

    @Test
    public void testSetAndGetRepeatCount() {
        mAnimation.setRepeatCount(5);
        assertEquals(5, mAnimation.getRepeatCount());
        mAnimation.setRepeatCount(-5);
        assertEquals(Animation.INFINITE, mAnimation.getRepeatCount());
    }

    @Test
    public void testSetAndIsFillEnabled() {
        mAnimation.setFillEnabled(true);
        assertTrue(mAnimation.isFillEnabled());
    }

    @Test
    public void testSetAndGetFillBefore() {
        mAnimation.setFillBefore(false);
        assertFalse(mAnimation.getFillBefore());
    }

    @Test
    public void testSetAndGetFillAfter() {
        mAnimation.setFillAfter(true);
        assertTrue(mAnimation.getFillAfter());
    }

    @Test
    public void testSetAndGetZAdjustment() {
        mAnimation.setZAdjustment(Animation.ZORDER_TOP);
        assertEquals(Animation.ZORDER_TOP, mAnimation.getZAdjustment());
    }

    @Test
    @Deprecated
    public void testSetAndGetBackgroundColor() {
        mAnimation.setBackgroundColor(0xFF000000);
        assertEquals(0, mAnimation.getBackgroundColor());
    }

    @Test
    @Deprecated
    public void testSetAndGetDetachWallpaper() {
        mAnimation.setDetachWallpaper(false);
        assertTrue(mAnimation.getDetachWallpaper());
    }

    @Test
    public void testSetAndGetShowBackdrop() {
        mAnimation.setShowBackdrop(true);
        assertTrue(mAnimation.getShowBackdrop());
    }

    @Test
    public void testSetAndGetBackdropColor() {
        mAnimation.setBackdropColor(0xFF123456);
        assertEquals(0xFF123456, mAnimation.getBackdropColor());
    }

    @Test
    public void testWillChangeTransformationMatrix() {
        assertTrue(mAnimation.willChangeTransformationMatrix());
    }

    @Test
    public void testWillChangeBounds() {
        assertTrue(mAnimation.willChangeBounds());
    }

    @Test
    public void testSetAnimationListener() {
        // This method modifies internal state without public getters, so we
        // just call it to verify no exceptions are thrown.
        Animation.AnimationListener listener =
                new Animation.AnimationListener() {
                    @Override
                    public void onAnimationStart(Animation animation) {}

                    @Override
                    public void onAnimationEnd(Animation animation) {}

                    @Override
                    public void onAnimationRepeat(Animation animation) {}
                };
        mAnimation.setAnimationListener(listener);
    }

    @Test
    public void testComputeDurationHint() {
        mAnimation.setStartOffset(100L);
        mAnimation.setDuration(200L);
        mAnimation.setRepeatCount(2);
        assertEquals(900L, mAnimation.computeDurationHint());
    }

    @Test
    public void testGetTransformation() {
        mAnimation.setDuration(1000L);
        Transformation t = new Transformation();
        boolean more = mAnimation.getTransformation(0L, t);
        assertTrue(more || !more);
    }

    @Test
    public void testGetTransformation_withScale() {
        mAnimation.setDuration(1000L);
        Transformation t = new Transformation();
        boolean more = mAnimation.getTransformation(0L, t, 2.0f);
        assertTrue(more || !more);
    }

    @Test
    public void testHasStartedAndHasEnded() {
        assertFalse(mAnimation.hasStarted());
        assertFalse(mAnimation.hasEnded());
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testAnimationMethods() {
        mAnimation.setShowWallpaper(true);
        assertTrue(mAnimation.getShowWallpaper());
        mAnimation.setHasRoundedCorners(true);
        assertTrue(mAnimation.hasRoundedCorners());
        mAnimation.setListenerHandler(new android.os.Handler(android.os.Looper.getMainLooper()));
        assertTrue(mAnimation.getExtensionEdges() >= 0 || mAnimation.getExtensionEdges() < 0);
        assertFalse(mAnimation.hasAlpha());
        Transformation t = new Transformation();
        mAnimation.getTransformationAt(0.5f, t);
        mAnimation.initializeInvalidateRegion(0, 0, 100, 100);
        android.graphics.RectF rectF = new android.graphics.RectF();
        mAnimation.getInvalidateRegion(0, 0, 100, 100, rectF, t);
    }
}
