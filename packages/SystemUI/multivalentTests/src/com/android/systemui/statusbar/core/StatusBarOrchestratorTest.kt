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

package com.android.systemui.statusbar.core

import android.graphics.Rect
import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.bouncer.data.repository.fakeKeyguardBouncerRepository
import com.android.systemui.desktop.domain.interactor.enableUsingDesktopStatusBar
import com.android.systemui.dump.dumpManager
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.plugins.DarkIconDispatcher
import com.android.systemui.plugins.mockPluginDependencyProvider
import com.android.systemui.plugins.statusbar.StatusBarStateController
import com.android.systemui.power.data.repository.fakePowerRepository
import com.android.systemui.power.shared.model.WakeSleepReason
import com.android.systemui.power.shared.model.WakefulnessState
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.data.repository.fakeShadeDisplaysRepository
import com.android.systemui.shade.mockShadeSurface
import com.android.systemui.statusbar.AutoHideUiElement
import com.android.systemui.statusbar.data.model.StatusBarAppearance
import com.android.systemui.statusbar.data.model.StatusBarMode
import com.android.systemui.statusbar.data.model.StatusBarMode.LIGHTS_OUT
import com.android.systemui.statusbar.data.model.StatusBarMode.LIGHTS_OUT_TRANSPARENT
import com.android.systemui.statusbar.data.model.StatusBarMode.OPAQUE_DARK
import com.android.systemui.statusbar.data.model.StatusBarMode.SEMI_TRANSPARENT
import com.android.systemui.statusbar.data.model.StatusBarMode.TRANSPARENT
import com.android.systemui.statusbar.data.repository.fakeStatusBarModePerDisplayRepository
import com.android.systemui.statusbar.layout.BoundsPair
import com.android.systemui.statusbar.mockNotificationRemoteInputManager
import com.android.systemui.statusbar.phone.PhoneStatusBarTransitions
import com.android.systemui.statusbar.phone.mockAutoHideController
import com.android.systemui.statusbar.phone.shared.FixMultiDisplayAutoHide
import com.android.systemui.statusbar.phone.ui.statusBarIconController
import com.android.systemui.statusbar.policy.fakeConfigurationController
import com.android.systemui.statusbar.window.data.repository.fakeStatusBarWindowStatePerDisplayRepository
import com.android.systemui.statusbar.window.fakeStatusBarWindowController
import com.android.systemui.statusbar.window.shared.model.StatusBarWindowState
import com.android.systemui.testKosmos
import com.android.wm.shell.bubbles.bubbles
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.flowOf
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.reset
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

