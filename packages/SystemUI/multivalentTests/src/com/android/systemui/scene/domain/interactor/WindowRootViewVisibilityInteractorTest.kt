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

package com.android.systemui.scene.domain.interactor

import android.platform.test.flag.junit.FlagsParameterization
import android.testing.TestableLooper
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.internal.statusbar.IStatusBarService
import com.android.systemui.SysuiTestCase
import com.android.systemui.concurrency.fakeExecutor
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.andSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.keyguard.shared.model.StatusBarState
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.notifications.visualalerts.headsup.data.repository.FakeHeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.scene.data.repository.WindowRootViewVisibilityRepository
import com.android.systemui.scene.shared.flag.SceneContainerFlag
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.statusbar.NotificationPresenter
import com.android.systemui.statusbar.notification.data.repository.activeNotificationListRepository
import com.android.systemui.statusbar.notification.data.repository.setActiveNotifs
import com.android.systemui.statusbar.notification.domain.interactor.activeNotificationsInteractor
import com.android.systemui.statusbar.notification.headsup.HeadsUpManager
import com.android.systemui.statusbar.notification.init.NotificationsController
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.headsUpNotificationInteractor
import com.android.systemui.testKosmos
import com.android.systemui.util.concurrency.FakeExecutor
import com.android.systemui.util.mockito.any
import com.android.systemui.util.mockito.argumentCaptor
import com.android.systemui.util.mockito.mock
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.reset
import org.mockito.Mockito.verify
import org.mockito.kotlin.whenever
import platform.test.runner.parameterized.ParameterizedAndroidJunit4
import platform.test.runner.parameterized.Parameters

