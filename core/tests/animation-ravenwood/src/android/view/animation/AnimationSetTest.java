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

import java.util.List;

@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimationSetTest {

    private AnimationSet mAnimationSet;

    @Before
    public void setUp() {
        mAnimationSet = new AnimationSet(true);
    }

    @Test
    public void testConstructor_boolean() throws Exception {
        AnimationSet set = new AnimationSet(false);
        assertNotNull(set);
    }

    @Test
    public void testConstructor_contextAndAttrs() throws Exception {
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        try (android.content.res.XmlResourceParser parser =
                context.getResources()
                        .getAnimation(com.android.frameworks.animationtests.R.anim.anim_set)) {
            int type;
            while ((type = parser.next()) != org.xmlpull.v1.XmlPullParser.START_TAG
                    && type != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                // Advance parser to start tag.
            }
            android.util.AttributeSet attrs = android.util.Xml.asAttributeSet(parser);
            AnimationSet obj = new AnimationSet(context, attrs);
            assertNotNull(obj);
            assertEquals(1000L, obj.getDuration());
            assertEquals(350L, obj.getStartOffset());
        }
    }

    @Test
    public void testSetFillAfter() {
        mAnimationSet.setFillAfter(true);
        assertTrue(mAnimationSet.getFillAfter());
    }

    @Test
    public void testSetFillBefore() {
        mAnimationSet.setFillBefore(false);
        assertFalse(mAnimationSet.getFillBefore());
    }

    @Test
    public void testSetRepeatMode() {
        mAnimationSet.setRepeatMode(Animation.REVERSE);
        assertEquals(Animation.REVERSE, mAnimationSet.getRepeatMode());
    }

    @Test
    public void testSetStartOffset() {
        mAnimationSet.setStartOffset(300L);
        assertEquals(300L, mAnimationSet.getStartOffset());
    }

    @Test
    public void testSetDuration() {
        mAnimationSet.setDuration(1500L);
        assertEquals(1500L, mAnimationSet.getDuration());
    }

    @Test
    public void testAddAnimationAndGetAnimations() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        mAnimationSet.addAnimation(alpha);
        List<Animation> animations = mAnimationSet.getAnimations();
        assertEquals(1, animations.size());
        assertEquals(alpha, animations.get(0));
    }

    @Test
    public void testSetAndGetStartTime() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        mAnimationSet.addAnimation(alpha);
        mAnimationSet.setStartTime(100L);
        assertEquals(100L, mAnimationSet.getStartTime());
    }

    @Test
    public void testRestrictDuration() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        alpha.setDuration(1000L);
        mAnimationSet.addAnimation(alpha);
        mAnimationSet.restrictDuration(500L);
        assertEquals(500L, alpha.getDuration());
    }

    @Test
    public void testComputeDurationHint() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        alpha.setDuration(500L);
        mAnimationSet.addAnimation(alpha);
        assertEquals(500L, mAnimationSet.computeDurationHint());
    }

    @Test
    public void testGetTransformation() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        alpha.setDuration(500L);
        mAnimationSet.addAnimation(alpha);
        Transformation t = new Transformation();
        mAnimationSet.getTransformation(0L, t);
        assertNotNull(t);
    }

    @Test
    public void testScaleCurrentDuration() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        alpha.setDuration(500L);
        mAnimationSet.addAnimation(alpha);
        mAnimationSet.scaleCurrentDuration(2.0f);
        assertEquals(1000L, alpha.getDuration());
    }

    @Test
    public void testInitialize() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        mAnimationSet.addAnimation(alpha);
        mAnimationSet.initialize(100, 100, 200, 200);
        assertTrue(mAnimationSet.isInitialized());
    }

    @Test
    public void testReset() {
        Animation alpha = new AlphaAnimation(0.0f, 1.0f);
        mAnimationSet.addAnimation(alpha);
        mAnimationSet.initialize(100, 100, 200, 200);
        mAnimationSet.reset();
        assertFalse(mAnimationSet.isInitialized());
    }

    @Test
    public void testWillChangeTransformationMatrix() {
        assertFalse(mAnimationSet.willChangeTransformationMatrix());
        mAnimationSet.addAnimation(new ScaleAnimation(1f, 2f, 1f, 2f));
        assertTrue(mAnimationSet.willChangeTransformationMatrix());
    }

    @Test
    public void testWillChangeBounds() {
        assertFalse(mAnimationSet.willChangeBounds());
        mAnimationSet.addAnimation(new ScaleAnimation(1f, 2f, 1f, 2f));
        assertTrue(mAnimationSet.willChangeBounds());
    }

    @Test
    public void testAnimationSetMethods() {
        // furthermore, getTransformationAt() and initializeInvalidateRegion() are
        assertFalse(mAnimationSet.hasAlpha());
        assertEquals(0, mAnimationSet.getExtensionEdges());
        // These methods modify internal state or populate out parameters without return values;
        // we call them to verify no exceptions are thrown.
        Transformation t = new Transformation();
        mAnimationSet.getTransformationAt(0.5f, t);
        mAnimationSet.initializeInvalidateRegion(0, 0, 100, 100);
    }
}
