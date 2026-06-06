/*
 * Copyright (C) 2020 The Android Open Source Project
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

package com.android.server.accessibility.gestures;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import android.app.Instrumentation;
import android.content.Context;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.view.Display;
import android.view.MotionEvent;

import androidx.test.InstrumentationRegistry;

import com.android.server.accessibility.Flags;
import com.android.server.accessibility.magnification.GesturesObserver;
import com.android.server.accessibility.utils.TouchEventGenerator;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Tests for GesturesObserver.
 */
public class GesturesObserverTest {

    private static final int GESTURE_STUB = 1;
    private static final int GESTURE_STUB2 = 2;
    private static final float DEFAULT_X = 100f;
    private static final float DEFAULT_Y = 100f;

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    private GesturesObserver mGesturesObserver;
    @Mock
    private GesturesObserver.Listener mListener;

    private Context mContext;
    private Instrumentation mInstrumentation;
    private GestureMatcherStub mGestureMatcher;
    private GestureMatcherStub mGestureMatcher2;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mContext = InstrumentationRegistry.getContext();
        mInstrumentation = InstrumentationRegistry.getInstrumentation();
        mGestureMatcher = new GestureMatcherStub(mContext, GESTURE_STUB);
        mGestureMatcher2 = new GestureMatcherStub(mContext, GESTURE_STUB2);
        mGesturesObserver = new GesturesObserver(mListener, mGestureMatcher, mGestureMatcher2);
    }

    @Test
    public void onActionMove_onGestureCancelled() {
        final MotionEvent moveEvent = TouchEventGenerator.moveEvent(Display.DEFAULT_DISPLAY,
                DEFAULT_X , DEFAULT_Y);

        mInstrumentation.runOnMainSync(() -> {
            mGesturesObserver.onMotionEvent(moveEvent, moveEvent, 0);
        });
        verify(mListener).onGestureCancelled(any(MotionEvent.class), any(MotionEvent.class), eq(0));
        assertThat(mGestureMatcher.mInvocationMove).isEqualTo(0);
    }

    @Test
    public void onMotionEvent_unrecognizedEvents_onGestureCancelledAfterTimeout() {
        final MotionEvent downEvent = TouchEventGenerator.downEvent(Display.DEFAULT_DISPLAY,
                DEFAULT_X, DEFAULT_Y);

        mInstrumentation.runOnMainSync(() -> {
            mGesturesObserver.onMotionEvent(downEvent, downEvent, 0);
        });

        verify(mListener, timeout(GestureMatcherStub.TIMEOUT_MILLIS + 100)).onGestureCancelled(
                any(MotionEvent.class), any(MotionEvent.class), eq(0));
        assertThat(mGestureMatcher.mInvocationDown).isEqualTo(1);
    }

    @Test
    public void onMotionEvent_recognizedEvents_onGestureCompleted() {
        final MotionEvent downEvent = TouchEventGenerator.downEvent(Display.DEFAULT_DISPLAY,
                DEFAULT_X, DEFAULT_Y);
        final MotionEvent moveEvent = TouchEventGenerator.moveEvent(Display.DEFAULT_DISPLAY,
                DEFAULT_X , DEFAULT_Y);

        mInstrumentation.runOnMainSync(() -> {
            mGesturesObserver.onMotionEvent(downEvent, downEvent, 0);
            mGesturesObserver.onMotionEvent(moveEvent, moveEvent, 0);
        });

        verify(mListener).onGestureCompleted(eq(GESTURE_STUB), any(MotionEvent.class),
                any(MotionEvent.class), eq(0));
        assertThat(mGestureMatcher.mInvocationMove).isEqualTo(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_MOTION_EVENT_RECYCLING_RACE)
    public void delayedTransition_onGestureCompleted_flagOn_notifiesWithCopiedInstance() {
        final MotionEvent downEvent = TouchEventGenerator.downEvent(Display.DEFAULT_DISPLAY,
                DEFAULT_X, DEFAULT_Y);

        final LongPressMatcher longPressMatcher = new LongPressMatcher(mContext, GESTURE_STUB);
        final AtomicReference<MotionEvent> matcherInternalEvent = new AtomicReference<>();

        mGesturesObserver = new GesturesObserver(mListener, longPressMatcher);

        mInstrumentation.runOnMainSync(() -> {
            mGesturesObserver.onMotionEvent(downEvent, downEvent, 0);
            // Capture the reference safely while the Main thread is blocked.
            matcherInternalEvent.set(longPressMatcher.getDelayedTransitionEvent());
        });

        ArgumentCaptor<MotionEvent> captor = ArgumentCaptor.forClass(MotionEvent.class);
        // Wait for the long press timeout.
        verify(mListener, timeout(longPressMatcher.getTimeout() + 100)).onGestureCompleted(
                eq(GESTURE_STUB), captor.capture(), any(MotionEvent.class),
                any(Integer.class));

        MotionEvent dispatched = captor.getValue();
        MotionEvent internal = matcherInternalEvent.get();

        assertThat(internal).isNotNull();
        assertThat(dispatched).isNotNull();
        // Note: There is no official public API to directly check if a MotionEvent
        // is recycled or valid. Therefore, we check that the listener should receive a
        // different object instance (isolation).
        assertThat(dispatched).isNotSameInstanceAs(internal);
    }

    @Test
    @DisableFlags(Flags.FLAG_FIX_MOTION_EVENT_RECYCLING_RACE)
    public void delayedTransition_onGestureCompleted_flagOff_notifiesWithSameInstance() {
        final MotionEvent downEvent = TouchEventGenerator.downEvent(Display.DEFAULT_DISPLAY,
                DEFAULT_X, DEFAULT_Y);

        final LongPressMatcher longPressMatcher = new LongPressMatcher(mContext, GESTURE_STUB);
        final AtomicReference<MotionEvent> matcherInternalEvent = new AtomicReference<>();

        mGesturesObserver = new GesturesObserver(mListener, longPressMatcher);

        mInstrumentation.runOnMainSync(() -> {
            mGesturesObserver.onMotionEvent(downEvent, downEvent, 0);
            // Capture the reference safely while the Main thread is blocked.
            matcherInternalEvent.set(longPressMatcher.getDelayedTransitionEvent());
        });

        ArgumentCaptor<MotionEvent> captor = ArgumentCaptor.forClass(MotionEvent.class);
        // Wait for the long press timeout.
        verify(mListener, timeout(longPressMatcher.getTimeout() + 100)).onGestureCompleted(
                eq(GESTURE_STUB), captor.capture(), any(MotionEvent.class),
                any(Integer.class));

        MotionEvent dispatched = captor.getValue();
        MotionEvent internal = matcherInternalEvent.get();

        assertThat(internal).isNotNull();
        assertThat(dispatched).isNotNull();
        // Note: Receiving the same instance makes the listener vulnerable
        // to the event being recycled prematurely by the matcher, which
        // causes the crash (the bug).
        assertThat(dispatched).isSameInstanceAs(internal);
    }

    /**
     * A "real-world" matcher that simulates a Long Press / Hold gesture.
     * It waits for a timeout after a Down event before completing.
     */
    private static class LongPressMatcher extends GestureMatcher {

        private static final int TEST_TIMEOUT = 100;

        LongPressMatcher(Context context, int gestureId) {
            super(gestureId, context.getMainThreadHandler(), null);
        }

        @Override
        protected void onDown(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
            // Use a fixed timeout for stability.
            completeAfter(TEST_TIMEOUT, event, rawEvent, policyFlags);
        }

        long getTimeout() {
            return TEST_TIMEOUT;
        }

        MotionEvent getDelayedTransitionEvent() {
            return mDelayedTransition.mEvent;
        }

        @Override
        protected String getGestureName() {
            return "LongPressMatcher";
        }
    }

    private static class GestureMatcherStub extends GestureMatcher {

        private static final int TIMEOUT_MILLIS = 100;
        private int mInvocationMove = 0;
        private int mInvocationDown = 0;

        GestureMatcherStub(Context context, int gestureId) {
            super(gestureId, context.getMainThreadHandler(), null);
        }

        @Override
        protected void onDown(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
            mInvocationDown++;
            cancelAfter(TIMEOUT_MILLIS, event, rawEvent, policyFlags);
        }

        @Override
        protected void onMove(MotionEvent event, MotionEvent rawEvent, int policyFlags) {
            mInvocationMove++;
            cancelPendingTransitions();
            completeGesture(event, rawEvent, policyFlags);
        }

        @Override
        protected String getGestureName() {
            return getClass().getSimpleName();
        }
    }
}
