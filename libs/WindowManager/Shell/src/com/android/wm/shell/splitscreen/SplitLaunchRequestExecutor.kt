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

import android.app.ActivityOptions
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.wm.shell.shared.split.SplitLaunchRequest

/**
 * A class to execute a [SplitLaunchRequest] Handles all the parsing and processing of creating a
 * [WindowContainerTransaction] for the given launch.
 *
 * @param stageOrderOperator The [StageOrderOperator] to use for stage management.
 * @param packageName The package name of the client process.
 */
class SplitLaunchRequestExecutor(
    private val stageOrderOperator: StageOrderOperator,
    private val packageName: String
) {

    /**
     * Processes a [SplitLaunchRequest] and returns a [WindowContainerTransaction].
     */
    fun execute(request: SplitLaunchRequest, wct: WindowContainerTransaction?):
            WindowContainerTransaction {
        val wct = wct ?: WindowContainerTransaction()
        processNode(request, wct)
        return wct
    }

    private fun processNode(
        node: SplitLaunchRequest,
        wct: WindowContainerTransaction
    ) {
        when (node) {
            is SplitLaunchRequest.Branch -> processBranch(node, wct)
            is SplitLaunchRequest.Leaf -> throw IllegalArgumentException("Root node cannot " +
                    "be a leaf no matter how hard it beleafs.")
        }
    }

    private fun processBranch(branch: SplitLaunchRequest.Branch, wct: WindowContainerTransaction) {
        val stages = stageOrderOperator.allStages
        if (branch.children.size > stages.size) {
            throw IllegalArgumentException("Not enough stages for all children.")
        }

        for (i in branch.children.indices) {
            processLeaf(
                packageName,
                branch.children[i] as SplitLaunchRequest.Leaf,
                wct,
                stages[i].mRootTaskInfo.token
            )
        }
    }

    companion object {
        /** Process launch details of a Leaf node on a given target container token. */
        fun processLeaf(
            packageName: String,
            leaf: SplitLaunchRequest.Leaf,
            wct: WindowContainerTransaction,
            rootToken: WindowContainerToken
        ) {
            val options = ActivityOptions.makeBasic()
            options.setLaunchRootTask(rootToken)
            options.setPendingIntentBackgroundActivityStartMode(
                ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            )

            when (leaf) {
                is SplitLaunchRequest.Leaf.ByShortcut -> {
                    wct.startShortcut(
                        packageName,
                        leaf.shortcutInfo,
                        options.toBundle()
                    )
                }
                is SplitLaunchRequest.Leaf.ByTaskId -> {
                    wct.startTask(
                        leaf.taskId,
                        options.toBundle()
                    )
                }
                is SplitLaunchRequest.Leaf.ByPendingIntent -> {
                    wct.sendPendingIntent(
                        leaf.pendingIntent,
                        null /* fillInIntent */,
                        options.toBundle()
                    )
                }
            }
        }
    }
}
