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

package com.android.systemui.statusbar.notification.stack.domain.interactor

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.TransitionKey
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.deviceentry.data.repository.deviceEntryRepository
import com.android.systemui.deviceentry.shared.model.DeviceUnlockStatus
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.scene.data.model.sceneStackOf
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.domain.interactor.sceneBackInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.TransitionKeys.ToAlwaysOnDisplay
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationTransitionThresholds.EXPANSION_FOR_DELAYED_STACK_FADE_IN
import com.android.systemui.statusbar.notification.stack.ui.viewmodel.NotificationTransitionThresholds.EXPANSION_FOR_MAX_SCRIM_ALPHA
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class NotificationStackVisibilityInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()
    private val Kosmos.underTest by Kosmos.Fixture { notificationStackVisibilityInteractor }

    @Before fun setUp(): Unit = with(kosmos) { sceneContainerStartable.start() }

    @Test
    fun expandFraction_idleScenes() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)
            val isStackAtAllVisible by collectLastValue(underTest.isStackAtAllVisible)

            // Idle on Lockscreen -> fully expanded
            kosmos.setSceneTransition(Idle(Scenes.Lockscreen))
            assertThat(expandFraction).isEqualTo(1.0f)
            assertThat(isStackAtAllVisible).isTrue()

            // Idle on Shade -> fully expanded
            kosmos.setSceneTransition(Idle(Scenes.Shade))
            assertThat(expandFraction).isEqualTo(1.0f)
            assertThat(isStackAtAllVisible).isTrue()

            // Idle on Gone -> collapsed
            kosmos.setSceneTransition(Idle(Scenes.Gone))
            assertThat(expandFraction).isEqualTo(0.0f)
            assertThat(isStackAtAllVisible).isFalse()

            // Idle on Communal -> collapsed
            kosmos.setSceneTransition(Idle(Scenes.Communal))
            assertThat(expandFraction).isEqualTo(0.0f)
            assertThat(isStackAtAllVisible).isFalse()
        }

    @Test
    fun expandFraction_idleQuickSettings() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            // GIVEN backScene is Communal (suppressed)
            kosmos.setSceneTransition(Idle(Scenes.QuickSettings))
            kosmos.sceneBackInteractor.updateBackStack("test") { sceneStackOf(Scenes.Communal) }
            assertThat(expandFraction).isEqualTo(0.0f)

            // GIVEN backScene is Lockscreen (not suppressed)
            kosmos.sceneBackInteractor.updateBackStack("test") { sceneStackOf(Scenes.Lockscreen) }
            assertThat(expandFraction).isEqualTo(1.0f)
        }

    @Test
    fun shadeExpansion_singleShade_goneToShade() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Gone,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeExpansion_dualShade_goneToShade() =
        kosmos.runTest {
            enableDualShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveShowOverlayTransition(
                currentScene = Scenes.Gone,
                overlay = Overlays.NotificationsShade,
                verifyOverlayHidden = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(progress)
                },
                verifyOverlayShown = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_singleShade_shadeToGone() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.Gone,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(1 - progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeExpansion_dualShade_shadeToGone() =
        kosmos.runTest {
            enableDualShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveHideOverlayTransition(
                overlay = Overlays.NotificationsShade,
                currentScene = Scenes.Gone,
                verifyOverlayShown = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(1 - progress)
                },
                verifyOverlayHidden = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_shadeToQs() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.QuickSettings,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_qsToShade() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.QuickSettings,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_communalToQs_suppressesNotifications() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Communal,
                targetScene = Scenes.QuickSettings,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress -> assertThat(expandFraction).isEqualTo(0f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_dreamToQs_suppressesNotifications() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Dream,
                targetScene = Scenes.QuickSettings,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress -> assertThat(expandFraction).isEqualTo(0f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_singleShade_goneToQs() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Gone,
                targetScene = Scenes.QuickSettings,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction)
                        .isEqualTo(
                            (progress / EXPANSION_FOR_MAX_SCRIM_ALPHA -
                                    EXPANSION_FOR_DELAYED_STACK_FADE_IN)
                                .coerceIn(0f, 1f)
                        )
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeExpansion_dualShade_goneToQs() =
        kosmos.runTest {
            enableDualShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveShowOverlayTransition(
                currentScene = Scenes.Gone,
                overlay = Overlays.QuickSettingsShade,
                verifyOverlayHidden = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { assertThat(expandFraction).isEqualTo(0) },
                verifyOverlayShown = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_goneToLockscreen() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Gone,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(0f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_lockscreenToGone() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            // Setup: Unlock the device to allow switching to the Gone scene
            unlockDevice()

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.Gone,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_singleShade_lockscreenToShade() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeExpansion_dualShade_lockscreenToShade() =
        kosmos.runTest {
            enableDualShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveShowOverlayTransition(
                currentScene = Scenes.Lockscreen,
                overlay = Overlays.NotificationsShade,
                verifyOverlayHidden = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(expandFraction).isEqualTo(1f) },
                verifyOverlayShown = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_singleShade_shadeToLockscreen() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isWithin(0.01f).of(1f - progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun shadeExpansion_dualShade_shadeToLockscreen() =
        kosmos.runTest {
            enableDualShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveHideOverlayTransition(
                overlay = Overlays.NotificationsShade,
                currentScene = Scenes.Lockscreen,
                verifyOverlayShown = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(expandFraction).isEqualTo(1f) },
                verifyOverlayHidden = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_shadeToAod() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                transitionKey = ToAlwaysOnDisplay,
                currentScene = Scenes.Shade,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_qsToAod() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                transitionKey = ToAlwaysOnDisplay,
                currentScene = Scenes.Shade,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_occludedToShade() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Occluded,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_shadeToOccluded() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.Occluded,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isWithin(0.01f).of(1f - progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_lockscreenToOccluded() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.Occluded,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(0f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_occludedToLockscreen() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Occluded,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(0f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_lockscreenToCommunal() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Lockscreen,
                targetScene = Scenes.Communal,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun shadeExpansion_communalToLockscreen() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Communal,
                targetScene = Scenes.Lockscreen,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { _ -> assertThat(expandFraction).isEqualTo(1f) },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_communalToShade() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Communal,
                targetScene = Scenes.Shade,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(0f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(1f) },
            )
        }

    @Test
    fun shadeExpansion_shadeToCommunal() =
        kosmos.runTest {
            enableSingleShade()
            val expandFraction by collectLastValue(underTest.expandFraction)

            driveSceneTransition(
                currentScene = Scenes.Shade,
                targetScene = Scenes.Communal,
                verifyIdleOnCurrentScene = { assertThat(expandFraction).isEqualTo(1f) },
                verifyTransitionStep = { progress ->
                    assertThat(expandFraction).isEqualTo(1f - progress)
                },
                verifyIdleOnTargetScene = { assertThat(expandFraction).isEqualTo(0f) },
            )
        }

    @Test
    fun expandFraction_showBouncerOverlay_mustRemainExpanded() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            enableSingleShade()

            // Same as sceneWithStackExpanded
            listOf(Scenes.Shade, Scenes.Lockscreen, Scenes.QuickSettings).forEach {
                sceneWithStackExpanded ->
                driveShowOverlayTransition(
                    currentScene = sceneWithStackExpanded,
                    overlay = Overlays.Bouncer,
                    verifyOverlayHidden = {
                        assertWithMessage("on ${sceneWithStackExpanded.debugName}")
                            .that(expandFraction)
                            .isEqualTo(1f)
                    },
                    verifyTransitionStep = { _ ->
                        assertWithMessage("on ${sceneWithStackExpanded.debugName}")
                            .that(expandFraction)
                            .isEqualTo(1f)
                    },
                    verifyOverlayShown = {
                        assertWithMessage("on ${sceneWithStackExpanded.debugName}")
                            .that(expandFraction)
                            .isEqualTo(1f)
                    },
                )
            }
        }

    @Test
    fun expandFraction_showBouncerOverlay_mustRemainCollapsed() =
        kosmos.runTest {
            val expandFraction by collectLastValue(underTest.expandFraction)

            listOf(Scenes.Communal, Scenes.Dream, Scenes.Occluded).forEach { sceneWithStackCollapsed
                ->
                driveShowOverlayTransition(
                    currentScene = sceneWithStackCollapsed,
                    overlay = Overlays.Bouncer,
                    verifyOverlayHidden = {
                        assertWithMessage("on ${sceneWithStackCollapsed.debugName}")
                            .that(expandFraction)
                            .isEqualTo(0f)
                    },
                    verifyTransitionStep = { _ ->
                        assertWithMessage("on ${sceneWithStackCollapsed.debugName}")
                            .that(expandFraction)
                            .isEqualTo(0f)
                    },
                    verifyOverlayShown = {
                        assertWithMessage("on ${sceneWithStackCollapsed.debugName}")
                            .that(expandFraction)
                            .isEqualTo(0f)
                    },
                )
            }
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
            MutableStateFlow<ObservableTransitionState>(
                ObservableTransitionState.Idle(currentScene = currentScene)
            )
        sceneInteractor.snapToScene(currentScene, "Setup currentScene.")
        sceneInteractor.setTransitionState(transitionState)
        verifyIdleOnCurrentScene()

        sceneInteractor.changeScene(targetScene, "Switch to targetScene.")
        val transitionProgress = MutableStateFlow(0f)
        transitionState.value =
            ObservableTransitionState.Transition(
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
        transitionState.value = ObservableTransitionState.Idle(currentScene = targetScene)
        verifyIdleOnTargetScene()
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
            MutableStateFlow<ObservableTransitionState>(
                ObservableTransitionState.Idle(currentScene = currentScene)
            )
        sceneInteractor.snapToScene(currentScene, "Setup currentScene.")
        sceneInteractor.setTransitionState(transitionState)
        verifyOverlayHidden()

        sceneInteractor.showOverlay(overlay, "show overlay.")
        val transitionProgress = MutableStateFlow(0f)
        transitionState.value =
            ObservableTransitionState.Transition.showOverlay(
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
        transitionState.value =
            ObservableTransitionState.Idle(
                currentScene = currentScene,
                currentOverlays = setOf(overlay),
            )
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
                ObservableTransitionState.Idle(
                    currentScene = currentScene,
                    currentOverlays = setOf(overlay),
                )
            )

        // Idle on currentScene (with overlay)
        sceneInteractor.snapToScene(currentScene, "Setup currentScene.")
        sceneInteractor.instantlyShowOverlay(overlay, "Setup currentOverlays.")
        sceneInteractor.setTransitionState(transitionState)
        verifyOverlayShown()

        sceneInteractor.hideOverlay(overlay, "hide overlay.")
        val transitionProgress = MutableStateFlow(0f)
        transitionState.value =
            ObservableTransitionState.Transition.hideOverlay(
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
        transitionState.value = ObservableTransitionState.Idle(currentScene = currentScene)
        verifyOverlayHidden()
    }
}
