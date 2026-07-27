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

import android.app.WindowConfiguration
import android.content.Context
import android.view.WindowManager
import android.window.TaskCreationParams
import android.window.WindowContainerTransaction
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.containers.ViewOverlayContainer
import com.android.wm.shell.hierarchy.updates.HierarchyUpdateRequester

/**
 * Manages the lifecycle and registry of split-screen task containers for [SplitMode].
 *
 * It instantiates the root split container and child node containers upon display additions,
 * cleans them up on display removals, and maintains the mappings between displays, roots,
 * and child tasks.
 */
class SplitHierarchyManager(
    private val context: Context,
    private val hierarchyUpdater: HierarchyUpdateRequester,
) {

    private val rootsPerDisplay = mutableMapOf<Int, Container>()
    private val nodeRoots = mutableMapOf<Container, MutableList<Container>>()

    fun getDisplayForRoot(root: Container): Int? =
        rootsPerDisplay.entries.firstOrNull { it.value == root }?.key
    fun getRootForDisplay(displayId: Int): Container? = rootsPerDisplay[displayId]
    fun getNodesForRoot(root: Container): MutableList<Container>? = nodeRoots[root]
    fun getRegisteredDisplays(): List<Int> = rootsPerDisplay.keys.toList()
    fun getRootsPerDisplay(): Map<Int, Container> = rootsPerDisplay

    /**
     * Creates the root SplitMode container and its child node root tasks for a given display ID.
     */
    fun createSplitModeContainers(displayId: Int, mode: SplitMode): Container {
        val params =
            TaskCreationParams.Builder()
                .setName("SplitMode_$displayId")
                .setDisplayId(displayId)
                .setWindowingMode(WindowConfiguration.WINDOWING_MODE_FULLSCREEN)
                .build()
        val splitRoot = hierarchyUpdater.createTask(params, mode)

        rootsPerDisplay[displayId] = splitRoot
        val list = mutableListOf<Container>()
        nodeRoots[splitRoot] = list

        val wct = WindowContainerTransaction()
        for (i in 0 until MAX_ALLOWED_CONTAINERS) {
            val childParams =
                TaskCreationParams.Builder()
                    .setName("SplitMode_NodeRoot_${i}_display_$displayId")
                    .setDisplayId(displayId)
                    .setWindowingMode(WindowConfiguration.WINDOWING_MODE_MULTI_WINDOW)
                    .build()
            val child = hierarchyUpdater.createTask(childParams)
            list.add(child)
            wct.reparent(child.token, splitRoot.token, true /* onTop */)
        }
        hierarchyUpdater.wm("create split containers", WindowManager.TRANSIT_CHANGE, wct)
        return splitRoot
    }

    /**
     * Removes all split-screen mode containers for the given display ID.
     */
    fun removeSplitModeContainers(displayId: Int) {
        val root = rootsPerDisplay.remove(displayId)
        if (root != null) {
            val children = nodeRoots.remove(root)
            if (children != null) {
                for (child in children) {
                    hierarchyUpdater.removeTask(child)
                }
            }
            hierarchyUpdater.removeTask(root)
        }
    }

    /**
     * Verifies if the given container is a node root task of our split-screen hierarchy.
     *
     * This checks both direct structural parentage and name-based matching to support
     * verification during initialization and transition phases (where parent-child links
     * in the hierarchy might not be fully populated or serialized yet).
     *
     * @param candidateNodeRoot The task container to evaluate.
     * @param displayRoot The split root container for the display to check against.
     * @return {@code true} if the container matches the parent or name of a split node root;
     *         {@code false} otherwise.
     */
    fun isSplitNodeRoot(candidateNodeRoot: Container, displayRoot: Container): Boolean {
        if (candidateNodeRoot is ViewOverlayContainer) {
            return false
        }
        if (candidateNodeRoot.parent == displayRoot) {
            return true
        }
        val registeredNodes = nodeRoots[displayRoot] ?: return false
        return registeredNodes.any { registered ->
            candidateNodeRoot.token == registered.token
        }
    }

    companion object {
        // number of split containers that could be displayed on screen at a time.
        const val MAX_ALLOWED_CONTAINERS = 3
    }
}