@SmallTest
@RunWith(ParameterizedAndroidJunit4::class)
@TestableLooper.RunWithLooper(setAsMainLooper = true)
class WindowRootViewVisibilityInteractorTest(flags: FlagsParameterization) : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val Kosmos.executor: FakeExecutor by Kosmos.Fixture { fakeExecutor }

    private val iStatusBarService = mock<IStatusBarService>()
    private lateinit var windowRootViewVisibilityRepository: WindowRootViewVisibilityRepository
    private val headsUpManager = mock<HeadsUpManager>()
    private val notificationPresenter = mock<NotificationPresenter>()
    private val notificationsController = mock<NotificationsController>()

    private lateinit var underTest: WindowRootViewVisibilityInteractor

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun getParams(): List<FlagsParameterization> {
            return FlagsParameterization.allCombinationsOf().andSceneContainer()
        }
    }

    init {
        mSetFlagsRule.setFlagsParameterization(flags)
    }

    @Before
    fun setUp() {
        with(kosmos) {
            windowRootViewVisibilityRepository =
                WindowRootViewVisibilityRepository(iStatusBarService, executor)
            underTest =
                WindowRootViewVisibilityInteractor(
                        testScope.backgroundScope,
                        windowRootViewVisibilityRepository,
                        keyguardRepository,
                        headsUpManager,
                        shadeInteractor,
                        powerInteractor,
                        activeNotificationsInteractor,
                        headsUpNotificationInteractor,
                        ::sceneInteractor,
                    )
                    .apply { setUp(notificationPresenter, notificationsController) }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isLockscreenOrShadeVisible_true() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisible)
        if (SceneContainerFlag.isEnabled) {
            // Idle: Current scene is Shade
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Shade)))
            runCurrent()
            assertThat(actual).isTrue()

            // Idle: Current scene is Lockscreen
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Lockscreen)))
            runCurrent()
            assertThat(actual).isTrue()

            // Idle: NotificationsShade overlay is present
            sceneInteractor.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Gone,
                        currentOverlays = setOf(Overlays.NotificationsShade),
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Idle: QuickSettingsShade overlay is present
            sceneInteractor.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Gone,
                        currentOverlays = setOf(Overlays.QuickSettingsShade),
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Test Transition States: To Shade
            val arbitraryProgress = flowOf(0.5f)
            val userInputOngoing = flowOf(true)

            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Shade,
                        currentScene = flowOf(Scenes.Shade),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Transition: From Shade
            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Shade,
                        toScene = Scenes.Gone,
                        currentScene = flowOf(Scenes.Gone),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Transition: To Lockscreen
            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Lockscreen,
                        currentScene = flowOf(Scenes.Lockscreen),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Transition: From Lockscreen
            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Lockscreen,
                        toScene = Scenes.Gone,
                        currentScene = flowOf(Scenes.Gone),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Transition: To NotificationsShade Overlay
            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition.showOverlay(
                        overlay = Overlays.NotificationsShade,
                        fromScene = Scenes.Gone,
                        currentOverlays = flowOf(setOf(Overlays.NotificationsShade)),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Transition: From QuickSettingsShade Overlay
            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition.hideOverlay(
                        overlay = Overlays.QuickSettingsShade,
                        toScene = Scenes.Gone, // The scene to which we return
                        currentOverlays = flowOf(emptySet()), // Overlays after this one is hidden
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()
        } else {
            underTest.setIsLockscreenOrShadeVisible(true)

            assertThat(actual).isTrue()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isLockscreenOrShadeVisible_false() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisible)
        if (SceneContainerFlag.isEnabled) {
            // Idle: Current scene is Gone
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Gone)))
            runCurrent()
            assertThat(actual).isFalse()

            // Idle: Current scene is QuickSettings (not an overlay in this context)
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.QuickSettings)))
            runCurrent()
            assertThat(actual).isFalse()

            // Idle: Current scene is Communal
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Communal)))
            runCurrent()
            assertThat(actual).isFalse()

            // Idle: Current scene is Dream
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Dream)))
            runCurrent()
            assertThat(actual).isFalse()

            // Transition: To a scene that is not Lockscreen or Shade.
            val arbitraryProgress = flowOf(0.5f)
            val userInputOngoing = flowOf(true)

            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Communal,
                        currentScene = flowOf(Scenes.Communal),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isFalse()
        } else {
            underTest.setIsLockscreenOrShadeVisible(false)

            assertThat(actual).isFalse()
        }
    }

    @Test
    @DisableSceneContainer
    // When SceneContainerFlag is enabled, setIsLockscreenOrShadeVisible directly
    // no longer controls the interactor's isLockscreenOrShadeVisible flow.
    fun isLockscreenOrShadeVisible_matchesRepo() {
        windowRootViewVisibilityRepository.setIsLockscreenOrShadeVisible(true)

        assertThat(underTest.isLockscreenOrShadeVisible.value).isTrue()

        windowRootViewVisibilityRepository.setIsLockscreenOrShadeVisible(false)

        assertThat(underTest.isLockscreenOrShadeVisible.value).isFalse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isShadeOrHunVisible_true() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isShadeOrHunVisible)
        if (SceneContainerFlag.isEnabled) {
            // Idle: Current scene is Shade
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Shade)))
            runCurrent()
            assertThat(actual).isTrue()

            // Test Transition States: To Shade
            val arbitraryProgress = flowOf(0.5f)
            val userInputOngoing = flowOf(true)

            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Shade,
                        currentScene = flowOf(Scenes.Shade),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()

            // Transition: From Shade
            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Shade,
                        toScene = Scenes.Gone,
                        currentScene = flowOf(Scenes.Gone),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isTrue()
        } else {
            underTest.setIsLockscreenOrShadeVisible(true)

            assertThat(actual).isTrue()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isShadeOrHunVisible_false() = kosmos.runTest {
        val actual by collectLastValue(underTest.isShadeOrHunVisible)
        if (SceneContainerFlag.isEnabled) {
            // Idle: Current scene is Gone
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Gone)))
            runCurrent()
            assertThat(actual).isFalse()

            // Idle: Current scene is Lockscreen
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Lockscreen)))
            runCurrent()
            assertThat(actual).isFalse()

            // Transition: To a scene that is not Shade.
            val arbitraryProgress = flowOf(0.5f)
            val userInputOngoing = flowOf(true)

            sceneInteractor.setTransitionState(
                flowOf(
                    ObservableTransitionState.Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Lockscreen,
                        currentScene = flowOf(Scenes.Lockscreen),
                        progress = arbitraryProgress,
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = userInputOngoing,
                    )
                )
            )
            runCurrent()
            assertThat(actual).isFalse()
        } else {
            underTest.setIsLockscreenOrShadeVisible(false)

            assertThat(actual).isFalse()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isShadeOrHunVisible_true_withPinnedRows() = kosmos.runTest {
        val actual by collectLastValue(underTest.isShadeOrHunVisible)
        if (SceneContainerFlag.isEnabled) {
            // Idle: Current scene is Gone (shade is not expanded)
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Gone)))
            runCurrent()
            assertThat(actual).isFalse()

            // GIVEN a pinned heads up row exists
            headsUpNotificationRepository.setNotifications(
                FakeHeadsUpRowRepository(key = "key 0", pinnedStatus = PinnedStatus.PinnedBySystem)
            )
            runCurrent()

            // THEN shade is considered visible because of the pinned row
            assertThat(actual).isTrue()
        } else {
            // Not applicable when SceneContainer is disabled
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isShadeOrHunVisible_false_whenAsleep() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isShadeOrHunVisible)
        if (SceneContainerFlag.isEnabled) {
            // Idle: Current scene is Shade
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Shade)))
            runCurrent()
            assertThat(actual).isTrue()

            // WHEN the device goes to sleep
            powerInteractor.setAsleepForTest()
            runCurrent()

            // THEN shade is no longer considered visible
            assertThat(actual).isFalse()
        } else {
            // Not applicable when SceneContainer is disabled
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun isLockscreenOrShadeVisibleAndInteractive_notVisible_false() = kosmos.runTest {
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisibleAndInteractive)
        powerInteractor.setAwakeForTest()

        if (SceneContainerFlag.isEnabled) {
            // When SceneContainerFlag is enabled, setIsLockscreenOrShadeVisible directly
            // no longer controls the interactor's isLockscreenOrShadeVisible flow.
            // Instead, we change the scene to one that results in isLockscreenOrShadeVisible
            // being false.
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Gone)))
            runCurrent()
        } else {
            underTest.setIsLockscreenOrShadeVisible(false)
        }
        assertThat(actual).isFalse()
    }

    @Test
    fun isLockscreenOrShadeVisibleAndInteractive_deviceAsleep_false() = kosmos.runTest {
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisibleAndInteractive)
        underTest.setIsLockscreenOrShadeVisible(true)

        powerInteractor.setAsleepForTest()

        assertThat(actual).isFalse()
    }

    @Test
    fun isLockscreenOrShadeVisibleAndInteractive_visibleAndAwake_true() = kosmos.runTest {
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisibleAndInteractive)

        underTest.setIsLockscreenOrShadeVisible(true)
        powerInteractor.setAwakeForTest()

        assertThat(actual).isTrue()
    }

    @Test
    fun isLockscreenOrShadeVisibleAndInteractive_visibleAndStartingToWake_true() = kosmos.runTest {
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisibleAndInteractive)

        underTest.setIsLockscreenOrShadeVisible(true)
        powerInteractor.setAwakeForTest()

        assertThat(actual).isTrue()
    }

    @Test
    fun isLockscreenOrShadeVisibleAndStartingToSleep_false() = kosmos.runTest {
        val actual by collectLastValue(underTest.isLockscreenOrShadeVisibleAndInteractive)

        underTest.setIsLockscreenOrShadeVisible(true)
        powerInteractor.setAsleepForTest()

        assertThat(actual).isFalse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lockscreenShadeInteractive_statusBarServiceNotified() = kosmos.runTest {
        underTest.start()

        makeLockscreenShadeVisible()
        runCurrent()
        executor.runAllReady()

        verify(iStatusBarService).onPanelRevealed(any(), any())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lockscreenShadeNotInteractive_statusBarServiceNotified() = kosmos.runTest {
        underTest.start()
        runCurrent()

        if (SceneContainerFlag.isEnabled) {
            // Lockscreen/Shade is visible and interactive
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Lockscreen)))
            runCurrent()
            powerInteractor.setAwakeForTest()
            runCurrent()
            executor.runAllReady()

            reset(iStatusBarService)

            // Make the lockscreen/shade "not interactive".
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Gone)))
            runCurrent()
            executor.runAllReady()
        } else {
            // First, make the shade visible
            makeLockscreenShadeVisible()
            runCurrent()
            reset(iStatusBarService)

            // WHEN lockscreen or shade is no longer visible
            underTest.setIsLockscreenOrShadeVisible(false)
            runCurrent()
            executor.runAllReady()
        }

        // THEN status bar service is notified
        verify(iStatusBarService).onPanelHidden()
    }

    @Test
    fun lockscreenShadeInteractive_presenterCollapsed_notifEffectsNotCleared() = kosmos.runTest {
        underTest.start()
        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE)

        whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(true)

        makeLockscreenShadeVisible()

        val shouldClearNotifEffects = argumentCaptor<Boolean>()
        verify(iStatusBarService).onPanelRevealed(shouldClearNotifEffects.capture(), any())
        assertThat(shouldClearNotifEffects.value).isFalse()
    }

    @Test
    fun lockscreenShadeInteractive_nullPresenter_notifEffectsNotCleared() = kosmos.runTest {
        underTest.start()
        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE)

        underTest.setUp(presenter = null, notificationsController)

        makeLockscreenShadeVisible()

        val shouldClearNotifEffects = argumentCaptor<Boolean>()
        verify(iStatusBarService).onPanelRevealed(shouldClearNotifEffects.capture(), any())
        assertThat(shouldClearNotifEffects.value).isFalse()
    }

    @Test
    fun lockscreenShadeInteractive_stateKeyguard_notifEffectsNotCleared() = kosmos.runTest {
        underTest.start()
        whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(false)

        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)

        makeLockscreenShadeVisible()

        val shouldClearNotifEffects = argumentCaptor<Boolean>()
        verify(iStatusBarService).onPanelRevealed(shouldClearNotifEffects.capture(), any())
        assertThat(shouldClearNotifEffects.value).isFalse()
    }

    @Test
    fun lockscreenShadeInteractive_stateShade_presenterNotCollapsed_notifEffectsCleared() =
        kosmos.runTest {
            underTest.start()
            whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(false)

            fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE)

            makeLockscreenShadeVisible()

            val shouldClearNotifEffects = argumentCaptor<Boolean>()
            verify(iStatusBarService).onPanelRevealed(shouldClearNotifEffects.capture(), any())
            assertThat(shouldClearNotifEffects.value).isTrue()
        }

    @Test
    fun lockscreenShadeInteractive_stateShadeLocked_presenterNotCollapsed_notifEffectsCleared() =
        kosmos.runTest {
            underTest.start()
            whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(false)

            fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE_LOCKED)

            makeLockscreenShadeVisible()

            val shouldClearNotifEffects = argumentCaptor<Boolean>()
            verify(iStatusBarService).onPanelRevealed(shouldClearNotifEffects.capture(), any())
            assertThat(shouldClearNotifEffects.value).isTrue()
        }

    @Test
    fun lockscreenShadeInteractive_hasHeadsUpAndNotifPresenterCollapsed_notifCountOne() =
        kosmos.runTest {
            underTest.start()

            whenever(headsUpManager.hasPinnedHeadsUp()).thenReturn(true)
            whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(true)
            activeNotificationListRepository.setActiveNotifs(4)

            makeLockscreenShadeVisible()

            val notifCount = argumentCaptor<Int>()
            verify(iStatusBarService).onPanelRevealed(any(), notifCount.capture())
            assertThat(notifCount.value).isEqualTo(1)
        }

    @Test
    fun lockscreenShadeInteractive_hasHeadsUpAndNullPresenter_notifCountOne() = kosmos.runTest {
        underTest.start()

        whenever(headsUpManager.hasPinnedHeadsUp()).thenReturn(true)
        underTest.setUp(presenter = null, notificationsController)

        makeLockscreenShadeVisible()

        val notifCount = argumentCaptor<Int>()
        verify(iStatusBarService).onPanelRevealed(any(), notifCount.capture())
        assertThat(notifCount.value).isEqualTo(1)
    }

    @Test
    fun lockscreenShadeInteractive_noHeadsUp_notifCountMatchesNotifController() = kosmos.runTest {
        underTest.start()
        whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(true)

        whenever(headsUpManager.hasPinnedHeadsUp()).thenReturn(false)
        activeNotificationListRepository.setActiveNotifs(9)

        makeLockscreenShadeVisible()

        val notifCount = argumentCaptor<Int>()
        verify(iStatusBarService).onPanelRevealed(any(), notifCount.capture())
        assertThat(notifCount.value).isEqualTo(9)
    }

    @Test
    fun lockscreenShadeInteractive_notifPresenterNotCollapsed_notifCountMatchesNotifController() =
        kosmos.runTest {
            underTest.start()
            whenever(headsUpManager.hasPinnedHeadsUp()).thenReturn(true)

            whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(false)
            activeNotificationListRepository.setActiveNotifs(8)

            makeLockscreenShadeVisible()

            val notifCount = argumentCaptor<Int>()
            verify(iStatusBarService).onPanelRevealed(any(), notifCount.capture())
            assertThat(notifCount.value).isEqualTo(8)
        }

    @Test
    fun lockscreenShadeInteractive_noHeadsUp_noNotifController_notifCountZero() = kosmos.runTest {
        underTest.start()
        whenever(notificationPresenter.isPresenterFullyCollapsed).thenReturn(true)

        whenever(headsUpManager.hasPinnedHeadsUp()).thenReturn(false)
        underTest.setUp(notificationPresenter, notificationsController = null)

        makeLockscreenShadeVisible()

        val notifCount = argumentCaptor<Int>()
        verify(iStatusBarService).onPanelRevealed(any(), notifCount.capture())
        assertThat(notifCount.value).isEqualTo(0)
    }

    private fun Kosmos.makeLockscreenShadeVisible() {
        if (SceneContainerFlag.isEnabled) {
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Lockscreen)))
        } else {
            underTest.setIsLockscreenOrShadeVisible(true)
        }

        powerInteractor.setAwakeForTest()
        runCurrent()
        executor.runAllReady()
    }
}
