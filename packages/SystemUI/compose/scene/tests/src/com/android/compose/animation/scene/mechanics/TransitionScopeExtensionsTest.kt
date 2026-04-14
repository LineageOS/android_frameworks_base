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

package com.android.compose.animation.scene.mechanics

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.android.compose.animation.scene.TestElements
import com.android.compose.animation.scene.delicateapi.DelicateStlApi
import com.android.compose.animation.scene.testTransition
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransitionScopeExtensionsTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun launchOnTransitionScope_quickJob_transitionEndNaturally() {
        val completable = CompletableDeferred<Unit>()
        rule.testTransition(
            fromSceneContent = {
                Box(Modifier.element(TestElements.Foo))
                LaunchedEffect(Unit) {
                    val transition =
                        snapshotFlow { layoutState.currentTransition }.filterNotNull().first()

                    @OptIn(DelicateStlApi::class)
                    transition.launchOnTransitionScope { completable.await() }
                }
            },
            toSceneContent = {},
            transition = { spec = tween(16 * 4, easing = LinearEasing) },
        ) {
            before { onElement(TestElements.Foo).assertExists() }
            at(16 * 0) { onElement(TestElements.Foo).assertExists() }
            at(16 * 1) { onElement(TestElements.Foo).assertExists() }

            // Complete the job safely on the UI thread before the transition ends naturally.
            at(16 * 2) { rule.runOnUiThread { completable.complete(Unit) } }

            at(16 * 3) { onElement(TestElements.Foo).assertExists() }
            at(16 * 4) { onElement(TestElements.Foo).assertExists() }
            after { onElement(TestElements.Foo).assertDoesNotExist() }
        }
    }

    @Test
    fun launchOnTransitionScope_longJob_blocksTransitionEnd() {
        val completable = CompletableDeferred<Unit>()

        rule.testTransition(
            fromSceneContent = {
                Box(Modifier.element(TestElements.Foo))
                LaunchedEffect(Unit) {
                    val transition =
                        snapshotFlow { layoutState.currentTransition }.filterNotNull().first()

                    @OptIn(DelicateStlApi::class)
                    transition.launchOnTransitionScope { completable.await() }
                }
            },
            toSceneContent = {},
            transition = { spec = tween(16 * 4, easing = LinearEasing) }, // 64ms animation
        ) {
            before { onElement(TestElements.Foo).assertExists() }

            // The animation is done, but the job is still suspended.
            // Advance way past the animation duration to prove it's hanging (96ms).
            at(16 * 6) { onElement(TestElements.Foo).assertExists() }

            // Finish the job.
            at(16 * 7) { rule.runOnUiThread { completable.complete(Unit) } }

            // The transition should now be allowed to finish and clean up.
            after { onElement(TestElements.Foo).assertDoesNotExist() }
        }
    }

    @Test
    fun launchOnTransitionScope_multipleJobs_blockTransitionEnd() {
        val job1Deferred = CompletableDeferred<Unit>()
        val job2Deferred = CompletableDeferred<Unit>()

        rule.testTransition(
            fromSceneContent = {
                Box(Modifier.element(TestElements.Foo))
                LaunchedEffect(Unit) {
                    val transition =
                        snapshotFlow { layoutState.currentTransition }.filterNotNull().first()

                    @OptIn(DelicateStlApi::class)
                    transition.launchOnTransitionScope { job1Deferred.await() }

                    @OptIn(DelicateStlApi::class)
                    transition.launchOnTransitionScope { job2Deferred.await() }
                }
            },
            toSceneContent = {},
            transition = { spec = tween(16 * 4, easing = LinearEasing) }, // 64ms animation
        ) {
            // Complete only the first job.
            at(16 * 5) { rule.runOnUiThread { job1Deferred.complete(Unit) } }
            at(16 * 6) { onElement(TestElements.Foo).assertExists() }

            // Complete the second job.
            at(16 * 7) { rule.runOnUiThread { job2Deferred.complete(Unit) } }

            // Both jobs complete, transition finishes.
            after { onElement(TestElements.Foo).assertDoesNotExist() }
        }
    }

    @Test
    fun launchOnTransitionScope_jobCancellation_allowsTransitionToFinish() {
        val completable = CompletableDeferred<Unit>()

        rule.testTransition(
            fromSceneContent = {
                Box(Modifier.element(TestElements.Foo))
                LaunchedEffect(Unit) {
                    val transition =
                        snapshotFlow { layoutState.currentTransition }.filterNotNull().first()

                    @OptIn(DelicateStlApi::class)
                    val job = transition.launchOnTransitionScope { completable.await() }

                    // Immediately cancel the job so it doesn't block
                    job.cancel()
                }
            },
            toSceneContent = {},
            transition = { spec = tween(16 * 4, easing = LinearEasing) }, // 64ms animation
        ) {
            // Because the job was cancelled, it shouldn't block the transition from
            // finishing exactly when the animation spec completes at 64ms (16 * 4).
            at(16 * 4) { onElement(TestElements.Foo).assertExists() }
            after { onElement(TestElements.Foo).assertDoesNotExist() }
        }
    }
}
