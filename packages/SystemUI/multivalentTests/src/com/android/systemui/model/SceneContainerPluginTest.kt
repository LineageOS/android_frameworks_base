/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.systemui.model

import android.platform.test.annotations.EnableFlags
import android.view.Display
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.scene.data.repository.ShowOverlay
import com.android.systemui.scene.data.repository.Transition
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.fakeSceneDataSource
import com.android.systemui.shade.data.repository.fakeShadeDisplaysRepository
import com.android.systemui.shade.domain.interactor.enableDualShade
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_AWAKE
import com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_NOTIFICATION_PANEL_EXPANDED
import com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_NOTIFICATION_PANEL_VISIBLE
import com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_QUICK_SETTINGS_EXPANDED
import com.android.systemui.shared.system.QuickStepContract.SYSUI_STATE_STATUS_BAR_KEYGUARD_SHOWING
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SceneContainerPluginTest : SysuiTestCase() {
    private val kosmos = testKosmos()

    private val shadeDisplayRepository = kosmos.fakeShadeDisplaysRepository
    private val sceneDataSource = kosmos.fakeSceneDataSource

    private val underTest: SceneContainerPlugin = kosmos.sceneContainerPluginImpl

    @Test
    fun flagValueOverride_differentDisplayId_falseIfShadeRelated() {
        kosmos.enableSingleShade()
        sceneDataSource.changeScene(Scenes.Shade)

        shadeDisplayRepository.setDisplayId(1)

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_NOTIFICATION_PANEL_VISIBLE,
                    displayId = 2,
                )
            )
            .isFalse()
    }

    @Test
    fun flagValueOverride_differentDisplayId_notFalseIfKeyguardRelated() {
        sceneDataSource.changeScene(Scenes.Lockscreen)

        shadeDisplayRepository.setDisplayId(1)

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_STATUS_BAR_KEYGUARD_SHOWING,
                    displayId = 2,
                )
            )
            .isTrue()
    }

    @Test
    fun flagValueOverride_doesntOverrideAwake() {
        kosmos.enableSingleShade()
        sceneDataSource.changeScene(Scenes.Shade)

        shadeDisplayRepository.setPendingDisplayId(1)

        assertThat(underTest.flagValueOverride(flag = SYSUI_STATE_AWAKE, displayId = 1)).isNull()
    }

    @Test
    fun flagValueOverride_sameDisplayId_returnsTrue() {
        kosmos.enableSingleShade()
        sceneDataSource.changeScene(Scenes.Shade)

        shadeDisplayRepository.setPendingDisplayId(1)

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_NOTIFICATION_PANEL_VISIBLE,
                    displayId = 1,
                )
            )
            .isTrue()
    }

    @Test
    fun flagValueOverride_duringTransition_returnsNull() {
        kosmos.enableSingleShade()
        kosmos.setSceneTransition(Transition(from = Scenes.Lockscreen, to = Scenes.Shade))

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_STATUS_BAR_KEYGUARD_SHOWING,
                    displayId = Display.DEFAULT_DISPLAY,
                )
            )
            .isNull()
    }

    @Test
    fun flagValueOverride_duringTransition_expanded_returnsTrue() {
        kosmos.enableSingleShade()
        kosmos.setSceneTransition(Transition(from = Scenes.Lockscreen, to = Scenes.Shade))

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_NOTIFICATION_PANEL_EXPANDED,
                    displayId = Display.DEFAULT_DISPLAY,
                )
            )
            .isTrue()
    }

    @Test
    fun flagValueOverride_duringTransitionToQuickSettings_qsExpanded_returnsTrue() {
        kosmos.enableSingleShade()
        kosmos.setSceneTransition(Transition(from = Scenes.Shade, to = Scenes.QuickSettings))

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_QUICK_SETTINGS_EXPANDED,
                    displayId = Display.DEFAULT_DISPLAY,
                )
            )
            .isTrue()
    }

    @Test
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun flagValueOverride_duringTransitionToQuickSettingsOverlay_qsExpanded_returnsTrue() {
        kosmos.enableDualShade()
        kosmos.setSceneTransition(
            ShowOverlay(overlay = Overlays.QuickSettingsShade, fromScene = Scenes.Gone)
        )

        assertThat(
                underTest.flagValueOverride(
                    flag = SYSUI_STATE_QUICK_SETTINGS_EXPANDED,
                    displayId = Display.DEFAULT_DISPLAY,
                )
            )
            .isTrue()
    }
}
