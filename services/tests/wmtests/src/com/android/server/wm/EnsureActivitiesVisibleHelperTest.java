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

import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;

import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;

import androidx.test.filters.MediumTest;

import com.android.window.flags.Flags;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link EnsureActivitiesVisibleHelper}.
 *
 * Build/Install/Run:
 *  atest WmTests:EnsureActivitiesVisibleHelperTest
 */
@MediumTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class EnsureActivitiesVisibleHelperTest extends WindowTestsBase {

    private Task mTask;
    private EnsureActivitiesVisibleHelper mHelper;

    @Before
    public void setUp() throws Exception {
        mTask = new TaskBuilder(mSupervisor).setDisplay(mDisplayContent).build();
        mHelper = new EnsureActivitiesVisibleHelper(mTask);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ACTIVITY_EMBEDDING_VERTICAL_ANIMATION)
    public void testMakeVisibleAndRestartIfNeeded_appliesOptionsAnimationBeforeStart() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(mTask).build();
        doReturn(false).when(activity).attachedToProcess();
        doReturn(false).when(activity).isVisibleRequested();
        doNothing().when(mSupervisor).startSpecificActivity(any(), anyBoolean(), anyBoolean());

        mHelper.process(null /* starting */, true /* notifyClients */);

        verify(activity).applyOptionsAnimation();
        verify(mSupervisor).startSpecificActivity(activity, true, true);
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_ACTIVITY_EMBEDDING_VERTICAL_ANIMATION)
    public void testMakeVisibleAndRestartIfNeeded_activityRequestedToBeVisible_optionsNotApplied() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setTask(mTask).build();
        doReturn(false).when(activity).attachedToProcess();
        doReturn(true).when(activity).isVisibleRequested();
        doNothing().when(mSupervisor).startSpecificActivity(any(), anyBoolean(), anyBoolean());

        mHelper.process(null /* starting */, true /* notifyClients */);

        verify(activity, never()).applyOptionsAnimation();
        verify(mSupervisor).startSpecificActivity(activity, true, true);
    }

}
