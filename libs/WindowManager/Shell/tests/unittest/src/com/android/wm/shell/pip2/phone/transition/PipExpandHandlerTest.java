/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.wm.shell.pip2.phone.transition;

import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_PINNED;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_FRONT;

import static com.android.wm.shell.transition.Transitions.TRANSIT_EXIT_PIP;
import static com.android.wm.shell.transition.Transitions.TRANSIT_EXIT_PIP_TO_SPLIT;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.mockito.kotlin.VerificationKt.times;
import static org.mockito.kotlin.VerificationKt.verify;

import android.annotation.Nullable;
import android.app.ActivityManager;
import android.app.PictureInPictureParams;
import android.app.WindowConfiguration;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Resources;
import android.graphics.Rect;
import android.os.IBinder;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.platform.test.flag.junit.FlagsParameterization;
import android.platform.test.flag.junit.SetFlagsRule;
import android.testing.TestableLooper;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.window.DisplayAreaInfo;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.android.testing.wm.util.StubTransaction;
import com.android.testing.wm.util.TransitionInfoBuilder;
import com.android.wm.shell.Flags;
import com.android.wm.shell.RootTaskDisplayAreaOrganizer;
import com.android.wm.shell.common.DisplayController;
import com.android.wm.shell.common.DisplayLayout;
import com.android.wm.shell.common.pip.PipBoundsAlgorithm;
import com.android.wm.shell.common.pip.PipBoundsState;
import com.android.wm.shell.common.pip.PipDesktopState;
import com.android.wm.shell.common.pip.PipDisplayLayoutState;
import com.android.wm.shell.desktopmode.desktoptaskshandlers.DesktopTasksTransitionHandler;
import com.android.wm.shell.pip2.PipSurfaceTransactionHelper;
import com.android.wm.shell.pip2.animation.PipAlphaAnimator;
import com.android.wm.shell.pip2.animation.PipExpandAnimator;
import com.android.wm.shell.pip2.phone.PipInteractionHandler;
import com.android.wm.shell.pip2.phone.PipScheduler;
import com.android.wm.shell.pip2.phone.PipTransitionState;
import com.android.wm.shell.splitscreen.SplitScreenController;
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTarget;
import com.android.wm.shell.windowdecor.TaskLayerPropertyHandoverTargetById;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import platform.test.runner.parameterized.ParameterizedAndroidJunit4;
import platform.test.runner.parameterized.Parameters;

import java.util.List;
import java.util.Optional;


/**
 * Unit test against {@link PipExpandHandler}
 */

@SmallTest
@TestableLooper.RunWithLooper
@RequiresFlagsEnabled(Flags.FLAG_ENABLE_PIP2)
@RunWith(ParameterizedAndroidJunit4.class)
public class PipExpandHandlerTest {
    @Mock private Context mMockContext;
    @Mock private PipBoundsState mMockPipBoundsState;
    @Mock private PipBoundsAlgorithm mMockPipBoundsAlgorithm;
    @Mock private PipTransitionState mMockPipTransitionState;
    @Mock private PipDisplayLayoutState mMockPipDisplayLayoutState;
    @Mock private PipDesktopState mMockPipDesktopState;
    @Mock private PipInteractionHandler mMockPipInteractionHandler;
    @Mock private PipScheduler mMockPipScheduler;
    @Mock private SplitScreenController mMockSplitScreenController;
    @Mock private DesktopTasksTransitionHandler mMockDesktopTasksTransitionHandler;

    @Mock private IBinder mMockTransitionToken;
    @Mock private TransitionRequestInfo mMockRequestInfo;
    @Mock private StubTransaction mStartT;
    @Mock private StubTransaction mFinishT;
    @Mock private SurfaceControl mPipLeash;
    @Mock private DisplayController mMockDisplayController;
    @Mock private RootTaskDisplayAreaOrganizer mMockRootTaskDisplayAreaOrganizer;
    @Mock private DisplayAreaInfo mMockDisplayAreaInfo;
    @Mock private DisplayLayout mMockDisplayLayout;
    @Mock private PipExpandAnimator mMockPipExpandAnimator;
    @Mock private PipAlphaAnimator mMockPipAlphaAnimator;

