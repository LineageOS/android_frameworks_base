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

package com.android.systemui.keyguard.ui.viewmodel

import android.platform.test.annotations.DisableFlags
import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.settingslib.Utils.getColorAttrDefaultColor
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.biometrics.data.repository.fingerprintPropertyRepository
import com.android.systemui.common.shared.colors.SurfaceEffectColors
import com.android.systemui.coroutines.collectLastValue
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.TransitionState
import com.android.systemui.keyguard.shared.model.TransitionState.FINISHED
import com.android.systemui.keyguard.shared.model.TransitionState.RUNNING
import com.android.systemui.keyguard.shared.model.TransitionState.STARTED
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shared.system.BlurUtils.isLockscreenBlurEnabled
import com.android.systemui.testKosmos
import com.android.systemui.window.data.repository.fakeWindowRootViewBlurRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DeviceEntryBackgroundViewModelTest : SysuiTestCase() {
    private val kosmos = testKosmos()
    private val testScope = kosmos.testScope
    private val underTest: DeviceEntryBackgroundViewModel by lazy {
        kosmos.deviceEntryBackgroundViewModel
    }

    @Test
    fun lockscreenToDozingTransitionChangesBackgroundViewAlphaToZero() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            val alpha by collectLastValue(underTest.alpha)

            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                listOf(dozingToLockscreen(0f, STARTED), dozingToLockscreen(0.1f)),
                testScope,
            )
            runCurrent()
            assertThat(alpha).isEqualTo(1.0f)

            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                listOf(lockscreenToDozing(0f, STARTED)),
                testScope,
            )
            runCurrent()

            assertThat(alpha).isEqualTo(1.0f)

            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                listOf(lockscreenToDozing(1f, FINISHED)),
                testScope,
            )
            runCurrent()

            assertThat(alpha).isEqualTo(0f)
        }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun colorIsCorrect() =
        testScope.runTest {
            val color by collectLastValue(underTest.color)

            assertThat(color).isEqualTo(0)
        }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun useBackground_colorIsCorrect() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()

            val expected =
                getColorAttrDefaultColor(mContext, com.android.internal.R.attr.colorSurface)
            val color by collectLastValue(underTest.color)

            assertThat(color).isEqualTo(expected)
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun useBackgroundAndBlurIsSupported_colorIsCorrect() =
        testScope.runTest {
            assumeTrue(isLockscreenBlurEnabled())

            kosmos.fingerprintPropertyRepository.supportsUdfps()
            kosmos.fakeWindowRootViewBlurRepository.isBlurSupported.value = true

            val expected = SurfaceEffectColors.surfaceEffect1(mContext)
            val color by collectLastValue(underTest.color)

            assertThat(color).isEqualTo(expected)
        }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun useBackgroundAndBlurIsNotSupported_colorIsCorrect() =
        testScope.runTest {
            assumeTrue(isLockscreenBlurEnabled())

            kosmos.fingerprintPropertyRepository.supportsUdfps()
            kosmos.fakeWindowRootViewBlurRepository.isBlurSupported.value = false

            val expected =
                getColorAttrDefaultColor(mContext, com.android.internal.R.attr.colorSurface)
            val color by collectLastValue(underTest.color)

            assertThat(color).isEqualTo(expected)
        }

    @Test
    @EnableSceneContainer
    fun alpha_emitsWhenToLockscreenEndStateTransitionFinishes() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            val alpha by collectLastValue(underTest.alpha)

            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.UNDEFINED,
                to = KeyguardState.LOCKSCREEN,
                testScope,
            )
            runCurrent()
            assertThat(alpha).isEqualTo(1.0f)
        }

    @Test
    @EnableSceneContainer
    fun alpha_emitsWhenToAodEndStateTransitionFinishes() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            val alpha by collectLastValue(underTest.alpha)

            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.UNDEFINED,
                to = KeyguardState.AOD,
                testScope,
            )
            runCurrent()
            assertThat(alpha).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun alpha_emitsWhenToDozingEndStateTransitionFinishes() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            val alpha by collectLastValue(underTest.alpha)

            kosmos.fakeKeyguardTransitionRepository.sendTransitionSteps(
                from = KeyguardState.UNDEFINED,
                to = KeyguardState.DOZING,
                testScope,
            )
            runCurrent()
            assertThat(alpha).isEqualTo(0f)
        }

    @Test
    @EnableSceneContainer
    fun alpha_emitsOneWhenOnCommunalScene() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            kosmos.sceneInteractor.changeScene(toScene = Scenes.Communal, loggingReason = "test")
            runCurrent()

            val alpha by collectLastValue(underTest.alpha)
            assertThat(alpha).isEqualTo(1.0f)
        }

    @Test
    @EnableSceneContainer
    fun alpha_emitsOneWhenOnShadeScene() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            kosmos.sceneInteractor.changeScene(toScene = Scenes.Shade, loggingReason = "test")
            runCurrent()

            val alpha by collectLastValue(underTest.alpha)
            assertThat(alpha).isEqualTo(1.0f)
        }

    @Test
    @EnableSceneContainer
    fun alpha_emitsOneWhenOnQuickSettingsScene() =
        testScope.runTest {
            kosmos.fingerprintPropertyRepository.supportsUdfps()
            kosmos.sceneInteractor.changeScene(
                toScene = Scenes.QuickSettings,
                loggingReason = "test",
            )
            runCurrent()

            val alpha by collectLastValue(underTest.alpha)
            assertThat(alpha).isEqualTo(1.0f)
        }

    private fun lockscreenToDozing(value: Float, state: TransitionState = RUNNING): TransitionStep {
        return TransitionStep(
            from = KeyguardState.LOCKSCREEN,
            to = KeyguardState.DOZING,
            value = value,
            transitionState = state,
            ownerName = "DeviceEntryBackgroundViewModelTest",
        )
    }

    private fun dozingToLockscreen(value: Float, state: TransitionState = RUNNING): TransitionStep {
        return TransitionStep(
            from = KeyguardState.DOZING,
            to = KeyguardState.LOCKSCREEN,
            value = value,
            transitionState = state,
            ownerName = "DeviceEntryBackgroundViewModelTest",
        )
    }
}
