/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.systemui.statusbar.notification.stack.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.compose.animation.scene.ObservableTransitionState.Transition
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.systemui.Flags
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.Flags.FLAG_DUAL_SHADE_NSSL_EXPANSION_FIX
import com.android.systemui.Flags.FLAG_NOTIF_FOCUSABLE_WITH_QS_OPEN
import com.android.systemui.SysuiTestCase
import com.android.systemui.brightness.domain.interactor.brightnessMirrorShowingInteractor
import com.android.systemui.deviceentry.data.repository.deviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.notifications.visualalerts.headsup.data.repository.UnconfinedFakeHeadsUpRowRepository
import com.android.systemui.notifications.visualalerts.shared.PinnedStatus
import com.android.systemui.res.R
import com.android.systemui.scene.data.repository.sceneContainerRepository
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.statusbar.notification.stack.data.repository.headsUpNotificationRepository
import com.android.systemui.statusbar.notification.stack.domain.interactor.notificationStackAppearanceInteractor
import com.android.systemui.statusbar.notification.stack.shared.model.NotificationShadeChildType
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimBounds
import com.android.systemui.statusbar.notification.stack.shared.model.ShadeScrimShape
import com.android.systemui.statusbar.policy.fakeConfigurationController
import com.android.systemui.testKosmos
import com.android.systemui.util.state.SynchronouslyObservableState
import com.android.systemui.util.state.observableStateOf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class NotificationScrollViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { notificationScrollViewModel }

    private val fakePinnedHun =
        UnconfinedFakeHeadsUpRowRepository(
            key = "test_hun",
            pinnedStatus = MutableStateFlow(PinnedStatus.PinnedByUser),
        )

    @Before
    fun setUp(): Unit =
        with(kosmos) {
            sceneContainerStartable.start()
            underTest.activateIn(testScope)
        }

    @Test
    fun getQsPanelScrim_clears() =
        kosmos.runTest {
            var actual: ShadeScrimShape? = null
            val viewLeft = observableStateOf(10)
            val disposable = underTest.getQsScrimShape(viewLeft).observe { shape -> actual = shape }

            assertThat(actual).isNull()
            notificationStackAppearanceInteractor.setQsPanelShapeInWindow(
                ShadeScrimShape(
                    bounds = ShadeScrimBounds(left = 10f, top = 0f, right = 710f, bottom = 600f),
                    topRadius = 0,
                    bottomRadius = 100,
                )
            )
            assertThat(actual).isNotNull()
            notificationStackAppearanceInteractor.setQsPanelShapeInWindow(null)
            assertThat(actual).isNull()

            disposable.dispose()
        }

    @Test
    fun getQsPanelScrim_includesLeftOffset() =
        kosmos.runTest {
            var actual: ShadeScrimShape? = null
            val viewLeft = observableStateOf(10)
            val disposable = underTest.getQsScrimShape(viewLeft).observe { shape -> actual = shape }

            val shapeInWindow =
                ShadeScrimShape(
                    bounds = ShadeScrimBounds(left = 10f, top = 0f, right = 710f, bottom = 600f),
                    topRadius = 0,
                    bottomRadius = 100,
                )

            val expected =
                ShadeScrimShape(
                    bounds = ShadeScrimBounds(left = 0f, top = 0f, right = 700f, bottom = 600f),
                    topRadius = 0,
                    bottomRadius = 100,
                )

            notificationStackAppearanceInteractor.setQsPanelShapeInWindow(shapeInWindow)

            assertThat(actual).isEqualTo(expected)

            disposable.dispose()
        }

    @Test
    fun getQsPanelScrim_updatesWhenLeftOffsetUpdates() =
        kosmos.runTest {
            var actual: ShadeScrimShape? = null
            val viewLeft = SynchronouslyObservableState(0)
            val disposable = underTest.getQsScrimShape(viewLeft).observe { shape -> actual = shape }

            val shapeInWindow =
                ShadeScrimShape(
                    bounds = ShadeScrimBounds(left = 10f, top = 0f, right = 710f, bottom = 600f),
                    topRadius = 0,
                    bottomRadius = 100,
                )

            notificationStackAppearanceInteractor.setQsPanelShapeInWindow(shapeInWindow)

            assertThat(actual).isEqualTo(shapeInWindow)

            viewLeft.value = 10

            val expected =
                ShadeScrimShape(
                    bounds = ShadeScrimBounds(left = 0f, top = 0f, right = 700f, bottom = 600f),
                    topRadius = 0,
                    bottomRadius = 100,
                )

            assertThat(actual).isEqualTo(expected)

            disposable.dispose()
        }

    @Test
    fun noDualShade_brightnessMirrorShowing_notInteractive() =
        kosmos.runTest {
            enableSingleShade()
            val interactive by collectLastValue(underTest.interactive)

            brightnessMirrorShowingInteractor.setMirrorShowing(false)
            assertThat(interactive).isTrue()

            brightnessMirrorShowingInteractor.setMirrorShowing(true)
            assertThat(interactive).isFalse()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun interactive_whenBlurredAndHunIsPinned_isTrue() =
        kosmos.runTest {
            enableDualShade()
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the background is blurred and a HUN is pinned
            prepareStateForInteractive(isBlurred = true, isHunPinned = true)

            // THEN the notification stack is interactive (because of the HUN)
            assertThat(interactive).isTrue()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun interactive_whenBlurredAndNoHun_isFalse() =
        kosmos.runTest {
            enableDualShade()
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the background is blurred and no HUN is pinned
            prepareStateForInteractive(isBlurred = true, isHunPinned = false)

            // THEN the notification stack is NOT interactive
            assertThat(interactive).isFalse()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun interactive_whenNotBlurredAndHunIsPinned_isTrue() =
        kosmos.runTest {
            enableDualShade()
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the background is not blurred but a HUN is still pinned
            prepareStateForInteractive(isBlurred = false, isHunPinned = true)

            // THEN the notification stack is interactive
            assertThat(interactive).isTrue()
        }

    @Test
    fun allowScrimClipping_toShadeScene_true() =
        kosmos.runTest {
            enableSingleShade()
            val allowScrimClipping by collectLastValue(underTest.allowScrimClipping)

            // GIVEN a transition to Shade scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Shade,
                        currentScene = flowOf(Scenes.Gone),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN allowScrimClipping is true
            assertThat(allowScrimClipping).isTrue()
        }

    @Test
    @EnableFlags(Flags.FLAG_FIX_NSSL_BLOCKING_QS, FLAG_DUAL_SHADE)
    fun interactive_whenOnLockscreenAndQsOverlayIsShowing_isFalse() =
        kosmos.runTest {
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the stack is otherwise interactive
            prepareStateForInteractive()

            // GIVEN we are on Lockscreen
            sceneInteractor.changeScene(Scenes.Lockscreen, "setup")
            sceneInteractor.setTransitionState(flowOf(Idle(Scenes.Lockscreen)))

            // AND QS Overlay is showing
            sceneInteractor.showOverlay(Overlays.QuickSettingsShade, "show")
            // On desktop dual shade, showing QS overlay implies full expansion
            setBlur(true)

            // THEN the notification stack is NOT interactive
            assertThat(interactive).isFalse()
        }

    @Test
    fun interactive_whenBouncerOverlayIsShowing_isFalse() =
        kosmos.runTest {
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the stack is interactive
            prepareStateForInteractive(isBouncerShowing = false)
            assertThat(sceneInteractor.currentOverlaysAsState).doesNotContain(Overlays.Bouncer)
            assertThat(interactive).isTrue()

            // WHEN the bouncer overlay is shown
            prepareStateForInteractive(isBouncerShowing = true)

            // THEN the notification stack is NOT interactive
            assertThat(sceneInteractor.currentOverlaysAsState).contains(Overlays.Bouncer)
            assertThat(interactive).isFalse()
        }

    @Test
    @EnableFlags(FLAG_NOTIF_FOCUSABLE_WITH_QS_OPEN)
    fun interactive_whenIdleOnQsScene_isFalse() =
        kosmos.runTest {
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the stack is otherwise interactive
            prepareStateForInteractive()

            // GIVEN we are idle on QuickSettings scene
            sceneInteractor.changeScene(Scenes.QuickSettings, "setup")
            sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(Scenes.QuickSettings))
            )

            // THEN the notification stack is NOT interactive
            assertThat(interactive).isFalse()
        }

    @Test
    @DisableFlags(FLAG_NOTIF_FOCUSABLE_WITH_QS_OPEN)
    fun interactive_whenIdleOnQsScene_flagDisabled_isTrue() =
        kosmos.runTest {
            val interactive by collectLastValue(underTest.interactive)

            // GIVEN the stack is otherwise interactive
            prepareStateForInteractive()

            // GIVEN we are idle on QuickSettings scene
            sceneInteractor.changeScene(Scenes.QuickSettings, "setup")
            sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(Scenes.QuickSettings))
            )

            // THEN the notification stack is interactive
            assertThat(interactive).isTrue()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    @DisableFlags(FLAG_DUAL_SHADE_NSSL_EXPANSION_FIX)
    fun allowScrimClipping_toNotifOverlay_false_whenFlagDisabled() =
        kosmos.runTest {
            val allowScrimClipping by collectLastValue(underTest.allowScrimClipping)

            // GIVEN a transition to NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.NotificationsShade,
                        fromContent = Scenes.Gone,
                        toContent = Overlays.NotificationsShade,
                        currentScene = Scenes.Gone,
                        currentOverlays = flowOf(emptySet()),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN allowScrimClipping is false
            assertThat(allowScrimClipping).isFalse()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @EnableFlags(FLAG_DUAL_SHADE, FLAG_DUAL_SHADE_NSSL_EXPANSION_FIX)
    fun allowScrimClipping_toNotifOverlay_true_whenFlagEnabled() =
        kosmos.runTest {
            val allowScrimClipping by collectLastValue(underTest.allowScrimClipping)

            // GIVEN a transition to NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.NotificationsShade,
                        fromContent = Scenes.Gone,
                        toContent = Overlays.NotificationsShade,
                        currentScene = Scenes.Gone,
                        currentOverlays = flowOf(emptySet()),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )
            testScope.runCurrent()

            // THEN allowScrimClipping is true
            assertThat(allowScrimClipping).isTrue()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun unclippedChildTypes_dualShade_transitionToNotifOverlay_emitsUnclippedTypes() =
        kosmos.runTest {
            enableDualShade()
            val unclippedChildTypes by collectLastValue(underTest.unclippedChildTypes)

            // GIVEN a transition to NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.NotificationsShade,
                        fromContent = Scenes.Gone,
                        toContent = Overlays.NotificationsShade,
                        currentScene = Scenes.Gone,
                        currentOverlays = flowOf(emptySet()),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN we emit the correct unclipped view types for the transition
            assertThat(unclippedChildTypes)
                .isEqualTo(
                    setOf(
                        NotificationShadeChildType.NotificationRow,
                        NotificationShadeChildType.Shelf,
                        NotificationShadeChildType.SectionHeader,
                    )
                )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun unclippedChildTypes_dualShade_transitionToQsOverlay_isEmpty() =
        kosmos.runTest {
            enableDualShade()
            val unclippedChildTypes by collectLastValue(underTest.unclippedChildTypes)

            // GIVEN a transition to QuickSettingsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.QuickSettingsShade,
                        fromContent = Scenes.Gone,
                        toContent = Overlays.QuickSettingsShade,
                        currentScene = Scenes.Gone,
                        currentOverlays = flowOf(emptySet()),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN no logical unclipped types are active
            assertThat(unclippedChildTypes).isEmpty()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun unclippedChildTypes_dualShade_idleNotifOverlay_isEmpty() =
        kosmos.runTest {
            enableDualShade()
            val unclippedChildTypes by collectLastValue(underTest.unclippedChildTypes)

            // GIVEN idle state on NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = setOf(Overlays.NotificationsShade),
                    )
                )
            )

            // THEN no logical unclipped types are active
            assertThat(unclippedChildTypes).isEmpty()
        }

    @Test
    fun unclippedChildTypes_singleShade_isEmpty() =
        kosmos.runTest {
            enableSingleShade()
            val unclippedChildTypes by collectLastValue(underTest.unclippedChildTypes)

            // GIVEN a transition to Shade scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.Gone,
                        toScene = Scenes.Shade,
                        currentScene = flowOf(Scenes.Gone),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN no logical unclipped types are active
            assertThat(unclippedChildTypes).isEmpty()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    @DisableFlags(FLAG_DUAL_SHADE_NSSL_EXPANSION_FIX)
    fun unclippedChildTypes_dualShade_transitionToNotifOverlay_emitsEvenWhenFlagDisabled() =
        kosmos.runTest {
            // GIVEN the fix flag is disabled, the ViewModel remains flag-free and still emits
            enableDualShade()
            val unclippedChildTypes by collectLastValue(underTest.unclippedChildTypes)

            // GIVEN a transition to NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.NotificationsShade,
                        fromContent = Scenes.Gone,
                        toContent = Overlays.NotificationsShade,
                        currentScene = Scenes.Gone,
                        currentOverlays = flowOf(emptySet()),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN the ViewModel still emits the set because it is flag-free
            assertThat(unclippedChildTypes)
                .isEqualTo(
                    setOf(
                        NotificationShadeChildType.NotificationRow,
                        NotificationShadeChildType.Shelf,
                        NotificationShadeChildType.SectionHeader,
                    )
                )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_singleShade_idleQuickSettings_EndHeightOnly() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN transition states shows idling on the QuickSettings scene
            sceneContainerRepository.setTransitionState(
                flowOf(Idle(currentScene = Scenes.QuickSettings))
            )

            // THEN suppressHeightUpdates is EndHeightOnly
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.EndHeightOnly)
        }
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_dualShade_idleQuickSettings_EndHeightOnly() {
        kosmos.runTest {
            enableDualShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN transition states shows idling on the QuickSettingsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = setOf(Overlays.QuickSettingsShade),
                    )
                )
            )

            // THEN suppressHeightUpdates is EndHeightOnly
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.EndHeightOnly)
        }
    }

    @Test
    fun suppressHeightUpdates_singleShade_idleShade_None() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN transition states shows idling on the Shade scene
            sceneContainerRepository.setTransitionState(flowOf(Idle(currentScene = Scenes.Shade)))

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_dualShade_idleShade_None() {
        kosmos.runTest {
            enableDualShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN transition states shows idling on the NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = setOf(Overlays.NotificationsShade),
                    )
                )
            )

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    fun suppressHeightUpdates_singleShade_transitionShadeToQuickSettings_EndHeightOnly() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from Shade to QuickSettings scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.Shade,
                        toScene = Scenes.QuickSettings,
                        currentScene = flowOf(Scenes.Shade),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN suppressHeightUpdates is EndHeightOnly
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.EndHeightOnly)
        }
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_dualShade_transitionShadeToQuickSettings_EndHeightOnly() {
        kosmos.runTest {
            enableDualShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from NotificationsShade to QuickSettingsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ReplaceOverlay(
                        fromOverlay = Overlays.NotificationsShade,
                        toOverlay = Overlays.QuickSettingsShade,
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = flowOf(setOf(Overlays.NotificationsShade)),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN suppressHeightUpdates is EndHeightOnly
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.EndHeightOnly)
        }
    }

    @Test
    fun suppressHeightUpdates_singleShade_transitionQuickSettingsToShade_None() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from QuickSettings to Shade scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.QuickSettings,
                        toScene = Scenes.Shade,
                        currentScene = flowOf(Scenes.QuickSettings),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_dualShade_transitionQuickSettingsToShade_None() {
        kosmos.runTest {
            enableDualShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from QuickSettingsShade to NotificationsShade overlay
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ReplaceOverlay(
                        fromOverlay = Overlays.QuickSettingsShade,
                        toOverlay = Overlays.NotificationsShade,
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = flowOf(setOf(Overlays.QuickSettingsShade)),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    fun suppressHeightUpdates_singleShade_transitionQuickSettingsToLockscreen_EndHeightOnly() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from QuickSettings to Lockscreen scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.QuickSettings,
                        toScene = Scenes.Lockscreen,
                        currentScene = flowOf(Scenes.QuickSettings),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN suppressHeightUpdates is EndHeightOnly
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.EndHeightOnly)
        }
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_dualShade_transitionQuickSettingsToLockscreen_EndHeightOnly() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from QuickSettingsShade overlay to Lockscreen scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.QuickSettingsShade,
                        fromContent = Overlays.QuickSettingsShade,
                        toContent = Scenes.Lockscreen,
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = flowOf(setOf(Overlays.QuickSettingsShade)),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN suppressHeightUpdates is EndHeightOnly
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.EndHeightOnly)
        }
    }

    @Test
    fun suppressHeightUpdates_transitionLockScreenToGone_All() {
        kosmos.runTest {
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from Lockscreen to Gone scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.Lockscreen,
                        toScene = Scenes.Gone,
                        currentScene = flowOf(Scenes.Lockscreen),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN suppressHeightUpdates is All
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.All)
        }
    }

    @Test
    fun suppressHeightUpdates_singleShade_transitionShadeToGone_None() {
        kosmos.runTest {
            enableSingleShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from Shade to Gone scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition(
                        fromScene = Scenes.Shade,
                        toScene = Scenes.Gone,
                        currentScene = flowOf(Scenes.Shade),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                    )
                )
            )

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun suppressHeightUpdates_dualShade_transitionShadeToGone_None() {
        kosmos.runTest {
            enableDualShade()
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from NotificationsShade overlay to Gone scene
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.NotificationsShade,
                        fromContent = Overlays.NotificationsShade,
                        toContent = Scenes.Gone,
                        currentScene = Scenes.Gone,
                        currentOverlays = flowOf(setOf(Overlays.NotificationsShade)),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    fun suppressHeightUpdates_transitionLockscreenToBouncer_All() {
        kosmos.runTest {
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from Lockscreen to show Bouncer
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.Bouncer,
                        fromContent = Scenes.Lockscreen,
                        toContent = Overlays.Bouncer,
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = flowOf(emptySet()),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN suppressHeightUpdates is All
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.All)
        }
    }

    @Test
    fun suppressHeightUpdates_transitionBouncerToLockscreen_None() {
        kosmos.runTest {
            val suppressHeightUpdates by collectLastValue(underTest.suppressHeightUpdates)

            // GIVEN a transition from Bouncer to Lockscreen
            sceneContainerRepository.setTransitionState(
                flowOf(
                    Transition.ShowOrHideOverlay(
                        overlay = Overlays.Bouncer,
                        fromContent = Overlays.Bouncer,
                        toContent = Scenes.Lockscreen,
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = flowOf(setOf(Overlays.Bouncer)),
                        progress = flowOf(0.5f),
                        isInitiatedByUserInput = true,
                        isUserInputOngoing = flowOf(true),
                        previewProgress = flowOf(0f),
                        isInPreviewStage = flowOf(false),
                    )
                )
            )

            // THEN suppressHeightUpdates is None
            assertThat(suppressHeightUpdates)
                .isEqualTo(NotificationScrollViewModel.HeightSuppressionState.None)
        }
    }

    @Test
    fun isScrollable_whenSingleShadeActive() =
        kosmos.runTest {
            enableSingleShade()
            unlockDevice()
            val isScrollable by collectLastValue(underTest.isScrollable)

            // Gone -> false
            sceneInteractor.snapToScene(Scenes.Gone, "Gone scene")
            assertThat(isScrollable).isFalse()

            // Shade -> true
            sceneInteractor.snapToScene(Scenes.Shade, "Shade scene")
            assertThat(isScrollable).isTrue()

            // Lockscreen -> false
            sceneInteractor.snapToScene(Scenes.Lockscreen, "Lockscreen scene")
            assertThat(isScrollable).isFalse()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun isScrollable_whenDualShadeActive() =
        kosmos.runTest {
            enableDualShade()
            unlockDevice()
            val isScrollable by collectLastValue(underTest.isScrollable)

            // Idle on Gone (no overlays) -> false
            sceneInteractor.snapToScene(Scenes.Gone, "Gone scene")
            assertThat(isScrollable).isFalse()

            // NotificationsShade overlay on Gone -> true
            sceneInteractor.snapToScene(Scenes.Gone, "Gone scene")
            sceneInteractor.showOverlay(Overlays.NotificationsShade, "NotificationsShade active")
            assertThat(isScrollable).isTrue()

            // QuickSettingsShade overlay on Gone -> false
            sceneInteractor.snapToScene(Scenes.Gone, "Gone scene")
            sceneInteractor.showOverlay(Overlays.QuickSettingsShade, "QuickSettingsShade active")
            assertThat(isScrollable).isFalse()
        }

    @Test
    fun expandFraction_delegatesToInteractor() =
        kosmos.runTest {
            enableSingleShade()
            unlockDevice()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Gone,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0.0f) },
                verifyTransitionStep = { _ -> },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1.0f) },
            )
        }

    @Test
    fun scrimClippingRadius_singleShade() =
        kosmos.runTest {
            val clippingRadius by collectLastValue(notificationScrollViewModel.scrimClippingRadius)
            overrideResource(R.dimen.overlay_panel_shape_radius, 50)
            overrideResource(R.dimen.notification_scrim_corner_radius, 30)
            fakeConfigurationController.notifyDensityOrFontScaleChanged()

            enableSingleShade()
            assertThat(clippingRadius).isEqualTo(30)
        }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun scrimClippingRadius_splitShade() =
        kosmos.runTest {
            val clippingRadius by collectLastValue(notificationScrollViewModel.scrimClippingRadius)
            overrideResource(R.dimen.overlay_panel_shape_radius, 50)
            overrideResource(R.dimen.notification_scrim_corner_radius, 30)
            fakeConfigurationController.notifyDensityOrFontScaleChanged()

            enableSplitShade()
            assertThat(clippingRadius).isEqualTo(30)
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun scrimClippingRadius_dualShade() =
        kosmos.runTest {
            val clippingRadius by collectLastValue(notificationScrollViewModel.scrimClippingRadius)
            overrideResource(R.dimen.overlay_panel_shape_radius, 50)
            overrideResource(R.dimen.notification_scrim_corner_radius, 30)
            fakeConfigurationController.notifyDensityOrFontScaleChanged()

            enableDualShade()
            assertThat(clippingRadius).isEqualTo(50)
        }

    @Test
    fun shelfWidthFraction_idleGone() =
        kosmos.runTest {
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            unlockDevice()

            sceneContainerRepository.setTransitionState(flowOf(Idle(currentScene = Scenes.Gone)))

            assertThat(shelfWidthFraction).isZero()
        }

    @Test
    fun shelfWidthFraction_idleLockscreen() =
        kosmos.runTest {
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            sceneContainerRepository.setTransitionState(
                flowOf(Idle(currentScene = Scenes.Lockscreen))
            )

            assertThat(shelfWidthFraction).isZero()
        }

    @Test
    fun shelfWidthFraction_singleShade_idleShade() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            sceneContainerRepository.setTransitionState(flowOf(Idle(currentScene = Scenes.Shade)))

            assertThat(shelfWidthFraction).isEqualTo(1f)
        }

    @Test
    fun shelfWidthFraction_singleShade_idleQuickSettings() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            sceneContainerRepository.setTransitionState(
                flowOf(Idle(currentScene = Scenes.QuickSettings))
            )

            assertThat(shelfWidthFraction).isZero()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_idleNotificationsShadeOverGone() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            unlockDevice()

            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Gone,
                        currentOverlays = setOf(Overlays.NotificationsShade),
                    )
                )
            )

            assertThat(shelfWidthFraction).isEqualTo(1f)
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_idleQuickSettingsShadeOverGone() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            unlockDevice()

            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Gone,
                        currentOverlays = setOf(Overlays.QuickSettingsShade),
                    )
                )
            )

            assertThat(shelfWidthFraction).isZero()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_idleNotificationsShadeOverLockscreen() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = setOf(Overlays.NotificationsShade),
                    )
                )
            )

            assertThat(shelfWidthFraction).isEqualTo(1f)
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_idleQuickSettingsShadeOverLockscreen() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            sceneContainerRepository.setTransitionState(
                flowOf(
                    Idle(
                        currentScene = Scenes.Lockscreen,
                        currentOverlays = setOf(Overlays.QuickSettingsShade),
                    )
                )
            )

            assertThat(shelfWidthFraction).isZero()
        }

    @Test
    fun shelfWidthFraction_singleShade_transitionLockscreenToShade() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(shelfWidthFraction).isZero() },
                verifyTransitionStep = { progress ->
                    assertThat(shelfWidthFraction).isEqualTo(progress)
                },
                verifyIdleOnTargetScene = { assertThat(shelfWidthFraction).isEqualTo(1f) },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_transitionLockscreenToNotificationsShade() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveShowOverlayTransition(
                currentScene = Scenes.Lockscreen,
                overlay = Overlays.NotificationsShade,
                verifyOverlayHidden = { assertThat(shelfWidthFraction).isZero() },
                verifyTransitionStep = { progress ->
                    assertThat(shelfWidthFraction).isEqualTo(progress)
                },
                verifyOverlayShown = { assertThat(shelfWidthFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shelfWidthFraction_singleShade_transitionLockscreenToQuickSettings() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.QuickSettings,
                verifyIdleOnCurrentScene = { assertThat(shelfWidthFraction).isZero() },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isZero() },
                verifyIdleOnTargetScene = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_transitionLockscreenToQuickSettingsShade() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveShowOverlayTransition(
                currentScene = Scenes.Lockscreen,
                overlay = Overlays.QuickSettingsShade,
                verifyOverlayHidden = { assertThat(shelfWidthFraction).isZero() },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isZero() },
                verifyOverlayShown = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    fun shelfWidthFraction_singleShade_transitionShadeToLockscreen() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isEqualTo(1) },
                verifyIdleOnTargetScene = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_transitionNotificationsShadeToLockscreen() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveHideOverlayTransition(
                overlay = Overlays.NotificationsShade,
                currentScene = Scenes.Lockscreen,
                verifyOverlayShown = { assertThat(shelfWidthFraction).isEqualTo(1) },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isEqualTo(1) },
                verifyOverlayHidden = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    fun shelfWidthFraction_singleShade_transitionQuickSettingsToLockscreen() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveSceneTransition(
                currentScene = Scenes.QuickSettings,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(shelfWidthFraction).isZero() },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isZero() },
                verifyIdleOnTargetScene = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_transitionQuickSettingsShadeToLockscreen() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveHideOverlayTransition(
                overlay = Overlays.QuickSettingsShade,
                currentScene = Scenes.Lockscreen,
                verifyOverlayShown = { assertThat(shelfWidthFraction).isZero() },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isZero() },
                verifyOverlayHidden = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    fun shelfWidthFraction_singleShade_transitionShadeToQuickSettings() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.QuickSettings,
                verifyIdleOnCurrentScene = { assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    fun shelfWidthFraction_singleShade_transitionShadeToGone() =
        kosmos.runTest {
            enableSingleShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.Gone,
                verifyIdleOnCurrentScene = { assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shelfWidthFraction_dualShade_transitionNotificationsShadeToGone() =
        kosmos.runTest {
            enableDualShade()
            val shelfWidthFraction by collectLastValue(underTest.shelfWidthFraction)

            unlockDevice()

            driveHideOverlayTransition(
                overlay = Overlays.NotificationsShade,
                currentScene = Scenes.Gone,
                verifyOverlayShown = { assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(shelfWidthFraction).isEqualTo(1f) },
                verifyOverlayHidden = { assertThat(shelfWidthFraction).isZero() },
            )
        }

    private fun Kosmos.unlockDevice() {
        deviceEntryRepository.deviceUnlockStatus.value =
            DeviceUnlockStatus(isUnlocked = true, deviceUnlockSource = null)
    }

    private fun Kosmos.driveSceneTransition(
        currentScene: SceneKey,
        targetScene: SceneKey,
        verifyIdleOnCurrentScene: () -> Unit,
        verifyTransitionStep: (progress: Float) -> Unit,
        verifyIdleOnTargetScene: () -> Unit,
        transitionKey: TransitionKey? = null,
    ) {
        // Idle on current Scene
        val transitionState =
            MutableStateFlow<ObservableTransitionState>(Idle(currentScene = currentScene))
        sceneInteractor.snapToScene(currentScene, "Setup currentScene.")
        sceneInteractor.setTransitionState(transitionState)
        verifyIdleOnCurrentScene()

        sceneInteractor.changeScene(targetScene, "Switch to targetScene.")
        val transitionProgress = MutableStateFlow(0f)
        transitionState.value =
            Transition(
                fromScene = currentScene,
                toScene = targetScene,
                currentScene = flowOf(targetScene),
                progress = transitionProgress,
                isInitiatedByUserInput = true,
                isUserInputOngoing = flowOf(false),
                key = transitionKey,
            )
        val steps = 10
        repeat(steps) { repetition ->
            // Transitioning to the target Scene
            val progress = (1f / steps) * (repetition + 1)
            transitionProgress.value = progress
            verifyTransitionStep(progress)
        }

        // Idle on the target Scene
        transitionState.value = Idle(currentScene = targetScene)
        verifyIdleOnTargetScene()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun useAccordionExpansion_trueForSingleShade() =
        kosmos.runTest {
            val useAccordionExpansion by collectLastValue(underTest.useAccordionExpansion)

            kosmos.enableSingleShade()
            testScope.runCurrent()

            assertThat(useAccordionExpansion).isTrue()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun useAccordionExpansion_trueForSplitShade() =
        kosmos.runTest {
            val useAccordionExpansion by collectLastValue(underTest.useAccordionExpansion)

            kosmos.enableSplitShade()
            testScope.runCurrent()

            assertThat(useAccordionExpansion).isTrue()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun useAccordionExpansion_falseForDualShade() =
        kosmos.runTest {
            val useAccordionExpansion by collectLastValue(underTest.useAccordionExpansion)

            kosmos.enableDualShade()
            testScope.runCurrent()

            assertThat(useAccordionExpansion).isFalse()
        }

    private fun Kosmos.driveShowOverlayTransition(
        currentScene: SceneKey,
        overlay: OverlayKey,
        verifyOverlayHidden: () -> Unit,
        verifyTransitionStep: (progress: Float) -> Unit,
        verifyOverlayShown: () -> Unit,
        transitionKey: TransitionKey? = null,
    ) {
        // Idle on current Scene (without overlay)
        val transitionState =
            MutableStateFlow<ObservableTransitionState>(Idle(currentScene = currentScene))
        sceneInteractor.snapToScene(currentScene, "Setup currentScene.")
        sceneInteractor.setTransitionState(transitionState)
        verifyOverlayHidden()

        sceneInteractor.showOverlay(overlay, "show overlay.")
        val transitionProgress = MutableStateFlow(0f)
        transitionState.value =
            Transition.showOverlay(
                overlay = overlay,
                fromScene = currentScene,
                progress = transitionProgress,
                isInitiatedByUserInput = true,
                isUserInputOngoing = flowOf(false),
                currentOverlays = flowOf(emptySet()),
                key = transitionKey,
            )
        val steps = 10
        repeat(steps) { repetition ->
            // Transitioning to show verlay
            val progress = (1f / steps) * (repetition + 1)
            transitionProgress.value = progress
            verifyTransitionStep(progress)
        }

        // Idle on currentScene (with overlay)
        transitionState.value = Idle(currentScene = currentScene, currentOverlays = setOf(overlay))
        verifyOverlayShown()
    }

    private fun Kosmos.driveHideOverlayTransition(
        overlay: OverlayKey,
        currentScene: SceneKey,
        verifyOverlayShown: () -> Unit,
        verifyTransitionStep: (progress: Float) -> Unit,
        verifyOverlayHidden: () -> Unit,
        transitionKey: TransitionKey? = null,
    ) {
        val transitionState =
            MutableStateFlow<ObservableTransitionState>(
                Idle(currentScene = currentScene, currentOverlays = setOf(overlay))
            )

        // Idle on currentScene (with overlay)
        sceneInteractor.snapToScene(currentScene, "Setup currentScene.")
        sceneInteractor.instantlyShowOverlay(overlay, "Setup currentOverlays.")
        sceneInteractor.setTransitionState(transitionState)
        verifyOverlayShown()

        sceneInteractor.hideOverlay(overlay, "hide overlay.")
        val transitionProgress = MutableStateFlow(0f)
        transitionState.value =
            Transition.hideOverlay(
                overlay = overlay,
                toScene = currentScene,
                progress = transitionProgress,
                isInitiatedByUserInput = true,
                isUserInputOngoing = flowOf(false),
                currentOverlays = flowOf(emptySet()),
                key = transitionKey,
            )
        val steps = 10
        repeat(steps) { repetition ->
            // Transitioning to hide verlay
            val progress = (1f / steps) * (repetition + 1)
            transitionProgress.value = progress
            verifyTransitionStep(progress)
        }

        // Idle on current Scene (without overlay)
        transitionState.value = Idle(currentScene = currentScene)
        verifyOverlayHidden()
    }

    @Test
    fun shouldAnimateLockscreenDisplayConfigChange_IdleScenes() =
        kosmos.runTest {
            val shouldAnimate by
                collectLastValue(underTest.shouldAnimateLockscreenDisplayConfigChange)

            kosmos.setSceneTransition(Idle(Scenes.Gone))
            assertThat(shouldAnimate).isFalse()

            kosmos.setSceneTransition(Idle(Scenes.Shade))
            assertThat(shouldAnimate).isTrue()

            kosmos.setSceneTransition(Idle(Scenes.Lockscreen))
            assertThat(shouldAnimate).isTrue()
        }

    @Test
    fun shouldAnimateLockscreenDisplayConfigChange_LockscreenToGone() =
        kosmos.runTest {
            val shouldAnimate by
                collectLastValue(underTest.shouldAnimateLockscreenDisplayConfigChange)

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.Gone,
                verifyIdleOnCurrentScene = { assertThat(shouldAnimate).isTrue() },
                verifyTransitionStep = { _ -> assertThat(shouldAnimate).isTrue() },
                verifyIdleOnTargetScene = { assertThat(shouldAnimate).isFalse() },
            )
        }

    private fun Kosmos.setBlur(isBlurred: Boolean) {
        val expansion = if (isBlurred) 1f else 0f
        shadeTestUtil.setQsExpansion(expansion)
    }

    private fun Kosmos.setHunIsPinned(isPinned: Boolean) {
        headsUpNotificationRepository.setNotifications(
            if (isPinned) listOf(fakePinnedHun) else emptyList()
        )
    }

    /**
     * Sets up the baseline conditions for the `interactive` state.
     *
     * By default, this method configures the state such that the stack IS interactive (blur
     * fraction is 0f so blurIsPartial is true, and brightness mirror and bouncer are false).
     */
    private fun Kosmos.prepareStateForInteractive(
        isBlurred: Boolean = false,
        isHunPinned: Boolean = false,
        isBrightnessMirrorShowing: Boolean = false,
        isBouncerShowing: Boolean = false,
    ) {
        setBlur(isBlurred)
        setHunIsPinned(isHunPinned)
        brightnessMirrorShowingInteractor.setMirrorShowing(isBrightnessMirrorShowing)
        if (isBouncerShowing) {
            sceneInteractor.changeScene(Scenes.Lockscreen, "setup")
            sceneInteractor.showOverlay(Overlays.Bouncer, "show")
        }
    }
}