    @Captor private ArgumentCaptor<Runnable> mAnimatorCallbackArgumentCaptor;

    @Surface.Rotation
    private static final int DISPLAY_ROTATION = Surface.ROTATION_0;

    private static final float SNAP_FRACTION = 1.5f;
    private static final Rect PIP_BOUNDS = new Rect(0, 0, 100, 100);
    private static final Rect DISPLAY_BOUNDS = new Rect(0, 0, 1000, 1000);
    private static final Rect RIGHT_HALF_DISPLAY_BOUNDS = new Rect(500, 0, 1000, 1000);
    private static final int DEFAULT_DISPLAY_ID = 0;
    private static final int SECONDARY_DISPLAY_ID = 1;
    private static final String SAMPLE_PACKAGE_NAME = "com.google.example";
    private static final String SAMPLE_CLASS_NAME = "com.google.example.activity";
    private static final int TASk_ID = 1;

    private PipExpandHandler mPipExpandHandler;

    @Mock
    private PipExpandHandler.PipExpandAnimatorSupplier mMockPipExpandAnimatorSupplier;

    @Mock
    private PipSurfaceTransactionHelper mPipSurfaceTransactionHelper;

    @Parameters(name = "{0}")
    public static List<FlagsParameterization> getParams() {
        return FlagsParameterization.allCombinationsOf(
                Flags.FLAG_ENABLE_PIP_BOX_SHADOWS_V2);
    }

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    public PipExpandHandlerTest(FlagsParameterization flags) {
        mSetFlagsRule.setFlagsParameterization(flags);
    }

