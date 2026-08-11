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

import android.content.Context
import android.graphics.Rect
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import android.window.WindowContainerTransaction
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.shared.split.SplitLaunchRequest

/**
 * Handles executing a [SplitLaunchRequest] for [SplitMode] by populating a
 * [WindowContainerTransaction] with task reparenting and launching commands.
 */
class SplitModeLaunchRequestExecutor(
    private val appContext: Context,
    private val hierarchy: ContainerHierarchy,
    private val layoutManager: SplitLayoutManager
) {

    /**
     * Populates the given [wct] with commands to launch the tasks in [launchRequest]
     * under the target [nodes] and apply the initial split layout.
     */
    fun populateTransaction(
        launchRequest: SplitLaunchRequest,
        nodes: List<Container>,
        splitRoot: Container,
        wct: WindowContainerTransaction
    ) {
        val leaves = getLeaves(launchRequest)
        if (leaves.isEmpty() || nodes.isEmpty()) {
            ProtoLog.d(
                WM_SHELL_MODES,
                "populateTransaction: leaves or nodes are empty!"
            )
            return
        }

        ProtoLog.d(
            WM_SHELL_MODES,
            "populateTransaction: START. leaves=%d, nodes=%d",
            leaves.size,
            nodes.size
        )
        for (i in leaves.indices) {
            if (i >= nodes.size) break
            val token = nodes[i].token
            val leaf = leaves[i]
            if (leaf is SplitLaunchRequest.Leaf.ByTaskId) {
                val task = hierarchy.getTask(leaf.taskId)
                if (task != null) {
                    ProtoLog.d(
                        WM_SHELL_MODES,
                        "populateTransaction: reparenting task %s under node root %s",
                        task.token.toString(),
                        token.toString()
                    )
                    wct.reparent(task.token, token, true /* onTop */)
                    wct.setBounds(task.token, Rect())
                }
            }
            SplitLaunchRequestExecutor.processLeaf(appContext.packageName, leaf, wct, token)
        }

        for (i in leaves.size until nodes.size) {
            val unusedNode = nodes[i]
            for (child in unusedNode.children) {
                child.token?.let { wct.reparent(it, null, false /* onTop */) }
            }
        }

        val activeNodes = nodes.take(leaves.size)
        layoutManager.initLaunchLayout(splitRoot, leaves, activeNodes)
        layoutManager.layoutChildren(splitRoot, activeNodes, wct)
    }

    private fun getLeaves(request: SplitLaunchRequest): List<SplitLaunchRequest.Leaf> {
        return when (request) {
            is SplitLaunchRequest.Leaf -> listOf(request)
            is SplitLaunchRequest.Branch -> request.children.flatMap { getLeaves(it) }
        }
    }
}
