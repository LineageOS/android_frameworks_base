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
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardTransitionRepository
import com.android.systemui.keyguard.shared.model.KeyguardState
import com.android.systemui.keyguard.shared.model.TransitionState.FINISHED
import com.android.systemui.keyguard.shared.model.TransitionState.RUNNING
import com.android.systemui.keyguard.shared.model.TransitionState.STARTED
import com.android.systemui.keyguard.shared.model.TransitionStep
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shared.system.BlurUtils.isLockscreenBlurEnabled
import com.android.systemui.testKosmosNew
import com.android.systemui.window.data.repository.fakeWindowRootViewBlurRepository
import com.google.common.truth.Truth.assertThat
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class DeviceEntryBackgroundViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val Kosmos.underTest by Kosmos.Fixture { deviceEntryBackgroundViewModel }

    @Test
    fun lockscreenToDozingTransitionChangesBackgroundViewAlphaToZero() = kosmos.runTest {
        fingerprintPropertyRepository.supportsUdfps()
        val alpha by collectLastValue(underTest.alpha)

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            listOf(
                TransitionStep(
                    from = KeyguardState.DOZING,
                    to = KeyguardState.LOCKSCREEN,
                    value = 0f,
                    transitionState = STARTED,
                    ownerName = TAG,
                ),
                TransitionStep(
                    from = KeyguardState.DOZING,
                    to = KeyguardState.LOCKSCREEN,
                    value = 0.1f,
                    transitionState = RUNNING,
                    ownerName = TAG,
                ),
            ),
            testScope,
        )
        assertThat(alpha).isEqualTo(1.0f)

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            listOf(
                TransitionStep(
                    from = KeyguardState.LOCKSCREEN,
                    to = KeyguardState.DOZING,
                    value = 0f,
                    transitionState = STARTED,
                    ownerName = TAG,
                )
            ),
            testScope,
        )

        assertThat(alpha).isEqualTo(1.0f)

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            listOf(
                TransitionStep(
                    from = KeyguardState.LOCKSCREEN,
                    to = KeyguardState.DOZING,
                    value = 1f,
                    transitionState = FINISHED,
                    ownerName = TAG,
                )
            ),
            testScope,
        )

        assertThat(alpha).isEqualTo(0f)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun colorIsCorrect() = kosmos.runTest {
        val color by collectLastValue(underTest.color)

        assertThat(color).isEqualTo(0)
    }

    @Test
    @DisableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun useBackground_colorIsCorrect() = kosmos.runTest {
        fingerprintPropertyRepository.supportsUdfps()

        val expected = getColorAttrDefaultColor(mContext, com.android.internal.R.attr.colorSurface)
        val color by collectLastValue(underTest.color)

        assertThat(color).isEqualTo(expected)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun useBackgroundAndBlurIsSupported_colorIsCorrect() = kosmos.runTest {
        assumeTrue(isLockscreenBlurEnabled())

        fingerprintPropertyRepository.supportsUdfps()
        fakeWindowRootViewBlurRepository.isBlurSupported.value = true

        val expected = SurfaceEffectColors.surfaceEffect1(mContext)
        val color by collectLastValue(underTest.color)

        assertThat(color).isEqualTo(expected)
    }

    @Test
    @EnableFlags(Flags.FLAG_ENABLE_LOCKSCREEN_BLUR)
    fun useBackgroundAndBlurIsNotSupported_colorIsCorrect() = kosmos.runTest {
        assumeTrue(isLockscreenBlurEnabled())

        fingerprintPropertyRepository.supportsUdfps()
        fakeWindowRootViewBlurRepository.isBlurSupported.value = false

        val expected = getColorAttrDefaultColor(mContext, com.android.internal.R.attr.colorSurface)
        val color by collectLastValue(underTest.color)

        assertThat(color).isEqualTo(expected)
    }

    @Test
    @EnableSceneContainer
    fun alpha_emitsWhenToLockscreenEndStateTransitionFinishes() = kosmos.runTest {
        fingerprintPropertyRepository.supportsUdfps()
        val alpha by collectLastValue(underTest.alpha)

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.UNDEFINED,
            to = KeyguardState.LOCKSCREEN,
            testScope,
        )
        assertThat(alpha).isEqualTo(1.0f)
    }

    @Test
    @EnableSceneContainer
    fun alpha_emitsWhenToAodEndStateTransitionFinishes() = kosmos.runTest {
        fingerprintPropertyRepository.supportsUdfps()
        val alpha by collectLastValue(underTest.alpha)

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.UNDEFINED,
            to = KeyguardState.AOD,
            testScope,
        )
        assertThat(alpha).isEqualTo(0f)
    }

    @Test
    @EnableSceneContainer
    fun alpha_emitsWhenToDozingEndStateTransitionFinishes() = kosmos.runTest {
        fingerprintPropertyRepository.supportsUdfps()
        val alpha by collectLastValue(underTest.alpha)

        fakeKeyguardTransitionRepository.sendTransitionSteps(
            from = KeyguardState.UNDEFINED,
            to = KeyguardState.DOZING,
            testScope,
        )
        assertThat(alpha).isEqualTo(0f)
    }

    @Test
    @EnableSceneContainer
    fun alpha_emitsOneWhenOnCommunalScene() = kosmos.runTest {
        fingerprintPropertyRepository.supportsUdfps()
        sceneInteractor.changeScene(toScene = Scenes.Communal, loggingReason = "test")

        val alpha by collectLastValue(underTest.alpha)
        assertThat(alpha).isEqualTo(1.0f)
    }

    @Test
    @EnableSceneContainer
    fun alpha_emitsOneWhenOnShadeScene() = kosmos.runTest {
        enableSingleShade()
        fingerprintPropertyRepository.supportsUdfps()
        sceneInteractor.changeScene(toScene = Scenes.Shade, loggingReason = "test")

        val alpha by collectLastValue(underTest.alpha)
        assertThat(alpha).isEqualTo(1.0f)
    }

    @Test
    @EnableSceneContainer
    fun alpha_emitsOneWhenOnQuickSettingsScene() = kosmos.runTest {
        enableSingleShade()
        fingerprintPropertyRepository.supportsUdfps()
        sceneInteractor.changeScene(toScene = Scenes.QuickSettings, loggingReason = "test")

        val alpha by collectLastValue(underTest.alpha)
        assertThat(alpha).isEqualTo(1.0f)
    }

    companion object {
        private val TAG = DeviceEntryBackgroundViewModelTest::class.java.simpleName
    }
}
