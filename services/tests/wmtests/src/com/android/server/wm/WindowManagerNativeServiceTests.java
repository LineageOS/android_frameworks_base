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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.pm.PackageManager;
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
 * Tests for {@link WindowManagerNativeService}.
 *
 * Build/Install/Run:
 *  atest WmTests:WindowManagerNativeServiceTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class WindowManagerNativeServiceTests extends WindowTestsBase {

    private FocusNotificationController mController;
    private WindowManagerNativeService mService;

    @Before
    public void setUp() throws Exception {
        mController = mWm.mFocusNotificationController;
        mService = mWm.mWindowManagerNativeService;
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testRegisterFocusListener_delegatesToController() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mController.reportFocusChanged(Display.DEFAULT_DISPLAY, 1000, 2000);
        mService.registerFocusListener(listener);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener).onFocusedDisplayChanged(Display.DEFAULT_DISPLAY);
        verify(listener).onFocusChanged(Display.DEFAULT_DISPLAY, 1000, 2000);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testUnregisterFocusListener_delegatesToController() throws Exception {
        final IFocusListener listener = mock(IFocusListener.class);
        final IBinder mockBinder = mock(IBinder.class);
        when(listener.asBinder()).thenReturn(mockBinder);

        mService.registerFocusListener(listener);
        waitHandlerIdle(BackgroundThread.getHandler());
        reset(listener);
        when(listener.asBinder()).thenReturn(mockBinder);

        mService.unregisterFocusListener(listener);
        mController.reportFocusChanged(Display.DEFAULT_DISPLAY, 1002, 2002);

        waitHandlerIdle(BackgroundThread.getHandler());
        verify(listener, never()).onFocusChanged(anyInt(), anyInt(), anyInt());
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testRegisterFocusListener_withoutPermission_throwsSecurityException() {
        spyOn(mWm.mContext);
        doReturn(PackageManager.PERMISSION_DENIED).when(mWm.mContext).checkPermission(
                eq(android.Manifest.permission.MONITOR_INPUT), anyInt(), anyInt());
        doReturn(PackageManager.PERMISSION_DENIED).when(mWm.mContext).checkCallingOrSelfPermission(
                eq(android.Manifest.permission.MONITOR_INPUT));

        final IFocusListener listener = mock(IFocusListener.class);
        assertThrows(SecurityException.class, () -> mService.registerFocusListener(listener));
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_HID_API_INPUT_REPORTS)
    public void testUnregisterFocusListener_withoutPermission_throwsSecurityException() {
        spyOn(mWm.mContext);
        doReturn(PackageManager.PERMISSION_DENIED).when(mWm.mContext).checkPermission(
                eq(android.Manifest.permission.MONITOR_INPUT), anyInt(), anyInt());
        doReturn(PackageManager.PERMISSION_DENIED).when(mWm.mContext).checkCallingOrSelfPermission(
                eq(android.Manifest.permission.MONITOR_INPUT));

        final IFocusListener listener = mock(IFocusListener.class);
        assertThrows(SecurityException.class, () -> mService.unregisterFocusListener(listener));
    }
}
