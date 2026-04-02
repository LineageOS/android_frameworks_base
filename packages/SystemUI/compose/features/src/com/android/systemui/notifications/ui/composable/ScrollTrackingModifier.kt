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

package com.android.systemui.notifications.ui.composable

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScrollModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Velocity

/**
 * A [Modifier] that observes scroll activity passing through its position in the nested scroll
 * chain and reports the start and end of scroll sessions.
 *
 * A scroll session begins when any participant in the nested scroll chain consumes a non-zero
 * scroll delta (including overscroll absorption and pre-scroll consumption). A session ends when
 * the fling (or zero-velocity post-fling) fully settles.
 *
 * This modifier is a pure observer: it never consumes scroll delta or fling velocity.
 *
 * Every [onScrollStarted] is guaranteed to be followed by exactly one [onScrollFinished]. If the
 * node is detached or reset while a session is active, [onScrollFinished] is called with `cancelled
 * = true`.
 *
 * @param onScrollStarted Called when the first non-zero scroll consumption is detected.
 * @param onScrollFinished Called when the scroll session has fully settled. [canceled] is `true` if
 *   this Node was unPlaced mid-gesture, `false` on natural completions.
 */
fun Modifier.trackScrolling(
    onScrollStarted: () -> Unit,
    onScrollFinished: (canceled: Boolean) -> Unit,
): Modifier = this then ScrollTrackingElement(onScrollStarted, onScrollFinished)

internal data class ScrollTrackingElement(
    val onScrollStarted: () -> Unit,
    val onScrollFinished: (cancelled: Boolean) -> Unit,
) : ModifierNodeElement<ScrollTrackingNode>() {

    override fun create(): ScrollTrackingNode =
        ScrollTrackingNode(onScrollStarted, onScrollFinished)

    override fun update(node: ScrollTrackingNode) {
        node.onScrollStarted = onScrollStarted
        node.onScrollFinished = onScrollFinished
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "trackScrolling"
        properties["onScrollStarted"] = onScrollStarted
        properties["onScrollFinished"] = onScrollFinished
    }
}

internal class ScrollTrackingNode(
    var onScrollStarted: () -> Unit,
    var onScrollFinished: (cancelled: Boolean) -> Unit,
) : DelegatingNode(), NestedScrollConnection {

    init {
        delegate(nestedScrollModifierNode(this, dispatcher = null))
    }

    /**
     * Whether a scroll session is currently active (i.e., [onScrollStarted] has been called and
     * [onScrollFinished] has not yet been called).
     */
    internal var isActive: Boolean = false
        private set

    private var preScrollAvailable = Offset.Zero

    // ---- NestedScrollModifierNode (scroll observation) ----

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (!isActive) {
            preScrollAvailable = available
        }

        return Offset.Zero
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (!isActive && preScrollAvailable != available) {
            isActive = true
            preScrollAvailable = Offset.Zero
            onScrollStarted()
        }

        return Offset.Zero
    }

    // ---- NestedScrollModifierNode (fling observation) ----

    override suspend fun onPreFling(available: Velocity): Velocity {
        // Pure observer — consume nothing.
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (isActive) {
            isActive = false
            onScrollFinished(false)
        }

        return Velocity.Zero
    }

    // ---- Lifecycle ----

    override fun onDetach() {
        preScrollAvailable = Offset.Zero
        finishIfActive()
    }

    override fun onReset() {
        preScrollAvailable = Offset.Zero
        finishIfActive()
    }

    private fun finishIfActive() {
        if (isActive) {
            isActive = false
            onScrollFinished(true)
        }
    }
}
