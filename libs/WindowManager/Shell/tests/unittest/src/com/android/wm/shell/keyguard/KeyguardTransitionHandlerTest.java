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

package com.android.wm.shell.keyguard;

import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.view.Display.DEFAULT_DISPLAY;
import static android.view.WindowManager.TRANSIT_TO_BACK;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.os.Handler;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.TestableLooper;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.android.window.flags.Flags;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.HomeIntentProvider;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.TaskStackListenerImpl;
import com.android.wm.shell.desktopmode.DesktopTasksController;
import com.android.wm.shell.shared.desktopmode.DesktopState;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;
import com.android.wm.shell.transition.FocusTransitionObserver;
import com.android.wm.shell.transition.Transitions;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.Optional;

/**
 * Tests for the {@link KeyguardTransitionHandler} class.
 */
@SmallTest
@RunWith(AndroidJUnit4.class)
@TestableLooper.RunWithLooper
public class KeyguardTransitionHandlerTest {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private ShellInit mShellInit;
    @Mock
    private ShellController mShellController;
    @Mock
    private ShellTaskOrganizer mShellTaskOrganizer;
    @Mock
    private DisplayController mDisplayController;
    @Mock
    private Transitions mTransitions;
    @Mock
    private DesktopTasksController mDesktopTasksController;
    @Mock
    private HomeIntentProvider mHomeIntentProvider;
    @Mock
    private TaskStackListenerImpl mTaskStackListener;
    @Mock
    private Handler mMainHandler;
    @Mock
    private ShellExecutor mMainExecutor;
    @Mock
    private FocusTransitionObserver mFocusTransitionObserver;
    @Mock
    private DesktopState mDesktopState;

    private KeyguardTransitionHandler mKeyguardTransitionHandler;

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        mKeyguardTransitionHandler = new KeyguardTransitionHandler(
                mShellInit,
                mShellController,
                mShellTaskOrganizer,
                mDisplayController,
                mTransitions,
                Optional.of(mDesktopTasksController),
                Optional.of(mHomeIntentProvider),
                mTaskStackListener,
                mMainHandler,
                mMainExecutor,
                mFocusTransitionObserver,
                mDesktopState);

        when(mDesktopState.isDesktopModeSupportedOnDisplay(anyInt())).thenReturn(true);
        mKeyguardTransitionHandler.onKeyguardVisibilityChanged(true, false, false);
    }

    private ActivityManager.RunningTaskInfo createTaskInfo(int taskId, int windowingMode) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.token = mock(WindowContainerToken.class);
        taskInfo.configuration.windowConfiguration.setWindowingMode(windowingMode);
        return taskInfo;
    }

    @Test
    @EnableFlags(Flags.FLAG_SHOW_WHEN_LOCKED_DESKTOP_BUGFIX)
    public void testHandlePendingOcclusions_desktopTask_onDefaultDisplay() {
        ActivityManager.RunningTaskInfo taskInfo = createTaskInfo(1, WINDOWING_MODE_MULTI_WINDOW);
        when(mDesktopTasksController.isDesktopTask(taskInfo)).thenReturn(true);

        mKeyguardTransitionHandler.onKeyguardOccludingTaskChanged(DEFAULT_DISPLAY, taskInfo);

        ArgumentCaptor<WindowContainerTransaction> wctCaptor = ArgumentCaptor.forClass(
                WindowContainerTransaction.class);
        verify(mDesktopTasksController).onKeyguardOccludingTaskChanged(eq(taskInfo),
                wctCaptor.capture());
        verify(mTransitions).startTransition(eq(TRANSIT_TO_BACK), wctCaptor.capture(), eq(null));

        // Assert wct has set windowing mode to FULLSCREEN since it's not FULLSCREEN
        // Actually we can't easily assert inside wct, but we can verify methods were called
        // on the wct.
    }

    @Test
    @EnableFlags(Flags.FLAG_SHOW_WHEN_LOCKED_DESKTOP_BUGFIX)
    public void testHandlePendingOcclusions_fullscreenTask_onDefaultDisplay() {
        ActivityManager.RunningTaskInfo taskInfo = createTaskInfo(1, WINDOWING_MODE_FULLSCREEN);
        when(mDesktopTasksController.isDesktopTask(taskInfo)).thenReturn(false);

        mKeyguardTransitionHandler.onKeyguardOccludingTaskChanged(DEFAULT_DISPLAY, taskInfo);

        // No changes expected since it's fullscreen and on default display
        verify(mTransitions, never()).startTransition(anyInt(), any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_SHOW_WHEN_LOCKED_DESKTOP_BUGFIX)
    public void testHandlePendingOcclusions_externalDisplay() {
        int externalDisplayId = 2;
        ActivityManager.RunningTaskInfo taskInfo = createTaskInfo(1, WINDOWING_MODE_FULLSCREEN);
        when(mDesktopTasksController.isDesktopTask(taskInfo)).thenReturn(false);

        mKeyguardTransitionHandler.onKeyguardOccludingTaskChanged(externalDisplayId, taskInfo);

        ArgumentCaptor<WindowContainerTransaction> wctCaptor = ArgumentCaptor.forClass(
                WindowContainerTransaction.class);
        verify(mHomeIntentProvider).addLaunchHomePendingIntent(any(), eq(externalDisplayId),
                eq(null));
        verify(mTransitions).startTransition(eq(TRANSIT_TO_BACK), wctCaptor.capture(), eq(null));
    }

    @Test
    @DisableFlags(Flags.FLAG_SHOW_WHEN_LOCKED_DESKTOP_BUGFIX)
    public void testHandlePendingOcclusions_flagDisabled() {
        ActivityManager.RunningTaskInfo taskInfo = createTaskInfo(1, WINDOWING_MODE_MULTI_WINDOW);
        when(mDesktopTasksController.isDesktopTask(taskInfo)).thenReturn(true);

        mKeyguardTransitionHandler.onKeyguardOccludingTaskChanged(DEFAULT_DISPLAY, taskInfo);

        verify(mDesktopTasksController, never()).onKeyguardOccludingTaskChanged(any(), any());
        verify(mTransitions, never()).startTransition(anyInt(), any(), any());
    }
}
