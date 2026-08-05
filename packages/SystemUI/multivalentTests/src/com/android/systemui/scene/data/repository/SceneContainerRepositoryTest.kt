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

package com.android.systemui.scene.data.repository

import android.platform.test.annotations.EnableFlags
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.Flags
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.overlayKeys
import com.android.systemui.scene.sceneContainerConfig
import com.android.systemui.scene.sceneKeys
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class SceneContainerRepositoryTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val Kosmos.underTest by Kosmos.Fixture { sceneContainerRepository }

    @Test
    fun allContentKeys() {
        assertThat(kosmos.underTest.allContentKeys).isEqualTo(kosmos.sceneKeys + kosmos.overlayKeys)
    }

    @Test
    fun currentScene() = kosmos.runTest {
        enableSingleShade()
        val currentScene by collectLastValue(underTest.currentScene)
        assertThat(currentScene).isEqualTo(Scenes.Lockscreen)

        underTest.changeScene(Scenes.Shade)
        assertThat(currentScene).isEqualTo(Scenes.Shade)

        underTest.instantlyTransitionTo(Scenes.QuickSettings)
        assertThat(currentScene).isEqualTo(Scenes.QuickSettings)
    }

    @Test
    @EnableFlags(Flags.FLAG_DUAL_SHADE)
    fun currentOverlays() = kosmos.runTest {
        val currentOverlays by collectLastValue(underTest.currentOverlays)
        assertThat(currentOverlays).isEmpty()

        underTest.showOverlay(Overlays.Bouncer)
        assertThat(currentOverlays).containsExactly(Overlays.Bouncer)

        underTest.replaceOverlay(from = Overlays.Bouncer, to = Overlays.NotificationsShade)
        assertThat(currentOverlays).containsExactly(Overlays.NotificationsShade)

        underTest.hideOverlay(Overlays.NotificationsShade)
        assertThat(currentOverlays).isEmpty()
    }

    @Test
    fun changeScene_noSuchSceneInContainer_throws() = kosmos.runTest {
        enableSingleShade()
        sceneKeys = listOf(Scenes.QuickSettings, Scenes.Lockscreen)
        assertThrows(IllegalStateException::class.java) { underTest.changeScene(Scenes.Shade) }
    }

    @Test
    fun instantlyTransitionTo_noSuchSceneInContainer_throws() = kosmos.runTest {
        sceneKeys = listOf(Scenes.QuickSettings, Scenes.Lockscreen)
        assertThrows(IllegalStateException::class.java) {
            underTest.instantlyTransitionTo(Scenes.Shade)
        }
    }

    @Test
    fun transitionState_defaultsToIdle() = kosmos.runTest {
        val transitionState by collectLastValue(underTest.transitionStateFlow)

        assertThat(transitionState)
            .isEqualTo(ObservableTransitionState.Idle(sceneContainerConfig.initialSceneKey))
    }

    @Test
    fun transitionState_reflectsUpdates() = kosmos.runTest {
        enableSingleShade()
        val transitionState =
            MutableStateFlow<ObservableTransitionState>(
                ObservableTransitionState.Idle(Scenes.Lockscreen)
            )
        underTest.setTransitionState(transitionState)
        val reflectedTransitionState by collectLastValue(underTest.transitionStateFlow)
        assertThat(reflectedTransitionState).isEqualTo(transitionState.value)

        val progress = MutableStateFlow(1f)
        transitionState.value =
            ObservableTransitionState.Transition(
                fromScene = Scenes.Lockscreen,
                toScene = Scenes.Shade,
                currentScene = flowOf(Scenes.Shade),
                progress = progress,
                isInitiatedByUserInput = false,
                isUserInputOngoing = flowOf(false),
            )
        assertThat(reflectedTransitionState).isEqualTo(transitionState.value)

        progress.value = 0.1f
        assertThat(reflectedTransitionState).isEqualTo(transitionState.value)

        progress.value = 0.9f
        assertThat(reflectedTransitionState).isEqualTo(transitionState.value)

        underTest.setTransitionState(null)
        assertThat(reflectedTransitionState)
            .isEqualTo(ObservableTransitionState.Idle(sceneContainerConfig.initialSceneKey))
    }
}
