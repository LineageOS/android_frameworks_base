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

package com.android.server.accessibility.gestures;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import android.content.Context;
import android.os.SystemClock;
import android.view.Display;
import android.view.MotionEvent;
import android.view.ViewConfiguration;

import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.accessibility.magnification.MagnificationGestureMatcher;
import com.android.server.accessibility.utils.TouchEventGenerator;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class MultiTapAndHoldTest {

    private static final float DEFAULT_X = 100f;
    private static final float DEFAULT_Y = 100f;
    private static final int GESTURE_ID = MagnificationGestureMatcher.GESTURE_TRIPLE_TAP_AND_HOLD;

    private Context mContext;
    private GestureMatcher.StateChangeListener mListener;
    private MultiTapAndHold mMatcher;

    @Before
    public void setUp() {
        mContext = InstrumentationRegistry.getInstrumentation().getContext();
        mListener = mock(GestureMatcher.StateChangeListener.class);
        mMatcher = new MultiTapAndHold(mContext, /* taps= */ 3, GESTURE_ID, mListener);
    }

    @Test
    public void onTripleTap_sendsCancelEvent() {
        sendTap();
        sendTap();
        sendTap();

        verify(mListener).onStateChanged(
                eq(GESTURE_ID),
                eq(GestureMatcher.STATE_GESTURE_CANCELED),
                any(MotionEvent.class), any(MotionEvent.class), eq(0));
    }

    @Test
    public void onTripleTapAndHold_sendsCompletedEvent() {
        sendTap();
        sendTap();
        sendDown();

        SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 100);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        verify(mListener).onStateChanged(
                eq(GESTURE_ID),
                eq(GestureMatcher.STATE_GESTURE_COMPLETED),
                any(MotionEvent.class), any(MotionEvent.class), eq(0));
    }

    private void sendTap() {
        MotionEvent down = TouchEventGenerator.downEvent(Display.DEFAULT_DISPLAY, DEFAULT_X,
                DEFAULT_Y);
        MotionEvent up = TouchEventGenerator.upEvent(Display.DEFAULT_DISPLAY, DEFAULT_X, DEFAULT_Y);
        mMatcher.onMotionEvent(down, down, 0);
        mMatcher.onMotionEvent(up, up, 0);
    }

    private void sendDown() {
        MotionEvent down = TouchEventGenerator.downEvent(Display.DEFAULT_DISPLAY, DEFAULT_X,
                DEFAULT_Y);
        mMatcher.onMotionEvent(down, down, 0);
    }
}
