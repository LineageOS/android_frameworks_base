/*
 * Copyright (C) 2023 The Android Open Source Project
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

import static android.view.Display.INVALID_DISPLAY;
import static android.view.WindowManager.LayoutParams.TYPE_BASE_APPLICATION;
import static android.view.WindowManager.TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION;

import static com.android.dx.mockito.inline.extended.ExtendedMockito.any;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.doReturn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.mock;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.never;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.spyOn;
import static com.android.dx.mockito.inline.extended.ExtendedMockito.verify;
import static com.android.server.wm.WindowStateAnimator.HAS_DRAWN;

import static com.google.common.truth.Truth.assertThat;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import android.graphics.Rect;
import android.os.Message;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.annotations.Presubmit;
import android.view.DisplayInfo;
import android.window.ITransitionPlayer;
import android.window.TransitionRequestInfo;

import androidx.test.filters.SmallTest;

import com.android.server.LocalServices;
import com.android.server.testutils.OffsettableClock;
import com.android.server.testutils.TestHandler;
import com.android.server.wm.RemoteDisplayChangeController.ContinueRemoteDisplayChangeCallback;
import com.android.server.wm.TransitionController.OnStartCollect;

import com.google.common.base.Objects;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

import java.util.List;

/**
 * Tests for the {@link DisplayContent} class when FLAG_MODESET_MULTI_DISPLAY is disabled.
 * Tests with FLAG_MODESET_MULTI_DISPLAY enabled could be found in {@link DisplayUpdateTests}.
 *
 * Build/Install/Run:
 * atest WmTests:DisplayContentDeferredUpdateTests
 */
@SmallTest
@Presubmit
@RunWith(WindowTestRunner.class)
@DisableFlags(com.android.graphics.surfaceflinger.flags.Flags.FLAG_MODESET_MULTI_DISPLAY)
public class DisplayContentDeferredUpdateTests extends WindowTestsBase {

    // The fields to override the current DisplayInfo.
    private String mUniqueId = "initial_unique_id";
    private String mSecondaryUniqueId = "secondary_initial_unique_id";
    private int mColorMode;
    private int mLogicalDensityDpi;

    private DisplayContent mSecondaryDisplayContent;

    private final BLASTSyncEngine mSyncEngine = mock(BLASTSyncEngine.class);

    private final Message mScreenUnblocker = mock(Message.class);
    private final Message mSecondaryScreenUnblocker = mock(Message.class);

    private final OffsettableClock mClock = new OffsettableClock.Stopped();
    private final TestHandler mTestHandler = spy(new TestHandler(/* callback= */ null, mClock));

    private WindowManagerInternal mWmInternal;

    @Before
    public void before() {
        mDisplayContent.mDisplayUpdater.mHandler = mTestHandler;
        doAnswer(invocation -> {
            mTestHandler.removeIf(msgInfo ->
                    Objects.equal(invocation.getArgument(0), msgInfo.message.getCallback()));
            return null;
        }).when(mTestHandler).removeCallbacks(any());

        when(mScreenUnblocker.getTarget()).thenReturn(mWm.mH);
        doReturn(true).when(mDisplayContent).getLastHasContent();

        mockTransitionsController();

        mockRemoteDisplayChangeController(mDisplayContent, /* finishImmediately= */ true);
        performInitialDisplayUpdate(mDisplayContent);

        mWmInternal = LocalServices.getService(WindowManagerInternal.class);
    }

    @Test
    public void testUpdate_deferrableFieldChangedTransitionStarted_deferrableFieldUpdated() {
        mUniqueId = "old";
        Runnable onUpdated = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated);

