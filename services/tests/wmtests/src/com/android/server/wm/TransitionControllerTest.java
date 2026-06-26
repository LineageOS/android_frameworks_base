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
package com.android.server.wm;

import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_OPEN;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.server.wm.Transition.PARALLEL_TYPE_RECENTS;
import static com.android.server.wm.TransitionController.getCanBeIndependent;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.annotation.NonNull;
import android.platform.test.annotations.Presubmit;
import android.view.WindowManager.TransitionType;
import android.window.ITransitionPlayer;

import androidx.test.filters.SmallTest;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * Tests for {@link TransitionController}.
 *
 * Build/Install/Run:
 * atest WmTests:TransitionControllerTest
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class TransitionControllerTest extends WindowTestsBase {

    private TransitionController mController;

    @Before
    public void setUp() {
        mController = new TransitionController(mAtm);
        mController.setSyncEngine(createTestBLASTSyncEngine());
    }

    @Test
    public void testGetCanBeIndependent_recentsParallelQueued_collectingTaskInSameDisplay_false() {
        final Task task = new ActivityBuilder(mAtm).setCreateTask(true).build().getTask();
        task.mDisplayContent = mDefaultDisplay;
        final Transition collecting = createTestTransition(TRANSIT_CLOSE);
        collecting.mParticipants.add(task);
        final Transition queued = createRecentsParallelTransition(mDefaultDisplay);

        final boolean canBeIndependent = getCanBeIndependent(collecting, queued);

        assertFalse(canBeIndependent);
    }

    @Test
    public void testGetCanBeIndependent_recentsParallelQueued_collectingTaskInOtherDisplay_true() {
        final Transition collecting = createTestTransition(TRANSIT_CLOSE);
        final Task task = new ActivityBuilder(mAtm).setCreateTask(true).build().getTask();
        task.mDisplayContent = mock(DisplayContent.class);
        collecting.mParticipants.add(task);
        final Transition queued = createRecentsParallelTransition(mDefaultDisplay);

        final boolean canBeIndependent = getCanBeIndependent(collecting, queued);

        assertTrue(canBeIndependent);
    }


    @Test
    public void testStateValidators() {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setSyncEngine(mWm.mSyncEngine);
        controller.registerTransitionPlayer(new ITransitionPlayer.Default(), null /* playerProc */);

        final Runnable validator1 = mock(Runnable.class);
        final Runnable validator2 = mock(Runnable.class);

        // Set up two transitions in the queue. Abort the syncs to make them ready right away.
        final Transition transition1 = controller.createTransition(TRANSIT_OPEN);
        mWm.mSyncEngine.abort(transition1.getSyncId());
        final Transition transition2 = controller.createTransition(TRANSIT_OPEN);
        mWm.mSyncEngine.abort(transition2.getSyncId());

        // The run-on-idle validator should only run after *both* transitions finish
        controller.mStateValidators.add(validator1);
        controller.finishTransition(ActionChain.testFinish(transition1));
        verify(validator1, never()).run();
        controller.finishTransition(ActionChain.testFinish(transition2));
        verify(validator1).run();

        // Create and immediately abort a single transition. This should also cause the validator
        // to run since there are not collecting, playing, or queued transitions any more.
        final Transition transition3 = controller.createTransition(TRANSIT_OPEN);
        controller.mStateValidators.add(validator2);
        transition3.abort();
        verify(validator2).run();
    }

    private Transition createTestTransition(@TransitionType int type) {
        final Transition transition = new Transition(type, 0 /* flags */, mController,
                mController.mSyncEngine);
        spyOn(transition.mLogger);
        doNothing().when(transition.mLogger).logOnSendAsync(any());
        return transition;
    }

    private Transition createRecentsParallelTransition(@NonNull DisplayContent display) {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        transition.mParallelCollectType = PARALLEL_TYPE_RECENTS;
        transition.startCollecting(0 /* timeoutMs */);
        final ActivityRecord recent = new ActivityBuilder(mAtm)
                .setCreateTask(true)
                .setVisible(true)
                .build();
        recent.mDisplayContent = display;
        transition.collect(recent);
        return transition;
    }

    @Test
    public void testQueueTransition_timeoutBeforeApply() {
        final TestTransitionPlayer testPlayer = registerTestTransitionPlayer();
        final TransitionController controller = testPlayer.mController;

        // Create a first transition to make it collecting.
        final Transition transition1 = controller.createTransition(TRANSIT_OPEN);
        // Create a second transition that will be queued.
        final Transition transition2 = new Transition(TRANSIT_OPEN, 0 /* flags */ , controller,
                controller.mSyncEngine);
        final boolean[] doApplyCalled = new boolean[1];
        final String[] exception = new String[1];
        final TransitionController.OnStartCollect doApply = (deferred) -> {
            doApplyCalled[0] = true;
            // Simulate WindowOrganizerController#applyTaskFragmentTransactionLocked.
            try {
                transition2.mReadyTracker.add(new Transition.ReadyCondition("test-condition"));
                controller.requestStartTransition(transition2, null /* startTask */,
                        null /* remoteTransition */, null /* displayChange */);
            } catch (Exception e) {
                exception[0] = e.toString();
            }
        };

        // Queue the second transition.
        controller.startCollectOrQueue(transition2, doApply);
        assertFalse(doApplyCalled[0]);
        assertTrue(controller.isCollecting());

        // Abort the first transition to trigger dequeue of the second transition.
        // This will call moveToCollecting(transition2) synchronously and post doApply:
        // finishNow -> mOnIdleListeners -> tryStartCollectFromQueue.
        transition1.abort();

        // Transition2 is now collecting (sync start happened) but doApply hasn't run yet.
        assertTrue(controller.isCollecting());
        assertTrue(transition2.isCollecting());
        // Still false because it's posted to handler.
        assertFalse(doApplyCalled[0]);

        // Manually trigger timeout on transition2's sync group before flushing the handler.
        final BLASTSyncEngine.SyncGroup syncGroup =
                controller.mSyncEngine.getSyncSet(transition2.getSyncId());
        assertNotNull(syncGroup);
        syncGroup.mOnTimeout.run();

        // Verify transition2 is no longer collecting (it timed out and moved to playing).
        assertFalse(transition2.isCollecting());
        assertTrue(transition2.isPlaying());

        testPlayer.mLastTransit = null;
        // Wait for the handlers to run the posted doApply.
        waitUntilHandlersIdle();

        // Verify that doApply is called and the request is no-op.
        assertTrue(doApplyCalled[0]);
        assertNull(exception[0]);
        // The requestStartTransition from doApply should be no-op because transition2 is playing.
        assertNotEquals(transition2, testPlayer.mLastTransit);
    }
}
