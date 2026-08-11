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
import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.common.ui.domain.interactor.configurationInteractor
import com.android.systemui.communal.data.repository.fakeCommunalSceneRepository
import com.android.systemui.communal.domain.interactor.communalSceneInteractor
import com.android.systemui.communal.shared.model.CommunalScenes
import com.android.systemui.flags.DisableSceneContainer
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.keyguard.data.repository.fakeKeyguardRepository
import com.android.systemui.keyguard.domain.interactor.BurnInInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardInteractor
import com.android.systemui.keyguard.domain.interactor.keyguardTransitionInteractor
import com.android.systemui.keyguard.shared.model.BurnInModel
import com.android.systemui.keyguard.shared.model.StatusBarState
import com.android.systemui.keyguard.shared.quickaffordance.KeyguardQuickAffordancePosition
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testDispatcher
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shade.domain.interactor.enableSplitShade
import com.android.systemui.shade.domain.interactor.fakeShadeModeInteractor
import com.android.systemui.shade.shadeTestUtil
import com.android.systemui.testKosmos
import com.android.systemui.window.domain.interactor.WindowRootViewBlurInteractor
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

@OptIn(ExperimentalCoroutinesApi::class)
@SmallTest
@RunWith(AndroidJUnit4::class)
class KeyguardIndicationAreaViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private lateinit var underTest: KeyguardIndicationAreaViewModel

    private val startButtonFlow =
        MutableStateFlow(
            KeyguardQuickAffordanceViewModel(
                slotId = KeyguardQuickAffordancePosition.BOTTOM_START.toSlotId()
            )
        )
    private val endButtonFlow =
        MutableStateFlow(
            KeyguardQuickAffordanceViewModel(
                slotId = KeyguardQuickAffordancePosition.BOTTOM_END.toSlotId()
            )
        )

    private lateinit var windowRootViewBlurInteractor: WindowRootViewBlurInteractor

    @Before
    fun setUp() {
        windowRootViewBlurInteractor =
            mock<WindowRootViewBlurInteractor> {
                on { isBlurredWallpaperOnShadeSupported } doReturn false
            }
        val burnInInteractor =
            mock<BurnInInteractor> {
                on { burnIn(anyInt(), anyInt()) } doReturn flowOf(BurnInModel())
            }
        val shortcutsCombinedViewModel =
            mock<KeyguardQuickAffordancesCombinedViewModel> {
                on { startButton } doReturn startButtonFlow
                on { endButton } doReturn endButtonFlow
            }
        underTest =
            KeyguardIndicationAreaViewModel(
                keyguardInteractor = kosmos.keyguardInteractor,
                burnInInteractor = burnInInteractor,
                shortcutsCombinedViewModel = shortcutsCombinedViewModel,
                configurationInteractor = kosmos.configurationInteractor,
                keyguardTransitionInteractor = kosmos.keyguardTransitionInteractor,
                communalSceneInteractor = kosmos.communalSceneInteractor,
                shadeModeInteractor = kosmos.fakeShadeModeInteractor,
                windowRootViewBlurInteractor = windowRootViewBlurInteractor,
                backgroundDispatcher = kosmos.testDispatcher,
                mainDispatcher = kosmos.testDispatcher,
            )
    }

    @Test
    fun visibilityWhenCommunalNotShowing() = kosmos.runTest {
        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE)
        assertThat(visible).isFalse()
    }

    @Test
    @DisableSceneContainer
    fun visibilityWhenCommunalShowing() = kosmos.runTest {
        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        fakeCommunalSceneRepository.setTransitionState(flowOf(Idle(CommunalScenes.Communal)))

        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE)
        assertThat(visible).isTrue()

        fakeCommunalSceneRepository.setTransitionState(flowOf(Idle(CommunalScenes.Blank)))
        assertThat(visible).isFalse()
    }

    @Test
    @EnableSceneContainer
    fun withSceneContainerEnabled_visibilityWhenCommunalShowing() = kosmos.runTest {
        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        sceneInteractor.setTransitionState(flowOf(Idle(currentScene = Scenes.Communal)))
        runCurrent()

        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE)
        runCurrent()
        assertThat(visible).isTrue()

        sceneInteractor.setTransitionState(flowOf(Idle(currentScene = Scenes.Lockscreen)))
        runCurrent()
        assertThat(visible).isFalse()
    }

    @Test
    fun visible_inShadeLocked_singleShade_isFalse() = kosmos.runTest {
        enableSingleShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(true)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE_LOCKED)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inShadeLocked_splitShade_isTrue() = kosmos.runTest {
        enableSplitShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(false)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE_LOCKED)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inShadeLocked_splitShade_blurSupported_isFalse() = kosmos.runTest {
        enableSplitShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(true)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE_LOCKED)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isFalse()
    }

    @Test
    @DisableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inKeyguard_splitShade_blurSupported_isShadeExpanded_isTrue() = kosmos.runTest {
        enableSplitShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(true)
        shadeTestUtil.setShadeExpansion(0.5f)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
    }

    @Test
    @DisableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inKeyguard_splitShade_blurNotSupported_isShadeExpanded_isTrue() = kosmos.runTest {
        enableSplitShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(false)
        shadeTestUtil.setShadeExpansion(0.5f)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inShadeLocked_dualShade_isTrue() = kosmos.runTest {
        enableDualShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(false)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE_LOCKED)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inShadeLocked_dualShade_blurSupported_isFalse() = kosmos.runTest {
        enableDualShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(true)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.SHADE_LOCKED)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isFalse()
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inKeyguard_dualShade_blurSupported_isShadeExpanded_isTrue() = kosmos.runTest {
        enableDualShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(true)
        shadeTestUtil.setShadeExpansion(0.5f)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
    }

    @Test
    @EnableSceneContainer
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun visible_inKeyguard_dualShade_blurNotSupported_isShadeExpanded_isTrue() = kosmos.runTest {
        enableDualShade()
        whenever(windowRootViewBlurInteractor.isBlurredWallpaperOnShadeSupported).thenReturn(false)
        shadeTestUtil.setShadeExpansion(0.5f)
        runCurrent()

        fakeKeyguardRepository.setStatusBarState(StatusBarState.KEYGUARD)
        val visible by collectLastValue(underTest.visible)

        assertThat(visible).isTrue()
    }
}
