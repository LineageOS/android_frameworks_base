/*
 * Copyright (C) 2020 The Android Open Source Project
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

import static android.app.FullscreenRequestHandler.REMOTE_CALLBACK_RESULT_KEY;
import static android.app.FullscreenRequestHandler.RESULT_FAILED_NOT_SUPPORTED;
import static android.app.WindowConfiguration.ACTIVITY_TYPE_STANDARD;
import static android.app.WindowConfiguration.WINDOWING_MODE_FREEFORM;
import static android.app.WindowConfiguration.WINDOWING_MODE_FULLSCREEN;
import static android.app.WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW;
import static android.content.pm.ActivityInfo.FLAG_SHOW_FOR_ALL_USERS;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_NOSENSOR;
import static android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSET;
import static android.view.ViewTreeObserver.InternalInsetsInfo.TOUCHABLE_INSETS_REGION;
import static android.view.WindowManager.LayoutParams.ROTATION_ANIMATION_SEAMLESS;
import static android.view.WindowManager.LayoutParams.TYPE_APPLICATION_STARTING;
import static android.view.WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
import static android.view.WindowManager.LayoutParams.TYPE_INPUT_METHOD;
import static android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR;
import static android.view.WindowManager.LayoutParams.TYPE_NAVIGATION_BAR_PANEL;
import static android.view.WindowManager.LayoutParams.TYPE_STATUS_BAR;
import static android.view.WindowManager.LayoutParams.TYPE_WALLPAPER;
import static android.view.WindowManager.TRANSIT_CHANGE;
import static android.view.WindowManager.TRANSIT_CLOSE;
import static android.view.WindowManager.TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION;
import static android.view.WindowManager.TRANSIT_OPEN;
import static android.view.WindowManager.TRANSIT_TO_BACK;
import static android.view.WindowManager.TRANSIT_TO_FRONT;
import static android.window.TransitionInfo.FLAG_ALWAYS_ON_TOP;
import static android.window.TransitionInfo.FLAG_CROSS_PROFILE_OWNER_THUMBNAIL;
import static android.window.TransitionInfo.FLAG_FILLS_TASK;
import static android.window.TransitionInfo.FLAG_INVISIBLE;
import static android.window.TransitionInfo.FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY;
import static android.window.TransitionInfo.FLAG_IS_BEHIND_STARTING_WINDOW;
import static android.window.TransitionInfo.FLAG_IS_WALLPAPER;
import static android.window.TransitionInfo.FLAG_MOVED_TO_TOP;
import static android.window.TransitionInfo.FLAG_SHOW_WALLPAPER;
import static android.window.TransitionInfo.FLAG_SYNC;
import static android.window.TransitionInfo.FLAG_TRANSLUCENT;
import static android.window.TransitionInfo.isIndependent;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.doCallRealMethod;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doNothing;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.server.wm.WindowContainer.POSITION_TOP;
import static com.android.server.wm.WindowManagerService.UPDATE_FOCUS_NORMAL;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;
import static org.junit.Assume.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import static java.lang.Integer.MAX_VALUE;

import android.app.ActivityManager;
import android.app.TaskInfo;
import android.app.WindowConfiguration;
import android.content.ComponentName;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.IBinder;
import android.os.RemoteException;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.platform.test.annotations.RequiresFlagsEnabled;
import android.util.ArrayMap;
import android.util.ArraySet;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.window.ActivityTransitionInfo;
import android.window.AppCompatTransitionInfo;
import android.window.IDisplayAreaOrganizer;
import android.window.IRemoteTransition;
import android.window.ITaskFragmentOrganizer;
import android.window.ITaskOrganizer;
import android.window.ITransitionPlayer;
import android.window.RemoteTransition;
import android.window.SystemPerformanceHinter;
import android.window.TaskFragmentAnimationParams;
import android.window.TaskFragmentOrganizer;
import android.window.TransitionInfo;
import android.window.TransitionRequestInfo.DisplayChange;
import android.window.WindowContainerTransaction;
import android.window.sharedsurface.ISharedAnimationProvider;
import android.window.sharedsurface.SharedAnimationParams;
import android.window.sharedsurface.SharedSurfaceProviderInfo;

import androidx.annotation.NonNull;
import androidx.test.filters.SmallTest;

import com.android.internal.graphics.ColorUtils;
import com.android.server.wm.Transition.ChangeInfo;
import com.android.server.wm.TransitionController.OnStartCollect;
import com.android.server.wm.utils.StubOrganizer;
import com.android.window.flags.Flags;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Build/Install/Run:
 *  atest WmTests:TransitionTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
public class TransitionTests extends WindowTestsBase {
    final SurfaceControl.Transaction mMockT = mock(SurfaceControl.Transaction.class);
    private BLASTSyncEngine mSyncEngine;
    private Transition mTransition;
    private TransitionInfo mInfo;

    private Transition createTestTransition(int transitType, TransitionController controller) {
        final Transition transition = new Transition(transitType, 0 /* flags */, controller,
                controller.mSyncEngine);
        spyOn(transition.mLogger);
        doNothing().when(transition.mLogger).logOnSendAsync(any());
        return transition;
    }

    private Transition createTestTransition(int transitType) {
        final TransitionController controller = new TestTransitionController(mAtm);

        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);
        final Transition out = createTestTransition(transitType, controller);
        out.startCollecting(0 /* timeoutMs */);
        return out;
    }

    @Test
    public void testCreateInfo_NewTask() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task newTask = createTask(mDisplayContent);
        final Task oldTask = createTask(mDisplayContent);
        final ActivityRecord closing = createActivityRecord(oldTask);
        final ActivityRecord opening = createActivityRecord(newTask);
        // Start states.
        changes.put(newTask, new Transition.ChangeInfo(newTask, false /* vis */, true /* exChg */));
        changes.put(oldTask, new Transition.ChangeInfo(oldTask, true /* vis */, true /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, true /* exChg */));
        fillChangeMap(changes, newTask);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(oldTask);
        participants.add(newTask);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        // Check that children are pruned
        participants.add(opening);
        participants.add(closing);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertNotNull(info.getChange(newTask.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(oldTask.mRemoteToken.toWindowContainerToken()));

        // Check combined prune and promote
        participants.remove(newTask);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertNotNull(info.getChange(newTask.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(oldTask.mRemoteToken.toWindowContainerToken()));

        // Check multi promote
        participants.remove(oldTask);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertNotNull(info.getChange(newTask.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(oldTask.mRemoteToken.toWindowContainerToken()));
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    @DisableFlags(Flags.FLAG_TRANSIT_MIXPATCHER_BASE)
    public void testCreateInfo_Activity_containerToken_flagEnabled() {
        final Task theTask = createTask(mDisplayContent);
        final ActivityRecord activity = createActivityRecord(theTask);
        // Verify mRemoteToken is not initialized upfront
        assertNull(activity.mRemoteToken);

        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = new ArrayMap<>();
        changes.put(activity,
                new Transition.ChangeInfo(activity, false /* vis */, true /* exChg */));
        fillChangeMap(changes, activity);
        activity.setVisibleRequested(true);

        final ArraySet<WindowContainer> participants =
                new ArraySet<>(new WindowContainer[]{activity});
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        final TransitionInfo info =
                Transition.calculateTransitionInfo(TRANSIT_OPEN, 0 /* flags */, targets, mMockT);

        assertEquals(1, info.getChanges().size());
        final TransitionInfo.Change change = info.getChanges().get(0);
        assertNotNull(change.getContainer());
        assertEquals(activity.mRemoteToken.toWindowContainerToken(), change.getContainer());
    }

    @Test
    @DisableFlags({Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING,
            Flags.FLAG_TRANSIT_MIXPATCHER_BASE})
    public void testCreateInfo_Activity_containerToken_flagDisabled() {
        final Task theTask = createTask(mDisplayContent);
        final ActivityRecord activity = createActivityRecord(theTask);
        // Verify mRemoteToken is not initialized upfront
        assertNull(activity.mRemoteToken);

        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = new ArrayMap<>();
        changes.put(activity,
                new Transition.ChangeInfo(activity, false /* vis */, true /* exChg */));
        fillChangeMap(changes, activity);
        activity.setVisibleRequested(true);

        final ArraySet<WindowContainer> participants =
                new ArraySet<>(new WindowContainer[]{activity});
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        final TransitionInfo info =
                Transition.calculateTransitionInfo(TRANSIT_OPEN, 0 /* flags */, targets, mMockT);

        assertEquals(1, info.getChanges().size());
        final TransitionInfo.Change change = info.getChanges().get(0);
        assertNull(change.getContainer());
    }

    @Test
    @DisableFlags(Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    public void testCreateInfo_Activity() {
        final Task theTask = createTask(mDisplayContent);
        final ActivityRecord closing = createActivityRecord(theTask);
        final ActivityRecord opening = createActivityRecord(theTask);
        opening.getRequestedOverrideConfiguration().windowConfiguration.setBounds(
                new Rect(10, 10, 200, 300));
        opening.onRequestedOverrideConfigurationChanged(
                opening.getRequestedOverrideConfiguration());
        final WindowState appWindow = newWindowBuilder("appWindow",
                TYPE_BASE_APPLICATION).setWindowToken(opening).build();
        final Rect letterboxBounds = new Rect();
        final AppCompatLetterboxPolicy letterboxPolicy =
                opening.mAppCompatController.getLetterboxPolicy();
        letterboxPolicy.start(appWindow);
        letterboxPolicy.getLetterboxInnerBounds(letterboxBounds);
        final ActivityTransitionInfo closingActivityTransitionInfo =
                new ActivityTransitionInfo(closing.mActivityComponent, theTask.mTaskId);
        final ActivityTransitionInfo openingActivityTransitionInfo = new ActivityTransitionInfo(
                opening.mActivityComponent, theTask.mTaskId,
                new AppCompatTransitionInfo(letterboxBounds, /* hasRoundedCorners */ false));
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = new ArrayMap<>();
        // Start states.
        changes.put(theTask, new Transition.ChangeInfo(theTask, true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, theTask);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);
        final ArraySet<WindowContainer> participants =
                new ArraySet<>(new WindowContainer[]{opening, closing});
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);

        final TransitionInfo info =
                Transition.calculateTransitionInfo(TRANSIT_OPEN, 0 /* flags */, targets, mMockT);

        final List<TransitionInfo.Change> transitionChanges = info.getChanges();
        assertEquals(2, transitionChanges.size());
        final TransitionInfo.Change openingChange = transitionChanges.get(0);
        assertEquals(TRANSIT_OPEN, openingChange.getMode());
        assertEquals(opening.mActivityComponent, openingChange.getActivityComponent());
        assertEquals(openingActivityTransitionInfo, openingChange.getActivityTransitionInfo());
        assertNotNull(openingChange.getActivityTransitionInfo());
        final TransitionInfo.Change closingChange = transitionChanges.get(1);
        assertEquals(TRANSIT_TO_BACK, closingChange.getMode());
        assertEquals(closing.mActivityComponent, closingChange.getActivityComponent());
        assertEquals(closingActivityTransitionInfo, closingChange.getActivityTransitionInfo());
        assertNull(closingChange.getActivityTransitionInfo().getAppCompatTransitionInfo());
        assertNull(openingChange.getTopActivityCompatInfo());
    }

    @Test
    @EnableFlags(Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    public void testCreateInfo_ActivityWithLeash() {
        final Task theTask = createTask(mDisplayContent);
        final ActivityRecord opening = createActivityRecord(theTask);
        opening.getRequestedOverrideConfiguration().windowConfiguration.setBounds(
                new Rect(10, 10, 200, 300));
        opening.onRequestedOverrideConfigurationChanged(
                opening.getRequestedOverrideConfiguration());
        final WindowState appWindow = newWindowBuilder("appWindow",
                TYPE_BASE_APPLICATION).setWindowToken(opening).build();
        opening.mAppCompatController.getLetterboxPolicy().start(appWindow);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = new ArrayMap<>();
        // Start states.
        changes.put(theTask,
                new Transition.ChangeInfo(theTask, false /* vis */, false /* exChg */));
        fillChangeMap(changes, theTask);
        // End states.
        theTask.setVisibleRequested(true);
        final ArraySet<WindowContainer> participants =
                new ArraySet<>(new WindowContainer[]{theTask});
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);

        final TransitionInfo info =
                Transition.calculateTransitionInfo(TRANSIT_OPEN, 0 /* flags */, targets, mMockT);

        final List<TransitionInfo.Change> transitionChanges = info.getChanges();
        final TransitionInfo.Change openingChange = transitionChanges.get(0);
        assertEquals(TRANSIT_TO_FRONT, openingChange.getMode());
        assertNotNull(openingChange.getTopActivityCompatInfo());
        assertEquals(opening.mSurfaceControl,
                openingChange.getTopActivityCompatInfo().getLeash());
        assertEquals(opening.getOrCreateRemoteToken().toWindowContainerToken(),
                openingChange.getTopActivityCompatInfo().getToken());
        assertEquals(opening.getBounds(),
                openingChange.getTopActivityCompatInfo().getBounds());
    }

    @Test
    @DisableFlags(Flags.FLAG_APP_COMPAT_REFACTORING_USE_ACTIVITY_LEASH_FOR_LETTERBOXING)
    public void testCreateInfo_Task_topActivityCompatInfo_flagDisabled() {
        final Task theTask = createTask(mDisplayContent);
        theTask.getConfiguration().windowConfiguration.setBounds(new Rect(0, 0, 1000, 1000));
        final ActivityRecord activity = createActivityRecord(theTask);
        activity.getRequestedOverrideConfiguration().windowConfiguration.setBounds(
                new Rect(10, 20, 200, 300));
        activity.onRequestedOverrideConfigurationChanged(
                activity.getRequestedOverrideConfiguration());
        final WindowState appWindow = newWindowBuilder("appWindow",
                TYPE_BASE_APPLICATION).setWindowToken(activity).build();
        activity.mAppCompatController.getLetterboxPolicy().start(appWindow);

        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = new ArrayMap<>();
        changes.put(theTask, new Transition.ChangeInfo(theTask, false /* vis */, true /* exChg */));
        changes.put(activity,
                new Transition.ChangeInfo(activity, false /* vis */, true /* exChg */));
        fillChangeMap(changes, theTask);
        theTask.setVisibleRequested(true);
        activity.setVisibleRequested(true);

        final ArraySet<WindowContainer> participants =
                new ArraySet<>(new WindowContainer[]{theTask});
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        final TransitionInfo info =
                Transition.calculateTransitionInfo(TRANSIT_OPEN, 0 /* flags */, targets, mMockT);

        assertEquals(1, info.getChanges().size());
        final TransitionInfo.Change change = info.getChanges().get(0);
        assertNull(change.getTopActivityCompatInfo());
    }

    @Test
    public void testCreateInfo_NestedTasks() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task newTask = createTask(mDisplayContent);
        final Task newNestedTask = createTaskInRootTask(newTask, 0);
        final Task newNestedTask2 = createTaskInRootTask(newTask, 0);
        final Task oldTask = createTask(mDisplayContent);
        final ActivityRecord closing = createActivityRecord(oldTask);
        final ActivityRecord opening = createActivityRecord(newNestedTask);
        final ActivityRecord opening2 = createActivityRecord(newNestedTask2);
        // Start states.
        changes.put(newTask, new Transition.ChangeInfo(newTask, false /* vis */, true /* exChg */));
        changes.put(newNestedTask,
                new Transition.ChangeInfo(newNestedTask, false /* vis */, true /* exChg */));
        changes.put(newNestedTask2,
                new Transition.ChangeInfo(newNestedTask2, false /* vis */, true /* exChg */));
        changes.put(oldTask, new Transition.ChangeInfo(oldTask, true /* vis */, true /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(opening2,
                new Transition.ChangeInfo(opening2, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, true /* exChg */));
        fillChangeMap(changes, newTask);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);
        opening2.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check full promotion from leaf
        participants.add(oldTask);
        participants.add(opening);
        participants.add(opening2);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());
        assertNotNull(info.getChange(newTask.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(oldTask.mRemoteToken.toWindowContainerToken()));

        // Check that unchanging but visible descendant of sibling prevents promotion
        participants.remove(opening2);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertNotNull(info.getChange(newNestedTask.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(oldTask.mRemoteToken.toWindowContainerToken()));
    }

    @Test
    public void testCreateInfo_DisplayArea() {
        assumeTrue(mDisplayContent.mTransitionController.useShellTransitionsRotation());

        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;
        final Task showTask = createTask(mDisplayContent);
        final Task showNestedTask = createTaskInRootTask(showTask, 0);
        final Task showTask2 = createTask(mDisplayContent);
        final DisplayArea tda = showTask.getDisplayArea();
        final ActivityRecord showing = createActivityRecord(showNestedTask);
        final ActivityRecord showing2 = createActivityRecord(showTask2);
        // Start states.
        changes.put(showTask,
                new Transition.ChangeInfo(showTask, false /* vis */, true /* exChg */));
        changes.put(showNestedTask,
                new Transition.ChangeInfo(showNestedTask, false /* vis */, true /* exChg */));
        changes.put(showTask2,
                new Transition.ChangeInfo(showTask2, false /* vis */, true /* exChg */));
        changes.put(tda, new Transition.ChangeInfo(tda, false /* vis */, true /* exChg */));
        changes.put(showing, new Transition.ChangeInfo(showing, false /* vis */, true /* exChg */));
        changes.put(showing2,
                new Transition.ChangeInfo(showing2, false /* vis */, true /* exChg */));
        fillChangeMap(changes, tda);

        // End states.
        showing.setVisibleRequested(true);
        showing2.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check promotion to DisplayArea
        participants.add(showing);
        participants.add(showing2);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(1, info.getChanges().size());
        assertEquals(transit, info.getType());
        assertNotNull(info.getChange(tda.mRemoteToken.toWindowContainerToken()));

        // Check that organized tasks get reported even if not top
        makeTaskOrganized(showTask);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertNotNull(info.getChange(tda.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(showTask.mRemoteToken.toWindowContainerToken()));
        // Even if DisplayArea explicitly participating
        participants.add(tda);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
    }

    @Test
    @EnableFlags(Flags.FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testCreateInfo_InvisibleClosePromotion() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task rootTask = createTask(mDisplayContent);
        makeTaskOrganized(rootTask);
        final DisplayArea tda = rootTask.getDisplayArea();
        final Task openTask = createTaskInRootTask(rootTask, 0);
        final ActivityRecord opening = createActivityRecord(openTask);
        final Task closeTask = createTaskInRootTask(rootTask, 0);
        final ActivityRecord closing = createActivityRecord(closeTask);

        // Start states.
        changes.put(rootTask,
                new Transition.ChangeInfo(rootTask, false /* vis */, false /* exChg */));
        changes.put(openTask,
                new Transition.ChangeInfo(openTask, false /* vis */, true /* exChg */));
        changes.put(closeTask,
                new Transition.ChangeInfo(closeTask, false /* vis */, true /* exChg */));
        changes.put(tda, new Transition.ChangeInfo(tda, false /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, false /* vis */, true /* exChg */));
        fillChangeMap(changes, tda);

        // End states.
        opening.setVisibleRequested(true);
        closing.setVisibleRequested(false);
        closing.setRemovalRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check promotion
        participants.add(opening);
        participants.add(closing);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);

        // opening task leaf promoted, but invisibly closing task leaf is kept in targets
        assertNull(info.getChange(openTask.mRemoteToken.toWindowContainerToken()));
        assertNotNull(info.getChange(closeTask.mRemoteToken.toWindowContainerToken()));
        // root task kept in targets (it is organized)
        assertNotNull(info.getChange(rootTask.mRemoteToken.toWindowContainerToken()));
        // TDA in targets (root promotion)
        assertNotNull(info.getChange(tda.mRemoteToken.toWindowContainerToken()));
    }

    @Test
    public void testCreateInfo_existenceChange() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);

        final Task openTask = createTask(mDisplayContent);
        final ActivityRecord opening = createActivityRecord(openTask);
        opening.setVisibleRequested(false); // starts invisible
        final Task closeTask = createTask(mDisplayContent);
        final ActivityRecord closing = createActivityRecord(closeTask);
        closing.setVisibleRequested(true); // starts visible

        transition.collectExistenceChange(openTask);
        transition.collect(opening);
        transition.collect(closing);
        opening.setVisibleRequested(true);
        closing.setVisibleRequested(false);

        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        TransitionInfo info = Transition.calculateTransitionInfo(0, 0, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        // There was an existence change on open, so it should be OPEN rather than SHOW
        assertEquals(TRANSIT_OPEN,
                info.getChange(openTask.mRemoteToken.toWindowContainerToken()).getMode());
        // No exestence change on closing, so HIDE rather than CLOSE
        assertEquals(TRANSIT_TO_BACK,
                info.getChange(closeTask.mRemoteToken.toWindowContainerToken()).getMode());
    }

    @Test
    @RequiresFlagsEnabled(com.android.window.flags.Flags.FLAG_TRANSIT_INVISIBLE_EXISTENCE_CHANGE_V2)
    public void testCreateInfo_invisibleExistenceChange() {
        final Transition transition = createTestTransition(TRANSIT_CLOSE);

        final Task closeTask = createTask(mDisplayContent);
        final ActivityRecord closing = createActivityRecord(closeTask);
        closing.setVisibleRequested(false); // starts invisible

        transition.collectExistenceChange(closeTask);
        transition.collect(closing);
        closeTask.setRemovalRequested(true);

        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        TransitionInfo info = Transition.calculateTransitionInfo(0, 0, targets, mMockT);
        assertEquals(1, info.getChanges().size());
        // existence change of invisible task
        final TransitionInfo.Change change = info.getChange(
                closeTask.mRemoteToken.toWindowContainerToken());
        assertEquals(TRANSIT_CLOSE, change.getMode());
        assertTrue(change.hasAllFlags(FLAG_INVISIBLE));
    }

    @Test
    public void testCreateInfo_ordering() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        // pick some number with a high enough chance of being out-of-order when added to set.
        final int taskCount = 6;

        final Task[] tasks = new Task[taskCount];
        for (int i = 0; i < taskCount; ++i) {
            // Each add goes on top, so at the end of this, task[9] should be on top
            tasks[i] = createTask(mDisplayContent,
                    WINDOWING_MODE_FREEFORM, ACTIVITY_TYPE_STANDARD);
            final ActivityRecord act = createActivityRecord(tasks[i]);
            // alternate so that the transition doesn't get promoted to the display area
            act.setVisibleRequested((i % 2) == 0); // starts invisible
        }

        // doesn't matter which order collected since participants is a set
        for (int i = 0; i < taskCount; ++i) {
            transition.collectExistenceChange(tasks[i]);
            final ActivityRecord act = tasks[i].getTopMostActivity();
            transition.collect(act);
            tasks[i].getTopMostActivity().setVisibleRequested((i % 2) != 0);
        }

        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        TransitionInfo info = Transition.calculateTransitionInfo(0, 0, targets, mMockT);
        assertEquals(taskCount, info.getChanges().size());
        // verify order is top-to-bottem
        for (int i = 0; i < taskCount; ++i) {
            assertEquals(tasks[taskCount - i - 1].mRemoteToken.toWindowContainerToken(),
                    info.getChanges().get(i).getContainer());
        }
    }

    @Test
    public void testCreateInfo_wallpaper() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        // pick some number with a high enough chance of being out-of-order when added to set.
        final int taskCount = 4;
        final int showWallpaperTask = 2;

        final Task[] tasks = new Task[taskCount];
        for (int i = 0; i < taskCount; ++i) {
            // Each add goes on top, so at the end of this, task[9] should be on top
            tasks[i] = createTask(mDisplayContent,
                    WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD);
            final ActivityRecord act = createActivityRecord(tasks[i]);
            // alternate so that the transition doesn't get promoted to the display area
            act.setVisibleRequested((i % 2) == 0); // starts invisible
            if (i == showWallpaperTask) {
                doReturn(true).when(act).showWallpaper();
            }
        }

        final WallpaperWindowToken wallpaperWindowToken = spy(new WallpaperWindowToken(mWm,
                mock(IBinder.class), null /* options */));
        mDisplayContent.addWindowToken(wallpaperWindowToken);
        final WindowState wallpaperWindow = newWindowBuilder("wallpaperWindow",
                TYPE_WALLPAPER).setWindowToken(wallpaperWindowToken).build();
        wallpaperWindowToken.setVisibleRequested(false);
        transition.collect(wallpaperWindowToken);
        wallpaperWindowToken.setVisibleRequested(true);
        wallpaperWindow.mHasSurface = true;

        // doesn't matter which order collected since participants is a set
        for (int i = 0; i < taskCount; ++i) {
            transition.collectExistenceChange(tasks[i]);
            final ActivityRecord act = tasks[i].getTopMostActivity();
            transition.collect(act);
            tasks[i].getTopMostActivity().setVisibleRequested((i % 2) != 0);
        }

        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        TransitionInfo info = Transition.calculateTransitionInfo(0, 0, targets, mMockT);
        // verify that wallpaper is at bottom
        assertEquals(taskCount + 1, info.getChanges().size());
        // The wallpaper is not organized, so it won't have a token; however, it will be marked
        // as IS_WALLPAPER
        assertEquals(FLAG_IS_WALLPAPER,
                info.getChanges().get(info.getChanges().size() - 1).getFlags());
        assertEquals(FLAG_SHOW_WALLPAPER, info.getChange(
                tasks[showWallpaperTask].mRemoteToken.toWindowContainerToken()).getFlags());
    }

    @Test
    public void testCreateInfo_PromoteSimilarClose() {
        final Transition transition = createTestTransition(TRANSIT_CLOSE);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task topTask = createTask(mDisplayContent);
        final Task belowTask = createTask(mDisplayContent);
        final ActivityRecord showing = createActivityRecord(belowTask);
        final ActivityRecord hiding = createActivityRecord(topTask);
        final ActivityRecord closing = createActivityRecord(topTask);
        // Start states.
        changes.put(topTask, new Transition.ChangeInfo(topTask, true /* vis */, false /* exChg */));
        changes.put(belowTask,
                new Transition.ChangeInfo(belowTask, false /* vis */, false /* exChg */));
        changes.put(showing,
                new Transition.ChangeInfo(showing, false /* vis */, false /* exChg */));
        changes.put(hiding, new Transition.ChangeInfo(hiding, true /* vis */, false /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, true /* exChg */));
        fillChangeMap(changes, topTask);
        // End states.
        showing.setVisibleRequested(true);
        closing.setVisibleRequested(false);
        hiding.setVisibleRequested(false);

        participants.add(belowTask);
        participants.add(hiding);
        participants.add(closing);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        assertEquals(2, targets.size());
        assertTrue(Transition.containsChangeFor(belowTask, targets));
        assertTrue(Transition.containsChangeFor(topTask, targets));
    }

    @Test
    public void testCreateInfo_PromoteSimilarOpen() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task topTask = createTask(mDisplayContent);
        final Task belowTask = createTask(mDisplayContent);
        final ActivityRecord showing = createActivityRecord(topTask);
        final ActivityRecord opening = createActivityRecord(topTask);
        final ActivityRecord closing = createActivityRecord(belowTask);
        // Start states.
        changes.put(topTask,
                new Transition.ChangeInfo(topTask, false /* vis */, false /* exChg */));
        changes.put(belowTask,
                new Transition.ChangeInfo(belowTask, true /* vis */, false /* exChg */));
        changes.put(showing,
                new Transition.ChangeInfo(showing, false /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, topTask);
        // End states.
        showing.setVisibleRequested(true);
        opening.setVisibleRequested(true);
        closing.setVisibleRequested(false);

        participants.add(belowTask);
        participants.add(showing);
        participants.add(opening);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        assertEquals(2, targets.size());
        assertTrue(Transition.containsChangeFor(belowTask, targets));
        assertTrue(Transition.containsChangeFor(topTask, targets));
    }

    @Test
    public void testCreateInfo_NoAnimation() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task newTask = createTask(mDisplayContent);
        final Task oldTask = createTask(mDisplayContent);
        final ActivityRecord closing = createActivityRecord(oldTask);
        final ActivityRecord opening = createActivityRecord(newTask);
        // Start states.
        changes.put(newTask, new Transition.ChangeInfo(newTask, false /* vis */, true /* exChg */));
        changes.put(oldTask, new Transition.ChangeInfo(oldTask, true /* vis */, true /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, true /* exChg */));
        transition.setNoAnimation(opening);
        fillChangeMap(changes, newTask);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check that no-animation flag is promoted
        participants.add(oldTask);
        participants.add(newTask);
        participants.add(opening);
        participants.add(closing);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertNotNull(info.getChange(newTask.mRemoteToken.toWindowContainerToken()));
        assertTrue(info.getChange(newTask.mRemoteToken.toWindowContainerToken())
                .hasFlags(TransitionInfo.FLAG_NO_ANIMATION));

        // Check that no-animation flag is NOT promoted if at-least on child *is* animated
        final ActivityRecord opening2 = createActivityRecord(newTask);
        changes.put(opening2,
                new Transition.ChangeInfo(opening2, false /* vis */, true /* exChg */));
        participants.add(opening2);
        targets = Transition.calculateTargets(participants, changes);
        info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertNotNull(info.getChange(newTask.mRemoteToken.toWindowContainerToken()));
        assertFalse(info.getChange(newTask.mRemoteToken.toWindowContainerToken())
                .hasFlags(TransitionInfo.FLAG_NO_ANIMATION));
    }

    @Test
    public void testCreateInfo_MultiDisplay() {
        DisplayContent otherDisplay = createNewDisplay();
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task display0Task = createTask(mDisplayContent);
        final Task display1Task = createTask(otherDisplay);
        // Start states.
        changes.put(display0Task,
                new Transition.ChangeInfo(display0Task, false /* vis */, true /* exChg */));
        changes.put(display1Task,
                new Transition.ChangeInfo(display1Task, false /* vis */, true /* exChg */));
        fillChangeMap(changes, display0Task);
        fillChangeMap(changes, display1Task);
        // End states.
        display0Task.setVisibleRequested(true);
        display1Task.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        participants.add(display0Task);
        participants.add(display1Task);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getRootCount());
        // Check that the changes are assigned to the correct display
        assertEquals(mDisplayContent.getDisplayId(), info.getChange(
                display0Task.mRemoteToken.toWindowContainerToken()).getEndDisplayId());
        assertEquals(otherDisplay.getDisplayId(), info.getChange(
                display1Task.mRemoteToken.toWindowContainerToken()).getEndDisplayId());
        // Check that roots can be found by display and have the correct display
        assertEquals(mDisplayContent.getDisplayId(),
                info.getRoot(info.findRootIndex(mDisplayContent.getDisplayId())).getDisplayId());
        assertEquals(otherDisplay.getDisplayId(),
                info.getRoot(info.findRootIndex(otherDisplay.getDisplayId())).getDisplayId());
    }

    @Test
    public void testCreateInfo_OnlyWallpapersOnSecondaryDisplay() {
        DisplayContent otherDisplay = createNewDisplay();
        final Transition transition = createTestTransition(TRANSIT_CHANGE);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final WallpaperWindowToken wallpaper1 =  new WallpaperWindowToken(mWm, mock(IBinder.class),
                null /* options */);
        otherDisplay.addWindowToken(wallpaper1);
        final WindowState wallpaperWindow1 = newWindowBuilder("closing",
                TYPE_WALLPAPER).setWindowToken(wallpaper1).build();

        final WallpaperWindowToken wallpaper2 =  new WallpaperWindowToken(mWm, mock(IBinder.class),
                null /* options */);
        otherDisplay.addWindowToken(wallpaper2);
        final WindowState wallpaperWindow2 = newWindowBuilder("opening",
                TYPE_WALLPAPER).setWindowToken(wallpaper2).build();

        changes.put(wallpaper1,
                new Transition.ChangeInfo(wallpaper1, /* vis= */ false, /* exChg= */ true));
        fillChangeMap(changes, wallpaper1);

        changes.put(wallpaper2,
                new Transition.ChangeInfo(wallpaper2, /* vis= */ false, /* exChg= */ true));
        fillChangeMap(changes, wallpaper2);

        // End states.
        wallpaper1.setVisibleRequested(false);
        wallpaper2.setVisibleRequested(true);
        wallpaperWindow1.mHasSurface = true;
        wallpaperWindow2.mHasSurface = true;

        final int transit = transition.mType;
        int flags = 0;

        participants.add(wallpaper1);
        participants.add(wallpaper2);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);

        // Check that root can be found by display and has the correct display
        assertEquals(1, info.getRootCount());
        assertEquals(otherDisplay.getDisplayId(),
                info.getRoot(info.findRootIndex(otherDisplay.getDisplayId())).getDisplayId());
    }

    @Test
    public void testOverrideSharedAnimationToInfoIfNecessary() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);

        // Setup the mock data for the shared animation
        // 1. Target task and activity (opening)
        final Task targetTask = createTask(mDisplayContent);
        final ActivityRecord targetActivity = createActivityRecord(targetTask);

        // 2. Pivot task and activity (closing/existing)
        final Task pivotTask = createTask(mDisplayContent);
        final ActivityRecord pivotActivity = createActivityRecord(pivotTask);
        final WindowState pivotWindow = newWindowBuilder("pivotWindow", TYPE_BASE_APPLICATION)
                .setWindowToken(pivotActivity).build();

        final ISharedAnimationProvider provider = mock(ISharedAnimationProvider.class);
        final SharedAnimationParams params = mock(SharedAnimationParams.class);

        // Set the package-private field directly
        transition.mLaunchSharedAnimationProvider = new Transition.LaunchSharedAnimationProvider(
                targetActivity, pivotWindow, provider, params);

        final TransitionInfo info = new TransitionInfo(TRANSIT_OPEN, 0);

        // We need to ensure mTargets and info.getChanges() are aligned by index.
        transition.mTargets = new ArrayList<>();

        // Change 1: Pivot Task
        final TransitionInfo.Change pivotChange = new TransitionInfo.Change(
                pivotTask.mRemoteToken.toWindowContainerToken(), pivotTask.getAnimationLeash());
        pivotChange.setMode(TRANSIT_CLOSE);
        info.addChange(pivotChange);

        final Transition.ChangeInfo ciPivot = new Transition.ChangeInfo(pivotTask, true, false);
        transition.mTargets.add(ciPivot);

        // Change 2: Target Task (receives the shared animation provider)
        final TransitionInfo.Change targetChange = new TransitionInfo.Change(
                targetTask.mRemoteToken.toWindowContainerToken(), targetTask.getAnimationLeash());
        targetChange.setMode(TRANSIT_OPEN);
        info.addChange(targetChange);

        final Transition.ChangeInfo ciTarget = new Transition.ChangeInfo(targetTask, false, true);
        transition.mTargets.add(ciTarget);

        // Call the method under test
        transition.overrideSharedAnimationToInfoIfNecessary(info);

        // Verify that targetChange now has AnimationOptions with the SharedSurfaceProviderInfo
        final TransitionInfo.AnimationOptions options = targetChange.getAnimationOptions();
        assertNotNull("AnimationOptions should not be null", options);

        final SharedSurfaceProviderInfo providerInfo = options.getSharedSurfaceProviderInfo();
        assertNotNull("SharedSurfaceProviderInfo should not be null", providerInfo);
        assertEquals(provider, providerInfo.mISharedAnimationProvider);
        assertEquals(params, providerInfo.mSharedAnimationParams);

        // Verify the pivot token is set to the pivot task's token
        assertEquals(pivotTask.mRemoteToken.toWindowContainerToken(), providerInfo.mPivotToken);
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_SHARED_SURFACE_TRANSITION_ANIMATION)
    public void testCalculateAnimationOptionsForTaskTransition() {
        final Task closingTask = createTask(mDisplayContent);
        createActivityRecord(closingTask);
        closingTask.setVisibleRequested(false); // Mock that the task is closing
        final Transition.ChangeInfo ci = new Transition.ChangeInfo(closingTask, true, false);
        final ArrayList<Transition.ChangeInfo> sortedTargets = new ArrayList<>();
        sortedTargets.add(ci);

        // Mock the SharedSurfaceAnimationManager
        spyOn(mWm.mSharedSurfaceAnimationManager);
        final SharedSurfaceProviderInfo providerInfo = new SharedSurfaceProviderInfo();
        doReturn(providerInfo).when(mWm.mSharedSurfaceAnimationManager)
                .getMatchFilterProviderIfExist(eq(closingTask), eq(sortedTargets));

        // Call the static method under test
        final TransitionInfo.AnimationOptions options =
                Transition.calculateAnimationOptionsForTaskTransition(sortedTargets);

        // Verify that options were calculated correctly
        assertNotNull("AnimationOptions should not be null", options);
        assertEquals(providerInfo, options.getSharedSurfaceProviderInfo());
    }

    @Test
    public void testTargets_noIntermediatesToWallpaper() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);

        final WallpaperWindowToken wallpaperWindowToken = new WallpaperWindowToken(mWm,
                mock(IBinder.class), null /* options */);
        mDisplayContent.addWindowToken(wallpaperWindowToken);
        // Make DA organized so we can check that they don't get included.
        WindowContainer parent = wallpaperWindowToken.getParent();
        makeDisplayAreaOrganized(parent, mDisplayContent);
        final WindowState wallpaperWindow = newWindowBuilder("wallpaperWindow",
                TYPE_WALLPAPER).setWindowToken(wallpaperWindowToken).build();
        wallpaperWindowToken.setVisibleRequested(false);
        transition.collect(wallpaperWindowToken);
        wallpaperWindowToken.setVisibleRequested(true);
        wallpaperWindow.mHasSurface = true;
        doReturn(true).when(mDisplayContent).isAttached();
        transition.collect(mDisplayContent);
        assertFalse("The change of non-interesting window container should be skipped",
                transition.mChanges.containsKey(mDisplayContent.getParent()));
        mDisplayContent.getWindowConfiguration().setRotation(
                (mDisplayContent.getWindowConfiguration().getRotation() + 1) % 4);

        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        TransitionInfo info = Transition.calculateTransitionInfo(0, 0, targets, mMockT);
        // The wallpaper is not organized, so it won't have a token; however, it will be marked
        // as IS_WALLPAPER
        assertEquals(FLAG_IS_WALLPAPER, info.getChanges().get(0).getFlags());
        // Make sure no intermediate display areas were pulled in between wallpaper and display.
        assertEquals(mDisplayContent.mRemoteToken.toWindowContainerToken(),
                info.getChanges().get(0).getParent());
    }

    @Test
    public void testRunningRemoteTransition() {
        final TestTransitionPlayer testPlayer = new TestTransitionPlayer(
                mAtm.getTransitionController(), mAtm.mWindowOrganizerController);
        final WindowProcessController playerProc = mSystemServicesTestRule.addProcess(
                "pkg.player", "proc.player", 5000 /* pid */, 5000 /* uid */);
        testPlayer.mController.registerTransitionPlayer(testPlayer, playerProc);
        doReturn(mock(IBinder.class)).when(playerProc.getThread()).asBinder();
        final WindowProcessController delegateProc = mSystemServicesTestRule.addProcess(
                "pkg.delegate", "proc.delegate", 6000 /* pid */, 6000 /* uid */);
        doReturn(mock(IBinder.class)).when(delegateProc.getThread()).asBinder();
        final ActivityRecord app = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        final Task task = app.getTask();
        task.setTaskOrganizer(mock(ITaskOrganizer.class), true /* skipTaskAppeared */);
        app.setVisibleRequested(true);
        final TransitionController controller = app.mTransitionController;
        final Transition transition = controller.createTransition(TRANSIT_OPEN);
        final RemoteTransition remoteTransition = new RemoteTransition(
                mock(IRemoteTransition.class));
        remoteTransition.setAppThread(delegateProc.getThread());
        transition.collect(app);
        controller.requestStartTransition(transition, null /* startTask */, remoteTransition,
                null /* displayChange */);
        assertTrue(delegateProc.isRunningRemoteTransition());
        testPlayer.startTransition();
        app.onStartingWindowDrawn();
        // The task appeared event should be deferred until transition ready.
        assertFalse(task.taskAppearedReady());
        testPlayer.onTransactionReady();
        assertTrue(task.taskAppearedReady());
        assertTrue(playerProc.isRunningRemoteTransition());
        assertTrue(controller.mRemotePlayer.reportRunning(delegateProc.getThread()));
        assertTrue(app.isVisible());

        testPlayer.finish();
        assertFalse(playerProc.isRunningRemoteTransition());
        assertFalse(delegateProc.isRunningRemoteTransition());
        assertFalse(controller.mRemotePlayer.reportRunning(delegateProc.getThread()));
    }

    @Test
    public void testOpenActivityInTheSameTaskWithDisplayChange() {
        final ActivityRecord closing = createActivityRecord(mDisplayContent);
        closing.setVisibleRequested(true);
        final Task task = closing.getTask();
        makeTaskOrganized(task);
        final ActivityRecord opening = createActivityRecord(task);
        opening.setVisibleRequested(false);
        makeDisplayAreaOrganized(mDisplayContent.getDefaultTaskDisplayArea(), mDisplayContent);
        final WindowContainer<?>[] wcs = { closing, opening, task, mDisplayContent };
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        for (WindowContainer<?> wc : wcs) {
            transition.collect(wc);
        }
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);
        final int newRotation = mDisplayContent.getWindowConfiguration().getRotation() + 1;
        for (WindowContainer<?> wc : wcs) {
            wc.getWindowConfiguration().setRotation(newRotation);
        }

        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        // Especially the activities must be in the targets.
        for (WindowContainer<?> wc : wcs) {
            assertTrue(Transition.containsChangeFor(wc, targets));
        }
    }

    @Test
    public void testIndependent() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task openTask = createTask(mDisplayContent);
        final Task openInOpenTask = createTaskInRootTask(openTask, 0);
        final ActivityRecord openInOpen = createActivityRecord(openInOpenTask);

        final Task changeTask = createTask(mDisplayContent);
        final Task changeInChangeTask = createTaskInRootTask(changeTask, 0);
        final Task openInChangeTask = createTaskInRootTask(changeTask, 0);
        final ActivityRecord changeInChange = createActivityRecord(changeInChangeTask);
        final ActivityRecord openInChange = createActivityRecord(openInChangeTask);
        // set organizer for everything so that they all get added to transition info
        makeTaskOrganized(openTask, openInOpenTask, changeTask, changeInChangeTask,
                openInChangeTask);

        // Start states.
        changes.put(openTask,
                new Transition.ChangeInfo(openTask, false /* vis */, true /* exChg */));
        changes.put(changeTask,
                new Transition.ChangeInfo(changeTask, true /* vis */, false /* exChg */));
        changes.put(openInOpenTask,
                new Transition.ChangeInfo(openInOpenTask, false /* vis */, true /* exChg */));
        changes.put(openInChangeTask,
                new Transition.ChangeInfo(openInChangeTask, false /* vis */, true /* exChg */));
        changes.put(changeInChangeTask,
                new Transition.ChangeInfo(changeInChangeTask, true /* vis */, false /* exChg */));
        changes.put(openInOpen,
                new Transition.ChangeInfo(openInOpen, false /* vis */, true /* exChg */));
        changes.put(openInChange,
                new Transition.ChangeInfo(openInChange, false /* vis */, true /* exChg */));
        changes.put(changeInChange,
                new Transition.ChangeInfo(changeInChange, true /* vis */, false /* exChg */));
        fillChangeMap(changes, openTask);
        // End states.
        changeInChange.setVisibleRequested(true);
        openInOpen.setVisibleRequested(true);
        openInChange.setVisibleRequested(true);
        // Force the change-type changes to be "dirty" so they aren't skipped
        changes.get(changeTask).mKnownConfigChanges = 1;
        changes.get(changeInChangeTask).mKnownConfigChanges = 1;
        changes.get(changeInChange).mKnownConfigChanges = 1;

        final int transit = transition.mType;
        int flags = 0;

        // Check full promotion from leaf
        participants.add(changeInChange);
        participants.add(openInOpen);
        participants.add(openInChange);
        // Explicitly add changeTask (to test independence with parents)
        participants.add(changeTask);
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        // Root changes should always be considered independent
        assertTrue(isIndependent(
                info.getChange(openTask.mRemoteToken.toWindowContainerToken()), info));
        assertTrue(isIndependent(
                info.getChange(changeTask.mRemoteToken.toWindowContainerToken()), info));

        // Children of a open/close change are not independent
        assertFalse(isIndependent(
                info.getChange(openInOpenTask.mRemoteToken.toWindowContainerToken()), info));

        // Non-root changes are not independent
        assertFalse(isIndependent(
                info.getChange(changeInChangeTask.mRemoteToken.toWindowContainerToken()), info));

        // open/close within a change are independent
        assertTrue(isIndependent(
                info.getChange(openInChangeTask.mRemoteToken.toWindowContainerToken()), info));
    }

    @Test
    public void testOpenOpaqueTask() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task oldTask = createTask(mDisplayContent);
        final Task newTask = createTask(mDisplayContent);

        final ActivityRecord closing = createActivityRecord(oldTask);
        closing.setOccludesParent(true);
        final ActivityRecord opening = createActivityRecord(newTask);
        opening.setOccludesParent(true);
        // Start states.
        changes.put(newTask, new Transition.ChangeInfo(newTask, false /* vis */, true /* exChg */));
        changes.put(oldTask, new Transition.ChangeInfo(oldTask, true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, newTask);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(oldTask);
        participants.add(newTask);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        assertFalse(info.getChanges().get(0).hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChanges().get(1).hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    public void testOpenTranslucentTask() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task oldTask = createTask(mDisplayContent);
        final Task newTask = createTask(mDisplayContent);

        final ActivityRecord closing = createActivityRecord(oldTask);
        closing.setOccludesParent(true);
        final ActivityRecord opening = createActivityRecord(newTask);
        opening.setOccludesParent(false);
        // Start states.
        changes.put(newTask, new Transition.ChangeInfo(newTask, false /* vis */, true /* exChg */));
        changes.put(oldTask, new Transition.ChangeInfo(oldTask, true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, newTask);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(oldTask);
        participants.add(newTask);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        assertTrue(info.getChanges().get(0).hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChanges().get(1).hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    public void testOpenOpaqueTaskFragment() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final TaskFragment closingTaskFragment = createTaskFragmentWithActivity(task);
        final TaskFragment openingTaskFragment = createTaskFragmentWithActivity(task);

        final ActivityRecord closing = closingTaskFragment.getTopMostActivity();
        closing.setOccludesParent(true);
        final ActivityRecord opening = openingTaskFragment.getTopMostActivity();
        opening.setOccludesParent(true);
        // Start states.
        changes.put(openingTaskFragment, new Transition.ChangeInfo(openingTaskFragment,
                false /* vis */, true /* exChg */));
        changes.put(closingTaskFragment, new Transition.ChangeInfo(closingTaskFragment,
                true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, openingTaskFragment);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(closingTaskFragment);
        participants.add(openingTaskFragment);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        assertFalse(info.getChanges().get(0).hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChanges().get(1).hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    public void testOpenTranslucentTaskFragment() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final TaskFragment closingTaskFragment = createTaskFragmentWithActivity(task);
        final TaskFragment openingTaskFragment = createTaskFragmentWithActivity(task);

        final ActivityRecord closing = closingTaskFragment.getTopMostActivity();
        closing.setOccludesParent(true);
        final ActivityRecord opening = openingTaskFragment.getTopMostActivity();
        opening.setOccludesParent(false);
        // Start states.
        changes.put(openingTaskFragment, new Transition.ChangeInfo(openingTaskFragment,
                false /* vis */, true /* exChg */));
        changes.put(closingTaskFragment, new Transition.ChangeInfo(closingTaskFragment,
                true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, openingTaskFragment);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(closingTaskFragment);
        participants.add(openingTaskFragment);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        assertTrue(info.getChanges().get(0).hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChanges().get(1).hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    public void testCloseOpaqueTaskFragment_withFinishingActivity() {
        final Transition transition = createTestTransition(TRANSIT_CLOSE);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final TaskFragment openingTaskFragment = createTaskFragmentWithActivity(task);
        final TaskFragment closingTaskFragment = createTaskFragmentWithActivity(task);

        final ActivityRecord opening = openingTaskFragment.getTopMostActivity();
        opening.setOccludesParent(true);
        final ActivityRecord closing = closingTaskFragment.getTopMostActivity();
        closing.setOccludesParent(true);
        closing.finishing = true;
        // Start states.
        changes.put(openingTaskFragment, new Transition.ChangeInfo(openingTaskFragment,
                false /* vis */, true /* exChg */));
        changes.put(closingTaskFragment, new Transition.ChangeInfo(closingTaskFragment,
                true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, openingTaskFragment);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(closingTaskFragment);
        participants.add(openingTaskFragment);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        assertFalse(info.getChanges().get(0).hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChanges().get(1).hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    public void testCloseTranslucentTaskFragment_withFinishingActivity() {
        final Transition transition = createTestTransition(TRANSIT_CLOSE);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final TaskFragment openingTaskFragment = createTaskFragmentWithActivity(task);
        final TaskFragment closingTaskFragment = createTaskFragmentWithActivity(task);

        final ActivityRecord opening = openingTaskFragment.getTopMostActivity();
        opening.setOccludesParent(true);
        final ActivityRecord closing = closingTaskFragment.getTopMostActivity();
        closing.setOccludesParent(false);
        closing.finishing = true;
        // Start states.
        changes.put(openingTaskFragment, new Transition.ChangeInfo(openingTaskFragment,
                false /* vis */, true /* exChg */));
        changes.put(closingTaskFragment, new Transition.ChangeInfo(closingTaskFragment,
                true /* vis */, false /* exChg */));
        changes.put(opening, new Transition.ChangeInfo(opening, false /* vis */, true /* exChg */));
        changes.put(closing, new Transition.ChangeInfo(closing, true /* vis */, false /* exChg */));
        fillChangeMap(changes, openingTaskFragment);
        // End states.
        closing.setVisibleRequested(false);
        opening.setVisibleRequested(true);

        final int transit = transition.mType;
        int flags = 0;

        // Check basic both tasks participating
        participants.add(closingTaskFragment);
        participants.add(openingTaskFragment);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(transit, flags, targets, mMockT);
        assertEquals(2, info.getChanges().size());
        assertEquals(transit, info.getType());

        assertTrue(info.getChanges().get(0).hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChanges().get(1).hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    @EnableFlags(Flags.FLAG_TREAT_LEAF_TASK_WITH_ADJACENT_TF_AS_OCCLUDING)
    public void testAdjacentTaskFragments_opaqueNotTranslucent() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final TaskFragment opaqueTaskFragment = createTaskFragmentWithActivity(task);
        final TaskFragment translucentTaskFragment = createTaskFragmentWithActivity(task);
        opaqueTaskFragment.setAdjacentTaskFragments(
                new TaskFragment.AdjacentSet(opaqueTaskFragment, translucentTaskFragment));

        final ActivityRecord opaqueActivity = opaqueTaskFragment.getTopMostActivity();
        opaqueActivity.setOccludesParent(true);
        final ActivityRecord translucentActivity = translucentTaskFragment.getTopMostActivity();
        translucentActivity.setOccludesParent(false);

        // Start states.
        changes.put(opaqueTaskFragment, new Transition.ChangeInfo(opaqueTaskFragment,
                false /* vis */, true /* exChg */));
        changes.put(translucentTaskFragment, new Transition.ChangeInfo(translucentTaskFragment,
                false /* vis */, true /* exChg */));
        changes.put(opaqueActivity, new Transition.ChangeInfo(opaqueActivity,
                false /* vis */, true /* exChg */));
        changes.put(translucentActivity, new Transition.ChangeInfo(translucentActivity,
                false /* vis */, true /* exChg */));
        fillChangeMap(changes, opaqueTaskFragment);
        fillChangeMap(changes, translucentTaskFragment);

        // End states.
        opaqueActivity.setVisibleRequested(true);
        translucentActivity.setVisibleRequested(true);

        participants.add(translucentTaskFragment);
        participants.add(opaqueTaskFragment);
        ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(participants, changes);
        TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        assertTrue(info.getChange(translucentTaskFragment.mRemoteToken.toWindowContainerToken())
                .hasFlags(FLAG_TRANSLUCENT));
        assertFalse(info.getChange(opaqueTaskFragment.mRemoteToken.toWindowContainerToken())
                .hasFlags(FLAG_TRANSLUCENT));
    }

    @Test
    public void testTimeout() {
        final TransitionController controller = new TestTransitionController(mAtm);
        final BLASTSyncEngine sync = new BLASTSyncEngine(mWm);
        final CountDownLatch latch = new CountDownLatch(1);
        // When the timeout is reached, it will finish the sync-group and notify transaction ready.
        final Transition t = new Transition(TRANSIT_OPEN, 0 /* flags */, controller, sync) {
            @Override
            public void onTransactionReady(int syncId, SurfaceControl.Transaction transaction) {
                latch.countDown();
            }
        };
        t.startCollecting(10 /* timeoutMs */);
        assertTrue(awaitInWmLock(() -> latch.await(3, TimeUnit.SECONDS)));
    }

    @Test
    public void testTransitionBounds() {
        registerTestTransitionPlayer();
        final int offset = 10;
        final Function<WindowContainer<?>, TransitionInfo.Change> test = wc -> {
            final Transition transition = wc.mTransitionController.createTransition(TRANSIT_OPEN);
            transition.collect(wc);
            final int nextRotation = (wc.getWindowConfiguration().getRotation() + 1) % 4;
            wc.getWindowConfiguration().setRotation(nextRotation);
            wc.getWindowConfiguration().setDisplayRotation(nextRotation);
            final Rect bounds = wc.getWindowConfiguration().getBounds();
            // Flip the bounds with offset.
            wc.getWindowConfiguration().setBounds(
                    new Rect(offset, offset, bounds.height(), bounds.width()));
            final int flags = 0;
            final TransitionInfo info = Transition.calculateTransitionInfo(transition.mType, flags,
                    Transition.calculateTargets(transition.mParticipants, transition.mChanges),
                    mMockT);
            transition.abort();
            return info.getChanges().get(0);
        };

        final ActivityRecord app = createActivityRecord(mDisplayContent);
        final TransitionInfo.Change changeOfActivity = test.apply(app);
        // There will be letterbox if the activity bounds don't match parent, so always use its
        // parent bounds for animation.
        assertEquals(app.getParent().getBounds(), changeOfActivity.getEndAbsBounds());
        final int endRotation = app.mTransitionController.useShellTransitionsRotation()
                ? app.getWindowConfiguration().getRotation()
                // Without shell rotation, fixed rotation is done by core so the info should not
                // contain rotation change.
                : app.getParent().getWindowConfiguration().getRotation();
        assertEquals(endRotation, changeOfActivity.getEndRotation());

        // Non-activity target always uses its configuration for end info.
        final Task task = app.getTask();
        final TransitionInfo.Change changeOfTask = test.apply(task);
        assertEquals(task.getBounds(), changeOfTask.getEndAbsBounds());
        assertEquals(new Point(offset, offset), changeOfTask.getEndRelOffset());
        assertEquals(task.getWindowConfiguration().getRotation(), changeOfTask.getEndRotation());
    }

    @Test
    public void testDisplayRotationChange() {
        final DisplayPolicy displayPolicy = mDisplayContent.getDisplayPolicy();
        spyOn(displayPolicy);
        // Simulate gesture navigation (non-movable) so it is not seamless.
        doReturn(false).when(displayPolicy).navigationBarCanMove();
        final Task task = createActivityRecord(mDisplayContent).getTask();
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR).build();
        final WindowState navBar = newWindowBuilder("navBar", TYPE_NAVIGATION_BAR).build();
        final WindowState ime = newWindowBuilder("ime", TYPE_INPUT_METHOD).build();
        final WindowToken decorToken = new WindowToken.Builder(mWm, mock(IBinder.class),
                TYPE_NAVIGATION_BAR_PANEL).setRoundedCornerOverlay(true).build();
        mDisplayContent.addWindowToken(decorToken);
        final WindowState screenDecor = newWindowBuilder("screenDecor",
                decorToken.windowType).setWindowToken(decorToken).build();
        final WindowState[] windows = {statusBar, navBar, ime, screenDecor};
        makeWindowVisible(windows);
        mDisplayContent.getDisplayPolicy().addWindowLw(statusBar, statusBar.mAttrs);
        mDisplayContent.getDisplayPolicy().addWindowLw(navBar, navBar.mAttrs);
        mDisplayContent.mTransitionController.setSyncEngine(createTestBLASTSyncEngine());
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        mDisplayContent.getDisplayRotation().setRotation(mDisplayContent.getRotation() + 1);
        mDisplayContent.setLastHasContent();
        mDisplayContent.requestChangeTransition(1 /* any changes */, null /* displayChange */,
                ActionChain.test());
        assertEquals(WindowContainer.SYNC_STATE_NONE, statusBar.mSyncState);
        assertEquals(WindowContainer.SYNC_STATE_NONE, navBar.mSyncState);
        assertEquals(WindowContainer.SYNC_STATE_NONE, screenDecor.mSyncState);
        assertEquals(WindowContainer.SYNC_STATE_WAITING_FOR_DRAW, ime.mSyncState);

        final AsyncRotationController asyncRotationController =
                mDisplayContent.getAsyncRotationController();
        assertNotNull(asyncRotationController);
        player.startTransition();

        assertFalse(mDisplayContent.mTransitionController.isCollecting(statusBar.mToken));
        assertFalse(mDisplayContent.mTransitionController.isCollecting(decorToken));
        assertTrue(ime.mToken.inTransition());
        assertTrue(task.inTransition());
        assertTrue(asyncRotationController.isTargetToken(decorToken));
        assertShouldFreezeInsetsPosition(asyncRotationController, statusBar, true);

        // Only seamless window syncs its draw transaction with transition.
        assertTrue(asyncRotationController.handleFinishDrawing(screenDecor, mMockT));
        // Status bar finishes drawing before the start transaction. Its fade-in animation will be
        // executed until the transaction is committed, so it is still in target tokens.
        assertFalse(asyncRotationController.handleFinishDrawing(statusBar, mMockT));
        assertTrue(asyncRotationController.isTargetToken(statusBar.mToken));

        // Window surface position is frozen while seamless rotation state is active.
        final Point prevPos = new Point(screenDecor.mLastSurfacePosition);
        screenDecor.getFrame().left += 1;
        screenDecor.updateSurfacePosition(mMockT);
        assertEquals(prevPos, screenDecor.mLastSurfacePosition);

        final SurfaceControl.Transaction startTransaction = mTransaction;
        clearInvocations(startTransaction);
        final SurfaceControl.TransactionCommittedListener transactionCommittedListener =
                onRotationTransactionReady(player, startTransaction);

        // The transaction is committed, so fade-in animation for status bar is consumed.
        transactionCommittedListener.onTransactionCommitted();
        assertFalse(asyncRotationController.isTargetToken(statusBar.mToken));
        assertShouldFreezeInsetsPosition(asyncRotationController, navBar, false);

        // Navigation bar finishes drawing after the start transaction, so its fade-in animation
        // can execute directly.
        navBar.mWinAnimator.mDrawState = WindowStateAnimator.HAS_DRAWN;
        asyncRotationController.updateTargetWindows();
        assertFalse(asyncRotationController.isTargetToken(navBar.mToken));
        assertNull(mDisplayContent.getAsyncRotationController());
    }

    @EnableFlags(Flags.FLAG_EXTENDED_SEAMLESS_ROTATION)
    @Test
    public void testNonAppWindowNotSeamlessRotation() {
        mAtm.mTaskOrganizerController.registerTaskOrganizer(new StubOrganizer());
        // Make activity and overlay windows visible to all users so that showToCurrentUser()
        // returns true on Headless System User Mode (HSUM) targets.
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true)
                .setActivityFlags(FLAG_SHOW_FOR_ALL_USERS).build();
        final WindowState app = newWindowBuilder("app", TYPE_BASE_APPLICATION)
                .setWindowToken(activity).build();
        app.mAttrs.rotationAnimation = ROTATION_ANIMATION_SEAMLESS;
        final WindowState overlay1 = newWindowBuilder("overlay1",
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                .setOwnerCanAddInternalSystemWindow(true).build();
        final WindowState overlay2 = newWindowBuilder("overlay2",
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                .setOwnerCanAddInternalSystemWindow(true).build();
        overlay1.mAttrs.privateFlags |= WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        overlay2.mAttrs.privateFlags |= WindowManager.LayoutParams.SYSTEM_FLAG_SHOW_FOR_ALL_USERS;
        // Make the windows large enough to be "significant" (exceeds 1/3 of display).
        final Rect fullscreenBounds = mDisplayContent.getBounds();
        overlay1.getFrame().set(fullscreenBounds);
        overlay2.getFrame().set(fullscreenBounds);
        makeWindowVisible(overlay1, overlay2);
        spyOn(overlay1.mWinAnimator);
        doReturn(true).when(overlay1.mWinAnimator).getShown();
        spyOn(overlay2.mWinAnimator);
        doReturn(true).when(overlay2.mWinAnimator).getShown();
        // Even if the frame is fullscreen, make its actual used region small.
        overlay1.mTouchableInsets = TOUCHABLE_INSETS_REGION;
        overlay1.mGivenTouchableRegion.set(new Rect(0, 0, 10, 10));

        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final DisplayPolicy policy = mDisplayContent.getDisplayPolicy();
        spyOn(policy);
        doReturn(app).when(policy).getTopFullscreenOpaqueWindow();
        mDisplayContent.setLastHasContent();
        final Configuration config = new Configuration();
        mDisplayContent.getDisplayRotation().setRotation((mDisplayContent.getRotation() + 1) % 4);
        mDisplayContent.computeScreenConfiguration(config);
        mDisplayContent.performDisplayOverrideConfigUpdate(config);
        player.start();

        // The overlay1 won't be in the TransitionInfo because
        // TransitionController#collectForDisplayAreaChange -> AsyncRotationController#canBeAsync
        // filtered it according to the small touchable region.
        final TransitionInfo.Change overlay2Change = player.mLastReady.getChanges().get(0);
        assertEquals(overlay2Change.getLeash(), overlay2.mToken.mSurfaceControl);
        assertTrue((overlay2Change.getFlags() & TransitionInfo.FLAGS_IS_NON_APP_WINDOW) != 0);
        final TransitionInfo.Change taskChange = player.mLastReady.getChanges().get(1);
        assertEquals(taskChange.getLeash(), app.getTask().mSurfaceControl);
        assertEquals(ROTATION_ANIMATION_SEAMLESS, taskChange.getRotationAnimation());
    }

    @Test
    public void testAppTransitionWithRotationChange() {
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final boolean useFixedRotation = !player.mController.useShellTransitionsRotation();
        if (useFixedRotation) {
            testFixedRotationOpen(player);
        } else {
            testShellRotationOpen(player);
        }
    }

    private void testShellRotationOpen(TestTransitionPlayer player) {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR).build();
        makeWindowVisible(statusBar);
        mDisplayContent.getDisplayPolicy().addWindowLw(statusBar, statusBar.mAttrs);
        final ActivityRecord app = createActivityRecord(mDisplayContent);
        final Transition transition = app.mTransitionController.createTransition(TRANSIT_OPEN);
        app.mTransitionController.requestStartTransition(transition, app.getTask(),
                null /* remoteTransition */, null /* displayChange */);
        mDisplayContent.getDisplayRotation().setRotation(mDisplayContent.getRotation() + 1);
        final int anyChanges = 1;
        mDisplayContent.setLastHasContent();
        mDisplayContent.collectDisplayChange(transition);
        transition.setKnownConfigChanges(mDisplayContent, anyChanges);
        final AsyncRotationController asyncRotationController =
                mDisplayContent.getAsyncRotationController();
        assertNotNull(asyncRotationController);
        assertShouldFreezeInsetsPosition(asyncRotationController, statusBar, true);

        player.startTransition();
        // Non-app windows should not be collected.
        assertFalse(statusBar.mToken.inTransition());
        assertTrue(app.getTask().inTransition());

        final SurfaceControl.Transaction startTransaction = mTransaction;
        clearInvocations(startTransaction);
        final SurfaceControl leash = statusBar.mToken.getAnimationLeash();
        doReturn(true).when(leash).isValid();
        final SurfaceControl.TransactionCommittedListener transactionCommittedListener =
                onRotationTransactionReady(player, startTransaction);
        // The leash should be unrotated.
        verify(startTransaction).setMatrix(eq(leash), any(), any());

        // The redrawn window will be faded in when the transition finishes. And because this test
        // only use one non-activity window, the fade rotation controller should also be cleared.
        statusBar.mWinAnimator.mDrawState = WindowStateAnimator.DRAW_PENDING;
        final SurfaceControl.Transaction postDrawTransaction =
                mock(SurfaceControl.Transaction.class);
        final boolean layoutNeeded = statusBar.finishDrawing(postDrawTransaction,
                Integer.MAX_VALUE);
        assertFalse(layoutNeeded);

        transactionCommittedListener.onTransactionCommitted();
        player.finish();
        // The controller should capture the draw transaction and merge it when preparing to run
        // fade-in animation.
        verify(mDisplayContent.getPendingTransaction()).merge(eq(postDrawTransaction));
        assertNull(mDisplayContent.getAsyncRotationController());
    }

    private void testFixedRotationOpen(TestTransitionPlayer player) {
        final WindowState statusBar = newWindowBuilder("statusBar", TYPE_STATUS_BAR).build();
        makeWindowVisible(statusBar);
        mDisplayContent.getDisplayPolicy().addWindowLw(statusBar, statusBar.mAttrs);
        final WindowState navBar = createNavBarWithProvidedInsets(mDisplayContent);
        final InsetsSourceProvider navBarInsetsProvider = navBar.getControllableInsetProvider();
        assertNotNull(navBarInsetsProvider);
        final ActivityRecord app = createActivityRecord(mDisplayContent);
        // Pretend there's an OPEN transition.
        final TransitionController transitionController = mDisplayContent.mTransitionController;
        spyOn(transitionController);
        doReturn(TRANSIT_OPEN).when(transitionController).getCollectingTransitionType();
        mDisplayContent.setFixedRotationLaunchingAppUnchecked(app);
        doCallRealMethod().when(transitionController).getCollectingTransitionType();
        final AsyncRotationController asyncRotationController =
                mDisplayContent.getAsyncRotationController();
        assertNotNull(asyncRotationController);
        assertTrue(asyncRotationController.shouldFreezeInsetsPosition(statusBar));

        // Assume that the open transition is finished. The previous async rotation controller
        // should exist when performing seamless display change transition.
        mDisplayContent.getDisplayRotation().setRotation(mDisplayContent.getRotation() + 1);
        mDisplayContent.setLastHasContent();
        mDisplayContent.requestChangeTransition(1 /* changes */, null /* displayChange */,
                ActionChain.test());
        assertTrue(mDisplayContent.hasTopFixedRotationLaunchingApp());
        assertNotNull(mDisplayContent.getAsyncRotationController());

        // The app is still in transition, so the callback should be no-op.
        transitionController.dispatchLegacyAppTransitionFinished(app);
        assertTrue(mDisplayContent.hasTopFixedRotationLaunchingApp());

        // The bar was invisible so it is not handled by the controller. But if it becomes visible
        // and drawn before the transition starts, it should be hidden and fade in later.
        assertFalse(asyncRotationController.isTargetToken(navBar.mToken));
        navBar.finishDrawing(null /* postDrawTransaction */, Integer.MAX_VALUE);
        assertTrue(asyncRotationController.isTargetToken(navBar.mToken));
        assertTrue(asyncRotationController.shouldFreezeInsetsPosition(navBar));

        player.startTransition();
        // Non-app windows should not be collected.
        assertFalse(transitionController.isCollecting(statusBar.mToken));
        // Avoid DeviceStateController disturbing the test by triggering another rotation change.
        doReturn(false).when(mDisplayContent).updateRotationUnchecked();
        // Wait for the display change due to transition.shouldApplyOnDisplayThread().
        waitHandlerIdle(mWm.mH);

        clearInvocations(mTransaction);
        onRotationTransactionReady(player, mTransaction).onTransactionCommitted();
        assertEquals(ROTATION_ANIMATION_SEAMLESS, player.mLastReady.getChange(
                mDisplayContent.mRemoteToken.toWindowContainerToken()).getRotationAnimation());
        spyOn(navBarInsetsProvider);
        player.finish();

        // An unrelated transition should not affect the controller.
        requestTransition(app, TRANSIT_CHANGE);
        // The controller should be cleared if the target windows are drawn.
        statusBar.finishDrawing(mWm.mTransactionFactory.get(), Integer.MAX_VALUE);
        assertNull(mDisplayContent.getAsyncRotationController());
        // The shouldFreezeInsetsPosition for navBar was true, so its insets position should be
        // updated if the transition is done.
        verify(navBarInsetsProvider).updateInsetsControlPosition(navBar);
    }

    private static void assertShouldFreezeInsetsPosition(AsyncRotationController controller,
            WindowState w, boolean freeze) {
        if (TransitionController.SYNC_METHOD != BLASTSyncEngine.METHOD_BLAST) {
            // Non blast sync should never freeze insets position.
            freeze = false;
        }
        assertEquals(freeze, controller.shouldFreezeInsetsPosition(w));
    }

    @Test
    public void testFinishRotationControllerWithFixedRotation() {
        final ActivityRecord app = new ActivityBuilder(mAtm).setCreateTask(true).build();
        mDisplayContent.setFixedRotationLaunchingAppUnchecked(app);
        registerTestTransitionPlayer();
        mDisplayContent.setLastHasContent();
        mDisplayContent.requestChangeTransition(1 /* changes */, null /* displayChange */,
                ActionChain.test());
        assertTrue(mDisplayContent.mTransitionController.isCollecting());
        assertNotNull(mDisplayContent.getAsyncRotationController());
        mDisplayContent.setFixedRotationLaunchingAppUnchecked(null);
        assertNull("Clear rotation controller if rotation is not changed",
                mDisplayContent.getAsyncRotationController());

        mDisplayContent.setFixedRotationLaunchingAppUnchecked(app);
        assertNotNull(mDisplayContent.getAsyncRotationController());
        mDisplayContent.getDisplayRotation().setRotation(
                mDisplayContent.getWindowConfiguration().getRotation() + 1);
        mDisplayContent.setFixedRotationLaunchingAppUnchecked(null);
        assertNotNull("Keep rotation controller if rotation will be changed",
                mDisplayContent.getAsyncRotationController());

        mDisplayContent.getDisplayRotation().setRotation(
                mDisplayContent.getWindowConfiguration().getRotation());
        app.setVisibleRequested(false);
        app.setVisible(false);
        mDisplayContent.setFixedRotationLaunchingAppUnchecked(app);
        mDisplayContent.onTransitionFinished();
        assertNotNull("Keep rotation controller if a transition is collecting",
                mDisplayContent.getAsyncRotationController());
    }

    @Test
    public void testDeferRotationForTransientLaunch() {
        mDisplayContent.setIgnoreOrientationRequest(false);
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        assumeFalse(mDisplayContent.mTransitionController.useShellTransitionsRotation());
        final ActivityRecord app = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityRecord home = new ActivityBuilder(mAtm)
                .setTask(mDisplayContent.getDefaultTaskDisplayArea().getRootHomeTask())
                .setScreenOrientation(SCREEN_ORIENTATION_NOSENSOR).setVisible(false).build();
        final Transition transition = home.mTransitionController.createTransition(TRANSIT_OPEN);
        final int prevRotation = mDisplayContent.getRotation();
        transition.setTransientLaunch(home, null /* restoreBelow */);
        home.mTransitionController.requestStartTransition(transition, home.getTask(),
                null /* remoteTransition */, null /* displayChange */);
        transition.collectExistenceChange(home);
        home.setVisibleRequested(true);
        mDisplayContent.setFixedRotationLaunchingAppUnchecked(home);
        doReturn(true).when(home).hasFixedRotationTransform(any());
        player.startTransition();
        player.onTransactionReady();

        final DisplayRotation displayRotation = mDisplayContent.getDisplayRotation();
        final RemoteDisplayChangeController displayChangeController = mDisplayContent
                .mRemoteDisplayChangeController;
        spyOn(displayRotation);
        spyOn(displayChangeController);
        doReturn(true).when(displayChangeController).isWaitingForRemoteDisplayChange();
        doReturn(prevRotation + 1).when(displayRotation).rotationForOrientation(
                anyInt() /* orientation */, anyInt() /* lastRotation */);
        // Rotation update is skipped while the recents animation is running.
        assertFalse(mDisplayContent.updateRotationUnchecked());
        assertEquals(SCREEN_ORIENTATION_UNSET, displayRotation.getLastOrientation());
        // Return to the app without fixed orientation from recents.
        app.moveFocusableActivityToTop("test");
        player.finish();
        // The display should be updated to the changed orientation after the animation is finish.
        assertNotEquals(mDisplayContent.getRotation(), prevRotation);
    }

    @Test
    public void testIntermediateVisibility() {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setSyncEngine(mWm.mSyncEngine);
        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);
        final Transition openTransition = controller.createTransition(TRANSIT_OPEN);

        // Start out with task2 visible and set up a transition that closes task2 and opens task1
        final Task task1 = createTask(mDisplayContent);
        final ActivityRecord activity1 = createActivityRecord(task1);
        activity1.setVisibleRequested(false);
        activity1.setVisible(false);
        final Task task2 = createTask(mDisplayContent);
        makeTaskOrganized(task1, task2);
        final ActivityRecord activity2 = createActivityRecord(task1);
        activity2.setVisibleRequested(true);
        activity2.setVisible(true);

        openTransition.collectExistenceChange(task1);
        openTransition.collectExistenceChange(activity1);
        openTransition.collectExistenceChange(task2);
        openTransition.collectExistenceChange(activity2);

        activity1.setVisibleRequested(true);
        activity1.setVisible(true);
        activity2.setVisibleRequested(false);

        // Using abort to force-finish the sync (since we can't wait for drawing in unit test).
        // We didn't call abort on the transition itself, so it will still run onTransactionReady
        // normally.
        mWm.mSyncEngine.abort(openTransition.getSyncId());

        // Before finishing openTransition, we are now going to simulate closing task1 to return
        // back to (open) task2.
        final Transition closeTransition = controller.createTransition(TRANSIT_CLOSE);

        closeTransition.collectExistenceChange(task1);
        closeTransition.collectExistenceChange(activity1);
        closeTransition.collectExistenceChange(task2);
        closeTransition.collectExistenceChange(activity2);

        activity1.setVisibleRequested(false);
        activity2.setVisibleRequested(true);

        controller.finishTransition(ActionChain.testFinish(openTransition));

        // We finished the openTransition. Even though activity1 is visibleRequested=false, since
        // the closeTransition animation hasn't played yet, make sure that we didn't commit
        // visible=false on activity1 since it needs to remain visible for the animation.
        assertTrue(activity1.isVisible());
        assertTrue(activity2.isVisible());

        // Using abort to force-finish the sync (since we obviously can't wait for drawing).
        // We didn't call abort on the actual transition, so it will still run onTransactionReady
        // normally.
        mWm.mSyncEngine.abort(closeTransition.getSyncId());

        controller.finishTransition(ActionChain.testFinish(closeTransition));

        assertFalse(activity1.isVisible());
        assertTrue(activity2.isVisible());

        // The abort should still commit visible-requested to visible.
        final Transition abortTransition = controller.createTransition(TRANSIT_OPEN);
        abortTransition.collect(activity1);
        activity1.setVisibleRequested(true);
        activity1.setVisible(false);
        abortTransition.abort();
        assertTrue(activity1.isVisible());

        // The mLaunchTaskBehind flag of an invisible initializing activity should not be cleared.
        final Transition noChangeTransition = controller.createTransition(TRANSIT_OPEN);
        noChangeTransition.collect(activity1);
        activity1.setVisibleRequested(false);
        activity1.setState(ActivityRecord.State.INITIALIZING, "test");
        activity1.mLaunchTaskBehind = true;
        mWm.mSyncEngine.abort(noChangeTransition.getSyncId());
        controller.finishTransition(ActionChain.testFinish(noChangeTransition));
        assertTrue(activity1.mLaunchTaskBehind);
    }

    @Test
    public void testTransitionEndedListeners() {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setSyncEngine(mWm.mSyncEngine);
        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);
        final Runnable transitionEndedListener = mock(Runnable.class);

        final Transition transition1 = controller.createTransition(TRANSIT_OPEN);
        transition1.addTransitionEndedListener(transitionEndedListener);

        // Using abort to force-finish the sync (since we can't wait for drawing in unit test).
        // We didn't call abort on the transition itself, so it will still run onTransactionReady
        // normally.
        mWm.mSyncEngine.abort(transition1.getSyncId());
        transition1.finishTransition(ActionChain.testFinish(transition1));

        verify(transitionEndedListener).run();

        clearInvocations(transitionEndedListener);

        final Transition transition2 = controller.createTransition(TRANSIT_OPEN);
        transition2.addTransitionEndedListener(transitionEndedListener);
        transition2.abort();
        verify(transitionEndedListener).run();
    }

    @Test
    public void testPendingFullscreenRequest_fallbackResultReportedOnTransitStart()
            throws RemoteException {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setSyncEngine(mWm.mSyncEngine);
        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);
        final ObservedRemoteCallback callback = mock(ObservedRemoteCallback.class);
        final Transition transition = controller.createTransition(TRANSIT_OPEN);
        transition.addPendingFullscreenRequest(callback);

        transition.start();

        verify(callback).sendFallbackResult(argThat((b) ->
                b.getInt(REMOTE_CALLBACK_RESULT_KEY) == RESULT_FAILED_NOT_SUPPORTED), any());
    }

    @Test
    public void testTransientLaunch() {
        spyOn(mWm.mSnapshotController.mTaskSnapshotController);
        final ArrayList<ActivityRecord> enteringAnimReports = new ArrayList<>();
        final TransitionController controller = new TestTransitionController(mAtm) {
            @Override
            protected void dispatchLegacyAppTransitionFinished(ActivityRecord ar) {
                if (ar.mEnteringAnimation) {
                    enteringAnimReports.add(ar);
                }
                super.dispatchLegacyAppTransitionFinished(ar);
            }
        };
        controller.setSyncEngine(mWm.mSyncEngine);
        controller.mSnapshotController = mWm.mSnapshotController;
        final TaskSnapshotController taskSnapshotController = controller.mSnapshotController
                .mTaskSnapshotController;
        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);
        final Transition openTransition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(openTransition);

        // Start out with task2 visible and set up a transition that closes task2 and opens task1
        final Task task1 = createTask(mDisplayContent);
        final ActivityRecord activity1 = createActivityRecord(task1);
        activity1.setVisibleRequested(false);
        activity1.setVisible(false);
        final Task task2 = createTask(mDisplayContent);
        makeTaskOrganized(task1, task2);
        final ActivityRecord activity2 = createActivityRecord(task2);
        activity2.setVisibleRequested(true);
        activity2.setVisible(true);

        openTransition.collectExistenceChange(task1);
        openTransition.collectExistenceChange(activity1);
        openTransition.collectExistenceChange(task2);
        openTransition.collectExistenceChange(activity2);

        activity1.setVisibleRequested(true);
        activity1.setVisible(true);
        activity2.setVisibleRequested(false);
        activity1.setState(ActivityRecord.State.RESUMED, "test");

        // Using abort to force-finish the sync (since we can't wait for drawing in unit test).
        // We didn't call abort on the transition itself, so it will still run onTransactionReady
        // normally.
        mWm.mSyncEngine.abort(openTransition.getSyncId());

        verify(taskSnapshotController, times(1)).recordSnapshot(eq(task2));

        controller.finishTransition(ActionChain.testFinish(openTransition));

        // We are now going to simulate closing task1 to return back to (open) task2.
        final Transition closeTransition = createTestTransition(TRANSIT_CLOSE, controller);
        controller.moveToCollecting(closeTransition);

        closeTransition.collectExistenceChange(task2);
        closeTransition.collectExistenceChange(activity2);
        closeTransition.setTransientLaunch(activity2, task1);
        final Transition.ChangeInfo task1ChangeInfo = closeTransition.mChanges.get(task1);
        assertNotNull(task1ChangeInfo);
        assertTrue(task1ChangeInfo.hasChanged());
        // Make sure the unrelated activity is NOT collected.
        final Transition.ChangeInfo activity1ChangeInfo = closeTransition.mChanges.get(activity1);
        assertNull(activity1ChangeInfo);

        // An active transient launch overrides idle state to avoid clearing power mode before the
        // transition is finished.
        activity2.idle = true;
        assertFalse(mRootWindowContainer.allResumedActivitiesIdle());

        activity1.setVisibleRequested(false);
        activity2.setVisibleRequested(true);
        activity2.setVisible(true);

        // Using abort to force-finish the sync (since we obviously can't wait for drawing).
        // We didn't call abort on the actual transition, so it will still run onTransactionReady
        // normally.
        mWm.mSyncEngine.abort(closeTransition.getSyncId());

        // Make sure we haven't called recordSnapshot (since we are transient, it shouldn't be
        // called until finish).
        verify(taskSnapshotController, times(0)).recordSnapshot(eq(task1));

        enteringAnimReports.clear();
        doCallRealMethod().when(mWm.mRoot).ensureActivitiesVisible(any(), anyBoolean());
        final boolean[] wasInFinishingTransition = { false };
        controller.registerLegacyListener(new WindowManagerInternal.AppTransitionListener(
                mDisplayContent.mDisplayId) {
            @Override
            public void onAppTransitionFinishedLocked(IBinder token) {
                final ActivityRecord r = ActivityRecord.forToken(token);
                if (r != null) {
                    wasInFinishingTransition[0] = controller.inFinishingTransition(r);
                }
            }
        });
        final boolean[] calledListenerOnOtherDisplay = { false };
        controller.registerLegacyListener(new WindowManagerInternal.AppTransitionListener(
                mDisplayContent.mDisplayId + 1234) {
            @Override
            public void onAppTransitionFinishedLocked(IBinder token) {
                calledListenerOnOtherDisplay[0] = true;
            }
        });
        assertTrue(activity1.isVisible());
        doReturn(false).when(task1).isTranslucent(null);
        doReturn(false).when(task1).isTranslucentAndVisible();
        assertTrue(controller.canApplyDim(task1));
        doReturn(true).when(task1).isTranslucent(null);
        doReturn(true).when(task1).isTranslucentAndVisible();
        assertFalse(controller.canApplyDim(task1));

        controller.finishTransition(ActionChain.testFinish(closeTransition));
        assertTrue(wasInFinishingTransition[0]);
        assertFalse(calledListenerOnOtherDisplay[0]);
        assertNull(controller.mFinishingTransition);

        assertTrue(activity2.isVisible());
        assertEquals(ActivityTaskManagerService.APP_SWITCH_DISALLOW, mAtm.getBalAppSwitchesState());
        // Because task1 is occluded by task2, finishTransition should make activity1 invisible.
        assertFalse(activity1.isVisibleRequested());
        // Make sure activity1 visibility was committed
        assertFalse(activity1.isVisible());
        assertFalse(activity1.app.hasActivityInVisibleTask());
        // Make sure the userLeaving is true and the resuming activity is given,
        verify(task1).startPausing(eq(true), anyBoolean(), eq(activity2), any());

        verify(taskSnapshotController, times(1)).recordSnapshot(eq(task1));
        assertTrue(enteringAnimReports.contains(activity2));
    }

    @Test
    public void testTransientLaunchWithTranslucentTask() {
        final ActivityRecord recent = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final ActivityRecord translucentApp = new ActivityBuilder(mAtm).setCreateTask(true)
                .setActivityTheme(android.R.style.Theme_Translucent).build();
        final Task taskRecent = recent.getTask();
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Transition transition = createTestTransition(TRANSIT_OPEN, player.mController);
        player.mController.moveToCollecting(transition);
        player.mController.requestStartTransition(transition, taskRecent,
                null /* remoteTransition */, null /* displayChange */);
        transition.setTransientLaunch(recent, taskRecent);
        taskRecent.moveToFront("move-recent-to-front");
        // Assume that the recents activity is not collected because it keeps visible when the
        // translucent app was on top.
        assertFalse(transition.mParticipants.contains(recent));

        player.start();
        clearInvocations(mDisplayContent);
        doCallRealMethod().when(mWm.mRoot).ensureActivitiesVisible(any(), anyBoolean());
        player.finish();
        // Transition#finishTransition -> updateImeForVisibleTransientLaunch.
        verify(mDisplayContent).computeImeLayeringTarget(true /* update */);
        assertFalse(translucentApp.isVisible());

        // Simulate switching/returning to the translucent activity while the recent is running.
        clearInvocations(mAtm);
        mAtm.startPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY);
        recent.setState(ActivityRecord.State.RESUMED, "test");
        final Transition transition2 = createTestTransition(TRANSIT_OPEN, player.mController);
        player.mController.moveToCollecting(transition2);
        player.mController.requestStartTransition(transition2, taskRecent,
                null /* remoteTransition */, null /* displayChange */);
        transition2.setTransientLaunch(recent, taskRecent);
        translucentApp.getTask().moveToFront("move-translucent-to-front");
        mDisplayContent.setFocusedApp(translucentApp);
        player.start();
        player.finish();
        // The translucent activity is moved to top, so the recent should be scheduled to pause.
        assertEquals(ActivityRecord.State.PAUSING, recent.getState());
        verify(mAtm).endPowerMode(ActivityTaskManagerService.POWER_MODE_REASON_START_ACTIVITY);
    }

    @Test
    public void testIsTransientVisible() {
        final ActivityRecord appB = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        final ActivityRecord recent = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        final ActivityRecord appA = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task taskA = appA.getTask();
        final Task taskB = appB.getTask();
        final Task taskRecent = recent.getTask();
        registerTestTransitionPlayer();
        final TransitionController controller = mRootWindowContainer.mTransitionController;
        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition);
        transition.collect(recent);
        transition.collect(taskA);
        transition.setTransientLaunch(recent, taskA);
        taskRecent.moveToFront("move-recent-to-front");
        recent.setVisibility(true);
        recent.setState(ActivityRecord.State.RESUMED, "test");

        // During collecting and playing, the recent is on top so it is visible naturally.
        // While B needs isTransientVisible to keep visibility because it is occluded by recents.
        assertFalse(controller.isTransientVisible(taskB));
        assertTrue(controller.isTransientVisible(taskA));
        assertFalse(controller.isTransientVisible(taskRecent));
        // Switch to playing state.
        transition.onTransactionReady(transition.getSyncId(), mMockT);
        assertTrue(controller.isTransientVisible(taskA));

        // Switch to another task. For example, use gesture navigation to switch tasks.
        taskB.moveToFront("move-b-to-front");
        appB.setVisibility(true);
        // The previous app (taskA) should be paused first so it loses transient visible. Because
        // visually it is taskA -> taskB, the pause -> resume order should be the same.
        assertFalse(controller.isTransientVisible(taskA));
        // The recent is occluded by appB.
        assertFalse(controller.isTransientVisible(taskRecent));
        // Active transient launch won't be paused if the transition is not finished. It is to
        // avoid the latency to resume the current top (appB) by waiting for both recent and appA
        // to complete pause.
        assertEquals(recent, taskRecent.getResumedActivity());
        assertFalse(taskRecent.startPausing(false /* uiSleeping */, appB /* resuming */, "test"));
        // When the transition finished, the recent can still be notified to pause and stop.
        controller.flushRunningTransitions();
        mDisplayContent.ensureActivitiesVisible(null /* starting */, true /* notifyClients */);
        // The invisible recent is immediately paused
        assertEquals(null, taskRecent.getResumedActivity());
        assertEquals(ActivityRecord.State.PAUSING, recent.getState());
    }

    @Test
    public void testTransientWithParallelLaunch() {
        final Task recentTask = mDisplayContent.getDefaultTaskDisplayArea().getRootHomeTask();
        final ActivityRecord recent = new ActivityBuilder(mAtm).setTask(recentTask)
                .setVisible(false).build();
        final ActivityRecord app = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task appTask = app.getTask();
        registerTestTransitionPlayer();
        final TransitionController controller = mRootWindowContainer.mTransitionController;
        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        transition.mParallelCollectType = Transition.PARALLEL_TYPE_RECENTS;
        controller.moveToCollecting(transition);
        transition.collect(recentTask);
        transition.collect(appTask);
        transition.setTransientLaunch(recent, appTask);
        recentTask.moveToFront("move-recent-to-front");
        transition.setAllReady();
        transition.start();
        // Assume that the app starts another activity in its task.
        final Transition newTransition = controller.createAndStartCollecting(TRANSIT_OPEN);

        assertEquals(newTransition, controller.getCollectingTransition());
        assertTrue(controller.mWaitingTransitions.contains(transition));
        assertTrue(controller.isTransientHide(appTask));
        assertTrue(controller.isTransientVisible(appTask));
        assertTrue(controller.isTransientLaunch(recent));
    }

    @Test
    public void testRecentsTransientLaunchSyncState() {
        final ActivityRecord recent = new ActivityBuilder(mAtm)
                .setTask(mDisplayContent.getDefaultTaskDisplayArea().getRootHomeTask())
                .setVisible(false).build();
        final ActivityRecord app = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final RecentTasks recentTasks = mAtm.getRecentTasks();
        spyOn(recentTasks);
        doReturn(true).when(recentTasks).isCallerRecents(anyInt());
        doReturn(new ComponentName("pkg", "cls")).when(recentTasks).getRecentsComponent();
        requestTransition(recent, TRANSIT_TO_FRONT);
        final Transition transition = recent.mTransitionController.getCollectingTransition();
        transition.mParallelCollectType = Transition.PARALLEL_TYPE_RECENTS;

        assertTrue(mAtm.getActivityStartController().startExistingRecentsIfPossible(
                recent.intent, null /* options */));
        assertTrue(transition.hasTransientLaunch());
        assertThat(transition.mParticipants).contains(recent);
        assertThat(transition.mParticipants).contains(app.getTask());
        // No need to wait for the activity in transient hide task.
        assertEquals(WindowContainer.SYNC_STATE_NONE, app.mSyncState);
        // The recents transition can play without waiting for the redraw to complete.
        assertEquals(WindowContainer.SYNC_STATE_NONE, recent.mSyncState);
    }

    @Test
    public void testNotReadyPushPop() {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setSyncEngine(mWm.mSyncEngine);
        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);
        final Transition openTransition = controller.createTransition(TRANSIT_OPEN);

        // Start out with task2 visible and set up a transition that closes task2 and opens task1
        final Task task1 = createTask(mDisplayContent);
        openTransition.collectExistenceChange(task1);

        assertFalse(openTransition.allReady());

        openTransition.setAllReady();

        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        openTransition.mReadyTracker.add(testCondition);
        assertFalse(openTransition.allReady());

        testCondition.meet();
        assertTrue(openTransition.allReady());
    }

    @Test
    public void testIsBehindStartingWindowChange() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final ActivityRecord activity0 = createActivityRecord(task);
        final ActivityRecord activity1 = createActivityRecord(task);
        final WindowManager.LayoutParams attrs =
                new WindowManager.LayoutParams(TYPE_APPLICATION_STARTING);
        final TestWindowState startingWindow = createWindowState(attrs, activity1);
        activity1.mStartingData = mock(StartingData.class);
        activity1.addWindow(startingWindow);

        // Start states.
        changes.put(activity0,
                new Transition.ChangeInfo(activity0, true /* vis */, false /* exChg */));
        changes.put(activity1,
                new Transition.ChangeInfo(activity1, false /* vis */, false /* exChg */));
        // End states.
        activity0.setVisibleRequested(false);
        activity1.setVisibleRequested(true);

        participants.add(activity0);
        participants.add(activity1);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        // All windows in the Task should have FLAG_IS_BEHIND_STARTING_WINDOW because the starting
        // window should cover the whole Task.
        assertEquals(2, info.getChanges().size());
        assertTrue(info.getChanges().get(0).hasFlags(FLAG_IS_BEHIND_STARTING_WINDOW));
        assertTrue(info.getChanges().get(1).hasFlags(FLAG_IS_BEHIND_STARTING_WINDOW));

    }

    @Test
    public void testFlagInTaskWithEmbeddedActivity() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final ActivityRecord nonEmbeddedActivity = createActivityRecord(task);
        assertFalse(nonEmbeddedActivity.isEmbedded());
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()));
        final TaskFragment embeddedTf = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .createActivityCount(2)
                .setOrganizer(organizer)
                .build();
        final ActivityRecord closingActivity = embeddedTf.getBottomMostActivity();
        final ActivityRecord openingActivity = embeddedTf.getTopMostActivity();
        // Start states.
        changes.put(embeddedTf,
                new Transition.ChangeInfo(embeddedTf, true /* vis */, false /* exChg */));
        changes.put(closingActivity,
                new Transition.ChangeInfo(closingActivity, true /* vis */, false /* exChg */));
        changes.put(openingActivity,
                new Transition.ChangeInfo(openingActivity, false /* vis */, true /* exChg */));
        changes.put(nonEmbeddedActivity, new Transition.ChangeInfo(nonEmbeddedActivity,
                true /* vis */, false /* exChg */));
        // End states.
        closingActivity.setVisibleRequested(false);
        openingActivity.setVisibleRequested(true);
        nonEmbeddedActivity.setVisibleRequested(false);

        participants.add(closingActivity);
        participants.add(openingActivity);
        participants.add(nonEmbeddedActivity);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        // All windows in the Task should have FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY because the Task
        // contains embedded activity.
        assertEquals(3, info.getChanges().size());
        assertTrue(info.getChanges().get(0).hasFlags(FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY));
        assertTrue(info.getChanges().get(1).hasFlags(FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY));
        assertTrue(info.getChanges().get(2).hasFlags(FLAG_IN_TASK_WITH_EMBEDDED_ACTIVITY));
    }

    @Test
    public void testFlagFillsTask_embeddingNotFillingTask() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final Rect taskBounds = new Rect(0, 0, 500, 1000);
        task.getConfiguration().windowConfiguration.setBounds(taskBounds);
        final ActivityRecord nonEmbeddedActivity = createActivityRecord(task);
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()));
        final TaskFragment embeddedTf = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .createActivityCount(1)
                .setOrganizer(organizer)
                .build();
        final ActivityRecord embeddedActivity = embeddedTf.getTopMostActivity();
        // Start states.
        changes.put(task, new Transition.ChangeInfo(task, true /* vis */, false /* exChg */));
        changes.put(nonEmbeddedActivity,
                new Transition.ChangeInfo(nonEmbeddedActivity, true /* vis */, false /* exChg */));
        changes.put(embeddedTf,
                new Transition.ChangeInfo(embeddedTf, false /* vis */, true /* exChg */));
        // End states.
        nonEmbeddedActivity.setVisibleRequested(false);
        embeddedActivity.setVisibleRequested(true);
        embeddedTf.setBounds(new Rect(0, 0, 500, 500));

        participants.add(nonEmbeddedActivity);
        participants.add(embeddedTf);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        // The embedded with bounds overridden should not have the flag.
        assertEquals(2, info.getChanges().size());
        assertFalse(info.getChanges().get(0).hasFlags(FLAG_FILLS_TASK));
        assertEquals(embeddedTf.getBounds(), info.getChanges().get(0).getEndAbsBounds());
        assertTrue(info.getChanges().get(1).hasFlags(FLAG_FILLS_TASK));
    }

    @Test
    public void testFlagFillsTask_openActivityFillingTask() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final Rect taskBounds = new Rect(0, 0, 500, 1000);
        task.getConfiguration().windowConfiguration.setBounds(taskBounds);
        final ActivityRecord activity = createActivityRecord(task);
        // Start states: set bounds to make sure the start bounds is ignored if it is not visible.
        activity.getConfiguration().windowConfiguration.setBounds(new Rect(0, 0, 250, 500));
        activity.setVisibleRequested(false);
        changes.put(activity, new Transition.ChangeInfo(activity));
        // End states: reset bounds to fill Task.
        activity.getConfiguration().windowConfiguration.setBounds(taskBounds);
        activity.setVisibleRequested(true);

        participants.add(activity);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        // Opening activity that is filling Task after transition should have the flag.
        assertEquals(1, info.getChanges().size());
        assertTrue(info.getChanges().get(0).hasFlags(FLAG_FILLS_TASK));
    }

    @Test
    public void testFlagFillsTask_closeActivityFillingTask() {
        final Transition transition = createTestTransition(TRANSIT_CLOSE);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        final Task task = createTask(mDisplayContent);
        final Rect taskBounds = new Rect(0, 0, 500, 1000);
        task.getConfiguration().windowConfiguration.setBounds(taskBounds);
        final ActivityRecord activity = createActivityRecord(task);
        // Start states: fills Task without override.
        activity.setVisibleRequested(true);
        changes.put(activity, new Transition.ChangeInfo(activity));
        // End states: set bounds to make sure the start bounds is ignored if it is not visible.
        activity.getConfiguration().windowConfiguration.setBounds(new Rect(0, 0, 250, 500));
        activity.setVisibleRequested(false);

        participants.add(activity);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        // Closing activity that is filling Task before transition should have the flag.
        assertEquals(1, info.getChanges().size());
        assertTrue(info.getChanges().get(0).hasFlags(FLAG_FILLS_TASK));
    }

    @Test
    public void testReparentChangeLastParent() {
        final Transition transition = createTestTransition(TRANSIT_CHANGE);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Reparent activity in transition.
        final Task lastParent = createTask(mDisplayContent);
        final Task newParent = createTask(mDisplayContent);
        final ActivityRecord activity = createActivityRecord(lastParent);
        activity.setVisibleRequested(true);
        // Skip manipulate the SurfaceControl.
        doNothing().when(activity).setDropInputMode(anyInt());
        changes.put(activity, new Transition.ChangeInfo(activity));
        activity.reparent(newParent, POSITION_TOP);
        activity.setVisibleRequested(false);

        participants.add(activity);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);

        // Change contains last parent info.
        assertEquals(1, info.getChanges().size());
        assertEquals(lastParent.mRemoteToken.toWindowContainerToken(),
                info.getChanges().get(0).getLastParent());
    }

    @Test
    public void testIncludeEmbeddedActivityReparent() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final Task task = createTask(mDisplayContent);
        task.setBounds(new Rect(0, 0, 2000, 1000));
        final ActivityRecord activity = createActivityRecord(task);
        activity.setVisibleRequested(true);
        // Skip manipulate the SurfaceControl.
        doNothing().when(activity).setDropInputMode(anyInt());
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()));
        final TaskFragment embeddedTf = new TaskFragmentBuilder(mAtm)
                .setParentTask(task)
                .setOrganizer(organizer)
                .build();
        // TaskFragment with different bounds from Task.
        embeddedTf.setBounds(new Rect(0, 0, 1000, 1000));

        // Start states.
        transition.collect(activity);
        transition.collectExistenceChange(embeddedTf);

        // End states.
        activity.reparent(embeddedTf, POSITION_TOP);

        // Verify that both activity and TaskFragment are included.
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        assertTrue(Transition.containsChangeFor(embeddedTf, targets));
        assertTrue(Transition.containsChangeFor(activity, targets));
    }

    @Test
    public void testChangeSetBackgroundColor() {
        final Transition transition = createTestTransition(TRANSIT_CHANGE);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Test background color for Activity and embedded TaskFragment.
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()));
        final Task task = createTask(mDisplayContent);
        final TaskFragment embeddedTf = createTaskFragmentWithEmbeddedActivity(task, organizer);
        final ActivityRecord embeddedActivity = embeddedTf.getTopMostActivity();
        final ActivityRecord nonEmbeddedActivity = createActivityRecord(task);
        final ActivityManager.TaskDescription taskDescription =
                new ActivityManager.TaskDescription.Builder()
                        .setBackgroundColor(Color.YELLOW)
                        .build();
        taskDescription.setTopOpaqueBackgroundColor(Color.BLUE);
        task.setTaskDescription(taskDescription);

        // Start states:
        embeddedActivity.setVisibleRequested(true);
        nonEmbeddedActivity.setVisibleRequested(false);
        changes.put(embeddedTf, new Transition.ChangeInfo(embeddedTf));
        changes.put(nonEmbeddedActivity, new Transition.ChangeInfo(nonEmbeddedActivity));
        // End states:
        embeddedActivity.setVisibleRequested(false);
        nonEmbeddedActivity.setVisibleRequested(true);

        participants.add(embeddedTf);
        participants.add(nonEmbeddedActivity);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(transition.mType,
                0 /* flags */, targets, mMockT);

        // Background color should be set on both Activity and embedded TaskFragment.
        // It should use the top opaque background color.
        final int expectedBackgroundColor = ColorUtils.setAlphaComponent(Color.BLUE, 255);
        assertEquals(2, info.getChanges().size());
        assertEquals(expectedBackgroundColor, info.getChanges().get(0).getBackgroundColor());
        assertEquals(expectedBackgroundColor, info.getChanges().get(1).getBackgroundColor());
    }

    @Test
    public void testChangeSetBackgroundColor_fallback() {
        final Transition transition = createTestTransition(TRANSIT_CHANGE);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Test background color for Activity and embedded TaskFragment.
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()));
        final Task task = createTask(mDisplayContent);
        final TaskFragment embeddedTf = createTaskFragmentWithEmbeddedActivity(task, organizer);
        final ActivityRecord embeddedActivity = embeddedTf.getTopMostActivity();
        final ActivityRecord nonEmbeddedActivity = createActivityRecord(task);
        final ActivityManager.TaskDescription taskDescription =
                new ActivityManager.TaskDescription.Builder()
                        .setBackgroundColor(Color.YELLOW)
                        .build();
        // Do not set top opaque background color, should fall back to background color.
        task.setTaskDescription(taskDescription);

        // Start states:
        embeddedActivity.setVisibleRequested(true);
        nonEmbeddedActivity.setVisibleRequested(false);
        changes.put(embeddedTf, new Transition.ChangeInfo(embeddedTf));
        changes.put(nonEmbeddedActivity, new Transition.ChangeInfo(nonEmbeddedActivity));
        // End states:
        embeddedActivity.setVisibleRequested(false);
        nonEmbeddedActivity.setVisibleRequested(true);

        participants.add(embeddedTf);
        participants.add(nonEmbeddedActivity);
        final ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        final TransitionInfo info = Transition.calculateTransitionInfo(transition.mType,
                0 /* flags */, targets, mMockT);

        // Background color should be set on both Activity and embedded TaskFragment.
        // It should use the fallback background color since top opaque is not set.
        final int expectedBackgroundColor = ColorUtils.setAlphaComponent(Color.YELLOW, 255);
        assertEquals(2, info.getChanges().size());
        assertEquals(expectedBackgroundColor, info.getChanges().get(0).getBackgroundColor());
        assertEquals(expectedBackgroundColor, info.getChanges().get(1).getBackgroundColor());
    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_fromStyleAnimOptions() {
        ActivityRecord r = initializeOverrideAnimationOptionsTest();
        TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeCommonAnimOptions("testPackage");
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertNull("Task change's AnimationOptions must not be overridden.",
                taskChange.getAnimationOptions());
        assertNull("Embedded TF change's AnimationOptions must not be overridden.",
                embeddedTfChange.getAnimationOptions());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_sceneAnimOptions_fillParentTF() {
        ActivityRecord r = initializeOverrideAnimationOptionsTest(
                true /* fillParentTaskFragment */);
        TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeSceneTransitionAnimOptions();
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertEquals("Task change's AnimationOptions must be overridden.",
                options, taskChange.getAnimationOptions());
        assertEquals(
                "Fill-parent embedded TF change's AnimationOptions must be overridden.",
                options, embeddedTfChange.getAnimationOptions());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_sceneAnimOptions_nonFillParentTF() {
        ActivityRecord r = initializeOverrideAnimationOptionsTest(
                false /* fillParentTaskFragment */);
        TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeSceneTransitionAnimOptions();
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertEquals("Task change's AnimationOptions must be overridden.",
                options, taskChange.getAnimationOptions());
        assertNull(
                "Non-fill-parent embedded TF change's AnimationOptions must not be overridden.",
                embeddedTfChange.getAnimationOptions());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_crossProfileAnimOptions() {
        ActivityRecord r = initializeOverrideAnimationOptionsTest();
        TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeCrossProfileAnimOptions();
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);
        activityChange.setMode(TRANSIT_OPEN);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertNull("Task change's AnimationOptions must not be overridden.",
                taskChange.getAnimationOptions());
        assertNull("Embedded TF change's AnimationOptions must not be overridden.",
                embeddedTfChange.getAnimationOptions());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
        assertTrue(activityChange.hasFlags(FLAG_CROSS_PROFILE_OWNER_THUMBNAIL));
    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_customAnimOptions() {
        final ActivityRecord r = initializeOverrideAnimationOptionsTest();
        final TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeCustomAnimOptions("testPackage", Resources.ID_NULL,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        false /* overrideTaskTransition */);
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);
        final int expectedBackgroundColor = Color.GREEN;
        mTransition.setOverrideBackgroundColor(expectedBackgroundColor);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertNull("Task change's AnimationOptions must not be overridden.",
                taskChange.getAnimationOptions());
        assertEquals("Embedded TF change's AnimationOptions must be overridden.",
                options, embeddedTfChange.getAnimationOptions());
        assertEquals("Embedded TF change's background color must not be overridden.",
                0, embeddedTfChange.getBackgroundColor());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
        assertEquals("Activity change's background color must be overridden.",
                expectedBackgroundColor, activityChange.getBackgroundColor());

    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_haveTaskFragmentAnimParams() {
        final ActivityRecord r = initializeOverrideAnimationOptionsTest();

        final TaskFragment embeddedTf = mTransition.mTargets.get(2).mContainer.asTaskFragment();
        embeddedTf.setAnimationParams(new TaskFragmentAnimationParams.Builder()
                .setAnimationBackgroundColor(Color.RED)
                .setOpenAnimationResId(0x12345678)
                .build());

        final TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeCustomAnimOptions("testPackage", Resources.ID_NULL,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        false /* overrideTaskTransition */);
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);
        final int expectedBackgroundColor = Color.GREEN;
        mTransition.setOverrideBackgroundColor(expectedBackgroundColor);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);

        final int expectedColor = embeddedTf.getAnimationParams().getAnimationBackgroundColor();
        embeddedTfChange.setBackgroundColor(expectedColor);
        final TransitionInfo.AnimationOptions expectedOptions = TransitionInfo.AnimationOptions
                .makeCustomAnimOptions("testPackage", 0x12345678,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        false /* overrideTaskTransition */);
        embeddedTfChange.setAnimationOptions(expectedOptions);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertNull("Task change's AnimationOptions must not be overridden.",
                taskChange.getAnimationOptions());
        assertEquals("Embedded TF change's AnimationOptions must be overridden.",
                expectedOptions, embeddedTfChange.getAnimationOptions());
        assertEquals("Embedded TF change's background color must not be overridden.",
                expectedColor, embeddedTfChange.getBackgroundColor());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
        assertEquals("Activity change's background color must be overridden.",
                expectedBackgroundColor, activityChange.getBackgroundColor());
    }

    @Test
    public void testOverrideAnimationOptionsToInfoIfNecessary_customAnimOptionsWithTaskOverride() {
        final ActivityRecord r = initializeOverrideAnimationOptionsTest();
        final TransitionInfo.AnimationOptions options = TransitionInfo.AnimationOptions
                .makeCustomAnimOptions("testPackage", Resources.ID_NULL,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        TransitionInfo.AnimationOptions.DEFAULT_ANIMATION_RESOURCES_ID,
                        true /* overrideTaskTransition */);
        mTransition.setOverrideAnimation(options, r, null /* startCallback */,
                null /* finishCallback */);
        final int expectedBackgroundColor = Color.GREEN;
        mTransition.setOverrideBackgroundColor(expectedBackgroundColor);

        mTransition.overrideAnimationOptionsToInfoIfNecessary(mInfo);

        final TransitionInfo.Change displayChange = mInfo.getChanges().get(0);
        final TransitionInfo.Change taskChange = mInfo.getChanges().get(1);
        final TransitionInfo.Change embeddedTfChange = mInfo.getChanges().get(2);
        final TransitionInfo.Change activityChange = mInfo.getChanges().get(3);

        assertNull("Display change's AnimationOptions must not be overridden.",
                displayChange.getAnimationOptions());
        assertEquals("Task change's AnimationOptions must be overridden.",
                options, taskChange.getAnimationOptions());
        assertEquals("Task change's background color must be overridden.",
                expectedBackgroundColor, taskChange.getBackgroundColor());
        assertEquals("Embedded TF change's AnimationOptions must be overridden.",
                options, embeddedTfChange.getAnimationOptions());
        assertEquals("Embedded TF change's background color must be overridden.",
                0, embeddedTfChange.getBackgroundColor());
        assertEquals("Activity change's AnimationOptions must be overridden.",
                options, activityChange.getAnimationOptions());
        assertEquals("Activity change's background color must be overridden.",
                expectedBackgroundColor, activityChange.getBackgroundColor());
    }

    private ActivityRecord initializeOverrideAnimationOptionsTest() {
        return initializeOverrideAnimationOptionsTest(true /* fillParentTaskFragment */);
    }

    private ActivityRecord initializeOverrideAnimationOptionsTest(boolean fillParentTaskFragment) {
        mTransition = createTestTransition(TRANSIT_OPEN);

        // Test set AnimationOptions for Activity and Task.
        final Task task = createTask(mDisplayContent);
        // Create an embedded TaskFragment.
        final TaskFragmentOrganizer organizer = new TaskFragmentOrganizer(Runnable::run);
        registerTaskFragmentOrganizer(
                ITaskFragmentOrganizer.Stub.asInterface(organizer.getOrganizerToken().asBinder()));
        final TaskFragment embeddedTf = createTaskFragmentWithEmbeddedActivity(task, organizer);
        final ActivityRecord nonEmbeddedActivity = createActivityRecord(task);
        mWm.mCurrentUserId = nonEmbeddedActivity.mUserId;

        mTransition.mTargets = new ArrayList<>();
        mTransition.mTargets.add(new Transition.ChangeInfo(mDisplayContent));
        mTransition.mTargets.add(new Transition.ChangeInfo(task));
        mTransition.mTargets.add(new Transition.ChangeInfo(embeddedTf));
        mTransition.mTargets.add(new Transition.ChangeInfo(nonEmbeddedActivity));

        mInfo = new TransitionInfo(TRANSIT_OPEN, 0 /* flags */);
        mInfo.addChange(new TransitionInfo.Change(mDisplayContent.mRemoteToken
                .toWindowContainerToken(), mDisplayContent.getAnimationLeash()));
        mInfo.addChange(new TransitionInfo.Change(task.mRemoteToken.toWindowContainerToken(),
                task.getAnimationLeash()));
        final TransitionInfo.Change embeddedTfChange =
                new TransitionInfo.Change(embeddedTf.mRemoteToken.toWindowContainerToken(),
                        embeddedTf.getAnimationLeash());
        if (fillParentTaskFragment) {
            embeddedTfChange.setFlags(FLAG_FILLS_TASK);
        }
        mInfo.addChange(embeddedTfChange);
        mInfo.addChange(new TransitionInfo.Change(null /* container */,
                nonEmbeddedActivity.getAnimationLeash()));
        return nonEmbeddedActivity;
    }

    @Test
    public void testTransitionVisibleChange() {
        registerTestTransitionPlayer();
        final ActivityRecord app = createActivityRecord(
                mDisplayContent, WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD);
        final Transition transition = new Transition(TRANSIT_OPEN, 0 /* flags */,
                app.mTransitionController, mWm.mSyncEngine);
        app.mTransitionController.moveToCollecting(transition);
        mWm.mSyncEngine.setSyncMethod(transition.getSyncId(), BLASTSyncEngine.METHOD_NONE);
        final ArrayList<WindowContainer> freezeCalls = new ArrayList<>();
        transition.setContainerFreezer(new Transition.IContainerFreezer() {
            @Override
            public boolean freeze(@NonNull WindowContainer wc, @NonNull Rect bounds) {
                freezeCalls.add(wc);
                return true;
            }

            @Override
            public void cleanUp(SurfaceControl.Transaction t) {
            }
        });
        assertEquals(WindowAnimator.PENDING_STATE_NONE, mWm.mAnimator.mPendingState);
        app.startAnimation(app.getPendingTransaction(), mock(AnimationAdapter.class),
                false /* hidden */, SurfaceAnimator.ANIMATION_TYPE_WINDOW_ANIMATION);
        assertEquals(WindowAnimator.PENDING_STATE_HAS_CHANGES, mWm.mAnimator.mPendingState);

        final Task task = app.getTask();
        transition.collect(task);
        assertEquals(WindowAnimator.PENDING_STATE_NEED_APPLY, mWm.mAnimator.mPendingState);
        final Rect bounds = new Rect(task.getBounds());
        Configuration c = new Configuration(task.getRequestedOverrideConfiguration());
        bounds.inset(10, 10);
        c.windowConfiguration.setBounds(bounds);
        task.onRequestedOverrideConfigurationChanged(c);
        assertTrue(freezeCalls.contains(task));

        transition.start();
        mWm.mSyncEngine.abort(transition.getSyncId());
        assertEquals(WindowAnimator.PENDING_STATE_NONE, mWm.mAnimator.mPendingState);
    }

    @Test
    public void testDeferTransitionReady_deferStartedTransition() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        transition.setAllReady();
        transition.start();

        assertTrue(mSyncEngine.isReady(transition.getSyncId()));

        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        transition.mReadyTracker.add(testCondition);

        // Both transition ready tracker and sync engine should be deferred.
        assertFalse(transition.allReady());
        assertFalse(mSyncEngine.isReady(transition.getSyncId()));

        testCondition.meet();

        assertTrue(transition.allReady());
        assertTrue(mSyncEngine.isReady(transition.getSyncId()));
    }

    @Test
    public void testVisibleChange_snapshot() {
        registerTestTransitionPlayer();
        final ActivityRecord app = createActivityRecord(
                mDisplayContent, WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD);
        final Transition transition = new Transition(TRANSIT_CHANGE, 0 /* flags */,
                app.mTransitionController, mWm.mSyncEngine);
        app.mTransitionController.moveToCollecting(transition);
        mWm.mSyncEngine.setSyncMethod(transition.getSyncId(), BLASTSyncEngine.METHOD_NONE);
        final SurfaceControl mockSnapshot = mock(SurfaceControl.class);
        transition.setContainerFreezer(new Transition.IContainerFreezer() {
            @Override
            public boolean freeze(@NonNull WindowContainer wc, @NonNull Rect bounds) {
                Objects.requireNonNull(transition.mChanges.get(wc)).mSnapshot = mockSnapshot;
                return true;
            }

            @Override
            public void cleanUp(SurfaceControl.Transaction t) {
            }
        });
        final Task task = app.getTask();
        transition.collect(task);
        assertNull(transition.mChanges.get(task).mSnapshot);
        final Rect bounds = new Rect(task.getBounds());
        Configuration c = new Configuration(task.getRequestedOverrideConfiguration());
        bounds.inset(10, 10);
        c.windowConfiguration.setBounds(bounds);
        task.onRequestedOverrideConfigurationChanged(c);

        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                transition.mParticipants, transition.mChanges);
        TransitionInfo info = Transition.calculateTransitionInfo(
                TRANSIT_CHANGE, 0, targets, mMockT);
        assertEquals(mockSnapshot,
                info.getChange(task.mRemoteToken.toWindowContainerToken()).getSnapshot());
        transition.abort();
    }

    @Test
    public void testCollectReparentChange() {
        registerTestTransitionPlayer();

        // Reparent activity in transition.
        final Task lastParent = createTask(mDisplayContent);
        final Task newParent = createTask(mDisplayContent);
        final ActivityRecord activity = createActivityRecord(lastParent);
        doReturn(true).when(lastParent).shouldRemoveSelfOnLastChildRemoval();
        doNothing().when(activity).setDropInputMode(anyInt());
        activity.setVisibleRequested(true);

        final Transition transition = new Transition(TRANSIT_CHANGE, 0 /* flags */,
                activity.mTransitionController, mWm.mSyncEngine);
        activity.mTransitionController.moveToCollecting(transition);
        transition.collect(activity);
        activity.reparent(newParent, POSITION_TOP);

        // ChangeInfo#mCommonAncestor should be set after reparent.
        final Transition.ChangeInfo change = transition.mChanges.get(activity);
        assertEquals(newParent.getDisplayArea(), change.mCommonAncestor);

        // WindowContainer#onDisplayChanged should collect the moved task.
        final DisplayContent newDisplay = createNewDisplay();
        newParent.reparent(newDisplay.getDefaultTaskDisplayArea(), true /* onTop */);
        assertTrue(transition.mParticipants.contains(newParent));
    }

    @Test
    public void testMoveTaskToTopWhileVisible() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Start with taskB on top and taskA on bottom but both visible.
        final Task rootTaskA = createTask(mDisplayContent);
        final Task leafTaskA = createTaskInRootTask(rootTaskA, 0 /* userId */);
        final Task taskB = createTask(mDisplayContent);
        leafTaskA.setVisibleRequested(true);
        taskB.setVisibleRequested(true);
        // manually collect since this is a test transition and not known by transitionController.
        transition.collect(leafTaskA);
        rootTaskA.moveToFront("test", leafTaskA);

        // Test has order changes, a shallow check of order changes
        assertTrue(transition.hasOrderChanges());

        // All the tasks were already visible, so there shouldn't be any changes
        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        assertTrue(targets.isEmpty());

        // After collecting order changes, it should recognize that a task moved to top.
        transition.collectOrderChanges(true);
        targets = Transition.calculateTargets(participants, changes);
        assertEquals(1, targets.size());
        // rootTaskA and leafTaskA are in changes.
        assertNotNull(changes.get(leafTaskA));
        assertNotNull(changes.get(rootTaskA));

        // Make sure the flag is set
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);
        assertTrue((info.getChanges().get(0).getFlags() & TransitionInfo.FLAG_MOVED_TO_TOP) != 0);
        assertEquals(TRANSIT_CHANGE, info.getChanges().get(0).getMode());
    }

    @Test
    public void testMoveTaskToTopWhileLeafNotVisible() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Start with taskB on top and taskA on bottom but both visible.
        final Task rootTaskA = createTask(mDisplayContent);
        final Task leafTaskA = createTaskInRootTask(rootTaskA, 0 /* userId */);
        final Task taskB = createTask(mDisplayContent);
        // Set leafTaskA not visible.
        leafTaskA.setVisibleRequested(false);
        rootTaskA.setVisibleRequested(true);
        taskB.setVisibleRequested(true);
        // manually collect since this is a test transition and not known by transitionController.
        transition.collect(rootTaskA);
        rootTaskA.moveToFront("test");

        // Test has order changes, a shallow check of order changes
        assertTrue(transition.hasOrderChanges());

        // All the tasks were already visible, so there shouldn't be any changes
        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        assertTrue(targets.isEmpty());

        // After collecting order changes, it should recognize that a task moved to top.
        transition.collectOrderChanges(true);
        targets = Transition.calculateTargets(participants, changes);
        assertEquals(1, targets.size());
        // leafTaskA is not in changes as it is not visible.
        assertNull(changes.get(leafTaskA));
        assertNotNull(changes.get(rootTaskA));

        // Make sure the flag is set
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);
        assertTrue((info.getChanges().get(0).getFlags() & TransitionInfo.FLAG_MOVED_TO_TOP) != 0);
        assertEquals(TRANSIT_CHANGE, info.getChanges().get(0).getMode());
    }

    @Test
    public void testMoveTaskToTopWhileNotVisible() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Start with taskB on top and taskA on bottom but only taskB visible.
        final Task rootTaskA = createTask(mDisplayContent);
        final Task leafTaskA = createTaskInRootTask(rootTaskA, 0 /* userId */);
        final Task taskB = createTask(mDisplayContent);
        // Set rootTaskA not visible.
        rootTaskA.setVisibleRequested(false);
        taskB.setVisibleRequested(true);
        // manually collect since this is a test transition and not known by transitionController.
        transition.collect(rootTaskA);
        rootTaskA.moveToFront("test");

        // Test has order changes, a shallow check of order changes
        assertFalse(transition.hasOrderChanges());

        // All the tasks were already visible, so there shouldn't be any changes
        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        assertTrue(targets.isEmpty());

        // After collecting order changes, it should recognize that no task moved to top.
        transition.collectOrderChanges(true);
        targets = Transition.calculateTargets(participants, changes);
        assertTrue(targets.isEmpty());
        // leafTaskA is not in changes as it is not visible.
        assertNull(changes.get(leafTaskA));
        assertNotNull(changes.get(rootTaskA));
        assertFalse((changes.get(rootTaskA).mFlags
                & Transition.ChangeInfo.FLAG_CHANGE_MOVED_TO_TOP) != 0);

        // Make sure the flag is set
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);
        assertTrue(info.getChanges().isEmpty());
    }

    @Test
    public void testMoveDisplayToTop() {
        // Set up two displays, each of which has a task.
        DisplayContent otherDisplay = createNewDisplay();
        final Consumer<DisplayContent> setUpTask = (DisplayContent dc) -> {
            final Task task = createTask(dc);
            final ActivityRecord act = createActivityRecord(task);
            final TestWindowState win = createWindowState(
                    new WindowManager.LayoutParams(TYPE_BASE_APPLICATION), act);
            act.addWindow(win);
            act.setVisibleRequested(true);
        };
        setUpTask.accept(mDisplayContent);
        setUpTask.accept(otherDisplay);
        mWm.updateFocusedWindowLocked(UPDATE_FOCUS_NORMAL, true /* updateImWindows */);

        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, Transition.ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        // Emulate WindowManagerService#moveDisplayToTopInternal().
        transition.recordTaskOrder(mDefaultDisplay);
        mDefaultDisplay.getParent().positionChildAt(WindowContainer.POSITION_TOP,
                mDefaultDisplay, true /* includingParents */);
        mWm.updateFocusedWindowLocked(UPDATE_FOCUS_NORMAL, true /* updateImWindows */);
        transition.setReady(mDefaultDisplay, true /* ready */);

        // Test has order changes, a shallow check of order changes.
        assertTrue(transition.hasOrderChanges());

        // We just moved a display to top, so there shouldn't be any changes.
        ArrayList<Transition.ChangeInfo> targets = Transition.calculateTargets(
                participants, changes);
        assertTrue(targets.isEmpty());

        // After collecting order changes, the task on the newly focused display should be
        // considered to get moved to top.
        transition.collectOrderChanges(true);
        targets = Transition.calculateTargets(participants, changes);
        assertEquals(1, targets.size());

        // Make sure the flag is set
        final TransitionInfo info = Transition.calculateTransitionInfo(
                transition.mType, 0 /* flags */, targets, mMockT);
        assertTrue((info.getChanges().get(0).getFlags() & TransitionInfo.FLAG_MOVED_TO_TOP) != 0);
        assertEquals(TRANSIT_CHANGE, info.getChanges().get(0).getMode());
    }

    private class OrderChangeTestSetup {
        final TransitionController mController;
        final TestTransitionPlayer mPlayer;
        final Transition mTransitA;
        final Transition mTransitB;

        OrderChangeTestSetup() {
            mController = mAtm.getTransitionController();
            mPlayer = registerTestTransitionPlayer();
            mController.setSyncEngine(mWm.mSyncEngine);

            mTransitA = createTestTransition(TRANSIT_OPEN, mController);
            mTransitA.mParallelCollectType = Transition.PARALLEL_TYPE_MUTUAL;
            mTransitB = createTestTransition(TRANSIT_OPEN, mController);
            mTransitB.mParallelCollectType = Transition.PARALLEL_TYPE_MUTUAL;
        }

        void startParallelCollect(boolean activityLevelFirst) {
            // Start with taskB on top and taskA on bottom but both visible.
            final Task taskA = createTask(mDisplayContent);
            taskA.setVisibleRequested(true);
            final ActivityRecord actA = createActivityRecord(taskA);
            final TestWindowState winA = createWindowState(
                    new WindowManager.LayoutParams(TYPE_BASE_APPLICATION), actA);
            actA.addWindow(winA);
            final ActivityRecord actB = createActivityRecord(taskA);
            final TestWindowState winB = createWindowState(
                    new WindowManager.LayoutParams(TYPE_BASE_APPLICATION), actB);
            actB.addWindow(winB);

            final Task taskB = createTask(mDisplayContent);
            actA.setVisibleRequested(true);
            actB.setVisibleRequested(false);
            taskB.setVisibleRequested(true);
            assertTrue(actA.isAttached());

            final Consumer<Boolean> startAndCollectA = (doReady) -> {
                mController.startCollectOrQueue(mTransitA, (deferred) -> {
                });

                // Collect activity-level change into A
                mTransitA.collect(actA);
                actA.setVisibleRequested(false);
                winA.onSyncFinishedDrawing();
                mTransitA.collect(actB);
                actB.setVisibleRequested(true);
                winB.onSyncFinishedDrawing();
                mTransitA.start();
                if (doReady) {
                    mTransitA.setReady(mDisplayContent, true);
                }
            };
            final Consumer<Boolean> startAndCollectB = (doReady) -> {
                mController.startCollectOrQueue(mTransitB, (deferred) -> {
                });
                mTransitB.collect(taskA);
                taskA.moveToFront("test");
                mTransitB.start();
                if (doReady) {
                    mTransitB.setReady(mDisplayContent, true);
                }
            };

            if (activityLevelFirst) {
                startAndCollectA.accept(true);
                startAndCollectB.accept(false);
            } else {
                startAndCollectB.accept(true);
                startAndCollectA.accept(false);
            }
        }
    }

    @Test
    public void testMoveToTopStartAfterReadyAfterParallel() {
        // Start collect activity-only transit A
        // Start collect task transit B in parallel
        // finish A first -> should not include order change from B.
        final OrderChangeTestSetup setup = new OrderChangeTestSetup();
        setup.startParallelCollect(true /* activity first */);

        mWm.mSyncEngine.tryFinishForTest(setup.mTransitA.getSyncId());
        waitUntilHandlersIdle();
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            assertNull(setup.mPlayer.mLastReady.getChanges().get(i).getTaskInfo());
        }

        setup.mTransitB.setAllReady();
        mWm.mSyncEngine.tryFinishForTest(setup.mTransitB.getSyncId());
        waitUntilHandlersIdle();
        boolean hasOrderChange = false;
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            final TransitionInfo.Change chg = setup.mPlayer.mLastReady.getChanges().get(i);
            if (chg.getTaskInfo() == null) continue;
            hasOrderChange = hasOrderChange || (chg.getFlags() & FLAG_MOVED_TO_TOP) != 0;
        }
        assertTrue(hasOrderChange);
    }

    @Test
    public void testMoveToTopStartAfterReadyBeforeParallel() {
        // Start collect activity-only transit A
        // Start collect task transit B in parallel
        // finish B first -> should include order change
        // then finish A -> should NOT include order change.
        final OrderChangeTestSetup setup = new OrderChangeTestSetup();
        setup.startParallelCollect(true /* activity first */);
        // Make it unready now so that it doesn't get dequeued automatically.
        setup.mTransitA.setReady(mDisplayContent, false);

        // Make task change ready first
        setup.mTransitB.setAllReady();
        mWm.mSyncEngine.tryFinishForTest(setup.mTransitB.getSyncId());
        waitUntilHandlersIdle();
        boolean hasOrderChange = false;
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            final TransitionInfo.Change chg = setup.mPlayer.mLastReady.getChanges().get(i);
            if (chg.getTaskInfo() == null) continue;
            hasOrderChange = hasOrderChange || (chg.getFlags() & FLAG_MOVED_TO_TOP) != 0;
        }
        assertTrue(hasOrderChange);

        setup.mTransitA.setAllReady();
        mWm.mSyncEngine.tryFinishForTest(setup.mTransitA.getSyncId());
        waitUntilHandlersIdle();
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            assertNull(setup.mPlayer.mLastReady.getChanges().get(i).getTaskInfo());
        }
    }

    @Test
    public void testMoveToTopStartBeforeReadyAfterParallel() {
        // Start collect task transit B
        // Start collect activity-only transit A in parallel
        // finish A first -> should not include order change from B.
        final OrderChangeTestSetup setup = new OrderChangeTestSetup();
        setup.startParallelCollect(false /* activity first */);
        // Make B unready now so that it doesn't get dequeued automatically.
        setup.mTransitB.setReady(mDisplayContent, false);

        setup.mTransitA.setAllReady();
        mWm.mSyncEngine.tryFinishForTest(setup.mTransitA.getSyncId());
        waitUntilHandlersIdle();
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            assertNull(setup.mPlayer.mLastReady.getChanges().get(i).getTaskInfo());
        }

        setup.mTransitB.setAllReady();
        mWm.mSyncEngine.tryFinishForTest(setup.mTransitB.getSyncId());
        waitUntilHandlersIdle();
        boolean hasOrderChange = false;
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            final TransitionInfo.Change chg = setup.mPlayer.mLastReady.getChanges().get(i);
            if (chg.getTaskInfo() == null) continue;
            hasOrderChange = hasOrderChange || (chg.getFlags() & FLAG_MOVED_TO_TOP) != 0;
        }
        assertTrue(hasOrderChange);
    }

    @Test
    public void testMoveToTopStartBeforeReadyBeforeParallel() {
        // Start collect task transit B
        // Start collect activity-only transit A in parallel
        // finish B first -> should include order change
        // then finish A -> should NOT include order change.
        final OrderChangeTestSetup setup = new OrderChangeTestSetup();
        setup.startParallelCollect(false /* activity first */);

        mWm.mSyncEngine.tryFinishForTest(setup.mTransitB.getSyncId());
        waitUntilHandlersIdle();
        boolean hasOrderChange = false;
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            final TransitionInfo.Change chg = setup.mPlayer.mLastReady.getChanges().get(i);
            if (chg.getTaskInfo() == null) continue;
            hasOrderChange = hasOrderChange || (chg.getFlags() & FLAG_MOVED_TO_TOP) != 0;
        }
        assertTrue(hasOrderChange);

        setup.mTransitA.setAllReady();
        mWm.mSyncEngine.tryFinishForTest(setup.mTransitA.getSyncId());
        waitUntilHandlersIdle();
        for (int i = 0; i < setup.mPlayer.mLastReady.getChanges().size(); ++i) {
            assertNull(setup.mPlayer.mLastReady.getChanges().get(i).getTaskInfo());
        }
    }

    @Test
    public void testQueueStartCollect() {
        final TransitionController controller = mAtm.getTransitionController();
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);

        final Transition transitA = createTestTransition(TRANSIT_OPEN, controller);
        final Transition transitB = createTestTransition(TRANSIT_OPEN, controller);
        final Transition transitC = createTestTransition(TRANSIT_OPEN, controller);

        final boolean[] onStartA = new boolean[]{false, false};
        final boolean[] onStartB = new boolean[]{false, false};
        controller.startCollectOrQueue(transitA, (deferred) -> {
            onStartA[0] = true;
            onStartA[1] = deferred;
        });
        controller.startCollectOrQueue(transitB, (deferred) -> {
            onStartB[0] = true;
            onStartB[1] = deferred;
        });
        waitUntilHandlersIdle();

        assertTrue(onStartA[0]);
        assertFalse(onStartA[1]);
        assertTrue(transitA.isCollecting());

        // B should be queued, so no calls yet
        assertFalse(onStartB[0]);
        assertTrue(transitB.isPending());

        // finish collecting A
        transitA.start();
        transitA.setAllReady();
        mSyncEngine.tryFinishForTest(transitA.getSyncId());
        waitUntilHandlersIdle();

        assertTrue(transitA.isPlaying());
        assertTrue(transitB.isCollecting());
        assertTrue(onStartB[0]);
        // Should receive deferred = true
        assertTrue(onStartB[1]);

        // finish collecting B
        transitB.start();
        transitB.setAllReady();
        mSyncEngine.tryFinishForTest(transitB.getSyncId());
        assertTrue(transitB.isPlaying());

        // Now we should be able to start collecting directly a new transition
        final boolean[] onStartC = new boolean[]{false, false};
        controller.startCollectOrQueue(transitC, (deferred) -> {
            onStartC[0] = true;
            onStartC[1] = deferred;
        });
        waitUntilHandlersIdle();
        assertTrue(onStartC[0]);
        assertFalse(onStartC[1]);
        assertTrue(transitC.isCollecting());
    }

    @Test
    public void testQueueWithLegacy() {
        final TransitionController controller = mAtm.getTransitionController();
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);

        final Transition transitA = createTestTransition(TRANSIT_OPEN, controller);
        final Transition transitB = createTestTransition(TRANSIT_OPEN, controller);

        controller.startCollectOrQueue(transitA, (deferred) -> {});

        BLASTSyncEngine.SyncGroup legacySync = mSyncEngine.prepareSyncSet(
                mock(BLASTSyncEngine.TransactionReadyListener.class), "test");
        final boolean[] applyLegacy = new boolean[2];
        controller.startLegacySyncOrQueue(legacySync, (deferred) -> {
            applyLegacy[0] = true;
            applyLegacy[1] = deferred;
        });
        assertFalse(applyLegacy[0]);
        waitUntilHandlersIdle();

        controller.startCollectOrQueue(transitB, (deferred) -> {});
        assertTrue(transitA.isCollecting());

        // finish collecting A
        tryFinishTransitionSyncSet(transitA);
        waitUntilHandlersIdle();

        assertTrue(transitA.isPlaying());
        // legacy sync should start now
        assertTrue(applyLegacy[0]);
        assertTrue(applyLegacy[1]);
        // transitB must wait
        assertTrue(transitB.isPending());

        // finish legacy sync
        mSyncEngine.setReady(legacySync.mSyncId);
        mSyncEngine.tryFinishForTest(legacySync.mSyncId);
        // transitioncontroller should be notified so it can start collecting B
        assertTrue(transitB.isCollecting());
    }

    @Test
    public void testQueueParallel() {
        final TransitionController controller = mAtm.getTransitionController();
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);

        final Transition transitA = createTestTransition(TRANSIT_OPEN, controller);
        transitA.mParallelCollectType = Transition.PARALLEL_TYPE_MUTUAL;
        final Transition transitB = createTestTransition(TRANSIT_OPEN, controller);
        transitB.mParallelCollectType = Transition.PARALLEL_TYPE_MUTUAL;
        final Transition transitC = createTestTransition(TRANSIT_OPEN, controller);
        transitC.mParallelCollectType = Transition.PARALLEL_TYPE_MUTUAL;
        final Transition transitSync = createTestTransition(TRANSIT_OPEN, controller);
        final Transition transitD = createTestTransition(TRANSIT_OPEN, controller);

        controller.startCollectOrQueue(transitA, (deferred) -> {});
        controller.startCollectOrQueue(transitB, (deferred) -> {});
        controller.startCollectOrQueue(transitC, (deferred) -> {});
        controller.startCollectOrQueue(transitSync, (deferred) -> {});
        controller.startCollectOrQueue(transitD, (deferred) -> {});

        assertTrue(transitA.isCollecting() && !transitA.isStarted());
        // We still serialize on readiness
        assertTrue(transitB.isPending());
        assertTrue(transitC.isPending());

        transitA.start();
        transitA.setAllReady();
        transitB.start();
        transitB.setAllReady();

        // A, B, and C should be collecting in parallel now.
        assertTrue(transitA.isStarted());
        assertTrue(transitB.isStarted());
        assertTrue(transitC.isCollecting() && !transitC.isStarted());

        transitC.start();
        transitC.setAllReady();

        assertTrue(transitA.isStarted());
        assertTrue(transitB.isStarted());
        assertTrue(transitC.isStarted());
        // Not parallel so should remain pending
        assertTrue(transitSync.isPending());
        // After Sync, so should also remain pending.
        assertTrue(transitD.isPending());
        // There should always be a collector, since Sync can't collect yet, C should remain.
        assertEquals(transitC, controller.getCollectingTransition());

        mSyncEngine.tryFinishForTest(transitB.getSyncId());

        // The other transitions should remain waiting.
        assertTrue(transitA.isStarted());
        assertTrue(transitB.isPlaying());
        assertTrue(transitC.isStarted());
        assertEquals(transitC, controller.getCollectingTransition());

        mSyncEngine.tryFinishForTest(transitC.getSyncId());
        assertTrue(transitA.isStarted());
        assertTrue(transitC.isPlaying());
        // The "collecting" one became ready, so the first "waiting" should move back to collecting.
        assertEquals(transitA, controller.getCollectingTransition());

        assertTrue(transitSync.isPending());
        assertTrue(transitD.isPending());
        mSyncEngine.tryFinishForTest(transitA.getSyncId());

        // Now all collectors are done, so sync can be pulled-off the queue.
        assertTrue(transitSync.isCollecting() && !transitSync.isStarted());
        transitSync.start();
        transitSync.setAllReady();
        // Since D can run in parallel, it should be pulled-off the queue.
        assertTrue(transitSync.isStarted());
        assertTrue(transitD.isPending());

        mSyncEngine.tryFinishForTest(transitSync.getSyncId());
        assertTrue(transitD.isCollecting());

        transitD.start();
        transitD.setAllReady();
        mSyncEngine.tryFinishForTest(transitD.getSyncId());

        // Now nothing should be collecting
        assertFalse(controller.isCollecting());
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_SYNC_COMMITTED_VISIBILITY_TO_TRANSITIONS)
    public void testOnTransitionCommitVisibility_updatesWaitingTransition() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true)
                .setVisible(false).build();
        final TransitionController controller = activity.mTransitionController;
        final Task task = activity.getTask();

        // Assume that T1 accidentally collects the invisible activity.
        final Transition transition1 = controller.createTransition(TRANSIT_CLOSE);
        transition1.collect(activity);
        transition1.setAllReady();
        transition1.start();

        final Transition.ChangeInfo activityChange =
                Objects.requireNonNull(transition1.mChanges.get(activity));
        final Transition.ChangeInfo taskChange =
                Objects.requireNonNull(transition1.mChanges.get(task));
        assertFalse("Initial start visibility must be false", activityChange.mVisible);
        assertFalse("Initial task start visibility must be false", taskChange.mVisible);

        // A parallel T2 moves T1 to mWaitingTransitions and collects the same activity.
        final Transition transition2 = new Transition(TRANSIT_OPEN, 0 /* flags */, controller,
                controller.mSyncEngine);
        transition2.mParallelCollectType = Transition.PARALLEL_TYPE_RECENTS;
        controller.startCollectOrQueue(transition2, (deferred) -> {});
        transition2.collect(activity);
        activity.setVisibleRequested(true);

        // T2 reaches readiness first and commits visible activities.
        transition2.onTransactionReady(transition2.getSyncId(), mTransaction);

        // Assert that waiting transition (T1) updated the visibility.
        assertTrue("Waiting transition must update activity to visible", activityChange.mVisible);
        assertTrue("Waiting transition must update task to visible", taskChange.mVisible);
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_SYNC_COMMITTED_VISIBILITY_TO_TRANSITIONS)
    public void testOnTransitionCommitVisibility_updatesCollectingTransition() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final TransitionController controller = activity.mTransitionController;
        final Task task = activity.getTask();

        // T1 begins collecting activity while requested visible.
        final Transition transition1 = controller.createTransition(TRANSIT_CLOSE);
        transition1.collect(activity);
        transition1.setAllReady();
        transition1.start();

        final Transition.ChangeInfo activityChange =
                Objects.requireNonNull(transition1.mChanges.get(activity));
        final Transition.ChangeInfo taskChange =
                Objects.requireNonNull(transition1.mChanges.get(task));
        assertTrue("Initial activity start visibility must be true", activityChange.mVisible);
        assertTrue("Initial task start visibility must be true", taskChange.mVisible);

        // Parallel T2 (Recents) starts, moving T1 to mWaitingTransitions.
        final Transition transition2 = new Transition(TRANSIT_TO_FRONT, 0 /* flags */, controller,
                controller.mSyncEngine);
        transition2.mParallelCollectType = Transition.PARALLEL_TYPE_RECENTS;
        controller.startCollectOrQueue(transition2, (deferred) -> {});
        assertTrue(controller.mWaitingTransitions.contains(transition1));

        // T2 collects the swiped-away activity, and app becomes requested invisible for Recents.
        transition2.collect(activity);
        activity.setVisibleRequested(false);

        // T2 doesn't wait for slow app drawing, becomes ready first, and moves to playing.
        // Moving T2 to playing pops T1 back from mWaitingTransitions to mCollectingTransition.
        transition2.onTransactionReady(transition2.getSyncId(), mTransaction);
        assertEquals("T1 must be restored to collecting transition when T2 plays",
                transition1, controller.getCollectingTransition());

        // Recents animation completes on Home, finishing transition and hiding the activity.
        transition2.finishTransition(ActionChain.testFinish(transition2));

        // Assert that the collecting transition (T1) updated the changes to invisible.
        assertFalse("Collecting transition (T1) must update activity to invisible",
                activityChange.mVisible);
        assertFalse("Collecting transition (T1) must update task to invisible",
                taskChange.mVisible);
    }

    @Test
    public void testDeferredMoveTaskToBack() {
        final ActivityRecord activity = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Task task = activity.getTask();
        registerTestTransitionPlayer();
        final TransitionController controller = mWm.mRoot.mTransitionController;
        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);
        final Transition transition = createTestTransition(TRANSIT_CHANGE, controller);
        controller.moveToCollecting(transition);
        task.moveTaskToBack(task);
        // Actual action will be deferred by current transition.
        verify(task, never()).moveToBack(any(), any());

        tryFinishTransitionSyncSet(transition);
        waitUntilHandlersIdle();
        // Continue to move task to back after the transition is done.
        verify(task).moveToBack(any(), any());
        final Transition moveBackTransition = controller.getCollectingTransition();
        assertNotNull(moveBackTransition);
        moveBackTransition.abort();

        // The move-to-back can be collected in to a collecting OPEN transition.
        clearInvocations(task);
        final Transition transition2 = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition2);
        task.moveTaskToBack(task);
        verify(task).moveToBack(any(), any());
    }

    @Test
    public void testNoSyncFlagIfOneTrack() {
        final TransitionController controller = mAtm.getTransitionController();
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);

        final Transition transitA = createTestTransition(TRANSIT_OPEN, controller);
        final Transition transitB = createTestTransition(TRANSIT_OPEN, controller);
        final Transition transitC = createTestTransition(TRANSIT_OPEN, controller);

        controller.startCollectOrQueue(transitA, (deferred) -> {});
        controller.startCollectOrQueue(transitB, (deferred) -> {});
        controller.startCollectOrQueue(transitC, (deferred) -> {});

        // Verify that, as-long as there is <= 1 track, we won't get a SYNC flag
        tryFinishTransitionSyncSet(transitA);
        assertTrue((player.mLastReady.getFlags() & FLAG_SYNC) == 0);
        tryFinishTransitionSyncSet(transitB);
        assertTrue((player.mLastReady.getFlags() & FLAG_SYNC) == 0);
        tryFinishTransitionSyncSet(transitC);
        assertTrue((player.mLastReady.getFlags() & FLAG_SYNC) == 0);
    }

    @Test
    public void testTransitionsTriggerPerformanceHints() {
        final var session = new SystemPerformanceHinter.HighPerfSession[1];
        final SystemPerformanceHinter perfHinter = mWm.mSystemPerformanceHinter;
        spyOn(perfHinter);
        doAnswer(invocation -> {
            session[0] = (SystemPerformanceHinter.HighPerfSession) invocation.callRealMethod();
            spyOn(session[0]);
            return session[0];
        }).when(perfHinter).createSession(anyInt(), anyInt(), anyString());
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final ActivityRecord app = new ActivityBuilder(mAtm).setCreateTask(true).build();
        final Transition transitA = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transitA);
        transitA.collectExistenceChange(app);
        controller.requestStartTransition(transitA, app.getTask(),
                null /* remoteTransition */, null /* displayChange */);
        player.start();

        verify(mDisplayContent).enableHighPerfTransition(true);
        verify(session[0]).start();

        player.finish();
        verify(mDisplayContent).enableHighPerfTransition(false);
        verify(session[0]).close();
    }

    @Test
    public void testDisplayTransitionCollectingNotStarted_queuedNonDisplayTransitionWillBeNoOp() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Transition displayTransition = createTestTransition(TRANSIT_CHANGE, controller);
        controller.moveToCollecting(displayTransition);
        displayTransition.collect(mDefaultDisplay);

        final OnStartCollect openAppCollectStartedCallback = mock(OnStartCollect.class);
        final Transition queuedTransition = createTestTransition(TRANSIT_OPEN, controller);
        controller.startCollectOrQueueExternal(queuedTransition, openAppCollectStartedCallback,
                true /* noopDuringDisplayChange */);

        // Finish display transition
        final List<DisplayChange> displayChanges = new ArrayList<>();
        displayChanges.add(new DisplayChange(mDefaultDisplay.mDisplayId));
        controller.requestStartTransition(displayTransition, /* startTask= */ null,
                /* remoteTransition= */ null,
                /* displayChanges= */ displayChanges);
        player.start();
        player.finish();
        waitHandlerIdle(mWm.mAtmService.mH);

        // Verify that the queued transition is not collected and force played
        verify(openAppCollectStartedCallback, never()).onCollectStarted(anyBoolean());
        assertThat(queuedTransition.isForcePlaying()).isTrue();
    }

    @Test
    public void testDisplayTransitionCollectingStarted_queuedNonDisplayTransitionWillNotBeNoOp() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Transition displayTransition = createTestTransition(TRANSIT_CHANGE, controller);
        controller.moveToCollecting(displayTransition);
        displayTransition.collect(mDefaultDisplay);

        // Start the display transition
        final List<DisplayChange> displayChanges = new ArrayList<>();
        displayChanges.add(new DisplayChange(mDefaultDisplay.mDisplayId));
        controller.requestStartTransition(displayTransition, /* startTask= */ null,
                /* remoteTransition= */ null,
                /* displayChanges= */ displayChanges);
        player.start();

        final OnStartCollect openAppCollectStartedCallback = mock(OnStartCollect.class);
        final Transition queuedTransition = createTestTransition(TRANSIT_OPEN, controller);
        controller.startCollectOrQueueExternal(queuedTransition, openAppCollectStartedCallback,
                true /* noopDuringDisplayChange */);

        // Finish the display transition
        player.finish();
        waitHandlerIdle(mWm.mAtmService.mH);

        // Verify that the queued transition is collected and not force played
        verify(openAppCollectStartedCallback).onCollectStarted(anyBoolean());
        assertThat(queuedTransition.isForcePlaying()).isFalse();
    }

    @Test
    public void testDisplayTransitionCollectingNotStarted_queuedDisplayTransitionWillNotBeNoOp() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Transition displayTransition = createTestTransition(TRANSIT_CHANGE, controller);
        controller.moveToCollecting(displayTransition);
        displayTransition.collect(mDefaultDisplay);

        final OnStartCollect queuedTransitionStartedCallback = mock(OnStartCollect.class);
        final Transition queuedTransition = createTestTransition(TRANSIT_CHANGE, controller);
        queuedTransition.addFlag(TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION);
        controller.startCollectOrQueue(queuedTransition, queuedTransitionStartedCallback);

        // Finish display transition
        final List<DisplayChange> displayChanges = new ArrayList<>();
        displayChanges.add(new DisplayChange(mDefaultDisplay.mDisplayId));
        controller.requestStartTransition(displayTransition, /* startTask= */ null,
                /* remoteTransition= */ null,
                /* displayChanges= */ displayChanges);
        player.start();
        player.finish();
        waitHandlerIdle(mWm.mAtmService.mH);

        // Verify that the queued transition is collected and not force played
        verify(queuedTransitionStartedCallback).onCollectStarted(anyBoolean());
        assertThat(queuedTransition.isForcePlaying()).isFalse();
    }

    @Test
    public void testNonDisplayTransitionCollectingNotStarted_queuedDisplayTransitionWillNotBeNoOp() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Transition nonDisplayTransition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(nonDisplayTransition);

        final OnStartCollect queuedTransitionStartedCallback = mock(OnStartCollect.class);
        final Transition queuedTransition = createTestTransition(TRANSIT_CHANGE, controller);
        queuedTransition.addFlag(TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION);
        controller.startCollectOrQueue(queuedTransition, queuedTransitionStartedCallback);

        // Finish non-display transition
        controller.requestStartTransition(nonDisplayTransition, /* startTask= */ null,
                /* remoteTransition= */ null, /* displayChange= */ null);
        player.start();
        player.finish();
        waitHandlerIdle(mWm.mAtmService.mH);

        // Verify that the queued transition is collected and not force played
        verify(queuedTransitionStartedCallback).onCollectStarted(anyBoolean());
        assertThat(queuedTransition.isCollecting()).isTrue();
        assertThat(queuedTransition.isForcePlaying()).isFalse();
    }

    @Test
    public void testNonDisplayTransitionCollectingNotStarted_queuedNonDisplayTransitionWillNotBeNoOp() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Transition nonDisplayTransition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(nonDisplayTransition);

        final OnStartCollect queuedTransitionStartedCallback = mock(OnStartCollect.class);
        final Transition queuedTransition = createTestTransition(TRANSIT_OPEN, controller);
        controller.startCollectOrQueueExternal(queuedTransition, queuedTransitionStartedCallback,
                true /* noopDuringDisplayChange */);

        // Finish the first transition
        controller.requestStartTransition(nonDisplayTransition, /* startTask= */ null,
                /* remoteTransition= */ null, /* displayChange= */ null);
        player.start();
        player.finish();
        waitHandlerIdle(mWm.mAtmService.mH);

        // Verify that the queued transition is collected and not force played
        verify(queuedTransitionStartedCallback).onCollectStarted(anyBoolean());
        assertThat(queuedTransition.isCollecting()).isTrue();
        assertThat(queuedTransition.isForcePlaying()).isFalse();
    }

    @Test
    public void testConfigAtEnd() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        Transition transit = createTestTransition(TRANSIT_CHANGE, controller);
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Task task = createTask(mDisplayContent);
        final Rect taskBounds = new Rect(0, 0, 200, 300);
        task.getConfiguration().windowConfiguration.setBounds(taskBounds);
        final ActivityRecord activity = createActivityRecord(task);
        activity.setVisibleRequested(true);
        activity.setVisible(true);

        controller.moveToCollecting(transit);
        transit.collect(task);
        transit.setConfigAtEnd(task);
        task.getRequestedOverrideConfiguration().windowConfiguration.setBounds(
                new Rect(10, 10, 200, 300));
        task.onRequestedOverrideConfigurationChanged(task.getRequestedOverrideConfiguration());

        controller.requestStartTransition(transit, task, null, null);
        player.start();
        // always include config-at-end activity since it is considered "independent" due to
        // changing at a different time.
        assertTrue(player.mLastReady.getChanges().stream()
                .anyMatch((change -> change.getActivityComponent() != null
                        && (change.getFlags() & TransitionInfo.FLAG_CONFIG_AT_END) != 0)));
        assertTrue(activity.isConfigurationDispatchPaused());
        player.finish();
        assertFalse(activity.isConfigurationDispatchPaused());
    }

    @Test
    public void testConfigAtEndReparent() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        Transition transit = createTestTransition(TRANSIT_CHANGE, controller);
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Task taskOrig = createTask(mDisplayContent);
        taskOrig.getConfiguration().windowConfiguration.setBounds(new Rect(0, 0, 200, 300));
        final Task task = createTask(mDisplayContent);
        task.getConfiguration().windowConfiguration.setBounds(new Rect(10, 10, 200, 300));
        final ActivityRecord activity = createActivityRecord(taskOrig);
        activity.setVisibleRequested(true);
        activity.setVisible(true);

        controller.moveToCollecting(transit);
        transit.collect(taskOrig);
        transit.collect(task);
        transit.collect(activity);
        transit.setConfigAtEnd(taskOrig);
        activity.reparent(task, MAX_VALUE);
        task.moveToFront("test");

        controller.requestStartTransition(transit, task, null, null);
        player.start();
        // always include config-at-end activity since it is considered "independent" due to
        // changing at a different time.
        assertTrue(player.mLastReady.getChanges().stream()
                .anyMatch((change -> change.getActivityComponent() != null
                        && (change.getFlags() & TransitionInfo.FLAG_CONFIG_AT_END) != 0)));
        assertTrue(activity.isConfigurationDispatchPaused());
        player.finish();
        assertFalse(activity.isConfigurationDispatchPaused());
    }

    @Test
    public void testReadyTrackerBasics() {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setFullReadyTrackingForTest(true);
        Transition transit = createTestTransition(TRANSIT_OPEN, controller);
        // Not ready if nothing has happened yet
        assertFalse(transit.mReadyTracker.isReady());

        Transition.ReadyCondition condition1 = new Transition.ReadyCondition("c1");
        transit.mReadyTracker.add(condition1);
        assertFalse(transit.mReadyTracker.isReady());

        Transition.ReadyCondition condition2 = new Transition.ReadyCondition("c2");
        transit.mReadyTracker.add(condition2);
        assertFalse(transit.mReadyTracker.isReady());

        condition2.meet();
        assertFalse(transit.mReadyTracker.isReady());

        condition1.meet();
        assertTrue(transit.mReadyTracker.isReady());
    }

    @Test
    public void testReadyTrackerAlternate() {
        final TransitionController controller = new TestTransitionController(mAtm);
        controller.setFullReadyTrackingForTest(true);
        Transition transit = createTestTransition(TRANSIT_OPEN, controller);

        Transition.ReadyCondition condition1 = new Transition.ReadyCondition("c1");
        transit.mReadyTracker.add(condition1);
        assertFalse(transit.mReadyTracker.isReady());

        condition1.meetAlternate("reason1");
        assertTrue(transit.mReadyTracker.isReady());
        assertEquals("reason1", condition1.mAlternate);
    }

    @Test
    public void testCommonAncestor_excludeOrderOnlyDisplay() {
        DisplayContent otherDisplay = createNewDisplay();

        final Task display0Task = createTask(mDisplayContent);
        final Task display1Task = createTask(otherDisplay);
        display0Task.setVisibleRequested(true);
        display1Task.setVisibleRequested(true);

        // Build target-list as-if originally task 0 was focused/front and then the user focused
        // task 1 (bringing it and display 1 to front).
        final ArrayList<Transition.ChangeInfo> sortedTargets = new ArrayList<>();
        sortedTargets.add(
                new Transition.ChangeInfo(display1Task, true /* vis */, false /* exChg */));
        sortedTargets.getLast().mFlags |= Transition.ChangeInfo.FLAG_CHANGE_MOVED_TO_TOP;
        sortedTargets.add(
                new Transition.ChangeInfo(otherDisplay, true /* vis */, false /* exChg */));
        sortedTargets.getLast().mFlags |= Transition.ChangeInfo.FLAG_CHANGE_MOVED_TO_TOP;

        WindowContainer ancestor = Transition.findCommonAncestor(sortedTargets, display1Task);
        assertTrue(ancestor.isDescendantOf(otherDisplay.getParent()));
    }


    @Test
    public void testCommonAncestor_afterReparentToDisplay() {
        final Task rootTask = createTask(mDisplayContent);
        final Task toBackNestedTask = createTaskInRootTask(rootTask, 0);
        final TaskFragment closeTaskFragment = createTaskFragmentWithActivity(toBackNestedTask);
        final Task openNestedTask = createTaskInRootTask(rootTask, 0);
        final TaskFragment openTaskFragment = createTaskFragmentWithActivity(openNestedTask);

        final TaskDisplayArea tda = mDisplayContent.getDefaultTaskDisplayArea();
        rootTask.setVisibleRequested(true);

        final Transition.ChangeInfo taskChange = new Transition.ChangeInfo(toBackNestedTask,
                true /* vis */, false /* exChg */);
        taskChange.mStartParent = rootTask;
        toBackNestedTask.reparent(tda, false /* onTop */);
        toBackNestedTask.setVisibleRequested(false);
        final ArrayList<Transition.ChangeInfo> sortedTargets = new ArrayList<>();
        sortedTargets.add(new Transition.ChangeInfo(openTaskFragment, true /* vis*/ ,
                false /* exChg */));
        sortedTargets.add(new Transition.ChangeInfo(openNestedTask, true /* vis*/ ,
                false /* exChg */));
        sortedTargets.add(new Transition.ChangeInfo(closeTaskFragment, true /* vis*/ ,
                false /* exChg */));
        sortedTargets.add(taskChange);

        WindowContainer ancestor = Transition.findCommonAncestor(sortedTargets, toBackNestedTask);
        assertEquals(rootTask, ancestor);
    }

    @Test
    public void testSetAlwaysOnTopChange() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        controller.setFullReadyTrackingForTest(true);

        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Transition transition = createTestTransition(TRANSIT_CHANGE, controller);

        // Create task and make it visible.
        final Task task = createTask(mDisplayContent);
        task.setVisibleRequested(true);

        // Start collecting to get a snapshot before changing the AoT.
        controller.moveToCollecting(transition);
        transition.collect(task);

        // Change AoT, since it's a spy, need to do a bit of mocking.
        task.setAlwaysOnTop(true);
        doReturn(true).when(task).isAlwaysOnTop();

        controller.requestStartTransition(transition, task, null /* remote */, null /* display */);

        // Make a transition ready manually with a test condition. This will force
        // TransitionController to collect order changes.
        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        transition.mReadyTracker.add(testCondition);
        transition.mReadyTracker.meet(testCondition);

        player.start();

        // Make sure there's only AoT change.
        final TransitionInfo info = player.mLastReady;
        assertTrue((info.getChanges().get(0).getFlags() & TransitionInfo.FLAG_ALWAYS_ON_TOP) != 0);
        assertEquals(TRANSIT_CHANGE, info.getChanges().get(0).getMode());
        assertTrue(
                info.getChanges().stream()
                        .noneMatch(change -> (change.getFlags() & FLAG_MOVED_TO_TOP) == 1));
        player.finish();
    }

    @Test
    public void testOrderChangesWhenExitAlwaysOnTop() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        controller.setFullReadyTrackingForTest(true);

        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Transition transition = createTestTransition(TRANSIT_CHANGE, controller);

        // Start with always-on-top task and a regular task.
        final Task task = createTask(mDisplayContent);
        task.setVisibleRequested(true);

        // Change AoT, since it's a spy, need to do a bit of mocking.
        final Task alwaysOnTopTask = createTask(mDisplayContent);
        final WindowConfiguration wc = mock(WindowConfiguration.class);
        doReturn(wc).when(alwaysOnTopTask).getWindowConfiguration();
        alwaysOnTopTask.setVisibleRequested(true);
        alwaysOnTopTask.setAlwaysOnTop(true);
        doReturn(true).when(wc).isAlwaysOnTop();
        doReturn(true).when(alwaysOnTopTask).isAlwaysOnTop();

        // Start collecting to get a snapshot before changing the AoT.
        controller.moveToCollecting(transition);
        transition.collect(task);
        transition.collect(alwaysOnTopTask);

        // Change AoT back.
        alwaysOnTopTask.setAlwaysOnTop(false);
        doReturn(false).when(wc).isAlwaysOnTop();
        doReturn(false).when(alwaysOnTopTask).isAlwaysOnTop();

        controller.requestStartTransition(transition, task, null /* remote */, null /* display */);

        // Make a transition ready manually with a test condition. This will force
        // TransitionController to collect order changes.
        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        transition.mReadyTracker.add(testCondition);
        transition.mReadyTracker.meet(testCondition);

        player.start();

        // Make sure there's only a move to top change.
        final TransitionInfo info = player.mLastReady;
        assertTrue((info.getChanges().get(0).getFlags() & TransitionInfo.FLAG_MOVED_TO_TOP) != 0);
        assertTrue(
                info.getChanges().stream()
                        .noneMatch(change -> (change.getFlags() & FLAG_ALWAYS_ON_TOP) == 1));
        assertEquals(TRANSIT_CHANGE, info.getChanges().get(0).getMode());
        player.finish();
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_INTERACTIVE_PICTURE_IN_PICTURE)
    public void testFocusChange() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        controller.setFullReadyTrackingForTest(true);
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Transition transition = createTestTransition(TRANSIT_CHANGE, controller);

        // Create two activities and focus on the first one.
        final ActivityRecord activity1 = createActivityRecord(mDisplayContent);
        final ActivityRecord activity2 = createActivityRecord(mDisplayContent);
        mDisplayContent.mFocusedApp = activity1;

        // Start collecting to get a snapshot before changing the focus.
        controller.moveToCollecting(transition);
        transition.collect(activity2.getTask());

        // Change focus and proceed with transition
        mDisplayContent.mFocusedApp = activity2;
        controller.requestStartTransition(transition, activity2.getTask(),
            null /* remote */, null /* display */);

        // Make a transition ready manually with a test condition. This will force
        // TransitionController to collect order changes.
        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        transition.mReadyTracker.add(testCondition);
        transition.mReadyTracker.meet(testCondition);
        player.start();

        // Make sure there is only focus change without any moves to top.
        final TransitionInfo info = player.mLastReady;
        assertEquals(1, info.getChanges().size());
        final TransitionInfo.Change change = info.getChanges().get(0);
        assertTrue(change.getTaskInfo().isFocused);
        assertEquals(activity2.getTask().mTaskId, change.getTaskInfo().taskId);
        assertTrue(
                info.getChanges().stream()
                        .noneMatch(c -> (c.getFlags() & FLAG_MOVED_TO_TOP) == 1));
        player.finish();
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags
                                                .Flags.FLAG_SET_CLIENT_DRAWN_CORNER_RADII)
    public void testToggleClientDrawnRoundedCornersDuringTransition() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Task task = createTask(mDisplayContent);
        doReturn(mMockT).when(task).getSyncTransaction();

        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition);
        transition.collect(task);
        transition.mChanges.get(task).mVisible = true;

        controller.requestStartTransition(transition, task /*startTask*/,
                null /*remote*/, null /*displayChange*/);

        transition.onTransactionReady(transition.getSyncId(), mMockT);

        // Verify that the optimization was disabled
        verify(mMockT).toggleClientDrawnRoundedCornersOpt(eq(task.getSurfaceControl()), eq(false));
        assertThat(controller.mRoundedCornerOptTasks).contains(task);

        player.finish();

        // Verify that the optimization was re-enabled
        verify(mMockT).toggleClientDrawnRoundedCornersOpt(eq(task.getSurfaceControl()), eq(true));
        assertThat(controller.mRoundedCornerOptTasks).isEmpty();
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags
                                                .Flags.FLAG_SET_CLIENT_DRAWN_CORNER_RADII)
    public void testToggleClientDrawnRoundedCornersDuringTransition_PipTask() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();

        final Task task = createTask(mDisplayContent);
        doReturn(mMockT).when(task).getSyncTransaction();
        doReturn(true).when(task).inPinnedWindowingMode();

        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition);
        transition.collect(task);
        transition.mChanges.get(task).mVisible = true;

        controller.requestStartTransition(transition, task /*startTask*/,
                null /*remote*/, null /*displayChange*/);

        transition.onTransactionReady(transition.getSyncId(), mMockT);

        player.finish();

        // Verify that the optimization is not reenabled for PiP task
        verify(mMockT, times(2)).toggleClientDrawnRoundedCornersOpt(eq(task.getSurfaceControl()),
            eq(false));
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags
                                                .Flags.FLAG_SET_CLIENT_DRAWN_CORNER_RADII)
    public void testCleanupRoundedCornerTasksOnAbort() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        registerTestTransitionPlayer();

        final Task task = createTask(mDisplayContent);
        doReturn(mMockT).when(task).getSyncTransaction();

        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition);
        transition.start();

        transition.collect(task);
        controller.onRoundedCornerOptDisabled(task);

        // Abort the transition
        transition.abort();

        // Verify cleanup happened even on abort
        verify(mMockT).toggleClientDrawnRoundedCornersOpt(eq(task.getSurfaceControl()), eq(true));
        assertThat(controller.mRoundedCornerOptTasks).isEmpty();
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags
                                                .Flags.FLAG_SET_CLIENT_DRAWN_CORNER_RADII)
    public void testCleanupRoundedCornerTasksOnFlushRunningTransitions() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        registerTestTransitionPlayer();

        final Task task = createTask(mDisplayContent);
        doReturn(mMockT).when(task).getSyncTransaction();

        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition);
        transition.start();

        transition.collect(task);
        transition.mChanges.get(task).mVisible = true;
        transition.onTransactionReady(transition.getSyncId(), mMockT);

        controller.flushRunningTransitions();

        // Verify cleanup happened even on abort
        verify(mMockT).toggleClientDrawnRoundedCornersOpt(eq(task.getSurfaceControl()), eq(true));
        assertThat(controller.mRoundedCornerOptTasks).isEmpty();
    }

    @Test
    @RequiresFlagsEnabled(com.android.graphics.surfaceflinger.flags
                                                .Flags.FLAG_SET_CLIENT_DRAWN_CORNER_RADII)
    public void testDisableRoundedCornerOpt_ActivityTarget() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        registerTestTransitionPlayer();

        final Task task = createTask(mDefaultDisplay);
        final ActivityRecord activity = createActivityRecord(task);

        doReturn(mMockT).when(task).getSyncTransaction();

        final Transition transition = createTestTransition(TRANSIT_OPEN, controller);
        controller.moveToCollecting(transition);

        // Setup change state so it is kept as a target
        transition.collect(activity);
        activity.setVisibleRequested(true);
        transition.mChanges.get(activity).mVisible = false;

        controller.requestStartTransition(transition, null /*startTask*/,
                null /*remote*/, null /*displayChange*/);

        transition.onTransactionReady(transition.getSyncId(), mMockT);

        // Verify that the optimization was disabled on the parent Task
        verify(mMockT).toggleClientDrawnRoundedCornersOpt(eq(task.getSurfaceControl()), eq(false));
        assertThat(controller.mRoundedCornerOptTasks).contains(task);
    }

    @Test
    public void testInteractiveStateChanges_resumedAndPausedTasksAreReported() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Transition transition = createTestTransition(TRANSIT_CHANGE, controller);

        final Task taskA = createTask(mDisplayContent);
        final Task taskB = createTask(mDisplayContent);
        final Task taskC = createTask(mDisplayContent);

        // Current state: A and B are resumed, C is paused.
        taskA.setInteractive(true);
        taskA.setVisibleRequested(true);
        taskB.setInteractive(true);
        taskB.setVisibleRequested(true);
        taskC.setInteractive(false);
        taskC.setVisibleRequested(true);

        // Run transition
        controller.moveToCollecting(transition);
        controller.recordLifecycle(taskA);
        controller.recordLifecycle(taskB);
        controller.recordLifecycle(taskC);

        // Change state: B is paused, C is resumed.
        taskB.setInteractive(false);
        taskC.setInteractive(true);

        // Force ready to trigger onTransactionReady
        controller.requestStartTransition(transition, taskB, null /* remote */, null /* display */);

        // Make a transition ready manually with a test condition. This will force
        // TransitionController to collect order changes.
        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        transition.mReadyTracker.add(testCondition);
        transition.mReadyTracker.meet(testCondition);
        player.start();

        final TransitionInfo info = player.mLastReady;
        assertNotNull(info);

        // Only B and C should change.
        assertEquals(2, info.getChanges().size());

        // Task A: Resumed -> Resumed => no changes.
        final TransitionInfo.Change changeA =
                info.getChange(taskA.mRemoteToken.toWindowContainerToken());
        assertNull("Task A should not change.", changeA);

        // Task B: Resumed -> Paused.
        final TransitionInfo.Change changeB =
                info.getChange(taskB.mRemoteToken.toWindowContainerToken());
        assertNotNull("Task B should have a change.", changeB);

        final TaskInfo taskBInfo = changeB.getTaskInfo();
        assertNotNull(taskBInfo);
        assertFalse("Task B should be paused.", taskBInfo.isInteractive);

        // Task C: Stopped -> Resumed.
        final TransitionInfo.Change changeC =
                info.getChange(taskC.mRemoteToken.toWindowContainerToken());
        assertNotNull(changeC);

        final TaskInfo taskCInfo = changeC.getTaskInfo();
        assertNotNull("Task C should have a change.", taskCInfo);
        assertTrue("Task C should be resumed", taskCInfo.isInteractive);

        player.finish();
    }

    @Test
    public void testRecordLifecycle_doesNotBlockTransition() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final Transition transition = createTestTransition(TRANSIT_CHANGE, controller);

        // Task on first display
        final Task task0 = createTask(mDisplayContent);
        // Task on second display
        final DisplayContent dc1 = createNewDisplay();
        final Task task1 = dc1.getDefaultTaskDisplayArea().createRootTask(
                WINDOWING_MODE_FULLSCREEN, ACTIVITY_TYPE_STANDARD, true /* onTop */);

        controller.moveToCollecting(transition);

        // Actively collect task0 on Display 0. This registers Display 0 in mReadyGroups.
        transition.collect(task0);

        // Passively record lifecycle for task1 on Display 1.
        // This should NOT register Display 1 in mReadyGroups (the fix).
        controller.recordLifecycle(task1);

        // Mark only Display 0 as ready.
        transition.setReady(mDisplayContent, true);

        // The transition should be all ready because Display 1 was never added to groups.
        assertTrue("Transition should be ready as secondary display was recorded passively.",
                transition.allReady());
    }

    @Test
    public void testTransientHideInteractivity() {
        final TransitionController controller = mDisplayContent.mTransitionController;
        final TestTransitionPlayer player = registerTestTransitionPlayer();
        final Transition transition = createTestTransition(TRANSIT_TO_FRONT, controller);

        final Task taskA = createTask(mDisplayContent);
        final Task taskHome = createTask(mDisplayContent);
        final ActivityRecord activityHome = createActivityRecord(taskHome);

        // Current state: A is interactive and visible.
        taskA.setInteractive(true);
        taskA.setVisibleRequested(true);
        activityHome.setVisibleRequested(false);

        // Run transition
        controller.moveToCollecting(transition);

        // Transient launch home activity, effectively transient-hiding taskA
        transition.setTransientLaunch(activityHome, taskA);

        // Force ready to trigger onTransactionReady
        controller.requestStartTransition(transition, taskA, null /* remote */, null /* display */);

        // Make a transition ready manually with a test condition. This will force
        // TransitionController to collect order changes.
        final Transition.ReadyCondition testCondition = new Transition.ReadyCondition("test");
        transition.mReadyTracker.add(testCondition);
        transition.mReadyTracker.meet(testCondition);
        player.start();

        final TransitionInfo info = player.mLastReady;
        assertNotNull(info);

        final TransitionInfo.Change changeA =
                info.getChange(taskA.mRemoteToken.toWindowContainerToken());
        assertNotNull("Task A should have a change.", changeA);

        final TaskInfo taskAInfo = changeA.getTaskInfo();
        assertNotNull(taskAInfo);

        // Core state must remain unchanged.
        assertTrue("Core state of taskA must remain interactive.", taskA.isInteractive());
        // Changes should lie about the current Core state.
        assertFalse("Shell state of taskA must be non-interactive.", taskAInfo.isInteractive);

        player.finish();
    }

    @Test
    public void testDeferTaskRemovalInTransition() {
        final TransitionController controller = new TestTransitionController(mAtm);
        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);

        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);

        final Transition transition = createTestTransition(TRANSIT_CLOSE, controller);
        controller.moveToCollecting(transition);

        // Create a Task with a child Activity.
        final Task task = createTask(mDisplayContent);
        makeTaskOrganized(task);
        final ActivityRecord activity = createActivityRecord(task);

        // Collect the Task and Activity as participants.
        transition.collect(task);
        transition.collect(activity);

        // Add them to changes map as closing.
        transition.mChanges.put(task,
                new Transition.ChangeInfo(task, true /* vis */, true /* exChg */));
        transition.mChanges.put(activity,
                new Transition.ChangeInfo(activity, true /* vis */, true /* exChg */));
        fillChangeMap(transition.mChanges, task);

        // "Remove" the Task. This should trigger TaskFragment#remove which loops through children.
        task.remove(true /* withTransition */, "test");

        // Assert that the Task and Activity survive and are NOT removed/detached
        // because of the active transition.
        assertTrue(activity.isAttached());
        assertTrue(task.isAttached());
    }

    @Test
    public void testDeferredTaskIncludedInTransitionTargets() {
        final TransitionController controller = new TestTransitionController(mAtm);
        mSyncEngine = createTestBLASTSyncEngine();
        controller.setSyncEngine(mSyncEngine);

        final ITransitionPlayer player = new ITransitionPlayer.Default();
        controller.registerTransitionPlayer(player, null /* playerProc */);

        final Transition transition = createTestTransition(TRANSIT_CLOSE, controller);
        controller.moveToCollecting(transition);

        // Create a Task with a child Activity.
        final Task task = createTask(mDisplayContent);
        makeTaskOrganized(task);
        final ActivityRecord activity = createActivityRecord(task);

        // Collect the Task and Activity as participants.
        transition.collect(task);
        transition.collect(activity);

        // Add them to changes map as closing.
        transition.mChanges.put(task,
                new Transition.ChangeInfo(task, true /* vis */, true /* exChg */));
        transition.mChanges.put(activity,
                new Transition.ChangeInfo(activity, true /* vis */, true /* exChg */));
        fillChangeMap(transition.mChanges, task);

        // "Remove" the Task to make it deferred.
        task.remove(true /* withTransition */, "test");

        // Calculate targets and assert that the Task is included in the targets.
        final ArrayList<Transition.ChangeInfo> targets =
                Transition.calculateTargets(transition.mParticipants, transition.mChanges);

        // The Task should be in the targets list because its removal was deferred.
        boolean foundTask = false;
        for (Transition.ChangeInfo change : targets) {
            if (change.mContainer == task) {
                foundTask = true;
                break;
            }
        }
        assertTrue("Task should be in transition targets", foundTask);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void calcParallelCollectType_focusTopTaskOnly_returnsParallelTypeRecents() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.focusTopTask(mDisplayContent.mDisplayId);

        transition.calcParallelCollectType(wct);

        assertEquals(Transition.PARALLEL_TYPE_RECENTS, transition.mParallelCollectType);
    }

    @Test
    @EnableFlags(Flags.FLAG_FIX_FOCUS_TOP_TASK_LEAK)
    public void calcParallelCollectType_multipleOps_ignoresFocusTopTask() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final WindowContainerTransaction wct = new WindowContainerTransaction();
        wct.focusTopTask(mDisplayContent.mDisplayId);
        wct.sendPendingIntent(null, null, null);

        transition.calcParallelCollectType(wct);

        assertEquals(Transition.PARALLEL_TYPE_NONE, transition.mParallelCollectType);
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_INACTIVE_DESKTOP_REPARENT_TRANSITION_FIX)
    public void testCollectReparentChange_organizedTask_snapshotsWc() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final Task task = createTask(mDisplayContent);
        final Task newParent = createTask(mDisplayContent);
        makeTaskOrganized(task);

        assertFalse(transition.mChanges.containsKey(task));
        assertFalse(transition.mChanges.containsKey(task.getParent()));
        transition.collectReparentChange(task, newParent);
        assertTrue(transition.mChanges.containsKey(task));
        assertTrue(transition.mChanges.containsKey(task.getParent()));
        assertEquals(task.getParent(), transition.mChanges.get(task).mStartParent);
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_INACTIVE_DESKTOP_REPARENT_TRANSITION_FIX)
    public void testCollectReparentChange_unorganizedTask_ignoredIfNotCollected() {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final Task task = createTask(mDisplayContent);
        final Task newParent = createTask(mDisplayContent);

        assertFalse(transition.mChanges.containsKey(task));
        assertFalse(transition.mChanges.containsKey(task.getParent()));
        transition.collectReparentChange(task, newParent);
        assertFalse(transition.mChanges.containsKey(task));
        assertFalse(transition.mChanges.containsKey(task.getParent()));
    }

    /**
     * Tests that when a Task was visible at transition start and experienced bounds changes
     * while temporarily not visible-requested, restoring its visibility triggers
     * {@link TransitionController#collectVisibleChange(WindowContainer)} and freezes the starting
     * bounds.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_COLLECT_CHANGE_FOR_PREVIOUSLY_VISIBLE_TASKS)
    public void testCollectChangeForPreviouslyVisibleTasks_boundsChange() {
        registerTestTransitionPlayer();
        final ActivityRecord app = createActivityRecord(
                mDisplayContent, WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD);
        final Task task = app.getTask();
        task.setBounds(new Rect(0, 0, 1000, 1000));

        final Transition transition = createTestTransition(TRANSIT_CHANGE,
                task.mTransitionController);
        task.mTransitionController.moveToCollecting(transition);
        transition.collect(task);

        // Bounds change while temporarily not visibleRequested.
        task.setVisibleRequested(false);
        task.setBounds(new Rect(0, 0, 1000, 2000));

        // When made visible requested again, should trigger collectVisibleChange and freeze.
        final Transition.IContainerFreezer freezer = mock(Transition.IContainerFreezer.class);
        transition.setContainerFreezer(freezer);
        task.setVisibleRequested(true);
        verify(freezer).freeze(eq(task), eq(new Rect(0, 0, 1000, 1000)));
    }

    /**
     * Tests that when a Task was visible at transition start and experienced a windowing mode
     * change while temporarily not visible-requested, restoring its visibility triggers
     * {@link TransitionController#collectVisibleChange(WindowContainer)} and freezes the starting
     * bounds.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_COLLECT_CHANGE_FOR_PREVIOUSLY_VISIBLE_TASKS)
    public void testCollectChangeForPreviouslyVisibleTasks_windowingModeChange() {
        registerTestTransitionPlayer();
        final ActivityRecord app = createActivityRecord(
                mDisplayContent, WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD);
        final Task task = app.getTask();
        task.setBounds(new Rect(0, 0, 1000, 1000));

        final Transition transition = createTestTransition(TRANSIT_CHANGE,
                task.mTransitionController);
        task.mTransitionController.moveToCollecting(transition);
        transition.collect(task);

        // Windowing mode change while temporarily not visibleRequested.
        task.setVisibleRequested(false);
        task.setWindowingMode(WINDOWING_MODE_FULLSCREEN);

        // When made visible requested again, should trigger collectVisibleChange and freeze.
        final Transition.IContainerFreezer freezer = mock(Transition.IContainerFreezer.class);
        transition.setContainerFreezer(freezer);
        task.setVisibleRequested(true);
        verify(freezer).freeze(eq(task), eq(new Rect(0, 0, 1000, 1000)));
    }

    /**
     * Tests that when a Task was visible at transition start and neither bounds nor windowing
     * mode changed while temporarily not visible-requested, restoring its visibility does NOT
     * trigger a snapshot.
     */
    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_COLLECT_CHANGE_FOR_PREVIOUSLY_VISIBLE_TASKS)
    public void testCollectChangeForPreviouslyVisibleTasks_noBoundsOrModeChange_noSnapshot() {
        registerTestTransitionPlayer();
        final ActivityRecord app = createActivityRecord(
                mDisplayContent, WINDOWING_MODE_MULTI_WINDOW, ACTIVITY_TYPE_STANDARD);
        final Task task = app.getTask();
        task.setBounds(new Rect(0, 0, 1000, 1000));

        final Transition transition = createTestTransition(TRANSIT_CHANGE,
                task.mTransitionController);
        task.mTransitionController.moveToCollecting(transition);
        transition.collect(task);

        // Visibility toggled without any bounds or windowing mode change.
        task.setVisibleRequested(false);

        final Transition.IContainerFreezer freezer = mock(Transition.IContainerFreezer.class);
        transition.setContainerFreezer(freezer);
        task.setVisibleRequested(true);

        // Should NOT trigger freeze since bounds/mode did not change.
        verify(freezer, never()).freeze(any(), any());
    }

    @Test
    @EnableFlags(Flags.FLAG_POPULATE_ALL_PARENT_CHANGES)
    public void testSplitScreenEnterTransitionIncludesAllStagesAndChildren() {
        final Task splitRoot = createTask(mDisplayContent);
        final Task mainStage = createTaskInRootTask(splitRoot, 1);
        final Task sideStage = createTaskInRootTask(splitRoot, 2);
        final Task mainApp = createTask(mDisplayContent);
        final Task sideApp = createTask(mDisplayContent);

        final var targets = createSplitScreenEnterTransitionTargets(splitRoot, mainStage, sideStage,
                        mainApp, sideApp);

        assertTrue("sideStage must be in targets", containsChangeFor(sideStage, targets));
        assertTrue("mainStage must be in targets", containsChangeFor(mainStage, targets));
        assertTrue("splitRoot must be in targets", containsChangeFor(splitRoot, targets));
        assertTrue("mainApp must be in targets", containsChangeFor(mainApp, targets));
        assertTrue("sideApp must be in targets", containsChangeFor(sideApp, targets));
    }

    @Test
    @DisableFlags(Flags.FLAG_POPULATE_ALL_PARENT_CHANGES)
    public void testSplitScreenEnterTransitionDoesNotIncludeSideStage() {
        final Task splitRoot = createTask(mDisplayContent);
        final Task mainStage = createTaskInRootTask(splitRoot, 1);
        final Task sideStage = createTaskInRootTask(splitRoot, 2);
        final Task mainApp = createTask(mDisplayContent);
        final Task sideApp = createTask(mDisplayContent);

        final var targets = createSplitScreenEnterTransitionTargets(splitRoot, mainStage, sideStage,
                        mainApp, sideApp);

        assertFalse(containsChangeFor(sideStage, targets));
        assertTrue("mainStage must be in targets", containsChangeFor(mainStage, targets));
        assertTrue("splitRoot must be in targets", containsChangeFor(splitRoot, targets));
        assertTrue("mainApp must be in targets", containsChangeFor(mainApp, targets));
        assertTrue("sideApp must be in targets", containsChangeFor(sideApp, targets));
    }

    private static boolean containsChangeFor(WindowContainer wc, List<Transition.ChangeInfo> list) {
        return list.stream().anyMatch(change -> change.mContainer == wc);
    }

    private List<Transition.ChangeInfo> createSplitScreenEnterTransitionTargets(
            Task splitRoot, Task mainStage, Task sideStage, Task mainApp, Task sideApp) {
        final Transition transition = createTestTransition(TRANSIT_OPEN);
        final ArrayMap<WindowContainer, ChangeInfo> changes = transition.mChanges;
        final ArraySet<WindowContainer> participants = transition.mParticipants;

        final DisplayArea<?> defaultTda = mDisplayContent.getDefaultTaskDisplayArea();
        makeTaskOrganized(splitRoot, mainStage, sideStage);
        makeDisplayAreaOrganized(defaultTda, defaultTda);

        changes.put(defaultTda, new ChangeInfo(defaultTda, false /* vis */,
                true /* existChange */));
        changes.put(splitRoot, new ChangeInfo(splitRoot, false /* vis */,
                true /* existChange */));
        changes.put(mainStage, new ChangeInfo(mainStage, false /* vis */,
                true /* existChange */));
        changes.put(sideStage, new ChangeInfo(sideStage, false /* vis */,
                true /* existChange */));
        changes.put(mainApp, new ChangeInfo(mainApp, false /* vis */,
                true /* existChange */));
        changes.put(sideApp, new ChangeInfo(sideApp, false /* vis */,
                true /* existChange */));

        mainApp.reparent(mainStage, POSITION_TOP);
        sideApp.reparent(sideStage, POSITION_TOP);
        mainApp.setVisibleRequested(true);
        sideApp.setVisibleRequested(true);
        mainStage.setVisibleRequested(true);
        sideStage.setVisibleRequested(true);
        splitRoot.setVisibleRequested(true);
        defaultTda.setVisibleRequested(true);

        // side stage is not added to the participants because it only has a visibility change
        participants.add(defaultTda);
        participants.add(splitRoot);
        participants.add(mainStage);
        participants.add(mainApp);
        participants.add(sideApp);

        return Transition.calculateTargets(participants, changes);
    }

    private void tryFinishTransitionSyncSet(Transition transition) {
        transition.setAllReady();
        transition.start();
        mSyncEngine.tryFinishForTest(transition.getSyncId());
    }

    private static void makeTaskOrganized(Task... tasks) {
        final ITaskOrganizer organizer = mock(ITaskOrganizer.class);
        for (Task t : tasks) {
            t.mTaskOrganizer = organizer;
        }
    }

    private static void makeDisplayAreaOrganized(WindowContainer<?> from,
            WindowContainer<?> end) {
        final IDisplayAreaOrganizer organizer = mock(IDisplayAreaOrganizer.class);
        while (from != null && from != end) {
            if (from.asDisplayArea() != null) {
                from.asDisplayArea().mOrganizer = organizer;
            }
            from = from.getParent();
        }
        if (end.asDisplayArea() != null) {
            end.asDisplayArea().mOrganizer = organizer;
        }
    }

    /** Fill the change map with all the parents of top. Change maps are usually fully populated */
    private static void fillChangeMap(ArrayMap<WindowContainer, Transition.ChangeInfo> changes,
            WindowContainer top) {
        for (WindowContainer curr = top.getParent(); curr != null; curr = curr.getParent()) {
            changes.put(curr, new Transition.ChangeInfo(curr, true /* vis */, false /* exChg */));
        }
    }

    private static SurfaceControl.TransactionCommittedListener onRotationTransactionReady(
            TestTransitionPlayer player, SurfaceControl.Transaction startTransaction) {
        final ArgumentCaptor<SurfaceControl.TransactionCommittedListener> listenerCaptor =
                ArgumentCaptor.forClass(SurfaceControl.TransactionCommittedListener.class);
        player.onTransactionReady();
        // The startTransaction is from mWm.mTransactionFactory.get() in SyncGroup#finishNow.
        // 2 times are from SyncGroup#finishNow and AsyncRotationController#setupStartTransaction.
        verify(startTransaction, times(2)).addTransactionCommittedListener(
                any(), listenerCaptor.capture());
        return listenerCaptor.getValue();
    }
}
