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

package com.android.compose.animation.scene.content.element

import com.android.compose.animation.scene.ContentKey
import com.android.compose.animation.scene.Element
import com.android.compose.animation.scene.ElementKey
import com.android.compose.animation.scene.MovableElementKey
import com.android.compose.animation.scene.content.state.PhaseSafeStlState
import com.android.compose.animation.scene.util.StlFlags
import com.android.compose.animation.scene.util.fastForEach

internal abstract class ElementLookup(val key: ElementKey) {
    /** Returns whether the element is composed locally in the given [content]. */
    abstract fun isComposedInLocalContent(content: ContentKey): Boolean

    /**
     * Returns whether the element is composed in a nested child STL under the given
     * [parentContent].
     */
    abstract fun isComposedInNestedContent(
        parentState: PhaseSafeStlState,
        parentContent: ContentKey,
    ): Boolean

    abstract fun getNestedState(
        parentState: PhaseSafeStlState,
        parentContent: ContentKey,
    ): PhaseSafeStlState

    /** Returns whether the element is composed in the given [parentContent] (locally or nested). */
    fun isComposedInContent(parentState: PhaseSafeStlState, parentContent: ContentKey): Boolean {
        return isComposedInLocalContent(parentContent) ||
            isComposedInNestedContent(parentState, parentContent)
    }
}

internal fun ElementLookup(element: Element): ElementLookup {
    // We can use the DefaultElementLookup even for MovableElements here because this is only used
    // when we are in the layout/draw phase which works identical for MovableElements. The
    // DefaultElementLookup is slightly more efficient than the MovableElementLookup which needs
    // to be used during composition.
    return DefaultElementLookup(element)
}

internal class DefaultElementLookup(private val element: Element) : ElementLookup(element.key) {
    override fun isComposedInLocalContent(content: ContentKey): Boolean {
        StlFlags.redesignElementState.assertInNewMode()
        val state = element.stateByContent[content] ?: return false
        return content == state.contents.last()
    }

    override fun isComposedInNestedContent(
        parentState: PhaseSafeStlState,
        parentContent: ContentKey,
    ): Boolean {
        StlFlags.redesignElementState.assertInNewMode()
        return parentState.getNestedState(parentContent, element.key) != null
    }

    override fun getNestedState(
        parentState: PhaseSafeStlState,
        parentContent: ContentKey,
    ): PhaseSafeStlState {
        StlFlags.redesignElementState.assertInNewMode()
        return parentState.getNestedState(parentContent, element.key)
            ?: error(
                "There is no matching child state for $parentContent and element " +
                    "${element.key.debugName} in \n$parentState."
            )
    }
}

internal class MovableElementLookup(private val movableElementKey: MovableElementKey) :
    ElementLookup(movableElementKey) {
    override fun isComposedInLocalContent(content: ContentKey): Boolean {
        StlFlags.redesignElementState.assertInNewMode()
        return movableElementKey.contentPicker.contents.contains(content)
    }

    override fun isComposedInNestedContent(
        parentState: PhaseSafeStlState,
        parentContent: ContentKey,
    ): Boolean {
        StlFlags.redesignElementState.assertInNewMode()
        return movableElementKey.contentPicker.nestedInContents.contains(parentContent)
    }

    /**
     * Because for MovableElements we can't be sure that the [ElementNode] is already attached, the
     * more efficient by Element lookup on [parentState.getNestedState] is not available, and we
     * therefore need to iterate over each content where MovableElements are constructed in.
     *
     * The by content tree is constructed earlier during composition within
     * [SceneTransitionLayoutImpl].
     */
    override fun getNestedState(
        parentState: PhaseSafeStlState,
        parentContent: ContentKey,
    ): PhaseSafeStlState {
        StlFlags.redesignElementState.assertInNewMode()
        movableElementKey.contentPicker.contents.fastForEach {
            val nestedState = parentState.getNestedState(parentContent, it)
            if (nestedState != null) return nestedState
        }

        movableElementKey.contentPicker.nestedInContents.fastForEach {
            val nestedState = parentState.getNestedState(parentContent, it)
            if (nestedState != null) return nestedState
        }
        error(
            "No nested state found for $movableElementKey for contents " +
                "${movableElementKey.contentPicker.contents} or nestedInContents " +
                "${movableElementKey.contentPicker.nestedInContents} in \n$parentState"
        )
    }
}
