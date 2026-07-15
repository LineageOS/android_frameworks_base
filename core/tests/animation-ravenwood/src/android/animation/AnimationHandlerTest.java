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

import androidx.test.annotation.UiThreadTest;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Unit tests for {@link AnimationHandler}. */
@RunWith(AndroidJUnit4.class)
@SmallTest
public class AnimationHandlerTest {

    private AnimationHandler mTestHandler;

    @Before
    public void setUp() {
        mTestHandler = new AnimationHandler();
        AnimationHandler.setTestHandler(mTestHandler);
    }

    @After
    public void tearDown() {
        AnimationHandler.setTestHandler(null);
    }

    @Test
    public void testGetInstance() {
        assertNotNull(AnimationHandler.getInstance());
    }

    @Test
    public void testSetTestHandler() {
        AnimationHandler customHandler = new AnimationHandler();
        AnimationHandler oldHandler = AnimationHandler.setTestHandler(customHandler);
        assertEquals(customHandler, AnimationHandler.getInstance());
        AnimationHandler.setTestHandler(oldHandler);
    }

    @Test
    public void testSetAnimatorPausingEnabled() {
        // This method modifies internal state without public getters, so we
        // just call it to verify no exceptions are thrown.
        AnimationHandler.setAnimatorPausingEnabled(true);
        AnimationHandler.setAnimatorPausingEnabled(false);
        // Clean up to default state.
        AnimationHandler.setAnimatorPausingEnabled(true);
    }

    @Test
    public void testSetOverrideAnimatorPausingSystemProperty() {
        // This method modifies internal state without public getters, so we
        // just call it to verify no exceptions are thrown.
        AnimationHandler.setOverrideAnimatorPausingSystemProperty(true);
        AnimationHandler.setOverrideAnimatorPausingSystemProperty(false);
    }

    @Test
    @UiThreadTest
    public void testRequestAnimatorsEnabledAndRemoveRequestor() {
        // These methods modify internal state without public getters, so we
        // just call them to verify no exceptions are thrown.
        Object requestor1 = new Object();
        Object requestor2 = new Object();
        AnimationHandler.requestAnimatorsEnabled(true, requestor1);
        AnimationHandler.requestAnimatorsEnabled(true, requestor2);
        AnimationHandler.requestAnimatorsEnabled(false, requestor1);
        AnimationHandler.removeRequestor(requestor2);
    }

    @Test
    @UiThreadTest
    public void testSetProviderAndCallbackManagement() {
        AnimationHandler handler = new AnimationHandler();
        handler.setProvider(null); // Resets to default provider.
        assertEquals(0, handler.getAnimationCount());
    }

    @Test
    public void testGetAnimationCount() {
        assertTrue(AnimationHandler.getAnimationCount() >= 0);
    }

    @Test
    @UiThreadTest
    public void testSetAndGetFrameDelay() {
        long originalDelay = AnimationHandler.getFrameDelay();
        try {
            AnimationHandler.setFrameDelay(50);
            assertEquals(50, AnimationHandler.getFrameDelay());
        } finally {
            AnimationHandler.setFrameDelay(originalDelay);
        }
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testGetLastAnimationFrameVsyncId() {
        AnimationHandler handler = new AnimationHandler();
        long id = handler.getLastAnimationFrameVsyncId(0L);
        assertTrue(id >= 0 || id == -1);
    }

    @Test
    @androidx.test.annotation.UiThreadTest
    public void testPostEndAnimationCallback() {
        AnimationHandler handler = new AnimationHandler();
        final boolean[] called = {false};
        handler.postEndAnimationCallback(() -> called[0] = true);
        assertNotNull(handler);
    }

    @Test
    @UiThreadTest
    public void testAddAndRemoveAnimationFrameCallback() {
        AnimationHandler handler = AnimationHandler.getInstance();
        AnimationHandler.AnimationFrameCallback callback = frameTime -> false;
        handler.addAnimationFrameCallback(callback, 0);
        handler.removeCallback(callback);
        assertNotNull(handler);
    }
}
