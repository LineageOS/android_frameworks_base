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

import androidx.collection.MutableScatterMap
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.MutableSceneTransitionLayoutStateImpl

/** Holds state that is specific to a Content within a STLState */
internal class ContentState {
    /**
     * A map between the child's content to its state.
     *
     * Note: this is NOT TRANSITIVE, so contents of nested-nestedSTLs will not point to the layer in
     * between.
     */
    val nestedContentToState: SnapshotStateMap<ContentKey, MutableSceneTransitionLayoutStateImpl> =
        SnapshotStateMap()

    /**
     * A map between the child's elements to its state.
     *
     * Note: this is TRANSITIVE, so elements of nested-nestedSTLs will also point to the layer in
     * between.
     */
    val nestedElementToState: MutableScatterMap<ElementKey, MutableSceneTransitionLayoutStateImpl> =
        MutableScatterMap()

    /**
     * We need to keep track how often an element exists in a content, otherwise we can't remove a
     * child without risking an inconsistent state. Note that an element can only appear once in a
     * specific content, but if it has a nested STL where the element appears twice in different
     * contents then this counter can go up.
     */
    private val nestedElementRefCount: MutableScatterMap<ElementKey, Int> = MutableScatterMap()

    fun addNestedElement(
        elementKey: ElementKey,
        nestedState: MutableSceneTransitionLayoutStateImpl,
    ) {
        val currentCount = nestedElementRefCount[elementKey] ?: 0
        nestedElementRefCount[elementKey] = currentCount + 1
        nestedElementToState[elementKey] = nestedState
    }

    fun removeNestedElement(elementKey: ElementKey) {
        val currentCount = nestedElementRefCount[elementKey] ?: 0
        if (currentCount <= 1) {
            nestedElementRefCount.remove(elementKey)
            nestedElementToState.remove(elementKey)
        } else {
            nestedElementRefCount[elementKey] = currentCount - 1
        }
    }
}
