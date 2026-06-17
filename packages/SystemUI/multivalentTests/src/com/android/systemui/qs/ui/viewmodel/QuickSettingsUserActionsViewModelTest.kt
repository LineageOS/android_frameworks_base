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

package com.android.systemui.qs.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.testing.TestableLooper.RunWithLooper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.Back
import com.android.compose.animation.scene.Edge
import com.android.compose.animation.scene.Swipe
import com.android.systemui.Flags.FLAG_DUAL_SHADE
import com.android.systemui.SysuiTestCase
import com.android.systemui.authentication.data.repository.fakeAuthenticationRepository
import com.android.systemui.authentication.shared.model.AuthenticationMethodModel
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.domain.interactor.biometricUnlockInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardEnabledInteractor
import com.android.systemui.keyguard.shared.model.BiometricUnlockSource
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.kosmos.useUnconfinedTestDispatcher
import com.android.systemui.lifecycle.activateIn
import com.android.systemui.qs.panels.ui.viewmodel.editModeViewModel
import com.android.systemui.scene.domain.interactor.sceneBackInteractor
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.domain.resolver.homeSceneFamilyResolver
import com.android.systemui.scene.domain.startable.sceneContainerStartable
import com.android.systemui.scene.shared.model.SceneFamilies
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.statusbar.phone.BiometricUnlockController
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@RunWithLooper
@EnableSceneContainer
class QuickSettingsUserActionsViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos().useUnconfinedTestDispatcher()

    private val Kosmos.underTest: QuickSettingsUserActionsViewModel by
        Kosmos.Fixture { quickSettingsUserActionsViewModel }

    @Before
    fun setUp() {
        with(kosmos) {
            sceneContainerStartable.start()
            underTest.activateIn(testScope)
        }
    }

    @Test
    fun destinations_whenNotCustomizing_unlocked() =
        kosmos.runTest {
            enableSingleShade()
            val actions by collectLastValue(underTest.actions)
            val homeScene by collectLastValue(homeSceneFamilyResolver.resolvedScene)
            editModeViewModel.stopEditing()
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )

            assertThat(actions)
                .isEqualTo(
                    mapOf(
                        Back to Scenes.Shade,
                        Swipe.Up to Scenes.Shade,
                        Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home,
                    )
                )
            assertThat(homeScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun destinations_whenNotCustomizing_withPreviousSceneLockscreen() =
        kosmos.runTest {
            enableSingleShade()
            editModeViewModel.stopEditing()
            val actions by collectLastValue(underTest.actions)

            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val backScene by collectLastValue(sceneBackInteractor.backScene)
            val homeScene by collectLastValue(homeSceneFamilyResolver.resolvedScene)
            sceneInteractor.changeScene(Scenes.Lockscreen, "reason")
            sceneInteractor.changeScene(Scenes.QuickSettings, "reason")
            assertThat(currentScene).isEqualTo(Scenes.QuickSettings)
            assertThat(backScene).isEqualTo(Scenes.Lockscreen)

            assertThat(actions)
                .isEqualTo(
                    mapOf(
                        Back to Scenes.Lockscreen,
                        Swipe.Up to Scenes.Lockscreen,
                        Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home,
                    )
                )
            assertThat(homeScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun destinations_whenNotCustomizing_withPreviousSceneLockscreen_butLockscreenDisabled() =
        kosmos.runTest {
            enableSingleShade()
            editModeViewModel.stopEditing()
            val actions by collectLastValue(underTest.actions)

            val currentScene by collectLastValue(sceneInteractor.currentScene)
            val backScene by collectLastValue(sceneBackInteractor.backScene)
            val homeScene by collectLastValue(homeSceneFamilyResolver.resolvedScene)
            sceneInteractor.changeScene(Scenes.Lockscreen, "reason")
            sceneInteractor.changeScene(Scenes.QuickSettings, "reason")

            keyguardEnabledInteractor.notifyKeyguardEnabledPerKeyguardService(false)

            assertThat(currentScene).isEqualTo(Scenes.Gone)
            assertThat(backScene).isNull()
            assertThat(actions)
                .isEqualTo(
                    mapOf(
                        Back to Scenes.Shade,
                        Swipe.Up to Scenes.Shade,
                        Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home,
                    )
                )
            assertThat(homeScene).isEqualTo(Scenes.Gone)
        }

    @Test
    fun destinations_whenNotCustomizing_authMethodSwipe_lockscreenNotDismissed() =
        kosmos.runTest {
            enableSingleShade()
            val actions by collectLastValue(underTest.actions)
            val homeScene by collectLastValue(homeSceneFamilyResolver.resolvedScene)
            editModeViewModel.stopEditing()
            fakeKeyguardRepository.setKeyguardEnabledPerKeyguardService(true)
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.None)

            assertThat(actions)
                .isEqualTo(
                    mapOf(
                        Back to Scenes.Shade,
                        Swipe.Up to Scenes.Shade,
                        Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home,
                    )
                )
            assertThat(homeScene).isEqualTo(Scenes.Lockscreen)
        }

    @Test
    fun destinations_whenCustomizing_canDismissOnlyFromBottomEdge() =
        kosmos.runTest {
            enableSingleShade()
            val actions by collectLastValue(underTest.actions)
            editModeViewModel.startEditing()

            assertThat(actions)
                .isEqualTo(mapOf(Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home))
        }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun destinations_whenNotCustomizing_inSplitShade_unlocked() =
        kosmos.runTest {
            enableSplitShade()
            val actions by collectLastValue(underTest.actions)
            val homeScene by collectLastValue(homeSceneFamilyResolver.resolvedScene)
            editModeViewModel.stopEditing()
            fakeAuthenticationRepository.setAuthenticationMethod(AuthenticationMethodModel.Pin)
            biometricUnlockInteractor.setBiometricUnlockState(
                unlockStateInt = BiometricUnlockController.MODE_DISMISS,
                biometricUnlockSource = BiometricUnlockSource.FINGERPRINT_SENSOR,
                userId = 0,
            )

            assertThat(actions)
                .isEqualTo(
                    mapOf(
                        Back to Scenes.Shade,
                        Swipe.Up to Scenes.Shade,
                        Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home,
                    )
                )
            assertThat(homeScene).isEqualTo(Scenes.Gone)
        }

    @Test
    @DisableFlags(FLAG_DUAL_SHADE)
    fun destinations_whenCustomizing_inSplitShade_canDismissOnlyFromBottomEdge() =
        kosmos.runTest {
            enableSplitShade()
            val actions by collectLastValue(underTest.actions)
            editModeViewModel.startEditing()

            assertThat(actions)
                .isEqualTo(mapOf(Swipe.Up(fromSource = Edge.Bottom) to SceneFamilies.Home))
        }
}
