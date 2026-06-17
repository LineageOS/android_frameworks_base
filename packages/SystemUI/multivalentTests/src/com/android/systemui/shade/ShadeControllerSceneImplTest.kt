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

package com.android.systemui.shade

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.flags.Flags
import com.android.systemui.flags.fakeFeatureFlagsClassic
import com.android.systemui.keyguard.domain.interactor.biometricUnlockInteractor
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testCase
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.scene.SceneHelper.setDeviceEntered
import com.android.systemui.scene.SceneHelper.setScene
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.shadeInteractor
import com.android.systemui.statusbar.CommandQueue
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.testKosmos
import com.android.systemui.util.mockito.mock
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class ShadeControllerSceneImplTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private lateinit var underTest: ShadeControllerSceneImpl

    @Before
    fun setup() {
        with(kosmos) {
            testCase = this@ShadeControllerSceneImplTest
            fakeFeatureFlagsClassic.apply {
                set(Flags.FULL_SCREEN_USER_SWITCHER, false)
                set(Flags.FULL_SCREEN_USER_SWITCHER, false)
            }
            kosmos.biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )
            underTest = shadeControllerSceneImpl
        }
    }

    @Test
    fun animateCollapseShade_noForceNoExpansion() =
        kosmos.runTest {
            // GIVEN shade is collapsed and a post-collapse action is enqueued
            val testRunnable = mock<Runnable>()
            setDeviceEntered(true)
            setCollapsed()
            underTest.addPostCollapseAction(testRunnable)

            // WHEN a collapse is requested
            underTest.animateCollapseShade(0, force = false, delayed = false, 1f)

            // THEN the shade remains collapsed and the post-collapse action ran
            assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Gone)
            verify(testRunnable, times(1)).run()
        }

    @Test
    fun animateCollapseShade_expandedExcludeFlagOn() =
        kosmos.runTest {
            // GIVEN single shade is fully expanded and a post-collapse action is enqueued
            enableSingleShade()
            val testRunnable = mock<Runnable>()
            underTest.addPostCollapseAction(testRunnable)
            setDeviceEntered(true)
            setShadeFullyExpanded()

            // WHEN a collapse is requested with FLAG_EXCLUDE_NOTIFICATION_PANEL
            underTest.animateCollapseShade(CommandQueue.FLAG_EXCLUDE_NOTIFICATION_PANEL)

            // THEN the shade remains expanded and the post-collapse action did not run
            assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Shade)
            assertThat(shadeInteractor.isAnyFullyExpanded.value).isTrue()
            verify(testRunnable, never()).run()
        }

    @Test
    fun animateCollapseShade_locked() =
        kosmos.runTest {
            // GIVEN single shade is fully expanded on lockscreen
            enableSingleShade()
            setDeviceEntered(false)
            setShadeFullyExpanded()

            // WHEN a collapse is requested
            underTest.animateCollapseShade()

            // THEN the shade collapses back to lockscreen and the post-collapse action ran
            assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun animateCollapseShade_unlocked() =
        kosmos.runTest {
            // GIVEN single shade is fully expanded on an unlocked device
            enableSingleShade()
            setDeviceEntered(true)
            setShadeFullyExpanded()

            // WHEN a collapse is requested
            underTest.animateCollapseShade()

            // THEN the shade collapses back to lockscreen and the post-collapse action ran
            assertThat(sceneInteractor.currentScene.value).isEqualTo(Scenes.Gone)
        }

    @Test
    fun onCollapseShade_runPostCollapseActionsCalled() =
        kosmos.runTest {
            // GIVEN single shade is expanded and a post-collapse action is enqueued
            enableSingleShade()
            val testRunnable = mock<Runnable>()
            setShadeFullyExpanded()
            underTest.addPostCollapseAction(testRunnable)

            // WHEN shade collapses
            setCollapsed()

            // THEN post-collapse action ran
            verify(testRunnable, times(1)).run()
        }

    @Test
    fun postOnShadeExpanded() =
        kosmos.runTest {
            // GIVEN single shade is collapsed and a post-collapse action is enqueued
            enableSingleShade()
            val testRunnable = mock<Runnable>()
            kosmos.biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )
            setCollapsed()
            underTest.postOnShadeExpanded(testRunnable)

            // WHEN shade expands
            setShadeFullyExpanded()

            // THEN post-collapse action ran
            verify(testRunnable, times(1)).run()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun instantCollapseShade_notificationShadeHidden() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
            // GIVEN the dual shade configuration with the notification shade overlay visible
            enableDualShade()
            sceneInteractor.showOverlay(Overlays.NotificationsShade, "test")
            assertThat(currentOverlays).isEqualTo(setOf(Overlays.NotificationsShade))

            // WHEN shade instantly collapses
            underTest.instantCollapseShade()

            // THEN overlay was hidden
            assertThat(currentOverlays).isEmpty()
        }

    @Test
    @EnableFlags(FLAG_DUAL_SHADE)
    fun instantCollapseShade_qsShadeHidden() =
        kosmos.runTest {
            val currentOverlays by collectLastValue(sceneInteractor.currentOverlays)
            // GIVEN the dual shade configuration with the QS shade overlay visible
            enableDualShade()
            sceneInteractor.showOverlay(Overlays.QuickSettingsShade, "test")
            assertThat(currentOverlays).isEqualTo(setOf(Overlays.QuickSettingsShade))

            // WHEN shade instantly collapses
            underTest.instantCollapseShade()

            // THEN overlay was hidden
            assertThat(currentOverlays).isEmpty()
        }

    @Test
    fun instantCollapseShade_singleShade_doesntSwitchToShadeScene() =
        kosmos.runTest {
            enableSingleShade()
            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val homeScene = currentScene
            sceneInteractor.changeScene(Scenes.QuickSettings, "")
            assertThat(currentScene).isEqualTo(Scenes.QuickSettings)

            underTest.instantCollapseShade()

            assertThat(currentScene).isEqualTo(homeScene)
        }

    private fun Kosmos.setCollapsed() {
        setScene(Scenes.Gone)
        assertThat(shadeInteractor.isAnyExpanded.value).isFalse()
    }

    private fun Kosmos.setShadeFullyExpanded() {
        setScene(Scenes.Shade)
        assertThat(shadeInteractor.isAnyFullyExpanded.value).isTrue()
    }
}
