/*
 * Copyright 2023 The Android Open Source Project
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

package com.android.server.input.debug;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.anyFloat;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.platform.test.annotations.DisabledOnRavenwood;
import android.view.InputChannel;
import android.view.InputDevice;
import android.view.InputEventSender;
import android.view.MotionEvent;
import android.view.MotionEvent.PointerCoords;
import android.view.MotionEvent.PointerProperties;

import androidx.test.InstrumentationRegistry;
import androidx.test.runner.AndroidJUnit4;

import com.android.server.UiThread;
import com.android.server.input.InputManagerService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/**
 * Build/Install/Run:
 * atest FocusEventDebugViewTest
 */
@RunWith(AndroidJUnit4.class)
@DisabledOnRavenwood(reason = "View subsystem unsupported", bug = 421246454)
public class FocusEventDebugViewTest {

    private FocusEventDebugView mFocusEventDebugView;
    private RotaryInputValueView mRotaryInputValueView;
    private RotaryInputGraphView mRotaryInputGraphView;
    private final List<InputEventSender> mSenders = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        Context context = InstrumentationRegistry.getContext();
        InputManagerService mockService = mock(InputManagerService.class);

        when(mockService.monitorFocusInput(anyString(), anyInt())).thenAnswer(invocation -> {
            InputChannel[] channels = InputChannel.openInputChannelPair("FocusEventDebugViewTest");
            InputEventSender sender = new InputEventSender(channels[0],
                    UiThread.getHandler().getLooper()) {};
            mSenders.add(sender);
            return channels[1];
        });

        mRotaryInputValueView = spy(new RotaryInputValueView(context));
        mRotaryInputGraphView = spy(new RotaryInputGraphView(context));
        mFocusEventDebugView = new FocusEventDebugView(context, mockService,
                () -> mRotaryInputValueView, () -> mRotaryInputGraphView);
    }

    @After
    public void tearDown() throws Exception {
        // Trigger detach to clean up monitor and receiver channel
        mFocusEventDebugView.onDetachedFromWindow();

        for (InputEventSender sender : mSenders) {
            if (sender != null) {
                sender.dispose();
            }
        }
        mSenders.clear();

        // Flush UiThread to ensure dispose has executed
        UiThread.getHandler().runWithScissors(() -> {}, 5000);
    }

    @Test
    public void handleRotaryInput_sendsMotionEventWhenEnabled() {
        mFocusEventDebugView.handleUpdateShowRotaryInput(true);

        mFocusEventDebugView.handleRotaryInput(createRotaryMotionEvent(0.5f,  10L));

        verify(mRotaryInputGraphView).addValue(0.5f, 10L);
        verify(mRotaryInputValueView).updateValue(0.5f);
    }

    @Test
    public void handleRotaryInput_doesNotSendMotionEventWhenDisabled() {
        mFocusEventDebugView.handleUpdateShowRotaryInput(false);

        mFocusEventDebugView.handleRotaryInput(createRotaryMotionEvent(0.5f, 10L));

        verify(mRotaryInputGraphView, never()).addValue(anyFloat(), anyLong());
        verify(mRotaryInputValueView, never()).updateValue(anyFloat());
    }

    @Test
    public void detachFromWindow_disposesMonitor() {
        mFocusEventDebugView.handleUpdateShowRotaryInput(true);

        assertFalse(mSenders.isEmpty());
        InputEventSender sender = mSenders.get(0);

        MotionEvent event1 = createRotaryMotionEvent(0.5f, 10L);
        assertTrue(sender.sendInputEvent(1, event1));
        event1.recycle();

        // Simulate detach
        mFocusEventDebugView.onDetachedFromWindow();

        // Flush UiThread to ensure dispose has executed
        UiThread.getHandler().runWithScissors(() -> {}, 5000);

        MotionEvent event2 = createRotaryMotionEvent(0.5f, 10L);
        for (InputEventSender s : mSenders) {
            assertFalse(s.sendInputEvent(2, event2));
        }
        event2.recycle();
    }

    private MotionEvent createRotaryMotionEvent(float scrollAxisValue, long eventTime) {
        PointerCoords pointerCoords = new PointerCoords();
        pointerCoords.setAxisValue(MotionEvent.AXIS_SCROLL, scrollAxisValue);
        PointerProperties pointerProperties = new PointerProperties();

        return MotionEvent.obtain(
                /* downTime */ 0,
                /* eventTime */ eventTime,
                /* action */ MotionEvent.ACTION_SCROLL,
                /* pointerCount */ 1,
                /* pointerProperties */ new PointerProperties[] {pointerProperties},
                /* pointerCoords */ new PointerCoords[] {pointerCoords},
                /* metaState */ 0,
                /* buttonState */ 0,
                /* xPrecision */ 0,
                /* yPrecision */ 0,
                /* deviceId */ 0,
                /* edgeFlags */ 0,
                /* source */ InputDevice.SOURCE_ROTARY_ENCODER,
                /* flags */ 0
        );
    }
}
