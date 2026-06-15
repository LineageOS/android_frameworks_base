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

import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.graphics.Rect;
import android.platform.test.annotations.EnableFlags;
import android.window.WindowContainerToken;
import android.window.WindowContainerTransaction;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.Flags;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.pip.PipTransitionController;
import com.android.wm.shell.pip.tv.TvPipBoundsState;
import com.android.wm.shell.pip2.phone.PipTransitionState;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

@SmallTest
@EnableFlags({Flags.FLAG_ENABLE_PIP2_ON_TV})
public class TvPipSchedulerTest extends ShellTestCase {
    private static final int TEST_BOUNDS_CHANGE_DURATION = 100;
    private static final Rect TEST_BOUNDS = new Rect(0, 0, 100, 100);

    @Mock private Context mMockContext;
    @Mock private PipTransitionState mMockPipTransitionState;
    @Mock private PipTransitionController mMockPipTransitionController;
    @Mock private TvPipBoundsState mMockTvPipBoundsState;
    @Mock private ShellExecutor mMockMainExecutor;
    @Mock private WindowContainerToken mMockPipTaskToken;

    @Captor private ArgumentCaptor<Runnable> mRunnableArgumentCaptor;
    @Captor private ArgumentCaptor<WindowContainerTransaction> mWctArgumentCaptor;

    private TvPipScheduler mTvPipScheduler;

    @Before
    public void setUp() {
        assumeTrue(isTelevision());
        MockitoAnnotations.initMocks(this);

        mTvPipScheduler = new TvPipScheduler(mMockContext, mMockPipTransitionState,
                mMockPipTransitionController, mMockTvPipBoundsState, mMockMainExecutor);

        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(mMockPipTaskToken);
        when(mMockPipTransitionState.isInPip()).thenReturn(true);
    }

    @Test
    public void testScheduleAnimateResizePip_inPip_callsTransitionController() {
        mTvPipScheduler.scheduleAnimateResizePip(TEST_BOUNDS, TEST_BOUNDS_CHANGE_DURATION);

        verify(mMockPipTransitionController)
                .startPipBoundsChangeTransition(mWctArgumentCaptor.capture(),
                        eq(TEST_BOUNDS_CHANGE_DURATION));
        assertNotNull(mWctArgumentCaptor.getValue());
    }

    @Test
    public void testScheduleAnimateResizePip_nullTaskToken_noop() {
        when(mMockPipTransitionState.getPipTaskToken()).thenReturn(null);

        mTvPipScheduler.scheduleAnimateResizePip(TEST_BOUNDS, TEST_BOUNDS_CHANGE_DURATION);

        verify(mMockPipTransitionController, never())
                .startPipBoundsChangeTransition(any(), anyInt());
    }

    @Test
    public void testScheduleAnimateResizePip_notInPip_noop() {
        when(mMockPipTransitionState.isInPip()).thenReturn(false);

        mTvPipScheduler.scheduleAnimateResizePip(TEST_BOUNDS, TEST_BOUNDS_CHANGE_DURATION);

        verify(mMockPipTransitionController, never())
                .startPipBoundsChangeTransition(any(), anyInt());
    }

    @Test
    public void testScheduleRemovePip_inPip_callsRemoveTransition() {
        mTvPipScheduler.scheduleRemovePip(/* withFadeout= */ true);

        verify(mMockMainExecutor).execute(mRunnableArgumentCaptor.capture());
        assertNotNull(mRunnableArgumentCaptor.getValue());
        mRunnableArgumentCaptor.getValue().run();

        verify(mMockPipTransitionController)
                .startRemoveTransition(any(WindowContainerTransaction.class), eq(true));
    }

    @Test
    public void testScheduleRemovePip_notInPip_noop() {
        when(mMockPipTransitionState.isInPip()).thenReturn(false);

        mTvPipScheduler.scheduleRemovePip(/* withFadeout= */ true);

        verify(mMockMainExecutor).execute(mRunnableArgumentCaptor.capture());
        assertNotNull(mRunnableArgumentCaptor.getValue());
        mRunnableArgumentCaptor.getValue().run();

        verify(mMockPipTransitionController, never())
                .startRemoveTransition(any(), anyBoolean());
    }

    @Test
    public void testScheduleExitPipViaExpand_inPip_callsExpandTransition() {
        mTvPipScheduler.scheduleExitPipViaExpand(/* wasVisible= */ true);

        verify(mMockMainExecutor).execute(mRunnableArgumentCaptor.capture());
        assertNotNull(mRunnableArgumentCaptor.getValue());
        mRunnableArgumentCaptor.getValue().run();

        verify(mMockPipTransitionController)
                .startExpandTransition(any(WindowContainerTransaction.class), eq(false), eq(true));
    }

    @Test
    public void testScheduleExitPipViaExpand_notInPip_noop() {
        when(mMockPipTransitionState.isInPip()).thenReturn(false);

        mTvPipScheduler.scheduleExitPipViaExpand(/* wasVisible= */ true);

        verify(mMockMainExecutor).execute(mRunnableArgumentCaptor.capture());
        assertNotNull(mRunnableArgumentCaptor.getValue());
        mRunnableArgumentCaptor.getValue().run();

        verify(mMockPipTransitionController, never())
                .startExpandTransition(any(), anyBoolean(), anyBoolean());
    }
}
