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

import static android.app.WindowConfiguration.ACTIVITY_TYPE_RECENTS;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.view.WindowManager.INPUT_CONSUMER_RECENTS_ANIMATION;
import static android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_FLAG_IS_RECENTS;


import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.eq;

import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.flag.junit.SetFlagsRule;
import android.window.TransitionInfo;

import androidx.test.filters.SmallTest;

import com.android.window.flags.Flags;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for navigation bar transitions.
 *
 * Build/Install/Run:
 * atest WmTests:NavBarTransitionTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class NavBarTransitionTest extends WindowTestsBase {

    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Test
    @EnableFlags(Flags.FLAG_NAVBAR_RECENTS_HANDLE_FADE)
    public void testNavBarAttachmentAndRestoration() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final Transition transition = new Transition(TRANSIT_CLOSE, TRANSIT_FLAG_IS_RECENTS,
                controller, mWm.mSyncEngine);

        final Task appTask = createTask(mDisplayContent);
        new ActivityBuilder(mAtm).setTask(appTask).build();

        final Task recentsTask = createTask(mDisplayContent, WINDOWING_MODE_FULLSCREEN,
                ACTIVITY_TYPE_RECENTS);
        final ActivityRecord recentsActivity = new ActivityBuilder(mAtm).setTask(
                recentsTask).build();
        recentsActivity.setActivityType(ACTIVITY_TYPE_RECENTS);

        final InputMonitor inputMonitor = mDisplayContent.getInputMonitor();
        spyOn(inputMonitor);
        final InputConsumerImpl inputConsumer = new InputConsumerImpl(mWm, new android.os.Binder(),
                "test", new android.os.Binder(), android.os.Process.myPid(),
                android.os.UserHandle.SYSTEM, mDisplayContent.getDisplayId(),
                mWm.mTransactionFactory.get());
        doReturn(inputConsumer).when(inputMonitor)
                .getInputConsumer(eq(INPUT_CONSUMER_RECENTS_ANIMATION));

        final DisplayPolicy displayPolicy = mDisplayContent.getDisplayPolicy();
        spyOn(displayPolicy);
        doReturn(true).when(displayPolicy).shouldAttachNavBarToAppDuringTransition();

        final WindowState navBar = newWindowBuilder("navBar", TYPE_NAVIGATION_BAR).build();
        mDisplayContent.getDisplayPolicy().addWindowLw(navBar, navBar.mAttrs);

        final TransitionInfo info = new TransitionInfo(TRANSIT_CLOSE, TRANSIT_FLAG_IS_RECENTS);

        // Add closing app task to info
        final TransitionInfo.Change appChange = new TransitionInfo.Change(
                appTask.mRemoteToken.toWindowContainerToken(), appTask.getSurfaceControl());
        appChange.setMode(TRANSIT_CLOSE);
        appChange.setTaskInfo(appTask.getTaskInfo());
        info.addChange(appChange);

        // Add recents task to info
        final TransitionInfo.Change recentsChange = new TransitionInfo.Change(
                recentsTask.mRemoteToken.toWindowContainerToken(), recentsTask.getSurfaceControl());
        recentsChange.setTaskInfo(recentsTask.getTaskInfo());
        info.addChange(recentsChange);

        // Simulate recents start behavior
        transition.handleLegacyRecentsStartBehavior(mDisplayContent, info);

        // Verify attachment target is set
        assertEquals(appTask, controller.mNavigationBarAttachedToAppTarget);

        // Set up for restoration
        transition.mTargets = new java.util.ArrayList<>();
        // Add recents task as target so it can be found in legacyRestoreNavigationBarFromApp
        transition.mTargets.add(new Transition.ChangeInfo(recentsTask));
        recentsTask.setVisibleRequested(true);

        // Restore
        transition.legacyRestoreNavigationBarFromApp();

        // Verify attachment target is cleared
        assertNull(controller.mNavigationBarAttachedToAppTarget);
    }
}