    @Before
    public void setUp() {
        MockitoAnnotations.initMocks(this);
        when(mMockPipBoundsState.getBounds()).thenReturn(PIP_BOUNDS);
        when(mMockPipBoundsAlgorithm.getSnapFraction(eq(PIP_BOUNDS))).thenReturn(SNAP_FRACTION);
        when(mMockPipDisplayLayoutState.getRotation()).thenReturn(DISPLAY_ROTATION);
        when(mMockContext.getResources()).thenReturn(mock(Resources.class));
        when(mMockPipDesktopState.getRootTaskDisplayAreaOrganizer()).thenReturn(
                mMockRootTaskDisplayAreaOrganizer);
        when(mMockRootTaskDisplayAreaOrganizer.getDisplayAreaInfo(DEFAULT_DISPLAY_ID)).thenReturn(
                mMockDisplayAreaInfo);
        when(mMockDisplayController.getDisplayLayout(DEFAULT_DISPLAY_ID)).thenReturn(
                mMockDisplayLayout);

        mPipExpandHandler = new PipExpandHandler(mMockContext,
                mPipSurfaceTransactionHelper,
                mMockPipBoundsState,
                mMockPipBoundsAlgorithm, mMockPipTransitionState, mMockPipDisplayLayoutState,
                mMockPipDesktopState, mMockPipInteractionHandler, mMockPipScheduler,
                Optional.of(mMockSplitScreenController), mMockDisplayController,
                mMockDesktopTasksTransitionHandler);
        when(mMockPipExpandAnimatorSupplier.get(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), anyInt(), any(),
                anyBoolean())).thenReturn(mMockPipExpandAnimator);
        mPipExpandHandler.setPipExpandAnimatorSupplier(mMockPipExpandAnimatorSupplier);
        mPipExpandHandler.setPipExpandAlphaAnimatorSupplier(
                (context, pipSurfaceTransactionHelper, leash, startTransaction,
                        finishTransaction, FADE_IN) -> mMockPipAlphaAnimator);
    }

    @Test
    public void handleRequest_opensPipOnAnotherDisplay_returnsWct() {
        final ActivityManager.RunningTaskInfo pipTaskInfo = createPipTaskInfo(
                TASk_ID, WINDOWING_MODE_PINNED, new PictureInPictureParams.Builder().build());
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(pipTaskInfo);
        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(pipTaskInfo.getToken());
        when(mMockRequestInfo.getType()).thenReturn(TRANSIT_OPEN);
        when(mMockRequestInfo.getTriggerTask()).thenReturn(pipTaskInfo);
        when(mMockPipDisplayLayoutState.getDisplayId()).thenReturn(SECONDARY_DISPLAY_ID);
        when(mMockPipScheduler.getExitPipViaExpandTransaction())
                .thenReturn(new WindowContainerTransaction());

        WindowContainerTransaction wct = mPipExpandHandler.handleRequest(
                mMockTransitionToken, mMockRequestInfo);

        assertNotNull(wct);
    }

    @Test
    public void handleRequest_exitPipFromRecents_returnsWct() {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_PIP_ON_ANY_APP_SWITCH);
        final ActivityManager.RunningTaskInfo pipTaskInfo = createPipTaskInfo(
                TASk_ID, WINDOWING_MODE_PINNED, new PictureInPictureParams.Builder().build());
        when(mMockPipTransitionState.isInPip()).thenReturn(true);
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(pipTaskInfo);
        when(mMockRequestInfo.getType()).thenReturn(TRANSIT_TO_FRONT);
        when(mMockRequestInfo.getTriggerTask()).thenReturn(pipTaskInfo);
        when(mMockSplitScreenController.isLaunchToSplit(pipTaskInfo)).thenReturn(false);
        when(mMockPipScheduler.getExitPipViaExpandTransaction())
                .thenReturn(new WindowContainerTransaction());

        WindowContainerTransaction wct = mPipExpandHandler.handleRequest(
                mMockTransitionToken, mMockRequestInfo);

        assertNotNull(wct);
    }

    @Test
    public void handleRequest_launchPipToSplit_returnsNull() {
        mSetFlagsRule.enableFlags(Flags.FLAG_ENABLE_PIP_ON_ANY_APP_SWITCH);
        final ActivityManager.RunningTaskInfo pipTaskInfo = createPipTaskInfo(
                TASk_ID, WINDOWING_MODE_PINNED, new PictureInPictureParams.Builder().build());
        when(mMockPipTransitionState.isInPip()).thenReturn(true);
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(pipTaskInfo);
        when(mMockRequestInfo.getType()).thenReturn(TRANSIT_TO_FRONT);
        when(mMockRequestInfo.getTriggerTask()).thenReturn(pipTaskInfo);
        when(mMockSplitScreenController.isLaunchToSplit(pipTaskInfo)).thenReturn(true);

        WindowContainerTransaction wct = mPipExpandHandler.handleRequest(
                mMockTransitionToken, mMockRequestInfo);

        assertNull(wct);
    }

    @Test
    public void startAnimation_exitViaExpandOnDifferentDisplay_startExpandAnimation() {
        final ActivityManager.RunningTaskInfo pipTaskInfo = createPipTaskInfo(
                TASk_ID, WINDOWING_MODE_PINNED, new PictureInPictureParams.Builder().build());
        final TransitionInfo info = getExpandFromPipTransitionInfo(
                TRANSIT_OPEN, pipTaskInfo, null /* lastParent */,
                DEFAULT_DISPLAY_ID /* startDisplayId */, SECONDARY_DISPLAY_ID /* endDisplayId */,
                false /* toSplit */);
        final WindowContainerToken pipToken = pipTaskInfo.getToken();
        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(pipToken);
        mPipExpandHandler.mExitViaExpandTransition = mMockTransitionToken;
        StubTransaction spyStartT = spy(mStartT);
        StubTransaction spyFinishT = spy(mStartT);

        mPipExpandHandler.startAnimation(mMockTransitionToken, info, spyStartT, spyFinishT,
                (wct) -> {});

        verify(mMockPipAlphaAnimator, times(1)).start();
        verify(spyStartT, times(1)).setWindowCrop(any(), eq(DISPLAY_BOUNDS.width()),
                eq(DISPLAY_BOUNDS.height()));
        verify(spyStartT, times(1)).setPosition(any(), eq((float) DISPLAY_BOUNDS.left),
                eq((float) DISPLAY_BOUNDS.top));
        verify(spyFinishT, times(1)).setPosition(any(), eq((float) DISPLAY_BOUNDS.left),
                eq((float) DISPLAY_BOUNDS.top));
        verify(mMockPipBoundsState, times(1)).saveReentryState(SNAP_FRACTION);
        verify(mMockPipAlphaAnimator, times(1))
                .setAnimationStartCallback(mAnimatorCallbackArgumentCaptor.capture());
        InstrumentationRegistry.getInstrumentation()
                .runOnMainSync(mAnimatorCallbackArgumentCaptor.getValue());
        verify(mMockPipInteractionHandler, times(1)).begin(any(),
                eq(PipInteractionHandler.INTERACTION_EXIT_PIP));
    }

    @Test
    public void startAnimation_transitExit_startExpandAnimator() {
        final ActivityManager.RunningTaskInfo pipTaskInfo = createPipTaskInfo(
                1, WINDOWING_MODE_FULLSCREEN, new PictureInPictureParams.Builder().build());

        final TransitionInfo info = getExpandFromPipTransitionInfo(
                TRANSIT_EXIT_PIP, pipTaskInfo, null /* lastParent */,
                DEFAULT_DISPLAY_ID /* startDisplayId */, DEFAULT_DISPLAY_ID /* endDisplayId */,
                false /* toSplit */);
        final WindowContainerToken pipToken = pipTaskInfo.getToken();
        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(pipToken);

        mPipExpandHandler.startAnimation(mMockTransitionToken, info, mStartT, mFinishT,
                (wct) -> {});

        verify(mMockPipExpandAnimator, times(1)).start();
        verify(mMockPipBoundsState, times(1)).saveReentryState(SNAP_FRACTION);

        verify(mMockPipExpandAnimator, times(1))
                .setAnimationStartCallback(mAnimatorCallbackArgumentCaptor.capture());
        InstrumentationRegistry.getInstrumentation()
                .runOnMainSync(mAnimatorCallbackArgumentCaptor.getValue());
        verify(mMockPipInteractionHandler, times(1)).begin(any(),
                eq(PipInteractionHandler.INTERACTION_EXIT_PIP));

        verify(mMockPipExpandAnimatorSupplier).get(
                same(mMockContext),
                same(mPipSurfaceTransactionHelper),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyInt(),
                isNull(),
                anyBoolean());
    }

    @Test
    public void startAnimation_transitExit_startExpandAnimator_withHandoverTarget() {
        final TaskLayerPropertyHandoverTarget mockTarget =
                mock(TaskLayerPropertyHandoverTarget.class);
        final TaskLayerPropertyHandoverTargetById mockHandover =
                mock(TaskLayerPropertyHandoverTargetById.class);
        when(mockHandover.getTarget(anyInt())).thenReturn(mockTarget);
        when(mMockDesktopTasksTransitionHandler.getTaskLayerPropertyHandoverTargetById())
                .thenReturn(mockHandover);

        final ActivityManager.RunningTaskInfo pipTaskInfo = createPipTaskInfo(
                1, WINDOWING_MODE_FULLSCREEN, new PictureInPictureParams.Builder().build());

        final TransitionInfo info = getExpandFromPipTransitionInfo(
                TRANSIT_EXIT_PIP, pipTaskInfo, null /* lastParent */,
                DEFAULT_DISPLAY_ID /* startDisplayId */, DEFAULT_DISPLAY_ID /* endDisplayId */,
                false /* toSplit */);
        final WindowContainerToken pipToken = pipTaskInfo.getToken();
        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(pipToken);

        mPipExpandHandler.startAnimation(mMockTransitionToken, info, mStartT, mFinishT,
                (wct) -> {});

        verify(mMockPipExpandAnimator, times(1)).start();
        verify(mMockPipBoundsState, times(1)).saveReentryState(SNAP_FRACTION);

        verify(mMockPipExpandAnimator, times(1))
                .setAnimationStartCallback(mAnimatorCallbackArgumentCaptor.capture());
        InstrumentationRegistry.getInstrumentation()
                .runOnMainSync(mAnimatorCallbackArgumentCaptor.getValue());
        verify(mMockPipInteractionHandler, times(1)).begin(any(),
                eq(PipInteractionHandler.INTERACTION_EXIT_PIP));

        verify(mMockPipExpandAnimatorSupplier).get(
                same(mMockContext),
                same(mPipSurfaceTransactionHelper),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyInt(),
                same(mockTarget),
                anyBoolean());
    }

    @Test
    public void startAnimation_transitExitToSplit_startExpandAnimator() {
        // The task info of the task that was pinned while we were in PiP.
        final WindowContainerToken pipToken = createPipTaskInfo(1, WINDOWING_MODE_FULLSCREEN,
                new PictureInPictureParams.Builder().build()).getToken();
        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(pipToken);

        // Change representing the ActivityRecord we are animating in the multi-activity PiP case;
        // make sure change's taskInfo=null as this is an activity, but let lastParent be PiP token.
        final TransitionInfo info = getExpandFromPipTransitionInfo(
                TRANSIT_EXIT_PIP_TO_SPLIT, null /* taskInfo */, pipToken,
                DEFAULT_DISPLAY_ID /* startDisplayId */, DEFAULT_DISPLAY_ID /* endDisplayId */,
                true /* toSplit */);

        mPipExpandHandler.startAnimation(mMockTransitionToken, info, mStartT, mFinishT,
                (wct) -> {});

        verify(mMockSplitScreenController, times(1)).finishEnterSplitScreen(eq(mFinishT));
        verify(mMockPipExpandAnimator, times(1)).start();
        verify(mMockPipBoundsState, times(1)).saveReentryState(SNAP_FRACTION);

        verify(mMockPipExpandAnimator, times(1))
                .setAnimationStartCallback(mAnimatorCallbackArgumentCaptor.capture());
        InstrumentationRegistry.getInstrumentation()
                .runOnMainSync(mAnimatorCallbackArgumentCaptor.getValue());
        verify(mMockPipInteractionHandler, times(1)).begin(any(),
                eq(PipInteractionHandler.INTERACTION_EXIT_PIP_TO_SPLIT));
    }

    private TransitionInfo getExpandFromPipTransitionInfo(@WindowManager.TransitionType int type,
            @Nullable ActivityManager.RunningTaskInfo pipTaskInfo,
            @Nullable WindowContainerToken lastParent, int startDisplayId, int endDisplayId,
            boolean toSplit) {
        final TransitionInfo info = pipTaskInfo == null
                ? new TransitionInfoBuilder(type).addChange(TRANSIT_CHANGE).build()
                : new TransitionInfoBuilder(type).addChange(TRANSIT_CHANGE, pipTaskInfo).build();
        final TransitionInfo.Change pipChange = info.getChanges().getFirst();
        pipChange.setRotation(DISPLAY_ROTATION,
                WindowConfiguration.ROTATION_UNDEFINED);
        pipChange.setStartAbsBounds(PIP_BOUNDS);
        pipChange.setEndAbsBounds(toSplit ? RIGHT_HALF_DISPLAY_BOUNDS : DISPLAY_BOUNDS);
        pipChange.setLeash(mPipLeash);
        pipChange.setDisplayId(startDisplayId, endDisplayId);
        pipChange.setLastParent(lastParent);
        return info;
    }

    private static ActivityManager.RunningTaskInfo createPipTaskInfo(int taskId,
            int windowingMode, PictureInPictureParams params) {
        ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.taskId = taskId;
        taskInfo.topActivity = new ComponentName(SAMPLE_PACKAGE_NAME, SAMPLE_CLASS_NAME);
        taskInfo.configuration.windowConfiguration.setWindowingMode(windowingMode);
        taskInfo.token = mock(WindowContainerToken.class);
        taskInfo.baseIntent = mock(Intent.class);
        taskInfo.pictureInPictureParams = params;
        taskInfo.displayId = DEFAULT_DISPLAY_ID;
        return taskInfo;
    }
}
