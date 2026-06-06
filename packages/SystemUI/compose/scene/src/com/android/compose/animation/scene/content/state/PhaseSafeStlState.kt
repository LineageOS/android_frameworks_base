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

package com.android.compose.animation.scene.content.state

import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.MutableSceneTransitionLayoutStateImpl

/**
 * An interface that exposes only the "phase-safe" state of a
 * [MutableSceneTransitionLayoutStateImpl]. These values are safe to read during Layout and Draw
 * phases because we update them only during composition and can therefore guarantee that they were
 * already seen/processed during the composition.
 *
 * Not doing this can lead to rare bugs because Layout/Draw phase may see a state change before
 * composition did.
 */
internal interface PhaseSafeStlState {

    /** This state is a copy of [transitionStates] that is "phase-safe". */
    val phaseSafeTransitionStates: List<TransitionState>

    /**
     * The version increases every time this [phaseSafeTransitionStates] or any nested child's
     * [phaseSafeTransitionStates] is updated and therefore can be used to invalidate caches.
     *
     * The version is *ONLY* updated on the root STL state. All nested STLs update the root version.
     * Reading the version of a nested state will throw an exception.
     */
    val version: Int

    /**
     * In some situations [transitionStates] won't contain an Idle state, but some elements are
     * still placed by the Idle state. In this case we don't want to reallocate the same Idle object
     * in hot code, therefore this serves as the idle representation that can be returned.
     */
    val idleRepresentation: TransitionState.Idle

    val debugName: String

    /**
     * Return the child state if it exists.
     *
     * @param parentContent the parent content where the NestedSTL is located in
     * @param childContent one of the contents that the NestedSTL has (this is NOT TRANSITIVE!)
     */
    fun getNestedState(parentContent: ContentKey, childContent: ContentKey): PhaseSafeStlState?

    /**
     * Return the child state if it exists.
     *
     * @param parentContent the parent content where the NestedSTL is located in
     * @param elementKey the element that is composed in the child STL or any of its children. (this
     *   is TRANSITIVE!)
     */
    fun getNestedState(parentContent: ContentKey, elementKey: ElementKey): PhaseSafeStlState?
}
