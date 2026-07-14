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

import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.view.WindowManager.INPUT_CONSUMER_PIP;
import static android.view.WindowManager.LayoutParams.INPUT_FEATURE_NO_INPUT_CHANNEL;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.anyInt;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.eq;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;

import android.graphics.Rect;
import android.os.Binder;
import android.os.UserHandle;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link InputMonitor}.
 *
 * Build/Install/Run:
 *  atest WmTests:InputMonitorTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class InputMonitorTests extends WindowTestsBase {
    private InputMonitor mInputMonitor;
    private InputConsumerImpl mPipInputConsumer;

    @Before
    public void setUp() throws Exception {
        mInputMonitor = mDisplayContent.getInputMonitor();
        // Create the PIP input consumer
        mInputMonitor.createInputConsumer(new Binder(), INPUT_CONSUMER_PIP,
                android.os.Process.myPid(), UserHandle.SYSTEM);
        mPipInputConsumer = mInputMonitor.getInputConsumer(INPUT_CONSUMER_PIP);
        spyOn(mPipInputConsumer);
        spyOn(mPipInputConsumer.mWindowHandle);
    }

    @Test
    public void updateInputWindows_pinnedTaskWithoutInputChannel_showPipInputConsumer() {
        final Task pinnedTask = createTask(mDisplayContent, WINDOWING_MODE_PINNED,
                ACTIVITY_TYPE_STANDARD);
        final ActivityRecord activity = createActivityRecord(pinnedTask);
        final WindowState win = newWindowBuilder("win", TYPE_APPLICATION)
                .setWindowToken(activity)
                .build();
        // Ensure the window has no input channel, which previously caused the early return.
        win.mInputChannelToken = null;
        win.mAttrs.inputFeatures |= INPUT_FEATURE_NO_INPUT_CHANNEL;

        mInputMonitor.updateInputWindowsImmediately(mTransaction);

        // Verify that the PipInputConsumer was shown despite the window lacking an input channel.
        verify(mPipInputConsumer).show(any(), anyInt());
    }

    @Test
    public void updateInputWindows_pinnedTaskWithInputChannel_showPipInputConsumer() {
        final Task pinnedTask = createTask(mDisplayContent, WINDOWING_MODE_PINNED,
                ACTIVITY_TYPE_STANDARD);
        final ActivityRecord activity = createActivityRecord(pinnedTask);
        newWindowBuilder("win", TYPE_APPLICATION)
                .setWindowToken(activity)
                .build();

        mInputMonitor.updateInputWindowsImmediately(mTransaction);

        // Verify that the PipInputConsumer was shown for a normal PiP window with input channel.
        verify(mPipInputConsumer).show(any(), anyInt());
    }

    @Test
    public void updateInputWindows_noPinnedTask_hidePipInputConsumer() {
        // Ensure no pinned task exists
        final TaskDisplayArea tda = mDisplayContent.getDefaultTaskDisplayArea();
        if (tda.getRootPinnedTask() != null) {
            tda.getRootPinnedTask().removeImmediately();
        }

        clearInvocations(mPipInputConsumer);
        mInputMonitor.updateInputWindowsImmediately(mTransaction);

        // Verify that the PipInputConsumer was NOT shown when no pinned task exists.
        verify(mPipInputConsumer, never()).show(any(), anyInt());
        // It should be hidden by resetInputConsumers
        verify(mPipInputConsumer).hide(any());
    }

    @Test
    public void updateInputWindows_pinnedTaskExists_configurePipInputConsumer() {
        final Task pinnedTask = createTask(mDisplayContent, WINDOWING_MODE_PINNED,
                ACTIVITY_TYPE_STANDARD);
        final Rect pinnedBounds = new Rect(10, 10, 100, 100);
        pinnedTask.setBounds(pinnedBounds);
        final DisplayArea targetDA = pinnedTask.getDisplayArea();

        mInputMonitor.updateInputWindowsImmediately(mTransaction);

        // Verify configuration
        verify(mPipInputConsumer.mWindowHandle).replaceTouchableRegionWithCrop(
                eq(pinnedTask.getSurfaceControl()));
        verify(mPipInputConsumer).layout(any(), eq(pinnedBounds));
        verify(mPipInputConsumer).reparent(any(), eq(targetDA));
    }
}
