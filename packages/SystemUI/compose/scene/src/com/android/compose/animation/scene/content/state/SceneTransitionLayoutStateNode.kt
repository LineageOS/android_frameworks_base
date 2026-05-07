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

import androidx.collection.ArraySet
import androidx.collection.MutableScatterMap
import androidx.collection.ScatterMap
import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.MutableSceneTransitionLayoutStateImpl
import com.android.compose.animation.scene.OverlayKey
import com.android.compose.animation.scene.SceneKey
import com.android.compose.animation.scene.SceneTransitionLayoutImpl

/**
 * This is an immutable non-state backed representation of a [MutableSceneTransitionLayoutStateImpl]
 * which is used internally to make state reads phase safe.
 *
 * Any code in layout/draw that needs to read state, should read state from
 * [SceneTransitionLayoutImpl.phaseSafeState].
 */
internal class SceneTransitionLayoutStateNode(
    /** @see MutableSceneTransitionLayoutStateImpl.debugName */
    val debugName: String,

    /** @see MutableSceneTransitionLayoutStateImpl.transitionStates */
    val transitionStates: List<TransitionState>,

    /** @see MutableSceneTransitionLayoutStateImpl.nestedStateMap */
    val nestedStateMap:
        ScatterMap<ContentKey, ScatterMap<ContentKey, SceneTransitionLayoutStateNode>>,
) {
    val currentScene: SceneKey
        get() = transitionState.currentScene

    val currentOverlays: ArraySet<OverlayKey>
        get() = transitionState.currentOverlays

    val transitionState: TransitionState
        get() = transitionStates[transitionStates.lastIndex]

    /**
     * In some situations [transitionStates] won't contain an Idle state, but some elements are
     * still composed by the Idle state. In this case we don't want to reallocate the same Idle
     * object in hot code, therefore this serves as the idle representation that can be returned.
     */
    val idleRepresentation = TransitionState.Idle(currentScene, currentOverlays)

    override fun toString(): String {
        return buildString { buildStringTree(sb = this, depth = 0) }
    }

    private fun buildStringTree(sb: StringBuilder, depth: Int) {
        sb.append("  ".repeat(depth))
        sb.append("$debugName(currentScene=${currentScene.debugName}")
        sb.append(", currentOverlays=${currentOverlays.map { it.debugName + ", " }}")
        sb.append(", transitionStates=$transitionStates)")

        nestedStateMap.forEach { content, childContentToChild ->
            sb.appendLine()
            sb.append("  ".repeat(depth))
            sb.append("└─ In content: ${content.debugName}")

            val printedStates = mutableSetOf<SceneTransitionLayoutStateNode>()
            childContentToChild.forEach { _, state ->
                if (printedStates.add(state)) {
                    sb.appendLine()
                    state.buildStringTree(sb, depth + 2)
                    sb.appendLine()
                    sb.append("  ".repeat(depth + 2))
                    sb.append("Child has content: ")
                    childContentToChild.forEach { key, value ->
                        if (state === value) {
                            sb.append(key.debugName)
                            sb.append(", ")
                        }
                    }
                    sb.setLength(sb.length - 2)
                }
            }
        }
    }
}

internal fun MutableSceneTransitionLayoutStateImpl.toSceneTransitionStateHolder(
    sceneStateCache:
        MutableScatterMap<MutableSceneTransitionLayoutStateImpl, SceneTransitionLayoutStateNode> =
        MutableScatterMap()
): SceneTransitionLayoutStateNode {
    sceneStateCache[this]?.let {
        return it
    }

    val childContentToChild =
        MutableScatterMap<ContentKey, ScatterMap<ContentKey, SceneTransitionLayoutStateNode>>()

    nestedStateMap.forEach { contentKey, childMap ->
        val newChildMap = MutableScatterMap<ContentKey, SceneTransitionLayoutStateNode>()
        childMap.forEach { subKey, childState ->
            newChildMap[subKey] = childState.toSceneTransitionStateHolder(sceneStateCache)
        }
        childContentToChild[contentKey] = newChildMap
    }

    val node =
        SceneTransitionLayoutStateNode(
            debugName = debugName,
            transitionStates = transitionStates,
            nestedStateMap = childContentToChild,
        )

    sceneStateCache[this] = node
    return node
}
