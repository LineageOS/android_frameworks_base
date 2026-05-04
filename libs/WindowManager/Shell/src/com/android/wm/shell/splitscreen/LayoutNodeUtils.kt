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

import com.android.wm.shell.shared.split.SplitLaunchRequest

class LayoutNodeUtils {

    /**
     * Converts a [SplitLaunchRequest] to a [LayoutNode] tree.
     */
    fun convertToProvisionalLayoutNode(
        request: SplitLaunchRequest,
        stageOrderOperator: StageOrderOperator
    ): LayoutNode {
        return when (request) {
            is SplitLaunchRequest.Branch -> {
                val children = request.children.mapIndexed { index, child ->
                    convertToProvisionalLayoutNode(child, stageOrderOperator.allStages[index])
                }
                BranchNode(
                    orientation = request.orientation,
                    children = children,
                    weight = request.weight
                )
            }

            is SplitLaunchRequest.Leaf -> {
                throw IllegalArgumentException("Root of SplitLaunchRequest cannot be a Leaf.")
            }
        }
    }

    private fun convertToProvisionalLayoutNode(
        request: SplitLaunchRequest,
        stage: StageTaskListener
    ): LayoutNode {
        return when (request) {
            is SplitLaunchRequest.Branch -> {
                // This is a simplification. A more robust solution would be needed to handle
                // nested branches, which would require a more complex mapping of stages to nodes.
                throw IllegalArgumentException("Nested branches are not yet supported.")
            }

            is SplitLaunchRequest.Leaf -> {
                LeafNode(stage, request.weight)
            }
        }
    }
}