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
 *
 */

package com.android.systemui.keyguard.domain.interactor

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.app.tracing.coroutines.launchTraced
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.bouncer.data.repository.fakeKeyguardBouncerRepository
import com.android.systemui.deviceentry.domain.interactor.deviceEntryInteractor
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.data.repository.keyguardRepository
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.keyguard.shared.model.DismissAction
import com.android.systemui.keyguard.shared.model.KeyguardDone
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.scene.data.model.contains
import com.android.systemui.scene.data.repository.HideOverlay
import com.android.systemui.scene.data.repository.Idle
import com.android.systemui.scene.data.repository.Transition
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.data.repository.unlockDevice
import com.android.systemui.scene.domain.interactor.sceneBackInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@EnableSceneContainer
@RunWith(AndroidJUnit4::class)
class KeyguardDismissActionInteractorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private lateinit var underTest: KeyguardDismissActionInteractor

    @Before
    fun setUp() {
        underTest = kosmos.keyguardDismissActionInteractor
    }

    @Test
    fun updateDismissAction_onRepoChange() =
        kosmos.runTest {
            val dismissAction by collectLastValue(keyguardRepository.dismissAction)

            val newDismissAction =
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = {},
                    message = "",
                    willAnimateOnLockscreen = true,
                )
            keyguardRepository.setDismissAction(newDismissAction)
            assertThat(dismissAction).isEqualTo(newDismissAction)
        }

    @Test
    fun messageUpdate() =
        kosmos.runTest {
            val message by collectLastValue(underTest.message)
            keyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(message).isEqualTo("message")
        }

    @Test
    fun runDismissAnimationOnKeyguard_defaultStateFalse() =
        kosmos.runTest { assertThat(underTest.runDismissAnimationOnKeyguard()).isFalse() }

    @Test
    fun runDismissAnimationOnKeyguardUpdates() =
        kosmos.runTest {
            val animate by collectLastValue(underTest.willAnimateDismissActionOnLockscreen)
            keyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(animate).isEqualTo(true)

            keyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = false,
                )
            )
            assertThat(animate).isEqualTo(false)
        }

    @Test
    fun dismissActionExecuted_ImmediateDismissAction_biometricAuthed() =
        kosmos.runTest {
            val keyguardDoneTiming by collectLastValue(keyguardRepository.keyguardDone)
            var wasDismissActionInvoked = false
            startInteractor()

            val onDismissAction = {
                wasDismissActionInvoked = true
                KeyguardDone.IMMEDIATE
            }
            keyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = onDismissAction,
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            fakeKeyguardBouncerRepository.setKeyguardAuthenticatedBiometrics(true)

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(keyguardDoneTiming).isEqualTo(KeyguardDone.IMMEDIATE)
            assertThat(keyguardRepository.dismissAction.value).isEqualTo(DismissAction.None)
        }

    @Test
    fun dismissActionExecuted_LaterKeyguardDoneTimingIsStored_biometricAuthed() =
        kosmos.runTest {
            val keyguardDoneTiming by collectLastValue(keyguardRepository.keyguardDone)
            var wasDismissActionInvoked = false
            startInteractor()

            val onDismissAction = {
                wasDismissActionInvoked = true
                KeyguardDone.LATER
            }
            keyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = onDismissAction,
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            fakeKeyguardBouncerRepository.setKeyguardAuthenticatedBiometrics(true)

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(keyguardDoneTiming).isEqualTo(KeyguardDone.LATER)
            assertThat(keyguardRepository.dismissAction.value).isEqualTo(DismissAction.None)
        }

    @Test
    fun dismissActionExecuted_WithoutImmediateDismissAction() =
        kosmos.runTest {
            var wasDismissActionInvoked = false
            startInteractor()

            // WHEN a keyguard action will run after the keyguard is gone
            val onDismissAction = { wasDismissActionInvoked = true }
            keyguardRepository.setDismissAction(
                DismissAction.RunAfterKeyguardGone(
                    dismissAction = onDismissAction,
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(wasDismissActionInvoked).isFalse()

            kosmos.biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )
            setSceneTransition(Idle(Scenes.Gone))
            sceneInteractor.changeScene(Scenes.Gone, "")

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(keyguardRepository.dismissAction.value).isEqualTo(DismissAction.None)
        }

    @Test
    fun dismissActionExecuted_WhenKeyguardDismissedBelowShade() =
        kosmos.runTest {
            var wasDismissActionInvoked = false
            startInteractor()

            // The device is already unlocked (but on the lockscreen), and the shade is open on top
            unlockDevice()
            setSceneTransition(Transition(Scenes.Lockscreen, Scenes.Shade, progress = flowOf(1f)))
            sceneBackInteractor.onSceneChange(Scenes.Lockscreen, Scenes.Shade)

            // A keyguard action will run after the keyguard is gone
            val onDismissAction = { wasDismissActionInvoked = true }
            keyguardRepository.setDismissAction(
                DismissAction.RunAfterKeyguardGone(
                    dismissAction = onDismissAction,
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(wasDismissActionInvoked).isFalse()

            // The lockscreen is removed from the back stack
            sceneBackInteractor.replaceLockscreenSceneOnBackStack("test")

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(keyguardRepository.dismissAction.value).isEqualTo(DismissAction.None)
        }

    @Test
    fun dismissActionExecuted_WhenShadeBeginsExpandingAfterKeyguardDismissedBelowShade() =
        kosmos.runTest {
            var wasDismissActionInvoked = false
            startInteractor()

            // The device is already unlocked (but on the lockscreen), and the shade is NOT open
            unlockDevice()
            sceneBackInteractor.onSceneChange(Scenes.Gone, Scenes.Lockscreen)
            // The lockscreen is removed from the back stack
            sceneBackInteractor.replaceLockscreenSceneOnBackStack("test")

            // A keyguard action will run after the keyguard is gone
            val onDismissAction = { wasDismissActionInvoked = true }
            keyguardRepository.setDismissAction(
                DismissAction.RunAfterKeyguardGone(
                    dismissAction = onDismissAction,
                    onCancelAction = {},
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(wasDismissActionInvoked).isFalse()

            // The shade is expanded
            setSceneTransition(Transition(Scenes.Gone, Scenes.Shade, progress = flowOf(0.1f)))

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(keyguardRepository.dismissAction.value).isEqualTo(DismissAction.None)
        }

    @Test
    fun doNotResetDismissActionOnUnlockedShade() =
        kosmos.runTest {
            setSceneTransition(Idle(Scenes.Lockscreen, setOf(Overlays.Bouncer)))
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.None)
            var wasOnCancelInvoked = false

            val dismissAction =
                DismissAction.RunAfterKeyguardGone(
                    dismissAction = {},
                    onCancelAction = { wasOnCancelInvoked = true },
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            keyguardRepository.setDismissAction(dismissAction)
            assertThat(wasOnCancelInvoked).isFalse()

            setSceneTransition(
                HideOverlay(
                    overlay = Overlays.Bouncer,
                    toScene = Scenes.Shade,
                    currentOverlays = flowOf(emptySet()),
                    progress = flowOf(1f),
                )
            )

            assertThat(wasOnCancelInvoked).isFalse()
            assertThat(keyguardRepository.dismissAction.value).isEqualTo(dismissAction)
        }

    @Test
    fun setDismissAction_callsCancelRunnableOnPreviousDismissAction() =
        kosmos.runTest {
            val dismissAction by collectLastValue(keyguardRepository.dismissAction)
            var previousDismissActionCancelCalled = false
            keyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = { previousDismissActionCancelCalled = true },
                    message = "",
                    willAnimateOnLockscreen = true,
                )
            )

            val newDismissAction =
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = {},
                    message = "",
                    willAnimateOnLockscreen = true,
                )
            underTest.setDismissAction(newDismissAction)

            // THEN previous dismiss action got its onCancel called
            assertThat(previousDismissActionCancelCalled).isTrue()

            // THEN dismiss action is updated
            assertThat(dismissAction).isEqualTo(newDismissAction)
        }

    @Test
    @EnableSceneContainer
    @DisableFlags(Flags.FLAG_DISMISS_ACTION_DOES_NOT_RUN_CANCEL_ACTION)
    fun dismissAction_executesBeforeItsReset_sceneContainerOn_swipeAuth_fromQsScene_cancelAction() =
        kosmos.runTest {
            enableSingleShade()
            val canSwipeToEnter by collectLastValue(deviceEntryInteractor.canSwipeToEnter)
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val transitionState =
                MutableStateFlow<ObservableTransitionState>(
                    ObservableTransitionState.Idle(currentScene!!)
                )
            startInteractor()

            sceneInteractor.setTransitionState(transitionState)
            var wasDismissActionInvoked = false
            var wasCancelActionInvoked = false
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.None)
            fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            assertThat(canSwipeToEnter).isTrue()
            sceneInteractor.changeScene(Scenes.QuickSettings, "")
            transitionState.value = ObservableTransitionState.Idle(Scenes.QuickSettings)
            assertThat(currentScene).isEqualTo(Scenes.QuickSettings)

            assertThat(wasDismissActionInvoked).isFalse()
            assertThat(wasCancelActionInvoked).isFalse()

            val dismissAction =
                DismissAction.RunImmediately(
                    onDismissAction = {
                        wasDismissActionInvoked = true
                        KeyguardDone.LATER
                    },
                    onCancelAction = { wasCancelActionInvoked = true },
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            underTest.setDismissAction(dismissAction)
            // Should still not be run because the transition to Gone has not yet happened.
            assertThat(wasDismissActionInvoked).isFalse()
            assertThat(wasCancelActionInvoked).isFalse()

            transitionState.value =
                ObservableTransitionState.Transition.ChangeScene(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.QuickSettings),
                    currentOverlays = emptySet(),
                    progress = flowOf(0.5f),
                    isInitiatedByUserInput = true,
                    isUserInputOngoing = flowOf(false),
                    previewProgress = flowOf(0f),
                    isInPreviewStage = flowOf(false),
                )
            assertThat(wasDismissActionInvoked).isFalse()
            assertThat(wasCancelActionInvoked).isFalse()

            transitionState.value =
                ObservableTransitionState.Transition.ChangeScene(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.Gone),
                    currentOverlays = emptySet(),
                    progress = flowOf(1f),
                    isInitiatedByUserInput = true,
                    isUserInputOngoing = flowOf(false),
                    previewProgress = flowOf(0f),
                    isInPreviewStage = flowOf(false),
                )
            sceneInteractor.changeScene(Scenes.Gone, "")
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(wasCancelActionInvoked).isTrue()
        }

    @Test
    @EnableSceneContainer
    @EnableFlags(Flags.FLAG_DISMISS_ACTION_DOES_NOT_RUN_CANCEL_ACTION)
    fun dismissAction_executesBeforeItsReset_sceneContainerOn_swipeAuth_fromQsScene() =
        kosmos.runTest {
            enableSingleShade()
            val canSwipeToEnter by collectLastValue(deviceEntryInteractor.canSwipeToEnter)
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val transitionState =
                MutableStateFlow<ObservableTransitionState>(
                    ObservableTransitionState.Idle(currentScene!!)
                )
            startInteractor()

            sceneInteractor.setTransitionState(transitionState)
            var wasDismissActionInvoked = false
            var wasCancelActionInvoked = false
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.None)
            fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            assertThat(canSwipeToEnter).isTrue()
            sceneInteractor.changeScene(Scenes.QuickSettings, "")
            transitionState.value = ObservableTransitionState.Idle(Scenes.QuickSettings)
            assertThat(currentScene).isEqualTo(Scenes.QuickSettings)

            assertThat(wasDismissActionInvoked).isFalse()
            assertThat(wasCancelActionInvoked).isFalse()

            val dismissAction =
                DismissAction.RunImmediately(
                    onDismissAction = {
                        wasDismissActionInvoked = true
                        KeyguardDone.LATER
                    },
                    onCancelAction = { wasCancelActionInvoked = true },
                    message = "message",
                    willAnimateOnLockscreen = true,
                )
            underTest.setDismissAction(dismissAction)
            // Should still not be run because the transition to Gone has not yet happened.
            assertThat(wasDismissActionInvoked).isFalse()
            assertThat(wasCancelActionInvoked).isFalse()

            transitionState.value =
                ObservableTransitionState.Transition.ChangeScene(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.QuickSettings),
                    currentOverlays = emptySet(),
                    progress = flowOf(0.5f),
                    isInitiatedByUserInput = true,
                    isUserInputOngoing = flowOf(false),
                    previewProgress = flowOf(0f),
                    isInPreviewStage = flowOf(false),
                )
            assertThat(wasDismissActionInvoked).isFalse()
            assertThat(wasCancelActionInvoked).isFalse()

            transitionState.value =
                ObservableTransitionState.Transition.ChangeScene(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.Gone),
                    currentOverlays = emptySet(),
                    progress = flowOf(1f),
                    isInitiatedByUserInput = true,
                    isUserInputOngoing = flowOf(false),
                    previewProgress = flowOf(0f),
                    isInPreviewStage = flowOf(false),
                )
            sceneInteractor.changeScene(Scenes.Gone, "")
            assertThat(currentScene).isEqualTo(Scenes.Gone)

            assertThat(wasDismissActionInvoked).isTrue()
            assertThat(wasCancelActionInvoked).isFalse()
        }

    @Test
    fun clearDismissAction_dismissActionSetToNoneAndPreviousCancelActionTriggered() =
        kosmos.runTest {
            val dismissAction by collectLastValue(fakeKeyguardRepository.dismissAction)
            var wasCancelActionInvoked = false
            fakeKeyguardRepository.setDismissAction(
                DismissAction.RunImmediately(
                    onDismissAction = { KeyguardDone.IMMEDIATE },
                    onCancelAction = { wasCancelActionInvoked = true },
                    message = "",
                    willAnimateOnLockscreen = true,
                )
            )
            assertThat(dismissAction).isNotEqualTo(DismissAction.None)
            assertThat(wasCancelActionInvoked).isFalse()

            underTest.clearDismissAction()

            assertThat(dismissAction).isEqualTo(DismissAction.None)
            assertThat(wasCancelActionInvoked).isTrue()
        }

    private fun Kosmos.startInteractor() {
        testScope.backgroundScope.launchTraced(
            "KeyguardDismissActionInteractorTest#startInteractor"
        ) {
            underTest.activate()
        }
    }
}
