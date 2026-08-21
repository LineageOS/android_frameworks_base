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

package com.android.wm.shell.pip2.tv;

import static org.junit.Assert.assertNull;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.os.Handler;
import android.platform.test.annotations.EnableFlags;
import android.view.MotionEvent;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.Flags;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.WindowManagerShellWrapper;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.TaskStackListenerImpl;
import com.android.wm.shell.common.pip.PipAppOpsListener;
import com.android.wm.shell.common.pip.PipDisplayLayoutState;
import com.android.wm.shell.common.pip.PipMediaController;
import com.android.wm.shell.pip.PipParamsChangedForwarder;
import com.android.wm.shell.pip.tv.TvPipBoundsAlgorithm;
import com.android.wm.shell.pip.tv.TvPipBoundsController;
import com.android.wm.shell.pip.tv.TvPipBoundsState;
import com.android.wm.shell.pip.tv.TvPipNotificationController;
import com.android.wm.shell.pip2.phone.PipInputConsumer;
import com.android.wm.shell.pip2.phone.PipTransitionState;
import com.android.wm.shell.sysui.ShellController;
import com.android.wm.shell.sysui.ShellInit;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;


@SmallTest
@EnableFlags({Flags.FLAG_ENABLE_PIP2_ON_TV})
public class TvPipControllerTest extends ShellTestCase {

    @Mock private ShellInit mMockShellInit;
    @Mock private ShellController mMockShellController;
    @Mock private TvPipBoundsState mMockTvPipBoundsState;
    @Mock private PipDisplayLayoutState mMockPipDisplayLayoutState;
    @Mock private TvPipBoundsAlgorithm mMockTvPipBoundsAlgorithm;
    @Mock private TvPipBoundsController mMockTvPipBoundsController;
    @Mock private PipTransitionState mMockPipTransitionState;
    @Mock private PipAppOpsListener mMockPipAppOpsListener;
    @Mock private TvPipScheduler mMockTvPipScheduler;
    @Mock private TvPipMenuController mMockTvPipMenuController;
    @Mock private PipMediaController mMockPipMediaController;
    @Mock private TvPipNotificationController mMockPipNotificationController;
    @Mock private TaskStackListenerImpl mMockTaskStackListener;
    @Mock private PipParamsChangedForwarder mMockPipParamsChangedForwarder;
    @Mock private DisplayController mMockDisplayController;
    @Mock private WindowManagerShellWrapper mMockWmShellWrapper;
    @Mock private Handler mMockMainHandler;
    @Mock private ShellExecutor mMockMainExecutor;
    @Mock private PipInputConsumer mMockPipInputConsumer;

    private TvPipController mTvPipController;

    @Before
    public void setUp() throws Exception {
        assumeTrue(isTelevision());
        MockitoAnnotations.initMocks(this);

        mTvPipController = TvPipController.create(mContext, mMockShellInit, mMockShellController,
                mMockTvPipBoundsState, mMockPipDisplayLayoutState, mMockTvPipBoundsAlgorithm,
                mMockTvPipBoundsController, mMockPipTransitionState, mMockPipAppOpsListener,
                mMockTvPipScheduler, mMockTvPipMenuController, mMockPipMediaController,
                mMockPipNotificationController, mMockTaskStackListener,
                mMockPipParamsChangedForwarder, mMockDisplayController, mMockWmShellWrapper,
                mMockMainHandler, mMockMainExecutor);

        ArgumentCaptor<Runnable> initRunnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(mMockShellInit).addInitCallback(initRunnableCaptor.capture(), eq(mTvPipController));
        initRunnableCaptor.getValue().run();
        mTvPipController.setPipInputConsumer(mMockPipInputConsumer);
    }

    @Test
    public void testCreate_unsupportedDevice() {
        Context mockContext = mock(Context.class);
        PackageManager mockPackageManager = mock(PackageManager.class);
        when(mockContext.getPackageManager()).thenReturn(mockPackageManager);
        when(mockPackageManager.hasSystemFeature(
                PackageManager.FEATURE_PICTURE_IN_PICTURE)).thenReturn(false);

        assertNull(TvPipController.create(mockContext, mMockShellInit, mMockShellController,
                mMockTvPipBoundsState, mMockPipDisplayLayoutState, mMockTvPipBoundsAlgorithm,
                mMockTvPipBoundsController, mMockPipTransitionState, mMockPipAppOpsListener,
                mMockTvPipScheduler, mMockTvPipMenuController, mMockPipMediaController,
                mMockPipNotificationController, mMockTaskStackListener,
                mMockPipParamsChangedForwarder, mMockDisplayController, mMockWmShellWrapper,
                mMockMainHandler, mMockMainExecutor));
    }

