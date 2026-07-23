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

package com.android.wm.shell.splitscreen

import com.android.wm.shell.hierarchy.containers.Container

/**
 * Interface to define layout tree structures for SplitMode.
 */
interface SplitTreeGenerator {
    /**
     * Determines and constructs the [SplitLayoutNode] tree for the active split layout.
     *
     * @param count The number of child apps currently in split mode.
     * @param splitVertically Whether the layout splits left/right (true) or top/bottom (false).
     * @param nodes The active child root containers.
     * @param weightProvider Function providing the custom weight of a container.
     */
    fun getLayoutTree(
        count: Int,
        splitVertically: Boolean,
        nodes: List<Container>,
        weightProvider: (Container) -> Float
    ): SplitLayoutNode?
}

/**
 * Default layout strategy supporting up to 3-app split.
 */
class DefaultSplitTreeGenerator : SplitTreeGenerator {
    override fun getLayoutTree(
        count: Int,
        splitVertically: Boolean,
        nodes: List<Container>,
        weightProvider: (Container) -> Float
    ): SplitLayoutNode? {
        val w0 = nodes.getOrNull(0)?.let { weightProvider(it) } ?: 1.0f
        val w1 = nodes.getOrNull(1)?.let { weightProvider(it) } ?: 1.0f
        val w2 = nodes.getOrNull(2)?.let { weightProvider(it) } ?: 1.0f

        return when (count) {
            1 -> SplitLayoutNode.Leaf(0, w0)
            2 -> SplitLayoutNode.Branch(
                isLeftRight = splitVertically,
                children = listOf(
                    SplitLayoutNode.Leaf(0, w0),
                    SplitLayoutNode.Leaf(1, w1)
                )
            )
            3 -> {
                if (splitVertically) {
                    SplitLayoutNode.Branch(
                        isLeftRight = true,
                        children = listOf(
                            SplitLayoutNode.Branch(
                                isLeftRight = false,
                                children = listOf(
                                    SplitLayoutNode.Leaf(0, w0),
                                    SplitLayoutNode.Leaf(1, w1)
                                )
                            ),
                            SplitLayoutNode.Leaf(2, w2)
                        )
                    )
                } else {
                    SplitLayoutNode.Branch(
                        isLeftRight = false,
                        children = listOf(
                            SplitLayoutNode.Branch(
                                isLeftRight = true,
                                children = listOf(
                                    SplitLayoutNode.Leaf(0, w0),
                                    SplitLayoutNode.Leaf(1, w1)
                                )
                            ),
                            SplitLayoutNode.Leaf(2, w2)
                        )
                    )
                }
            }
            else -> null
        }
    }
}
