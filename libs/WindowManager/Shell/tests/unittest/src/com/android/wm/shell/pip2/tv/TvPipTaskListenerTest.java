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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyFloat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import android.app.ActivityManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.RemoteAction;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.platform.test.annotations.EnableFlags;
import android.util.Rational;

import androidx.test.filters.SmallTest;

import com.android.wm.shell.Flags;
import com.android.wm.shell.ShellTaskOrganizer;
import com.android.wm.shell.ShellTestCase;
import com.android.wm.shell.common.ShellExecutor;
import com.android.wm.shell.common.pip.PipBoundsState;
import com.android.wm.shell.pip.PipParamsChangedForwarder;
import com.android.wm.shell.pip.tv.TvPipBoundsAlgorithm;
import com.android.wm.shell.pip.tv.TvPipBoundsState;
import com.android.wm.shell.pip2.phone.PipTransitionState;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

import java.util.ArrayList;
import java.util.List;

@SmallTest
@EnableFlags({Flags.FLAG_ENABLE_PIP2_ON_TV})
public class TvPipTaskListenerTest extends ShellTestCase {

    @Mock private Context mMockContext;
    @Mock private ShellTaskOrganizer mMockShellTaskOrganizer;
    @Mock private PipTransitionState mMockPipTransitionState;
    @Mock private TvPipBoundsState mMockTvPipBoundsState;
    @Mock private TvPipBoundsAlgorithm mMockTvPipBoundsAlgorithm;
    @Mock private PipParamsChangedForwarder mMockPipParamsChangedForwarder;
    @Mock private ShellExecutor mMockMainExecutor;

    @Mock private Icon mMockIcon;
    @Mock private PendingIntent mMockPendingIntent;

    @Captor private ArgumentCaptor<Runnable> mRunnableCaptor;
    @Captor private ArgumentCaptor<List<RemoteAction>> mRemoteActionListCaptor;
    @Captor private ArgumentCaptor<PipBoundsState.OnPipComponentChangedListener>
            mComponentChangedListenerCaptor;

    private TvPipTaskListener mTvPipTaskListener;

    @Before
    public void setUp() {
        assumeTrue(isTelevision());
        MockitoAnnotations.initMocks(this);

        when(mMockTvPipBoundsAlgorithm.isValidPictureInPictureAspectRatio(anyFloat()))
                .thenReturn(true);

        mTvPipTaskListener = new TvPipTaskListener(mMockContext, mMockShellTaskOrganizer,
                mMockPipTransitionState, mMockTvPipBoundsState, mMockTvPipBoundsAlgorithm,
                mMockPipParamsChangedForwarder, mMockMainExecutor);
    }

    @Test
    public void testConstructor_registersListener() {
        verify(mMockMainExecutor).execute(mRunnableCaptor.capture());
        assertNotNull(mRunnableCaptor.getValue());
        mRunnableCaptor.getValue().run();

        verify(mMockShellTaskOrganizer).addListenerForType(eq(mTvPipTaskListener),
                eq(ShellTaskOrganizer.TASK_LISTENER_TYPE_PIP));
    }

    @Test
    public void testSupportCompatUI_returnsFalse() {
        assertFalse(mTvPipTaskListener.supportCompatUI());
    }

