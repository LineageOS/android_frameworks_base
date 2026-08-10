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

package android.transition;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;

import android.content.Context;
import android.graphics.Path;
import android.platform.test.ravenwood.RavenwoodRule;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Ensure the android.transition.* classes are actually instantiatable.
 *
 * This is a very transient test -- once Ravenwood supports Activity / Views, we should enable
 * all (or most?) the transient classes, and enable the real unit tests and CTS too.
 */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class TransitionTest {

    @Test
    public void testAutoTransition() {
        new AutoTransition();
    }

    @Test
    public void testChangeBounds() {
        new ChangeBounds();
    }

    @Test
    public void testChangeClipBounds() {
        new ChangeClipBounds();
    }

    @Test
    public void testChangeImageTransform() {
        new ChangeImageTransform();
    }

    @Test
    public void testChangeTransform() {
        new ChangeTransform();
    }

    @Test
    public void testFade() {
        new Fade();
    }

    @Test
    public void testPathMotion() {
        new PathMotion() {
            @Override
            public Path getPath(float startX, float startY, float endX, float endY) {
                return new Path();
            }
        };
    }

    @Test
    public void testTransition() {
        new Transition() {
            @Override
            public void captureStartValues(TransitionValues transitionValues) {}

            @Override
            public void captureEndValues(TransitionValues transitionValues) {}
        };
    }

    @Test
    public void testTransitionInflater() {
        Context context = InstrumentationRegistry.getInstrumentation().getContext();
        TransitionInflater.from(context);
    }

    @Test
    public void testTransitionManager() {
        new TransitionManager();
    }

    @Test
    public void testTransitionSet() {
        new TransitionSet();
    }

    @Test
    public void testTransitionValuesMaps() {
        // Doesn't work on the device side due to hidden API check.
        assumeTrue(RavenwoodRule.isOnRavenwood());

        var instance = new TransitionValuesMaps();
        assertNotNull(instance.viewValues);
        assertNotNull(instance.idValues);
        assertNotNull(instance.itemIdValues);
        assertNotNull(instance.nameValues);
    }

    @Test
    public void testVisibility() {
        new Visibility() {
            @Override
            public void captureStartValues(TransitionValues transitionValues) {}

            @Override
            public void captureEndValues(TransitionValues transitionValues) {}
        };
    }
}