    @Test
    public void testOnInit() {
        verify(mMockDisplayController).addDisplayWindowListener(eq(mTvPipController));
        verify(mMockShellController).addConfigurationChangeListener(eq(mTvPipController));
        verify(mMockShellController).addUserChangeListener(eq(mTvPipController));
        verify(mMockPipMediaController).registerSessionListenerForCurrentUser();
        verify(mMockPipAppOpsListener).setCallback(any());
    }

    @Test
    public void testOnPipTransitionStateChanged_enteredPip() {
        ActivityManager.RunningTaskInfo mockTaskInfo = new ActivityManager.RunningTaskInfo();
        mockTaskInfo.topActivity = new ComponentName("pkg", "cls");
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(mockTaskInfo);

        mTvPipController.onPipTransitionStateChanged(PipTransitionState.ENTERING_PIP,
                PipTransitionState.ENTERED_PIP, null);

        verify(mMockTvPipMenuController).onPipTransitionFinished(eq(true));
        verify(mMockPipMediaController).onActivityPinned();
        verify(mMockPipNotificationController).show(eq("pkg"));
        verify(mMockTvPipBoundsController).reset();
        verify(mMockPipAppOpsListener).onActivityPinned(eq("pkg"));
        verify(mMockPipInputConsumer).registerInputConsumer();
    }

    @Test
    public void testOnPipTransitionStateChanged_exitedPip() {
        mTvPipController.onPipTransitionStateChanged(PipTransitionState.EXITING_PIP,
                PipTransitionState.EXITED_PIP, null);

        verify(mMockPipInputConsumer).unregisterInputConsumer();
        verify(mMockTvPipMenuController).onPipTransitionFinished(eq(false));
        verify(mMockPipAppOpsListener).onActivityUnpinned();
        verify(mMockPipNotificationController).dismiss();
        verify(mMockTvPipMenuController).detach();
        verify(mMockTvPipBoundsState).resetTvPipState();
        verify(mMockTvPipBoundsController).reset();
    }

    @Test
    public void testOnConfigurationChanged() {
        mTvPipController.onConfigurationChanged(new Configuration());

        verify(mMockPipNotificationController).onConfigurationChanged();
        verify(mMockTvPipBoundsAlgorithm).onConfigurationChanged(any(Context.class));
        verify(mMockTvPipBoundsState).onConfigurationChanged();
        verify(mMockPipDisplayLayoutState).onConfigurationChanged();
    }

    @Test
    public void testClosePip() {
        ActivityManager.RunningTaskInfo mockTaskInfo = new ActivityManager.RunningTaskInfo();
        mockTaskInfo.taskId = 123;
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(mockTaskInfo);

        mTvPipController.closePip();

        verify(mMockTvPipScheduler).scheduleRemovePip(eq(true));
        verify(mMockTvPipMenuController).closeMenu();
        verify(mMockPipNotificationController).dismiss();
    }

    @Test
    public void testHandleTouchEvent_clickWhenMenuClosed_showsMenu() {
        when(mMockPipTransitionState.isInPip()).thenReturn(true);
        when(mMockTvPipMenuController.isMenuOpen()).thenReturn(false);

        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        MotionEvent up = MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, 100f, 100f, 0);

        mTvPipController.handleTouchEvent(down);
        mTvPipController.handleTouchEvent(up);

        verify(mMockTvPipMenuController).showMenu();
        down.recycle();
        up.recycle();
    }

    @Test
    public void testHandleTouchEvent_touchWhenMenuOpen_forwardsToMenuController() {
        when(mMockTvPipMenuController.isMenuOpen()).thenReturn(true);

        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100f, 100f, 0);
        mTvPipController.handleTouchEvent(down);

        verify(mMockTvPipMenuController).handlePointerEvent(eq(down));
        down.recycle();
    }
}