    @Test
    public void testOnTaskInfoChanged_aspectRatioChanged_notifiesForwarder() {
        Rational aspectRatio = new Rational(4, 3);
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, null, null, null);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verify(mMockPipParamsChangedForwarder).notifyAspectRatioChanged(
                eq(aspectRatio.floatValue()));
    }

    @Test
    public void testOnTaskInfoChanged_invalidAspectRatio_doesNotNotify() {
        when(mMockTvPipBoundsAlgorithm.isValidPictureInPictureAspectRatio(anyFloat()))
                .thenReturn(false);

        Rational aspectRatio = new Rational(100, 3);
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, null, null, null);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verify(mMockPipParamsChangedForwarder, never()).notifyAspectRatioChanged(anyFloat());
    }

    @Test
    public void testOnTaskInfoChanged_expandedAspectRatioChanged_notifiesForwarder() {
        Rational aspectRatio = new Rational(4, 3);
        Rational expandedAspectRatio = new Rational(16, 9);
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, expandedAspectRatio,
                null, null);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verify(mMockPipParamsChangedForwarder).notifyExpandedAspectRatioChanged(
                eq(expandedAspectRatio.floatValue()));
    }

    @Test
    public void testOnTaskInfoChanged_actionsChanged_notifiesForwarder() {
        Rational aspectRatio = new Rational(4, 3);
        String actionTitle = "action1";
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, null, actionTitle,
                null);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verify(mMockPipParamsChangedForwarder).notifyActionsChanged(
                mRemoteActionListCaptor.capture(), any(), any());
        assertFalse(mRemoteActionListCaptor.getValue().isEmpty());
        assertEquals(actionTitle, mRemoteActionListCaptor.getValue().get(0).getTitle().toString());
    }

    @Test
    public void testOnTaskInfoChanged_titleAndSubtitleChanged_notifiesForwarder() {
        Rational aspectRatio = new Rational(4, 3);
        String title = "Title";
        String subtitle = "Subtitle";
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, null, null, title,
                subtitle);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verify(mMockPipParamsChangedForwarder).notifyTitleChanged(eq(title));
        verify(mMockPipParamsChangedForwarder).notifySubtitleChanged(eq(subtitle));
    }

    @Test
    public void testOnTaskInfoChanged_unchangedParams_noop() {
        Rational aspectRatio = new Rational(4, 3);
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, null, null, null);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);
        clearInvocations(mMockPipParamsChangedForwarder);

        // Call again with same params
        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verifyNoMoreInteractions(mMockPipParamsChangedForwarder);
    }

    @Test
    public void testOnPipComponentChanged_resetsParams() {
        verify(mMockTvPipBoundsState).addOnPipComponentChangedListener(
                mComponentChangedListenerCaptor.capture());
        PipBoundsState.OnPipComponentChangedListener listener =
                mComponentChangedListenerCaptor.getValue();
        assertNotNull(listener);

        Rational aspectRatio = new Rational(4, 3);
        String actionTitle = "action1";
        ActivityManager.RunningTaskInfo taskInfo = getTaskInfo(aspectRatio, null, actionTitle,
                null);

        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        // Verify params are set
        verify(mMockPipParamsChangedForwarder).notifyAspectRatioChanged(
                eq(aspectRatio.floatValue()));
        verify(mMockPipParamsChangedForwarder).notifyActionsChanged(any(), any(), any());

        clearInvocations(mMockPipParamsChangedForwarder);

        // Trigger component change to null (exiting PiP)
        listener.onPipComponentChanged(new ComponentName("pkg", "cls"), null);

        // Now set the SAME params again. If they were reset, it should notify again.
        mTvPipTaskListener.onTaskInfoChanged(taskInfo);

        verify(mMockPipParamsChangedForwarder).notifyAspectRatioChanged(
                eq(aspectRatio.floatValue()));
        verify(mMockPipParamsChangedForwarder).notifyActionsChanged(any(), any(), any());
    }

    @Test
    public void testOnTaskVanished_matchingTaskInPip_setsExitedPipState() {
        ActivityManager.RunningTaskInfo pipTaskInfo = new ActivityManager.RunningTaskInfo();
        pipTaskInfo.taskId = 123;
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(pipTaskInfo);
        when(mMockPipTransitionState.getState()).thenReturn(PipTransitionState.ENTERED_PIP);

        ActivityManager.RunningTaskInfo vanishedTaskInfo = new ActivityManager.RunningTaskInfo();
        vanishedTaskInfo.taskId = 123;
        mTvPipTaskListener.onTaskVanished(vanishedTaskInfo);

        verify(mMockPipTransitionState).setState(eq(PipTransitionState.EXITED_PIP));
    }

    @Test
    public void testOnTaskVanished_matchingTaskWhileExitingPip_doesNotSetState() {
        ActivityManager.RunningTaskInfo pipTaskInfo = new ActivityManager.RunningTaskInfo();
        pipTaskInfo.taskId = 123;
        when(mMockPipTransitionState.getPipTaskInfo()).thenReturn(pipTaskInfo);
        when(mMockPipTransitionState.getState()).thenReturn(PipTransitionState.EXITING_PIP);

        ActivityManager.RunningTaskInfo vanishedTaskInfo = new ActivityManager.RunningTaskInfo();
        vanishedTaskInfo.taskId = 123;
        mTvPipTaskListener.onTaskVanished(vanishedTaskInfo);

        verify(mMockPipTransitionState, never()).setState(any(Integer.class));
    }

    private ActivityManager.RunningTaskInfo getTaskInfo(Rational aspectRatio,
            Rational expandedAspectRatio, String actionTitle, String title) {
        return getTaskInfo(aspectRatio, expandedAspectRatio, actionTitle, title, null);
    }

    private ActivityManager.RunningTaskInfo getTaskInfo(Rational aspectRatio,
            Rational expandedAspectRatio, String actionTitle, String title, String subtitle) {
        final PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder();
        if (aspectRatio != null) {
            builder.setAspectRatio(aspectRatio);
        }
        if (expandedAspectRatio != null) {
            builder.setExpandedAspectRatio(expandedAspectRatio);
        }
        if (actionTitle != null) {
            final List<RemoteAction> remoteActions = new ArrayList<>();
            remoteActions.add(new RemoteAction(mMockIcon, actionTitle, actionTitle,
                    mMockPendingIntent));
            builder.setActions(remoteActions);
        }
        if (title != null) {
            builder.setTitle(title);
        }
        if (subtitle != null) {
            builder.setSubtitle(subtitle);
        }
        final ActivityManager.RunningTaskInfo taskInfo = new ActivityManager.RunningTaskInfo();
        taskInfo.pictureInPictureParams = builder.build();
        return taskInfo;
    }
}
