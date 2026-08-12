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

package com.android.server.wm;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.os.IBinder;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.view.Display;
import android.view.IFocusListener;

import androidx.test.filters.SmallTest;

import com.android.hardware.input.Flags;
import com.android.internal.os.BackgroundThread;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link FocusNotificationController}.
 *
 * Build/Install/Run:
 *  atest WmTests:com.android.server.wm.FocusNotificationControllerTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class FocusNotificationControllerTests extends WindowTestsBase {

    private FocusNotificationController mController;

    @Before
    public void setUp() throws Exception {
        mController = mWm.mFocusNotificationController;
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testRegisterFocusListener_receivesInitialState() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.reportFocusChanged(Display.DEFAULT_DISPLAY, 1000, 2000);
        mController.registerFocusListener(listener);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener).onFocusedDisplayChanged(Display.DEFAULT_DISPLAY);
        verify(listener).onFocusChanged(Display.DEFAULT_DISPLAY, 1000, 2000);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testReportFocusChanged_notifiesRegisteredListeners() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.registerFocusListener(listener);
        waitHandlerIdle(BackgroundThread.getHandler());
        reset(listener);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.reportFocusChanged(Display.DEFAULT_DISPLAY, 1001, 2001);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener).onFocusChanged(Display.DEFAULT_DISPLAY, 1001, 2001);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testReportFocusChanged_focusLoss_notifiesRegisteredListeners() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.registerFocusListener(listener);
        waitHandlerIdle(BackgroundThread.getHandler());
        reset(listener);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.reportFocusChanged(Display.DEFAULT_DISPLAY, -1, -1);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener).onFocusChanged(Display.DEFAULT_DISPLAY, -1, -1);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testUnregisterFocusListener_stopsNotifications() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.registerFocusListener(listener);
        waitHandlerIdle(BackgroundThread.getHandler());
        reset(listener);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.unregisterFocusListener(listener);
        mController.reportFocusChanged(Display.DEFAULT_DISPLAY, 1002, 2002);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener, never()).onFocusChanged(anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testSetFocusedDisplay_notifiesRegisteredListeners() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.registerFocusListener(listener);
        waitHandlerIdle(BackgroundThread.getHandler());
        reset(listener);
        when(listener.asBinder()).thenReturn(mockBinder);

        // Ensure state transition to a new display ID
        mController.setFocusedDisplay(Display.DEFAULT_DISPLAY);
        mController.setFocusedDisplay(1);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener).onFocusedDisplayChanged(1);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testOnDisplayRemoved_clearsCache() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.reportFocusChanged(1, 1003, 2003);
        mController.onDisplayRemoved(1);
        mController.registerFocusListener(listener);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener, never()).onFocusChanged(anyInt(), anyInt(), anyInt());
    }
}
