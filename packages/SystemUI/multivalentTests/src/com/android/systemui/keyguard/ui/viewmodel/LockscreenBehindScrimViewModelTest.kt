/*
 * Copyright (C) 2026 The Android Open Source Project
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

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.ObservableTransitionState.Idle
import com.android.compose.animation.scene.ObservableTransitionState.Transition
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.systemui.SysuiTestCase
import com.android.systemui.keyguard.data.repository.aodDimRepository
import com.android.systemui.kosmos.Kosmos
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAsleepForTest
import com.android.systemui.power.domain.interactor.PowerInteractor.Companion.setAwakeForTest
import com.android.systemui.power.domain.interactor.powerInteractor
import com.android.systemui.res.R
import com.android.systemui.scene.data.repository.setSceneTransition
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Overlays
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.shade.domain.interactor.enableSingleShade
import com.android.systemui.testKosmosNew
import com.google.common.truth.Truth.assertThat
import kotlin.test.Test
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class LockscreenBehindScrimViewModelTest : SysuiTestCase() {

    private val kosmos = testKosmosNew()
    private val Kosmos.underTest by Kosmos.Fixture {
        lockscreenBehindScrimViewModelFactory.create()
    }

    @Test
    fun isVisible_whenIdleOnLockscreen_true() = kosmos.runTest {
        sceneInteractor.snapToScene(Scenes.Lockscreen, "")
        assertThat(sceneInteractor.transitionState)
            .isEqualTo(TransitionState.Idle(Scenes.Lockscreen))

        assertThat(underTest.isVisible).isTrue()
    }

    @Test
    fun isVisible_whenTransitioningIntoLockscreen_true() = kosmos.runTest {
        enableSingleShade()
        sceneInteractor.snapToScene(Scenes.Shade, "")
        assertThat(sceneInteractor.transitionState).isEqualTo(TransitionState.Idle(Scenes.Shade))
        sceneInteractor.startTransitionImmediately(
            MidwayTransition(fromScene = Scenes.Shade, toScene = Scenes.Lockscreen)
        )
        assertThat(
                sceneInteractor.transitionState.isTransitioning(
                    from = Scenes.Shade,
                    to = Scenes.Lockscreen,
                )
            )
            .isTrue()

        assertThat(underTest.isVisible).isTrue()
    }

    @Test
    fun isVisible_whenTransitioningAwayFromLockscreen_true() = kosmos.runTest {
        enableSingleShade()
        sceneInteractor.snapToScene(Scenes.Lockscreen, "")
        assertThat(sceneInteractor.transitionState)
            .isEqualTo(TransitionState.Idle(Scenes.Lockscreen))
        sceneInteractor.startTransitionImmediately(
            MidwayTransition(fromScene = Scenes.Lockscreen, toScene = Scenes.Shade)
        )
        assertThat(
                sceneInteractor.transitionState.isTransitioning(
                    from = Scenes.Lockscreen,
                    to = Scenes.Shade,
                )
            )
            .isTrue()

        assertThat(underTest.isVisible).isTrue()
    }

    @Test
    fun isVisible_whenTransitioningAwayFromLockscreenToOccluded_false() = kosmos.runTest {
        sceneInteractor.snapToScene(Scenes.Lockscreen, "")
        assertThat(sceneInteractor.transitionState)
            .isEqualTo(TransitionState.Idle(Scenes.Lockscreen))
        sceneInteractor.startTransitionImmediately(
            MidwayTransition(fromScene = Scenes.Lockscreen, toScene = Scenes.Occluded)
        )
        assertThat(
                sceneInteractor.transitionState.isTransitioning(
                    from = Scenes.Lockscreen,
                    to = Scenes.Occluded,
                )
            )
            .isTrue()

        assertThat(underTest.isVisible).isFalse()
    }

    @Test
    fun isVisible_whenTransitioningFromGoneToLockscreen_falseIfAsleep() = kosmos.runTest {
        sceneInteractor.snapToScene(Scenes.Gone, "")

        powerInteractor.setAsleepForTest()
        runCurrent()
        sceneInteractor.startTransitionImmediately(
            MidwayTransition(fromScene = Scenes.Gone, toScene = Scenes.Lockscreen)
        )
        assertThat(underTest.isVisible).isFalse()
    }

    @Test
    fun isVisible_whenTransitioningFromGoneToLockscreen_trueIfAwake() = kosmos.runTest {
        sceneInteractor.snapToScene(Scenes.Gone, "")

        // Simulate lockdown (Gone -> Lockscreen while awake).
        powerInteractor.setAwakeForTest()
        runCurrent()
        sceneInteractor.startTransitionImmediately(
            MidwayTransition(fromScene = Scenes.Gone, toScene = Scenes.Lockscreen)
        )

        // Scrim should be visible since unlocked screen off animation isn't playing.
        assertThat(underTest.isVisible).isTrue()
    }

    @Test
    fun isVisible_whenIdleOnBouncer_false() = kosmos.runTest {
        setSceneTransition(Idle(Scenes.Lockscreen, setOf(Overlays.Bouncer)))
        assertThat(underTest.isVisible).isFalse()
    }

    @Test
    fun isVisible_whenTransitioningToBouncer_true() = kosmos.runTest {
        setSceneTransition(
            Transition.showOverlay(
                overlay = Overlays.Bouncer,
                fromScene = Scenes.Lockscreen,
                currentOverlays = flowOf(emptySet()),
                progress = flowOf(0.5f),
                isInitiatedByUserInput = false,
                isUserInputOngoing = flowOf(false),
            )
        )
        assertThat(underTest.isVisible).isTrue()
    }

    @Test
    fun isVisible_whenTransitioningFromBouncer_true() = kosmos.runTest {
        setSceneTransition(
            Transition.hideOverlay(
                overlay = Overlays.Bouncer,
                toScene = Scenes.Lockscreen,
                currentOverlays = flowOf(setOf(Overlays.Bouncer)),
                progress = flowOf(0.5f),
                isInitiatedByUserInput = false,
                isUserInputOngoing = flowOf(false),
            )
        )
        assertThat(underTest.isVisible).isTrue()
    }

    @Test
    fun alpha_withZeroAodDim_returnsResourceAlpha() = kosmos.runTest {
        overrideResource(R.dimen.lockscreen_behind_scrim_alpha, 0.24f)
        aodDimRepository.wallpaperDimAmount = 0f

        assertThat(underTest.alpha).isWithin(0.01f).of(0.24f)
    }

    @Test
    fun alpha_withNonZeroAodDim_returnsCompositedAlpha() = kosmos.runTest {
        overrideResource(R.dimen.lockscreen_behind_scrim_alpha, 0.24f)
        aodDimRepository.wallpaperDimAmount = 0.5f

        // Composited alpha = 0.5 + 0.24 * (1 - 0.5) = 0.62
        assertThat(underTest.alpha).isWithin(0.01f).of(0.62f)
    }

    private class MidwayTransition(
        fromScene: SceneKey,
        toScene: SceneKey,
        override val isInitiatedByUserInput: Boolean = false,
        override val isUserInputOngoing: Boolean = false,
    ) : TransitionState.Transition.ChangeScene(fromScene = fromScene, toScene = toScene) {
        override val currentScene: SceneKey = fromScene
        override val progress: Float = 0.5f
        override val progressVelocity: Float = 0f

        override suspend fun run() {}

        override fun freezeAndAnimateToCurrentState() {}
    }
}