@SmallTest
@RunWith(AndroidJUnit4::class)
class StatusBarOrchestratorTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.underTest by Kosmos.Fixture { statusBarOrchestrator }

    @Test
    fun start_setsUpPluginDependencies() =
        kosmos.runTest {
            underTest.start()

            verify(mockPluginDependencyProvider)
                .allowPluginDependency(DarkIconDispatcher::class.java)
            verify(mockPluginDependencyProvider)
                .allowPluginDependency(StatusBarStateController::class.java)
        }

    @Test
    fun start_attachesWindow() =
        kosmos.runTest {
            underTest.start()

            assertThat(fakeStatusBarWindowController.isAttached).isTrue()
        }

    @Test
    fun start_updatesShadeExpansion() =
        kosmos.runTest {
            underTest.start()

            verify(mockShadeSurface).updateExpansionAndVisibility()
        }

    @Test
    @DisableSceneContainer
    fun bouncerShowing_setsImportanceForA11yToNoHideDescendants() =
        kosmos.runTest {
            underTest.start()

            fakeKeyguardBouncerRepository.setPrimaryShow(isShowing = true)

            verify(fakeStatusBarInitializer.statusBarViewController)
                .setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
        }

    @Test
    @EnableSceneContainer
    fun bouncerOverlayShowing_setsImportanceForA11yToNoHideDescendants() =
        kosmos.runTest {
            underTest.start()

            kosmos.sceneInteractor.setTransitionState(
                flowOf(ObservableTransitionState.Idle(Scenes.Lockscreen, setOf(Overlays.Bouncer)))
            )

            verify(fakeStatusBarInitializer.statusBarViewController)
                .setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS)
        }

    @Test
    fun bouncerNotShowing_setsImportanceForA11yToNoHideDescendants() =
        kosmos.runTest {
            underTest.start()

            fakeKeyguardBouncerRepository.setPrimaryShow(isShowing = false)

            verify(fakeStatusBarInitializer.statusBarViewController)
                .setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO)
        }

    @Test
    fun deviceGoesToSleep_barTransitionsAnimationsAreFinished() =
        kosmos.runTest {
            putDeviceToSleep()

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions).finishAnimations()
        }

    @Test
    fun deviceIsAwake_barTransitionsAnimationsAreNotFinished() =
        kosmos.runTest {
            awakeDevice()

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions, never()).finishAnimations()
        }

    @Test
    fun autoHide_invokedWhenBarModeChanges() =
        kosmos.runTest {
            setStatusBarMode(TRANSPARENT)
            underTest.start()
            reset(mockAutoHideController)

            setStatusBarMode(SEMI_TRANSPARENT)

            verify(mockAutoHideController).touchAutoHide()

            reset(mockAutoHideController)
            setStatusBarMode(OPAQUE_DARK)

            verify(mockAutoHideController).touchAutoHide()
        }

    @Test
    fun autoHide_invokedWhenTransitionsChanges() =
        kosmos.runTest {
            setStatusBarMode(TRANSPARENT)
            underTest.start()
            reset(mockAutoHideController)

            fakeStatusBarInitializer.setNewTransitions(mock<PhoneStatusBarTransitions>())

            verify(mockAutoHideController).touchAutoHide()
        }

    @Test
    fun autoHide_notInvokedWhenAnimateChanges() =
        kosmos.runTest {
            setStatusBarMode(TRANSPARENT)
            setStatusBarWindowState(StatusBarWindowState.Showing)
            underTest.start()
            reset(mockAutoHideController)

            // Changing the window state will affect the `shouldAnimateNextBarModeChange` value
            setStatusBarWindowState(StatusBarWindowState.Hidden)

            verify(mockAutoHideController, never()).touchAutoHide()
        }

    /** Regression test for b/428659575. */
    @Test
    fun autoHide_invokedWhenTransientShownStateChanges() =
        kosmos.runTest {
            setStatusBarMode(TRANSPARENT)
            underTest.start()
            reset(mockAutoHideController)

            setTransientStatusBar()

            verify(mockAutoHideController).touchAutoHide()

            reset(mockAutoHideController)
            abortTransientStatusBar()

            verify(mockAutoHideController).touchAutoHide()
        }

    @Test
    fun statusBarVisible_notifiesBubbles() =
        kosmos.runTest {
            setStatusBarMode(TRANSPARENT)
            setStatusBarWindowState(StatusBarWindowState.Showing)

            underTest.start()

            verify(bubbles).onStatusBarVisibilityChanged(/* visible= */ true)
        }

    @Test
    fun statusBarInLightsOutMode_notifiesBubblesWithStatusBarInvisible() =
        kosmos.runTest {
            setStatusBarMode(LIGHTS_OUT)
            setStatusBarWindowState(StatusBarWindowState.Showing)

            underTest.start()

            verify(bubbles).onStatusBarVisibilityChanged(/* visible= */ false)
        }

    @Test
    fun statusBarInLightsOutTransparentMode_notifiesBubblesWithStatusBarInvisible() =
        kosmos.runTest {
            setStatusBarMode(LIGHTS_OUT_TRANSPARENT)
            setStatusBarWindowState(StatusBarWindowState.Showing)

            underTest.start()

            verify(bubbles).onStatusBarVisibilityChanged(/* visible= */ false)
        }

    @Test
    fun statusBarWindowNotShowing_notifiesBubblesWithStatusBarInvisible() =
        kosmos.runTest {
            setStatusBarMode(TRANSPARENT)
            setStatusBarWindowState(StatusBarWindowState.Hidden)

            underTest.start()

            verify(bubbles).onStatusBarVisibilityChanged(/* visible= */ false)
        }

    @Test
    fun statusBarModeChange_transitionsToModeWithAnimation() =
        kosmos.runTest {
            awakeDevice()
            abortTransientStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Showing)
            setStatusBarMode(TRANSPARENT)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(TRANSPARENT.toTransitionModeInt(), /* animate= */ true)
        }

    @Test
    fun statusBarModeChange_keepsTransitioningAsModeChanges() =
        kosmos.runTest {
            awakeDevice()
            abortTransientStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Showing)
            setStatusBarMode(TRANSPARENT)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(TRANSPARENT.toTransitionModeInt(), /* animate= */ true)

            setStatusBarMode(OPAQUE_DARK)
            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(OPAQUE_DARK.toTransitionModeInt(), /* animate= */ true)

            setStatusBarMode(LIGHTS_OUT)
            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(LIGHTS_OUT.toTransitionModeInt(), /* animate= */ true)

            setStatusBarMode(LIGHTS_OUT_TRANSPARENT)
            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(LIGHTS_OUT_TRANSPARENT.toTransitionModeInt(), /* animate= */ true)
        }

    @Test
    fun statusBarModeChange_transientIsShown_transitionsToModeWithoutAnimation() =
        kosmos.runTest {
            awakeDevice()
            setTransientStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Showing)
            setStatusBarMode(TRANSPARENT)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(/* mode= */ TRANSPARENT.toTransitionModeInt(), /* animate= */ false)
        }

    @Test
    fun statusBarModeChange_windowIsHidden_transitionsToModeWithoutAnimation() =
        kosmos.runTest {
            awakeDevice()
            abortTransientStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Hidden)
            setStatusBarMode(TRANSPARENT)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(/* mode= */ TRANSPARENT.toTransitionModeInt(), /* animate= */ false)
        }

    @Test
    fun statusBarModeChange_deviceIsAsleep_transitionsToModeWithoutAnimation() =
        kosmos.runTest {
            putDeviceToSleep()
            abortTransientStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Showing)
            setStatusBarMode(TRANSPARENT)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(/* mode= */ TRANSPARENT.toTransitionModeInt(), /* animate= */ false)
        }

    @Test
    fun statusBarModeChange_transitionToOpaqueDark_isAnimated() =
        kosmos.runTest {
            enableUsingDesktopStatusBar()
            setStatusBarMode(OPAQUE_DARK)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(/* mode= */ OPAQUE_DARK.toTransitionModeInt(), /* animate= */ true)
        }

    @Test
    fun statusBarModeChange_transitionFromOpaqueDark_isAnimated() =
        kosmos.runTest {
            enableUsingDesktopStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Showing)
            setStatusBarMode(OPAQUE_DARK)

            underTest.start()

            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(/* mode= */ OPAQUE_DARK.toTransitionModeInt(), /* animate= */ true)

            setStatusBarMode(TRANSPARENT)
            verify(fakeStatusBarInitializer.statusBarTransitions)
                .transitionTo(/* mode= */ TRANSPARENT.toTransitionModeInt(), /* animate= */ true)
        }

    @Test
    fun statusBarModeAnimationConditionsChange_withoutBarModeChange_noNewTransitionsHappen() =
        kosmos.runTest {
            awakeDevice()
            abortTransientStatusBar()
            setStatusBarWindowState(StatusBarWindowState.Showing)
            setStatusBarMode(TRANSPARENT)

            underTest.start()

            putDeviceToSleep()
            awakeDevice()
            setTransientStatusBar()
            abortTransientStatusBar()

            verify(fakeStatusBarInitializer.statusBarTransitions, times(1))
                .transitionTo(TRANSPARENT.toTransitionModeInt(), /* animate= */ true)
        }

    @Test
    fun stop_unregisterDumpable() =
        kosmos.runTest {
            underTest.start()

            underTest.stop()

            verify(dumpManager).unregisterDumpable("StatusBarOrchestrator")
        }

    @Test
    fun start_densityChange_IconRefresh() =
        kosmos.runTest {
            underTest.start()

            kosmos.fakeConfigurationController.notifyDensityOrFontScaleChanged()

            verify(kosmos.statusBarIconController).refreshIconGroups(any())
        }

    @Test
    fun stop_densityChange_noIconRefresh() =
        kosmos.runTest {
            underTest.start()
            underTest.stop()

            kosmos.fakeConfigurationController.notifyDensityOrFontScaleChanged()

            verify(kosmos.statusBarIconController, never()).refreshIconGroups(any())
        }

    @Test
    fun autoHideUiElementIsVisible_transientShowing_returnsTrue() =
        kosmos.runTest {
            setTransientStatusBar()

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().isVisible).isTrue()
        }

    @Test
    fun autoHideUiElementIsVisible_transientNotShowing_returnsFalse() =
        kosmos.runTest {
            abortTransientStatusBar()

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().isVisible).isFalse()
        }

    @Test
    fun autoHideUiElementShouldHideOnTouch_notifInputActiveOnCurrentDisplay_returnsFalse() =
        kosmos.runTest {
            statusBarOrchestratorDisplayId = 123
            activateNotificationInput(displayId = 123)

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().shouldHideOnTouch()).isFalse()
        }

    @Test
    @EnableFlags(FixMultiDisplayAutoHide.FLAG_NAME)
    fun autoHideUiElementShouldHideOnTouch_flagEnabled_notifInputActiveOnOtherDisplay_returnsTrue() =
        kosmos.runTest {
            statusBarOrchestratorDisplayId = 123
            activateNotificationInput(displayId = 456)

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().shouldHideOnTouch()).isTrue()
        }

    @Test
    @DisableFlags(FixMultiDisplayAutoHide.FLAG_NAME)
    fun autoHideUiElementShouldHideOnTouch_flagDisabled_notifInputActiveOnOtherDisplay_returnsTrue() =
        kosmos.runTest {
            statusBarOrchestratorDisplayId = 123
            activateNotificationInput(displayId = 456)

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().shouldHideOnTouch()).isFalse()
        }

    @Test
    fun autoHideUiElementShouldHideOnTouch_notifInputInactiveOnCurrentDisplay_returnsTrue() =
        kosmos.runTest {
            statusBarOrchestratorDisplayId
            deactivateNotificationInput(displayId = 123)

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().shouldHideOnTouch()).isTrue()
        }

    @Test
    fun autoHideUiElementShouldHideOnTouch_notifInputInactiveOnOtherDisplay_returnsTrue() =
        kosmos.runTest {
            statusBarOrchestratorDisplayId = 123
            deactivateNotificationInput(displayId = 456)

            underTest.start()

            assertThat(getStatusBarAutoHideUiElement().shouldHideOnTouch()).isTrue()
        }

    private fun Kosmos.getStatusBarAutoHideUiElement(): AutoHideUiElement {
        val autoHideUiElementCaptor = argumentCaptor<AutoHideUiElement>()
        verify(mockAutoHideController).setStatusBar(autoHideUiElementCaptor.capture())
        assertThat(autoHideUiElementCaptor.allValues).hasSize(1)
        return autoHideUiElementCaptor.firstValue
    }

    private fun Kosmos.activateNotificationInput(displayId: Int) {
        moveNotificationsToDisplay(displayId)
        whenever(mockNotificationRemoteInputManager.isRemoteInputActive).thenReturn(true)
    }

    private fun Kosmos.deactivateNotificationInput(displayId: Int) {
        moveNotificationsToDisplay(displayId)
        whenever(mockNotificationRemoteInputManager.isRemoteInputActive).thenReturn(false)
    }

    private fun Kosmos.moveNotificationsToDisplay(displayId: Int) {
        fakeShadeDisplaysRepository.setDisplayId(displayId)
    }

    private fun Kosmos.putDeviceToSleep() {
        fakePowerRepository.updateWakefulness(
            rawState = WakefulnessState.ASLEEP,
            lastWakeReason = WakeSleepReason.KEY,
            lastSleepReason = WakeSleepReason.KEY,
            powerButtonLaunchGestureTriggered = true,
        )
    }

    private fun Kosmos.awakeDevice() {
        fakePowerRepository.updateWakefulness(
            rawState = WakefulnessState.AWAKE,
            lastWakeReason = WakeSleepReason.KEY,
            lastSleepReason = WakeSleepReason.KEY,
            powerButtonLaunchGestureTriggered = true,
        )
    }

    private fun Kosmos.setTransientStatusBar() {
        fakeStatusBarModePerDisplayRepository.showTransient()
    }

    private fun Kosmos.abortTransientStatusBar() {
        fakeStatusBarModePerDisplayRepository.abortTransient()
    }

    private fun Kosmos.setStatusBarWindowState(state: StatusBarWindowState) {
        fakeStatusBarWindowStatePerDisplayRepository.setWindowState(state)
    }

    private fun Kosmos.setStatusBarMode(statusBarMode: StatusBarMode) {
        fakeStatusBarModePerDisplayRepository.statusBarMode.value = statusBarMode
        fakeStatusBarModePerDisplayRepository.statusBarAppearance.value =
            StatusBarAppearance(
                mode = statusBarMode,
                bounds = BoundsPair(Rect(), Rect()),
                appearanceRegions = emptyList(),
                navbarColorManagedByIme = false,
            )
    }
}
