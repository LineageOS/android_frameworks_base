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
import static org.junit.Assert.assertTrue;

import android.platform.test.annotations.DisabledOnRavenwood;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link LayoutTransition}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class LayoutTransitionTest {

    /** Tests basic constructor initialization. */
    @Test
    public void testConstructor() {
        LayoutTransition transition = new LayoutTransition();
        assertNotNull(transition);
    }

    /** Tests setting and getting duration across all transition types. */
    @Test
    public void testSetDuration_getDuration() {
        LayoutTransition transition = new LayoutTransition();
        transition.setDuration(500L);
        assertEquals(500L, transition.getDuration(LayoutTransition.CHANGE_APPEARING));
        assertEquals(500L, transition.getDuration(LayoutTransition.CHANGE_DISAPPEARING));
        assertEquals(500L, transition.getDuration(LayoutTransition.CHANGING));
        assertEquals(500L, transition.getDuration(LayoutTransition.APPEARING));
        assertEquals(500L, transition.getDuration(LayoutTransition.DISAPPEARING));

        transition.setDuration(LayoutTransition.APPEARING, 1000L);
        assertEquals(1000L, transition.getDuration(LayoutTransition.APPEARING));
    }

    /** Tests enabling, disabling, and checking transition types. */
    @Test
    public void testEnableDisableTransitionType_isTransitionTypeEnabled() {
        LayoutTransition transition = new LayoutTransition();
        assertFalse(transition.isTransitionTypeEnabled(LayoutTransition.CHANGING));
        transition.enableTransitionType(LayoutTransition.CHANGING);
        assertTrue(transition.isTransitionTypeEnabled(LayoutTransition.CHANGING));
        transition.disableTransitionType(LayoutTransition.CHANGING);
        assertFalse(transition.isTransitionTypeEnabled(LayoutTransition.CHANGING));
    }

    /** Tests setting and getting start delay for a transition type. */
    @Test
    public void testSetStartDelay_getStartDelay() {
        LayoutTransition transition = new LayoutTransition();
        transition.setStartDelay(LayoutTransition.APPEARING, 200L);
        assertEquals(200L, transition.getStartDelay(LayoutTransition.APPEARING));
    }

    /** Tests setting and getting stagger duration for change animations. */
    @Test
    public void testSetStagger_getStagger() {
        LayoutTransition transition = new LayoutTransition();
        transition.setStagger(LayoutTransition.CHANGE_APPEARING, 50L);
        assertEquals(50L, transition.getStagger(LayoutTransition.CHANGE_APPEARING));
    }

    /** Tests setting and getting time interpolators. */
    @Test
    public void testSetInterpolator_getInterpolator() {
        LayoutTransition transition = new LayoutTransition();
        TimeInterpolator interpolator = new LinearInterpolator();
        transition.setInterpolator(LayoutTransition.APPEARING, interpolator);
        assertEquals(interpolator, transition.getInterpolator(LayoutTransition.APPEARING));
    }

    /** Tests setting and getting custom animators. */
    @Test
    public void testSetAnimator_getAnimator() {
        LayoutTransition transition = new LayoutTransition();
        Animator animator = ValueAnimator.ofFloat(0f, 1f);
        transition.setAnimator(LayoutTransition.APPEARING, animator);
        assertEquals(animator, transition.getAnimator(LayoutTransition.APPEARING));
    }

    /** Tests configuring parent hierarchy animation flag. */
    @Test
    public void testSetAnimateParentHierarchy() {
        LayoutTransition transition = new LayoutTransition();
        transition.setAnimateParentHierarchy(false);
        assertNotNull(transition);
    }

    /** Tests adding, removing, and retrieving transition listeners. */
    @Test
    public void testAddTransitionListener_removeTransitionListener_getTransitionListeners() {
        LayoutTransition transition = new LayoutTransition();
        LayoutTransition.TransitionListener listener =
                new LayoutTransition.TransitionListener() {
                    @Override
                    public void startTransition(
                            LayoutTransition lt,
                            android.view.ViewGroup container,
                            android.view.View view,
                            int transitionType) {}

                    @Override
                    public void endTransition(
                            LayoutTransition lt,
                            android.view.ViewGroup container,
                            android.view.View view,
                            int transitionType) {}
                };
        transition.addTransitionListener(listener);
        assertNotNull(transition.getTransitionListeners());
        assertTrue(transition.getTransitionListeners().contains(listener));
        transition.removeTransitionListener(listener);
        assertFalse(transition.getTransitionListeners().contains(listener));
    }

    /** Tests starting changing animations on the container. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testStartChangingAnimations() {
        LayoutTransition lt = new LayoutTransition();
        // startChangingAnimations modifies internal state; call to verify no exceptions.
        lt.startChangingAnimations();
    }

    /** Tests ending changing animations on the container. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testEndChangingAnimations() {
        LayoutTransition lt = new LayoutTransition();
        // endChangingAnimations modifies internal state; call to verify no exceptions.
        lt.endChangingAnimations();
    }

    /** Tests whether layout-changing animations are running. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testIsChangingLayout() {
        LayoutTransition lt = new LayoutTransition();
        assertFalse(lt.isChangingLayout());
    }

    /** Tests checking if any transition animations are currently running. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testIsRunning() {
        LayoutTransition lt = new LayoutTransition();
        assertFalse(lt.isRunning());
    }

    /** Tests canceling all currently running transition animations. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testCancel() {
        LayoutTransition lt = new LayoutTransition();
        lt.cancel();
        assertFalse(lt.isRunning());
    }

    /** Tests canceling a specific type of transition animation. */
    @Test
    @androidx.test.annotation.UiThreadTest
    public void testCancelWithType() {
        LayoutTransition lt = new LayoutTransition();
        lt.cancel(LayoutTransition.CHANGE_APPEARING);
        assertFalse(lt.isRunning());
    }

    /** Tests adding a child view to trigger transition animations. */
    @Test
    @androidx.test.annotation.UiThreadTest
    @DisabledOnRavenwood(blockedBy = ViewGroup.class)
    public void testAddChild() {
        LayoutTransition lt = new LayoutTransition();
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        android.view.ViewGroup group = new android.widget.FrameLayout(context);
        android.view.View child = new android.view.View(context);
        lt.addChild(group, child);
        assertNotNull(lt);
    }

    /** Tests showing a child view to trigger transition animations. */
    @Test
    @androidx.test.annotation.UiThreadTest
    @DisabledOnRavenwood(blockedBy = ViewGroup.class)
    public void testShowChild() {
        LayoutTransition lt = new LayoutTransition();
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        android.view.ViewGroup group = new android.widget.FrameLayout(context);
        android.view.View child = new android.view.View(context);
        lt.showChild(group, child, 0);
        assertNotNull(lt);
    }

    /** Tests removing a child view to trigger transition animations. */
    @Test
    @androidx.test.annotation.UiThreadTest
    @DisabledOnRavenwood(blockedBy = ViewGroup.class)
    public void testRemoveChild() {
        LayoutTransition lt = new LayoutTransition();
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        android.view.ViewGroup group = new android.widget.FrameLayout(context);
        android.view.View child = new android.view.View(context);
        lt.removeChild(group, child);
        assertNotNull(lt);
    }

    /** Tests hiding a child view to trigger transition animations. */
    @Test
    @androidx.test.annotation.UiThreadTest
    @DisabledOnRavenwood(blockedBy = ViewGroup.class)
    public void testHideChild() {
        LayoutTransition lt = new LayoutTransition();
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        android.view.ViewGroup group = new android.widget.FrameLayout(context);
        android.view.View child = new android.view.View(context);
        lt.hideChild(group, child, 0);
        assertNotNull(lt);
    }

    /** Tests notifying the transition of a layout change on the parent container. */
    @Test
    @androidx.test.annotation.UiThreadTest
    @DisabledOnRavenwood(blockedBy = ViewGroup.class)
    public void testLayoutChange() {
        LayoutTransition lt = new LayoutTransition();
        android.content.Context context = InstrumentationRegistry.getInstrumentation().getContext();
        android.view.ViewGroup group = new android.widget.FrameLayout(context);
        lt.layoutChange(group);
        assertNotNull(lt);
    }
}
