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

package com.android.systemui.keyguard.ui.binder

import android.app.IActivityTaskManager
import android.app.trust.TrustManager
import android.platform.test.annotations.RequiresFlagsDisabled
import android.platform.test.annotations.RequiresFlagsEnabled
import android.platform.test.flag.junit.CheckFlagsRule
import android.platform.test.flag.junit.DeviceFlagsValueProvider
import android.view.IRemoteAnimationFinishedCallback
import android.view.RemoteAnimationTarget
import android.view.SurfaceControl
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.internal.widget.LockPatternUtils
import com.android.systemui.Flags as SysuiFlags
import com.android.systemui.SysuiTestCase
import com.android.systemui.deviceentry.domain.interactor.DeviceEntryInteractor
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.WindowManagerLockscreenVisibilityManager
import com.android.systemui.keyguard.domain.interactor.KeyguardDismissTransitionInteractor
import com.android.systemui.keyguard.domain.interactor.KeyguardShowWhileAwakeInteractor
import com.android.systemui.statusbar.NotificationShadeWindowController
import com.android.systemui.statusbar.policy.KeyguardStateController
import com.android.systemui.user.domain.interactor.SelectedUserInteractor
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.time.FakeSystemClock
import com.android.window.flags.Flags
import com.android.wm.shell.keyguard.KeyguardTransitions
import com.android.wm.shell.shared.compat.AnimatedSurface
import com.android.wm.shell.shared.compat.SurfaceTransition.Params
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mock
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.mockito.MockitoAnnotations
import org.mockito.kotlin.any
import org.mockito.kotlin.clearInvocations
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class WindowManagerLockscreenVisibilityManagerTest : SysuiTestCase() {

    @get:Rule val checkFlagsRule: CheckFlagsRule = DeviceFlagsValueProvider.createCheckFlagsRule()

    private lateinit var underTest: WindowManagerLockscreenVisibilityManager
    private lateinit var executor: FakeExecutor
    private lateinit var uiBgExecutor: FakeExecutor

    @Mock private lateinit var activityTaskManagerService: IActivityTaskManager
    @Mock private lateinit var keyguardStateController: KeyguardStateController
    @Mock private lateinit var keyguardSurfaceBehindAnimator: KeyguardSurfaceBehindParamsApplier
    @Mock
    private lateinit var keyguardDismissTransitionInteractor: KeyguardDismissTransitionInteractor
    @Mock private lateinit var keyguardTransitions: KeyguardTransitions
    @Mock private lateinit var lockPatternUtils: LockPatternUtils
    @Mock private lateinit var keyguardShowWhileAwakeInteractor: KeyguardShowWhileAwakeInteractor
    @Mock private lateinit var selectedUserInteractor: SelectedUserInteractor
    @Mock private lateinit var deviceEntryInteractor: DeviceEntryInteractor
    @Mock private lateinit var trustManager: TrustManager
    @Mock private lateinit var notificationShadeWindowController: NotificationShadeWindowController

    @Before
    fun setUp() {
        MockitoAnnotations.initMocks(this)
        executor = FakeExecutor(FakeSystemClock())
        uiBgExecutor = FakeExecutor(FakeSystemClock())

        underTest =
            WindowManagerLockscreenVisibilityManager(
                executor = executor,
                uiBgExecutor = uiBgExecutor,
                activityTaskManagerService = activityTaskManagerService,
                keyguardStateController = keyguardStateController,
                keyguardSurfaceBehindAnimator = keyguardSurfaceBehindAnimator,
                keyguardDismissTransitionInteractor = keyguardDismissTransitionInteractor,
                keyguardTransitions = keyguardTransitions,
                selectedUserInteractor = selectedUserInteractor,
                lockPatternUtils = lockPatternUtils,
                keyguardShowWhileAwakeInteractor = keyguardShowWhileAwakeInteractor,
                deviceEntryInteractor = { deviceEntryInteractor },
                trustManager = trustManager,
                notificationShadeWindowController = { notificationShadeWindowController },
            )
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testLockscreenVisible_andAodVisible_without_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(true, false)
        underTest.setAodVisible(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(true, true)

        verifyNoMoreInteractions(activityTaskManagerService)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testLockscreenVisible_andAodVisible_with_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(true, false)
        underTest.setAodVisible(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(true, true)

        verifyNoMoreInteractions(keyguardTransitions)
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testGoingAway_whenLockscreenVisible_thenSurfaceMadeVisible_without_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(true, false)
        underTest.setAodVisible(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(true, true)

        verifyNoMoreInteractions(activityTaskManagerService)

        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).keyguardGoingAway(anyInt())

        verifyNoMoreInteractions(activityTaskManagerService)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testGoingAway_whenLockscreenVisible_thenSurfaceMadeVisible_with_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(true, false)
        underTest.setAodVisible(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(true, true)

        verifyNoMoreInteractions(keyguardTransitions)

        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(false, false)

        verifyNoMoreInteractions(keyguardTransitions)
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testSurfaceVisible_whenLockscreenNotShowing_doesNotTriggerGoingAway_without_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(false)
        underTest.setAodVisible(false)
        uiBgExecutor.runAllReady()

        verify(activityTaskManagerService).setLockScreenShown(false, false)
        verifyNoMoreInteractions(activityTaskManagerService)

        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()

        verifyNoMoreInteractions(activityTaskManagerService)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testSurfaceVisible_whenLockscreenNotShowing_doesNotTriggerGoingAway_with_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(false)
        underTest.setAodVisible(false)
        uiBgExecutor.runAllReady()

        verify(keyguardTransitions).startKeyguardTransition(false, false)
        verifyNoMoreInteractions(keyguardTransitions)

        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()

        verifyNoMoreInteractions(keyguardTransitions)
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testAodVisible_noLockscreenShownCallYet_doesNotShowLockscreenUntilLater_without_keyguard_shell_transitions() {
        underTest.setAodVisible(false)
        uiBgExecutor.runAllReady()
        verifyNoMoreInteractions(activityTaskManagerService)

        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(true, false)
        verifyNoMoreInteractions(activityTaskManagerService)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun testAodVisible_noLockscreenShownCallYet_doesNotShowLockscreenUntilLater_with_keyguard_shell_transitions() {
        underTest.setAodVisible(false)
        uiBgExecutor.runAllReady()
        verifyNoMoreInteractions(keyguardTransitions)

        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(true, false)
        verifyNoMoreInteractions(activityTaskManagerService)
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun setSurfaceBehindVisibility_goesAwayFirst_andIgnoresSecondCall_without_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).keyguardGoingAway(0)

        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()
        verifyNoMoreInteractions(keyguardTransitions)
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun setSurfaceBehindVisibility_goesAwayFirst_andIgnoresSecondCall_with_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(true, false)
        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(false, false)

        underTest.setSurfaceBehindVisibility(true)
        uiBgExecutor.runAllReady()
        verifyNoMoreInteractions(keyguardTransitions)
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    @RequiresFlagsEnabled(SysuiFlags.FLAG_END_GOING_AWAY_TRANSITION_ON_LOCKSCREEN_SHOWN)
    fun setSurfaceBehindVisibilityFalse_setsLockscreenVisibilityAndEndsGoingAwayAnimation_without_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(eq(true), any())

        // Show the surface behind, then hide it.
        underTest.setSurfaceBehindVisibility(true)
        val finishedCallback = callOnKeyguardGoingAwayRemoteAnimationStart()

        uiBgExecutor.runAllReady()
        underTest.setSurfaceBehindVisibility(false)
        uiBgExecutor.runAllReady()
        executor.runAllReady()

        verify(activityTaskManagerService, times(2)).setLockScreenShown(eq(true), any())
        verify(finishedCallback, times(1)).onAnimationFinished()
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX,
        SysuiFlags.FLAG_END_GOING_AWAY_TRANSITION_ON_LOCKSCREEN_SHOWN,
    )
    fun setSurfaceBehindVisibilityFalse_setsLockscreenVisibility_with_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(eq(true), any())

        // Show the surface behind, then hide it.
        underTest.setSurfaceBehindVisibility(true)

        uiBgExecutor.runAllReady()
        underTest.setSurfaceBehindVisibility(false)
        uiBgExecutor.runAllReady()
        executor.runAllReady()

        verify(keyguardTransitions, times(2)).startKeyguardTransition(eq(true), any())
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    @RequiresFlagsEnabled(SysuiFlags.FLAG_END_GOING_AWAY_TRANSITION_ON_LOCKSCREEN_SHOWN)
    fun setLsVisibilityTrue_setsLockscreenVisibilityAndEndsGoingAwayAnimation_without_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(activityTaskManagerService).setLockScreenShown(eq(true), any())

        // Show the surface behind, then hide it.
        underTest.setSurfaceBehindVisibility(true)
        val finishedCallback = callOnKeyguardGoingAwayRemoteAnimationStart()

        uiBgExecutor.runAllReady()
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        executor.runAllReady()
        verify(activityTaskManagerService, times(2)).setLockScreenShown(eq(true), any())
        verify(finishedCallback, times(1)).onAnimationFinished()
    }

    @Test
    @RequiresFlagsEnabled(
        Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX,
        SysuiFlags.FLAG_END_GOING_AWAY_TRANSITION_ON_LOCKSCREEN_SHOWN,
    )
    fun setLsVisibilityTrue_setsLockscreenVisibility_with_keyguard_shell_transitions() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions).startKeyguardTransition(eq(true), any())

        // Show the surface behind, then hide it.
        underTest.setSurfaceBehindVisibility(true)

        uiBgExecutor.runAllReady()
        underTest.setLockscreenShowing(true)
        executor.runAllReady()
        uiBgExecutor.runAllReady()
        verify(keyguardTransitions, times(2)).startKeyguardTransition(eq(true), any())
    }

    @Test
    @DisableSceneContainer
    fun remoteAnimationInstantlyFinished_ifDismissTransitionNotStarted() {
        val mockedTransaction = mock<SurfaceControl.Transaction>()

        // Call the onAlreadyGone callback immediately.
        doAnswer { invocation -> (invocation.getArgument(1) as (() -> Unit)).invoke() }
            .whenever(keyguardDismissTransitionInteractor)
            .startDismissKeyguardTransition(any(), any())

        // Or, if flexiglass is enabled, return that the device is already entered so that we call
        // the callback immediately.
        whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(true))

        whenever(selectedUserInteractor.getSelectedUserId()).thenReturn(0)
        underTest.onKeyguardServiceSystemReady()

        val params = mock<Params>()
        whenever(params.apps).thenReturn(arrayOf(mock<AnimatedSurface>()))
        whenever(params.startTransaction).thenReturn(mockedTransaction)
        whenever(params.hasFinishedCallback()).thenReturn(true)

        underTest.onKeyguardGoingAwayRemoteAnimationStart(params)

        verify(params).invokeCallback(eq(mockedTransaction))
    }

    @Test
    fun remoteAnimationNotInstantlyFinished_wmRequestsAnimationOnBoot() {
        whenever(deviceEntryInteractor.isDeviceEntered).thenReturn(MutableStateFlow(false))
        whenever(selectedUserInteractor.getSelectedUserId()).thenReturn(0)
        val mockedCallback = callOnKeyguardGoingAwayRemoteAnimationStart()

        verify(mockedCallback, never()).onAnimationFinished()
        verifyNoMoreInteractions(mockedCallback)
    }

    /**
     * Calls onKeyguardGoingAwayRemoteAnimationStart with mocked values and returns the mocked
     * finished callback.
     */
    private fun callOnKeyguardGoingAwayRemoteAnimationStart(): IRemoteAnimationFinishedCallback {
        val mockedCallback = mock<IRemoteAnimationFinishedCallback>()
        underTest.onKeyguardGoingAwayRemoteAnimationStart(
            Params.create(
                /* startTime= */ 0L,
                /* fadeoutDuration= */ 0L,
                /* transit= */ 0,
                /* apps= */ arrayOf(mock<RemoteAnimationTarget>()),
                /* wallpapers= */ emptyArray<RemoteAnimationTarget>(),
                /* nonApps= */ emptyArray<RemoteAnimationTarget>(),
                /* finishedCallback= */ mockedCallback,
            )
        )
        return mockedCallback
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun lockscreenReshown_evenIfAlreadyShowing_ifSurfaceInvisible() {
        underTest.setLockscreenShowing(true)
        underTest.setSurfaceBehindVisibility(true)

        uiBgExecutor.runAllReady()

        verify(activityTaskManagerService).setLockScreenShown(eq(true), any())
        verify(activityTaskManagerService).keyguardGoingAway(anyInt())

        underTest.onKeyguardGoingAwayRemoteAnimationCancelled()
        executor.runAllReady()

        underTest.setSurfaceBehindVisibility(false)
        uiBgExecutor.runAllReady()

        verify(activityTaskManagerService, times(2)).setLockScreenShown(eq(true), any())
    }

    @Test
    @RequiresFlagsEnabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun lockscreenReshown_evenIfAlreadyShowing_ifSurfaceInvisible_shellTransitions() {
        underTest.setLockscreenShowing(true)
        underTest.setSurfaceBehindVisibility(true)

        uiBgExecutor.runAllReady()

        verify(keyguardTransitions).startKeyguardTransition(eq(true), any())
        verify(keyguardTransitions).startKeyguardTransition(eq(false), eq(false))

        underTest.onKeyguardGoingAwayRemoteAnimationCancelled()
        executor.runAllReady()

        underTest.setSurfaceBehindVisibility(false)
        uiBgExecutor.runAllReady()

        verify(keyguardTransitions, times(2)).startKeyguardTransition(eq(true), any())
    }

    @Test
    @RequiresFlagsDisabled(Flags.FLAG_ENSURE_KEYGUARD_DOES_TRANSITION_STARTING_BUG_FIX)
    fun lockscreenEventuallyShown_ifReshown_afterGoingAwayExecutionDelayed() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        clearInvocations(activityTaskManagerService)

        // Trigger keyguardGoingAway, then immediately setLockScreenShown before going away runs on
        // the uiBgExecutor.
        underTest.setSurfaceBehindVisibility(true)
        underTest.setLockscreenShowing(true)

        // Next ready should be the keyguardGoingAway call.
        uiBgExecutor.runNextReady()
        verify(activityTaskManagerService).keyguardGoingAway(anyInt())
        verify(activityTaskManagerService, never()).setLockScreenShown(any(), any())
        clearInvocations(activityTaskManagerService)

        // Then, the setLockScreenShown call, which should have been enqueued when we called
        // setLockScreenShown(true) even though keyguardGoingAway() hadn't yet been called.
        uiBgExecutor.runNextReady()
        verify(activityTaskManagerService).setLockScreenShown(eq(true), any())
        verify(activityTaskManagerService, never()).keyguardGoingAway(anyInt())
        clearInvocations(activityTaskManagerService)

        // Shouldn't be anything left in the queue.
        uiBgExecutor.runAllReady()
        verifyNoMoreInteractions(activityTaskManagerService)
    }

    @Test
    @EnableSceneContainer
    fun setLockscreenShowing_trustManagerReportKeyguardShowingChanged() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(trustManager).reportKeyguardShowingChanged()

        underTest.setLockscreenShowing(false)
        uiBgExecutor.runAllReady()
        verify(trustManager, times(2)).reportKeyguardShowingChanged()

        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(trustManager, times(3)).reportKeyguardShowingChanged()

        // no change in state will NOT call reportKeyguardShowingChanged
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()
        verify(trustManager, times(3)).reportKeyguardShowingChanged()

        underTest.setLockscreenShowing(false)
        uiBgExecutor.runAllReady()
        verify(trustManager, times(4)).reportKeyguardShowingChanged()

        // no change in state will NOT call reportKeyguardShowingChanged
        underTest.setLockscreenShowing(false)
        uiBgExecutor.runAllReady()
        verify(trustManager, times(4)).reportKeyguardShowingChanged()
    }

    @Test
    @EnableSceneContainer
    fun setLockscreenShowingFalse_trustManagerReportKeyguardShowingChanged() {
        underTest.setLockscreenShowing(false)
        uiBgExecutor.runAllReady()
        verify(trustManager).reportKeyguardShowingChanged()
    }

    @Test
    @RequiresFlagsEnabled(SysuiFlags.FLAG_MOVE_KEYGUARD_GOING_AWAY)
    fun isKeyguardGoingAway_flagEnabled_notifiesNotificationShadeWindowController() {
        underTest.setLockscreenShowing(true)
        uiBgExecutor.runAllReady()

        underTest.setSurfaceBehindVisibility(true)
        executor.runAllReady()
        verify(notificationShadeWindowController).setKeyguardGoingAway(true)

        underTest.setUsingGoingAwayRemoteAnimation(false)
        executor.runAllReady()
        verify(notificationShadeWindowController).setKeyguardGoingAway(false)
    }
}
