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

package com.android.systemui.media

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe

/** Swipes left from the center of the largest root. */
fun ComposeTestRule.swipeLeftFromCenter() {
    this.onLargestRoot().performTouchInput {
        swipe(start = center, end = centerLeft, durationMillis = 200)
    }
    waitForIdle()
}

/** Swipes down from the top of the largest root. */
fun ComposeTestRule.swipeDownFromTopCenter() {
    this.onLargestRoot().performTouchInput {
        swipe(start = topCenter, end = center, durationMillis = 200)
    }
    waitForIdle()
}

/** Swipes up from the center of the largest root. */
fun ComposeTestRule.swipeUpFromCenter() {
    this.onLargestRoot().performTouchInput {
        swipe(start = center, end = topCenter, durationMillis = 200)
    }
    waitForIdle()
}

/** Swipes up from the bottom center of the largest root. */
fun ComposeTestRule.swipeUpFromBottom() {
    this.onLargestRoot().performTouchInput {
        swipe(start = bottomCenter, end = topCenter, durationMillis = 200)
    }
    waitForIdle()
}

/**
 * Finds the root node with the largest screen area. This is useful when multiple nodes match
 * `isRoot()`, for example, there is a second root for status bar icon. See b/504008076.
 */
fun ComposeTestRule.onLargestRoot(useUnmergedTree: Boolean = false): SemanticsNodeInteraction {
    val rootNodes = this.onAllNodes(isRoot(), useUnmergedTree).fetchSemanticsNodes()

    if (rootNodes.isEmpty()) {
        throw AssertionError("No root nodes found.")
    }

    if (rootNodes.size == 1) {
        // If only one root, return it directly.
        return this.onNode(isRoot(), useUnmergedTree = useUnmergedTree)
    }

    // Find the node with the maximum area
    val largestNode = rootNodes.maxByOrNull { node -> node.size.width * node.size.height }!!

    // Return a SemanticsNodeInteraction that targets only the largest node using its unique ID.
    return this.onNode(
        SemanticsMatcher("isNodeWithId(${largestNode.id})") { semanticsNode ->
            semanticsNode.id == largestNode.id
        },
        useUnmergedTree = useUnmergedTree,
    )
}

/** Finds a node with the given text resource ID. */
fun AndroidComposeTestRule<*, *>.onNodeWithText(resId: Int): SemanticsNodeInteraction {
    return onNodeWithText(activity.getString(resId))
}

/** Starts a long press at the given position (default is center) and waits for the timeout. */
fun TouchInjectionScope.startLongPress(position: Offset = center, extraWaitMs: Long = 100L) {
    down(position)
    advanceEventTime(viewConfiguration.longPressTimeoutMillis + extraWaitMs)
}
