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

package com.android.systemui.shade.domain.interactor

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.collectLastValue
import com.android.systemui.kosmos.runTest
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class ShadeAnimationInteractorSceneContainerImplTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val Kosmos.underTest by Kosmos.Fixture { shadeAnimationInteractorSceneContainerImpl }

    @Test
    fun isAnyCloseAnimationRunning_qsToShade() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isAnyCloseAnimationRunning)

        // WHEN transitioning from QS to Shade
        sceneInteractor.setTransitionState(
            flowOf(
                ObservableTransitionState.Transition(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Shade,
                    currentScene = flowOf(Scenes.Shade),
                    progress = flowOf(.1f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            )
        )

        // THEN qs is animating closed
        Truth.assertThat(actual).isFalse()
    }

    @Test
    fun isAnyCloseAnimationRunning_qsToGone_userInputNotOngoing() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isAnyCloseAnimationRunning)

        // WHEN transitioning from QS to Gone with no ongoing user input
        sceneInteractor.setTransitionState(
            flowOf(
                ObservableTransitionState.Transition(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.Gone),
                    progress = flowOf(.1f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(false),
                )
            )
        )

        // THEN qs is animating closed
        Truth.assertThat(actual).isTrue()
    }

    @Test
    fun isAnyCloseAnimationRunning_qsToGone_userInputOngoing() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isAnyCloseAnimationRunning)

        // WHEN transitioning from QS to Gone with user input ongoing
        sceneInteractor.setTransitionState(
            flowOf(
                ObservableTransitionState.Transition(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.QuickSettings),
                    progress = flowOf(.1f),
                    isInitiatedByUserInput = false,
                    isUserInputOngoing = flowOf(true),
                )
            )
        )

        // THEN qs is not animating closed
        Truth.assertThat(actual).isFalse()
    }

    @Test
    fun updateIsLaunchingActivity() = kosmos.runTest {
        Truth.assertThat(underTest.isLaunchingActivity.value).isFalse()

        underTest.setIsLaunchingActivity(true, "test")
        Truth.assertThat(underTest.isLaunchingActivity.value).isTrue()
    }

    @Test
    fun isAnyFlingAnimationRunning() = kosmos.runTest {
        enableSingleShade()
        val actual by collectLastValue(underTest.isAnyFlingAnimationRunning)

        // WHEN transitioning from QS to Gone with user input ongoing
        val userInputOngoing = MutableStateFlow(true)
        sceneInteractor.setTransitionState(
            flowOf(
                ObservableTransitionState.Transition(
                    fromScene = Scenes.QuickSettings,
                    toScene = Scenes.Gone,
                    currentScene = flowOf(Scenes.QuickSettings),
                    progress = flowOf(.1f),
                    isInitiatedByUserInput = true,
                    isUserInputOngoing = userInputOngoing,
                )
            )
        )

        // THEN qs is not flinging
        Truth.assertThat(actual).isFalse()

        // WHEN user input ends
        userInputOngoing.value = false

        // THEN qs is flinging
        Truth.assertThat(actual).isTrue()
    }
}
