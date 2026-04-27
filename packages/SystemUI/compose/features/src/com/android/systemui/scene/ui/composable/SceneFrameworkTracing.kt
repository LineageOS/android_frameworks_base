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

package com.android.systemui.scene.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.android.app.tracing.TraceStateLogger
import com.android.app.tracing.TrackGroupUtils
import com.android.app.tracing.coroutines.TrackTracer
import com.android.compose.animation.scene.SceneTransitionLayoutState
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.snapshot.ObserveReads

/** Utilities for doing Perfetto tracing for the scene framework. */
object SceneFrameworkTracing {

    /**
     * Performs Perfetto tracing for the given [state].
     *
     * To view these traces, open a Perfetto trace and search for the track group [GROUP_NAME]. You
     * can also enable the "SysUI Workspace" in Perfetto for a pre-configured view.
     */
    @Composable
    fun Trace(state: SceneTransitionLayoutState) {
        TraceTransitions(state)
        TraceProgress(state)
    }

    @Composable
    private fun TraceTransitions(state: SceneTransitionLayoutState) {
        val logger = remember {
            TraceStateLogger(
                TrackGroupUtils.trackGroup(
                    groupName = GROUP_NAME,
                    trackName = Tracks.TRANSITIONS,
                ),
                instantEvent = false,
                logcat = true,
            )
        }

        ObserveReads {
            logger.log(
                when (state.transitionState) {
                    is TransitionState.Idle -> {
                        buildString {
                            append(state.transitionState.currentScene.debugName)
                            if (state.transitionState.currentOverlays.isNotEmpty()) {
                                append(" [")
                                append(
                                    state.transitionState.currentOverlays.joinToString {
                                        it.debugName
                                    }
                                )
                                append("]")
                            }
                        }
                    }

                    is TransitionState.Transition -> {
                        val transition = state.transitionState as TransitionState.Transition
                        "${transition.fromContent.debugName} → ${transition.toContent.debugName}"
                    }
                }
            )
        }
    }

    @Composable
    private fun TraceProgress(state: SceneTransitionLayoutState) {
        ObserveReads {
            TrackTracer.instantForGroup(
                groupName = GROUP_NAME,
                trackName = Tracks.PROGRESS,
                // Multiplying progress by 10 to get more granularity into the progress value,
                // especially closer to 0 or 100%.
                i = ((state.transitionState as? TransitionState.Transition)?.progress ?: 0f) * 10,
            )
        }
    }

    private const val GROUP_NAME = "scene framework"

    private object Tracks {
        const val TRANSITIONS = "transitions"
        const val PROGRESS = "progress"
    }
}
