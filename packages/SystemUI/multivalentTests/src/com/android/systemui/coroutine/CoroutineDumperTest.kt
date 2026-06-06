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

package com.android.systemui.coroutine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.testing.VisibleForTestingStlApi
import com.android.compose.animation.scene.testing.setCurrentOverlaysWhenTransitionStarted
import com.android.compose.animation.scene.testing.setCurrentSceneWhenTransitionStarted
import com.android.systemui.SysuiTestCase
import com.android.systemui.flags.EnableSceneContainer
import com.android.systemui.kosmos.runCurrent
import com.android.systemui.kosmos.runTest
import com.android.systemui.kosmos.testScope
import com.android.systemui.scene.domain.interactor.sceneInteractor
import com.android.systemui.scene.shared.model.Scenes
import com.android.systemui.scene.shared.model.fakeSceneDataSource
import com.android.systemui.testKosmos
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
import java.io.StringWriter
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
@EnableSceneContainer
class CoroutineDumperTest : SysuiTestCase() {

    private val kosmos = testKosmos()
    private val underTest = kosmos.coroutineDumper

    @Test
    fun dump_countsJobsCorrectly() =
        kosmos.runTest {
            val rootJob = testScope.backgroundScope.coroutineContext[Job]!!
            val initialCount = underTest.countJobs(rootJob)

            // Create a small tree of jobs and keep them alive
            testScope.backgroundScope.launch { awaitCancellation() }
            testScope.backgroundScope.launch {
                launch { awaitCancellation() }
                launch { awaitCancellation() }
                awaitCancellation()
            }

            runCurrent()

            val expectedCount = initialCount + 4

            val stringWriter = StringWriter()
            val printWriter = PrintWriter(stringWriter)

            underTest.dump(printWriter, emptyArray())

            val output = stringWriter.toString()
            assertThat(output).contains("Total number of application scope jobs: $expectedCount")
        }

    @Test
    fun dump_countsComposeJobsCorrectly() =
        kosmos.runTest {
            val composeRootJob = kosmos.composeRootJob
            val initialCount = underTest.countJobs(composeRootJob)

            // Create a small tree of jobs and keep them alive
            val scope = testScope.backgroundScope + composeRootJob
            scope.launch { awaitCancellation() }
            scope.launch {
                launch { awaitCancellation() }
                launch { awaitCancellation() }
                awaitCancellation()
            }

            runCurrent()

            val expectedCount = initialCount + 4

            val stringWriter = StringWriter()
            val printWriter = PrintWriter(stringWriter)

            underTest.dump(printWriter, emptyArray())

            val output = stringWriter.toString()
            assertThat(output).contains("Total number of compose coroutine jobs: $expectedCount")
        }

    @Test
    fun dump_printsSceneState_idle() =
        kosmos.runTest {
            fakeSceneDataSource.changeScene(Scenes.Lockscreen)

            val currentTransitionState = sceneInteractor.transitionState
            assertThat(currentTransitionState is TransitionState.Idle).isTrue()
            assertThat(currentTransitionState.currentScene).isEqualTo(Scenes.Lockscreen)

            val stringWriter = StringWriter()
            val printWriter = PrintWriter(stringWriter)

            underTest.dump(printWriter, emptyArray())

            val output = stringWriter.toString()
            assertThat(output).contains("Scene Framework State")
            assertThat(output).contains("Idle on ${Scenes.Lockscreen.debugName}")
        }

    @OptIn(VisibleForTestingStlApi::class)
    @Test
    fun dump_printsSceneState_transitioning() =
        kosmos.runTest {
            val transition =
                object :
                        TransitionState.Transition.ChangeScene(
                            fromScene = Scenes.Lockscreen,
                            toScene = Scenes.Gone,
                        ) {
                        override val currentScene: SceneKey = Scenes.Lockscreen
                        override val progress: Float = 0.5f
                        override val progressVelocity: Float = 0f
                        override val isInitiatedByUserInput: Boolean = false
                        override val isUserInputOngoing: Boolean = false

                        override fun freezeAndAnimateToCurrentState() {}

                        override suspend fun run() {}
                    }
                    .apply {
                        setCurrentSceneWhenTransitionStarted(Scenes.Lockscreen)
                        setCurrentOverlaysWhenTransitionStarted(emptySet())
                    }

            sceneInteractor.startTransitionImmediately(transition)
            runCurrent()

            val currentTransitionState = sceneInteractor.transitionState
            assertThat(currentTransitionState is TransitionState.Transition).isTrue()
            val currentTransition = currentTransitionState as TransitionState.Transition
            assertThat(currentTransition.fromContent).isEqualTo(Scenes.Lockscreen)
            assertThat(currentTransition.toContent).isEqualTo(Scenes.Gone)

            val stringWriter = StringWriter()
            val printWriter = PrintWriter(stringWriter)

            underTest.dump(printWriter, emptyArray())

            val output = stringWriter.toString()
            assertThat(output).contains("Scene Framework State")
            assertThat(output)
                .contains("Transitioning ${Scenes.Lockscreen.debugName} → ${Scenes.Gone.debugName}")
        }
}