        // Emulate that collection has started
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);
        verify(onUpdated).run();
        clearInvocations(mDisplayContent.mTransitionController, onUpdated);

        mUniqueId = "new";
        mDisplayContent.requestDisplayUpdate(onUpdated);
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);
        verify(onUpdated).run();
        verify(mDisplayContent.mTransitionController).requestStartTransition(
                any(), any(), any(), any());
        assertThat(mDisplayContent.getDisplayInfo().uniqueId).isEqualTo("new");
        clearInvocations(mDisplayContent.mTransitionController, onUpdated);

        SizeCompatTests.rotateDisplay(mDisplayContent, (mDisplayContent.getRotation() + 1) % 4);
        final Rect displayBounds = new Rect(mDisplayContent.getBounds());
        mLogicalDensityDpi += 100;
        doCallRealMethod().when(mDisplayContent.mTransitionController)
                .startCollectOrQueue(any(), any());
        onUpdated = () -> mDisplayContent.mTransitionController.collect(mDisplayContent);
        mDisplayContent.requestDisplayUpdate(onUpdated);
        assertThat(mDisplayContent.mTransitionController.isCollecting(mDisplayContent)).isTrue();
        final ArgumentCaptor<List<TransitionRequestInfo.DisplayChange>> displayChangesCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(mDisplayContent.mTransitionController).requestStartTransition(
                any(), any(), any(), displayChangesCaptor.capture());
        final List<TransitionRequestInfo.DisplayChange> displayChanges = displayChangesCaptor
                .getValue();
        assertThat(displayChanges).hasSize(1);
        assertThat(displayChanges.get(0).getStartAbsBounds()).isEqualTo(displayBounds);
        assertThat(displayChanges.get(0).getEndAbsBounds()).isEqualTo(displayBounds);
    }

    @Test
    public void testUpdate_nonDeferrableUpdateAndTransitionDeferred_nonDeferrableFieldUpdated() {
        // Update only color mode (non-deferrable field) and keep the same unique id
        mUniqueId = "initial_unique_id";
        mColorMode = 123;
        Runnable onUpdated = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated);

        verify(onUpdated).run();
        assertThat(mDisplayContent.getDisplayInfo().colorMode).isEqualTo(123);
    }

    @Test
    public void testUpdate_nonDeferrableUpdateTwiceAndTransitionDeferred_fieldHasLatestValue() {
        // Update only color mode (non-deferrable field) and keep the same unique id
        mUniqueId = "initial_unique_id";
        mColorMode = 123;
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));

        assertThat(mDisplayContent.getDisplayInfo().colorMode).isEqualTo(123);
        assertThat(mDisplayContent.getDisplayInfo().uniqueId)
                .isEqualTo("initial_unique_id");

        // Update unique id (deferrable field), keep the same color mode,
        // this update should be deferred
        mUniqueId = "new_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));

        assertThat(mDisplayContent.getDisplayInfo().colorMode).isEqualTo(123);
        assertThat(mDisplayContent.getDisplayInfo().uniqueId)
                .isEqualTo("initial_unique_id");

        // Update color mode again and keep the same unique id, color mode update
        // should not be deferred, unique id update is still deferred as transition
        // has not started collecting yet
        mColorMode = 456;
        Runnable onUpdated = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated);

        assertThat(mDisplayContent.getDisplayInfo().colorMode).isEqualTo(456);
        assertThat(mDisplayContent.getDisplayInfo().uniqueId)
                .isEqualTo("initial_unique_id");

        // Mark transition as started collected, so pending changes are applied
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);

        // Verify that all fields have the latest values
        verify(onUpdated).run();
        assertThat(mDisplayContent.getDisplayInfo().colorMode).isEqualTo(456);
        assertThat(mDisplayContent.getDisplayInfo().uniqueId).isEqualTo("new_unique_id");
    }

    @Test
    public void testUpdate_deferrableFieldUpdatedTransitionPending_fieldNotUpdated() {
        mUniqueId = "old";
        Runnable onUpdated = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated);
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);
        verify(onUpdated).run();
        clearInvocations(mDisplayContent.mTransitionController, onUpdated);

        mUniqueId = "new";
        mDisplayContent.requestDisplayUpdate(onUpdated);

        captureStartTransitionCollection(); // do not continue by not starting the collection
        verify(onUpdated, never()).run();
        assertThat(mDisplayContent.getDisplayInfo().uniqueId).isEqualTo("old");
    }

    @Test
    public void testDisplaySwitching_remoteDisplayChangePending_transitionIsNotReady() {
        performPhysicalDisplaySwitch();
        startCollectingTheLastTransition();

        // Transition should not be ready as there is a pending remote display change
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isFalse();
    }

    @Test
    @DisableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_wallpaperFlagDisabled_remoteDisplayChangeFinished_transitionIsReady() {
        performPhysicalDisplaySwitch();
        startCollectingTheLastTransition();

        finishRemoteDisplayChange(mDisplayContent);

        // Transition should be ready as remote display change is completed
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isTrue();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_remoteDisplayChangeFinished_transitionIsNotReady() {
        performPhysicalDisplaySwitch();
        startCollectingTheLastTransition();

        finishRemoteDisplayChange(mDisplayContent);

        // Transition should not be ready as keyguard is not drawn yet
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isFalse();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_keyguardDrawn_transitionIsNotReady() {
        performPhysicalDisplaySwitch();
        startCollectingTheLastTransition();

        signalKeyguardIsDrawn();

        // Transition should not be ready as remote display change is not finished
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isFalse();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_remoteDisplayChangeFinishedThenKeyguardDrawn_transitionIsReady() {
        performPhysicalDisplaySwitch();
        startCollectingTheLastTransition();

        finishRemoteDisplayChange(mDisplayContent);
        signalKeyguardIsDrawn();

        // Transition should be ready as both remote display change
        // and keyguard drawing are completed
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isTrue();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_keyguardDrawnThenRemoteDisplayChangeFinished_transitionIsReady() {
        performPhysicalDisplaySwitch();
        startCollectingTheLastTransition();

        signalKeyguardIsDrawn();
        finishRemoteDisplayChange(mDisplayContent);

        // Transition should be ready as both remote display change
        // and keyguard drawing are completed
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isTrue();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_keyguardDrawnBeforeTransitionThenRemoteDisplayChangeFinished_transitionIsReady() {
        performPhysicalDisplaySwitch();

        signalKeyguardIsDrawn();

        startCollectingTheLastTransition();
        finishRemoteDisplayChange(mDisplayContent);

        // Transition should be ready as both remote display change
        // and keyguard drawing are completed
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isTrue();
    }

    @Test
    @EnableFlags(com.android.window.flags.Flags.FLAG_ENSURE_WALLPAPER_DRAWN_ON_DISPLAY_SWITCH)
    public void testDisplaySwitching_keyguardWasNotDrawn_secondSwitchingIsNormal_transitionIsReady() {
        performPhysicalDisplaySwitch();

        startCollectingTheLastTransition();
        finishRemoteDisplayChange(mDisplayContent);
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ false);
        // Here we finished remote display change & display switching, but keyguard drawn callback
        // was not invoked. Let's verify that we still handle the next display change correctly.

        clearInvocations(mDisplayContent.mRemoteDisplayChangeController);
        mockRemoteDisplayChangeController(mDisplayContent, /* finishImmediately= */ false);
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mUniqueId = "new2";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));

        startCollectingTheLastTransition();

        signalKeyguardIsDrawn();
        finishRemoteDisplayChange(mDisplayContent);

        // Transition should be ready as both remote display change
        // and keyguard drawing are completed
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.allReady()).isTrue();
    }

    @Test
    public void testTwoDisplayUpdates_transitionStarted_displayUpdated() {
        mUniqueId = "old";
        Runnable onUpdated = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated);
        captureStartTransitionCollection().getValue()
                .onCollectStarted(/* deferred= */ true);
        verify(onUpdated).run();
        clearInvocations(mDisplayContent.mTransitionController, onUpdated);

        // Perform two display updates while WM is 'busy'
        mUniqueId = "new1";
        Runnable onUpdated1 = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated1);
        mUniqueId = "new2";
        Runnable onUpdated2 = mock(Runnable.class);
        mDisplayContent.requestDisplayUpdate(onUpdated2);

        // Continue with the first update
        captureStartTransitionCollection().getAllValues().get(0)
                .onCollectStarted(/* deferred= */ true);
        verify(onUpdated1).run();
        verify(onUpdated2, never()).run();
        assertThat(mDisplayContent.getDisplayInfo().uniqueId).isEqualTo("new1");

        // Continue with the second update
        captureStartTransitionCollection().getAllValues().get(1)
                .onCollectStarted(/* deferred= */ true);
        verify(onUpdated2).run();
        assertThat(mDisplayContent.getDisplayInfo().uniqueId).isEqualTo("new2");
    }

    @Test
    public void testWaitForTransition_displaySwitching_waitsForTransitionToBeStarted() {
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        boolean willWait = mDisplayContent.mDisplayUpdater.waitForTransition(mScreenUnblocker);
        assertThat(willWait).isTrue();
        mUniqueId = "new";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        when(mDisplayContent.mTransitionController.inTransition()).thenReturn(true);
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);

        // Verify that screen is not unblocked yet as the start transaction hasn't been presented
        verify(mScreenUnblocker, never()).sendToTarget();

        when(mDisplayContent.mTransitionController.inTransition()).thenReturn(false);
        final Transition transition = captureRequestedTransition().getValue();
        transition.invokePresentedListenersForTest();

        // Verify that screen is unblocked as start transaction of the transition
        // has been completed
        verify(mScreenUnblocker).sendToTarget();
    }

    @Test
    public void testDisplaySwitching_requestsTransitionWithDisplayLevelFlag() {
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mUniqueId = "new";

        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));

        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);
        final Transition transition = captureRequestedTransition().getValue();
        assertThat(transition.getFlags() & TRANSIT_FLAG_DISPLAY_LEVEL_TRANSITION)
                .isNotEqualTo(0);
    }

    @Test
    public void testWaitForTransition_displayNotSwitching_doesNotWait() {
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ false);

        boolean willWait = mDisplayContent.mDisplayUpdater.waitForTransition(mScreenUnblocker);

        assertThat(willWait).isFalse();
        verify(mScreenUnblocker, never()).sendToTarget();
    }

    @Test
    public void testTwoDisplayUpdateAtTheSameTime_bothDisplaysAreUnblocked() {
        prepareSecondaryDisplay();

        final WindowState defaultDisplayWindow = newWindowBuilder("DefaultDisplayWindow",
                TYPE_BASE_APPLICATION).setDisplay(mDisplayContent).build();
        final WindowState secondaryDisplayWindow = newWindowBuilder("SecondaryDisplayWindow",
                TYPE_BASE_APPLICATION).setDisplay(mSecondaryDisplayContent).build();
        makeWindowVisibleAndNotDrawn(defaultDisplayWindow, secondaryDisplayWindow);

        // Mark as display switching only for the default display as we filter out
        // non-default display switching events in the display policy
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);

        mWmInternal.waitForAllWindowsDrawn(mScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, INVALID_DISPLAY);
        mWmInternal.waitForAllWindowsDrawn(mSecondaryScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, mSecondaryDisplayContent.getDisplayId());

        // Perform display update for both displays at the same time
        mUniqueId = "new_default_display_unique_id";
        mSecondaryUniqueId = "new_secondary_display_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        mSecondaryDisplayContent.requestDisplayUpdate(mock(Runnable.class));

        when(mDisplayContent.mTransitionController.inTransition()).thenReturn(true);

        // Notify that both transitions started collecting
        captureStartTransitionCollection().getAllValues().forEach((callback) ->
                callback.onCollectStarted(/* deferred= */ true));

        // Verify that screens are not unblocked yet
        verify(mScreenUnblocker, never()).sendToTarget();
        verify(mSecondaryScreenUnblocker, never()).sendToTarget();

        // Make all secondary display windows drawn
        secondaryDisplayWindow.mWinAnimator.mDrawState = HAS_DRAWN;
        mWm.mRoot.performSurfacePlacement();

        // Verify that only secondary screen is unblocked as it uses
        // the legacy waitForAllWindowsDrawn path
        verify(mScreenUnblocker, never()).sendToTarget();
        verify(mSecondaryScreenUnblocker).sendToTarget();

        // Mark start transactions as presented
        when(mDisplayContent.mTransitionController.inTransition()).thenReturn(false);
        captureRequestedTransition().getAllValues().forEach(
                Transition::invokePresentedListenersForTest);

        // Verify that the default screen unblocker is sent only after start transaction
        // of the Shell transition is presented
        verify(mScreenUnblocker).sendToTarget();
    }

    @Test
    public void test_displaySwitch_timeoutWaitingForTransition_unblocksScreen() {
        // Trigger the first display switch
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mWmInternal.waitForAllWindowsDrawn(mScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, INVALID_DISPLAY);
        mUniqueId = "new_display_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ false);

        // Verify that screen is not unblocked yet
        verify(mScreenUnblocker, never()).sendToTarget();

        // Advance time past the timeout
        mClock.fastForward(2_000 + 1);
        mTestHandler.timeAdvance();

        // Verify that the screen is unblocked
        verify(mScreenUnblocker).sendToTarget();
    }

    @Test
    public void test_displaySwitchArrivesWhileAnotherOneIsNotFinishedWhenFlagEnabled_unblocksOnlyAfterSecondDisplaySwitch() {
        // Trigger the first display switch
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mWmInternal.waitForAllWindowsDrawn(mScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, INVALID_DISPLAY);
        mUniqueId = "new_display_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ false);
        final Transition firstTransition = captureRequestedTransition().getValue();

        // Trigger the second display switch
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mWmInternal.waitForAllWindowsDrawn(mScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, INVALID_DISPLAY);
        mUniqueId = "another_display_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ false);
        final Transition secondTransition = captureRequestedTransition().getValue();

        // The first display switch is complete
        firstTransition.invokePresentedListenersForTest();

        // Verify that screen is not unblocked yet
        verify(mScreenUnblocker, never()).sendToTarget();

        // The second display switch is complete
        secondTransition.invokePresentedListenersForTest();

        // Both display switches are complete, so we can unblock the screen
        verify(mScreenUnblocker).sendToTarget();
    }

    @Test
    public void test_displaySwitchWhileAnotherOneIsNotFinished_unblocksScreenOnlyAfterSecondTimeout() {
        // Trigger the first display switch
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mWmInternal.waitForAllWindowsDrawn(mScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, INVALID_DISPLAY);
        mUniqueId = "new_display_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ false);

        // Advance time just before the timeout
        mClock.fastForward(1_500);
        mTestHandler.timeAdvance();

        // Trigger the second display switch
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mWmInternal.waitForAllWindowsDrawn(mScreenUnblocker,
                /* timeout= */ Integer.MAX_VALUE, INVALID_DISPLAY);
        mUniqueId = "another_display_unique_id";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ false);

        // Advance time further, so in total time passed since the first display change
        // is greater than the timeout
        mClock.fastForward(1000);
        mTestHandler.timeAdvance();

        // Verify that screen is not unblocked yet as the second display switch should have
        // reset the timeout
        verify(mScreenUnblocker, never()).sendToTarget();

        // Advance time further, so we hit the timeout since the second display change
        mClock.fastForward(1000 + 1);
        mTestHandler.timeAdvance();

        // We hit the timeout since the last display change, so we should unblock the screen
        verify(mScreenUnblocker).sendToTarget();
    }

    private void prepareSecondaryDisplay() {
        mSecondaryDisplayContent = createNewDisplay();
        when(mSecondaryScreenUnblocker.getTarget()).thenReturn(mWm.mH);
        doReturn(true).when(mSecondaryDisplayContent).getLastHasContent();
        mockRemoteDisplayChangeController(mSecondaryDisplayContent, /* finishImmediately= */ true);
        performInitialDisplayUpdate(mSecondaryDisplayContent);
    }

    private void mockTransitionsController() {
        spyOn(mDisplayContent.mTransitionController);
        mDisplayContent.mTransitionController.setSyncEngine(mSyncEngine);
        when(mDisplayContent.mTransitionController.isShellTransitionsEnabled())
                .thenReturn(true);
        final ITransitionPlayer player = new ITransitionPlayer.Default();
        mDisplayContent.mTransitionController.registerTransitionPlayer(player,
                /* playerProc= */ null);
        doReturn(true).when(mDisplayContent.mTransitionController)
                .startCollectOrQueue(any(), any());
    }

    private void mockRemoteDisplayChangeController(DisplayContent displayContent,
            boolean finishImmediately) {
        spyOn(displayContent.mRemoteDisplayChangeController);
        doAnswer(invocation -> {
            if (finishImmediately) {
                final ContinueRemoteDisplayChangeCallback callback =
                        invocation.getArgument(invocation.getArguments().length - 1);
                callback.onContinueRemoteDisplayChange(null);
            }
            return true;
        }).when(displayContent.mRemoteDisplayChangeController)
                .performRemoteDisplayChange(anyInt(), anyInt(), any(), any());
    }

    private void finishRemoteDisplayChange(DisplayContent displayContent) {
        ArgumentCaptor<ContinueRemoteDisplayChangeCallback> callbackCaptor =
                ArgumentCaptor.forClass(ContinueRemoteDisplayChangeCallback.class);
        verify(displayContent.mRemoteDisplayChangeController)
                .performRemoteDisplayChange(anyInt(), anyInt(), any(), callbackCaptor.capture());
        callbackCaptor.getValue().onContinueRemoteDisplayChange(null);
    }

    private ArgumentCaptor<OnStartCollect> captureStartTransitionCollection() {
        ArgumentCaptor<OnStartCollect> callbackCaptor =
                ArgumentCaptor.forClass(OnStartCollect.class);
        verify(mDisplayContent.mTransitionController, atLeast(1))
                .startCollectOrQueue(any(), callbackCaptor.capture());
        return callbackCaptor;
    }

    private ArgumentCaptor<Transition> captureRequestedTransition() {
        ArgumentCaptor<Transition> callbackCaptor =
                ArgumentCaptor.forClass(Transition.class);
        verify(mDisplayContent.mTransitionController, atLeast(1))
                .requestStartTransition(callbackCaptor.capture(), any(), any(), any());
        return callbackCaptor;
    }

    private void performPhysicalDisplaySwitch() {
        mockRemoteDisplayChangeController(mDisplayContent, /* finishImmediately= */ false);
        mDisplayContent.mDisplayUpdater.onDisplaySwitching(/* switching= */ true);
        mUniqueId = "new";
        mDisplayContent.requestDisplayUpdate(mock(Runnable.class));
    }

    private void signalKeyguardIsDrawn() {
        // waitForTransition call signals that keyguard is drawn
        mDisplayContent.mDisplayUpdater.waitForTransition(mScreenUnblocker);
        mTestHandler.flush();
    }

    private void startCollectingTheLastTransition() {
        ArgumentCaptor<OnStartCollect> callbackCaptor =
                ArgumentCaptor.forClass(OnStartCollect.class);
        ArgumentCaptor<Transition> transitionCaptor =
                ArgumentCaptor.forClass(Transition.class);
        verify(mDisplayContent.mTransitionController, atLeast(1))
                .startCollectOrQueue(transitionCaptor.capture(), callbackCaptor.capture());
        transitionCaptor.getValue().startCollecting(/* timeoutMs= */ 0);
        captureStartTransitionCollection().getValue().onCollectStarted(/* deferred= */ true);
    }

    private void performInitialDisplayUpdate(DisplayContent displayContent) {
        mColorMode = 0;
        mLogicalDensityDpi = 400;

        spyOn(displayContent.mDisplay);
        doAnswer(invocation -> {
            DisplayInfo info = invocation.getArgument(0);
            if (displayContent.isDefaultDisplay) {
                info.uniqueId = mUniqueId;
            } else {
                info.uniqueId = mSecondaryUniqueId;
            }
            info.colorMode = mColorMode;
            info.logicalDensityDpi = mLogicalDensityDpi;
            return null;
        }).when(displayContent.mDisplay).getDisplayInfo(any());
        Runnable onUpdated = mock(Runnable.class);
        displayContent.requestDisplayUpdate(onUpdated);
    }
}
