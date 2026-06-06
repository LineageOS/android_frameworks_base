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

package com.android.compose.animation.scene.mechanics

import com.android.compose.animation.scene.SceneTransitionLayout
import com.android.compose.animation.scene.content.state.TransitionState
import com.android.compose.animation.scene.delicateapi.DelicateStlApi
import com.android.compose.animation.scene.transformation.CustomPropertyTransformation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Launches a new job using the transition [CoroutineScope].
 *
 * **Important:** The [SceneTransitionLayout] (STL) will wait for this job to complete. The
 * transition will not be considered finished (idle) until this job is done.
 *
 * Usually, custom transition animations are handled via [CustomPropertyTransformation] using the
 * standard STL Transition DSL. However, this API provides an escape hatch for when you need to
 * update the specific state of a node inside a scene, something the regular DSL cannot target.
 *
 * **The Risk:** If [onTransitionScope] gets stuck or suspends indefinitely, the transition will
 * never end. Because STL supports multiple transitions in progress at the same time, a hanging job
 * will cause active transitions to pile up. Ensure your block completes predictably.
 *
 * @param onTransitionScope The suspending block to execute during the transition.
 * @return The [Job] representing the launched coroutine.
 */
@DelicateStlApi
fun TransitionState.Transition.launchOnTransitionScope(onTransitionScope: suspend () -> Unit): Job {
    return coroutineScope.launch { onTransitionScope() }
}
