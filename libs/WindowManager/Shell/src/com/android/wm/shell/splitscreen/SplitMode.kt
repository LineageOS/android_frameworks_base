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

import android.annotation.UiContext
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.view.Display.DEFAULT_DISPLAY
import android.view.WindowManager
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot
import com.android.wm.shell.hierarchy.updates.HierarchyUpdateRequester
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import com.android.wm.shell.shared.split.SplitLaunchRequest
import java.io.PrintWriter

/**
 * Mode implementation that coordinates split-screen task layouts across displays. Uses
 * [SplitHierarchyManager] to manage task containers and [SplitLayoutManager] to partition bounds
 * across split tasks.
 */
class SplitMode
@JvmOverloads
constructor(
    @UiContext private val appContext: Context,
    private val hierarchy: ContainerHierarchy,
    private val hierarchyUpdater: HierarchyUpdateRequester,
    private val splitHierarchy: SplitHierarchyManager =
        SplitHierarchyManager(appContext, hierarchyUpdater),
    private val layoutManager: SplitLayoutManager =
        SplitLayoutManager(appContext, hierarchy, splitHierarchy),
    private val launchRequestExecutor: SplitModeLaunchRequestExecutor =
        SplitModeLaunchRequestExecutor(appContext, hierarchy, layoutManager),
) : Mode {

    private val activeContainerCount = mutableMapOf<Int, Int>()

    @VisibleForTesting
    fun getRootForDisplay(displayId: Int): Container? = splitHierarchy.getRootForDisplay(displayId)

    @VisibleForTesting
    fun getNodesForRoot(root: Container): MutableList<Container>? =
        splitHierarchy.getNodesForRoot(root)

    @VisibleForTesting
    fun getActiveContainerCount(displayId: Int = android.view.Display.DEFAULT_DISPLAY): Int =
        activeContainerCount[displayId] ?: 0

    override fun getId(): String = "SplitMode"

    override fun onDisplayAdded(updateModeParams: Mode.UpdateModeParams, display: Container) {
        val displayId = display.props<DisplayContainerProperties>().displayId
        ProtoLog.d(WM_SHELL_MODES, "onDisplayAdded: displayId=%d", displayId)
        splitHierarchy.createSplitModeContainers(displayId, this)
    }

    override fun onDisplayRemoved(updateModeParams: Mode.UpdateModeParams, display: Container) {
        val displayId = display.props<DisplayContainerProperties>().displayId
        ProtoLog.d(WM_SHELL_MODES, "onDisplayRemoved: displayId=%d", displayId)
        splitHierarchy.removeSplitModeContainers(displayId)
        activeContainerCount.remove(displayId)
        layoutManager.removeDividerController(displayId)
    }

    override fun containersChanged(
        updateModeParams: Mode.UpdateModeParams,
        enteringContainers: List<Container>,
        changedContainers: List<Container>,
        globalStateChanged: Boolean,
        snapshot: HierarchySnapshot,
    ) {
        val registeredDisplays = splitHierarchy.getRegisteredDisplays()
        ProtoLog.d(
            WM_SHELL_MODES,
            "containersChanged: START. enteringCount=%d",
            enteringContainers.size,
        )

        for (displayId in registeredDisplays) {
            val root =
                splitHierarchy.getRootForDisplay(displayId)
                    ?: error("Split root is null for registered display $displayId")
            val nodes =
                splitHierarchy.getNodesForRoot(root)
                    ?: error("Node roots are null for registered root $root")

            val enteringForDisplay = enteringContainers.filter { container ->
                splitHierarchy.isSplitNodeRoot(container, root)
            }

            for (container in enteringForDisplay) {
                if (!nodes.any { it.token == container.token }) {
                    ProtoLog.d(
                        WM_SHELL_MODES,
                        "containersChanged: adding node root container: %s to displayId=%d",
                        container.name,
                        displayId,
                    )
                    nodes.add(container)
                }
            }

            val prevActiveCount = activeContainerCount[displayId] ?: 0
            val activeNodes = nodes.filter { it.children.isNotEmpty() }

            // TODO(b/439992109): Check if we can configure adjacent roots and launch adjacent flag
            // root as part of the initial task creation in
            // SplitHierarchyManager.createSplitModeContainers.
            if (
                nodes.size == SplitHierarchyManager.MAX_ALLOWED_CONTAINERS && prevActiveCount == 0
            ) {
                ProtoLog.d(
                    WM_SHELL_MODES,
                    "containersChanged: first setup of split containers for displayId=%d",
                    displayId,
                )
                val wct = WindowContainerTransaction()
                for (node in nodes) {
                    if (node.token != null) {
                        wct.reparent(node.token, root.token, true /* onTop */)
                    }
                }
                val tokens = nodes.mapNotNull { it.token }.toTypedArray()
                if (tokens.size >= 2) {
                    wct.setAdjacentRoots(*tokens)
                }
                nodes.getOrNull(1)?.token?.let { wct.setLaunchAdjacentFlagRoot(it) }
                hierarchyUpdater.wm("setup split containers", WindowManager.TRANSIT_CHANGE, wct)
            }

            ProtoLog.d(
                WM_SHELL_MODES,
                "containersChanged: displayId=%d activeNodesCount=%d, prevActiveCount=%d",
                displayId,
                activeNodes.size,
                prevActiveCount,
            )
            for (node in nodes) {
                ProtoLog.d(
                    WM_SHELL_MODES,
                    "containersChanged: node %s childCount=%d",
                    node.name,
                    node.children.size,
                )
                for (child in node.children) {
                    ProtoLog.d(
                        WM_SHELL_MODES,
                        "containersChanged:   ├── child: %s bounds=%s",
                        child.name,
                        child.props.bounds.toString(),
                    )
                }
            }

            val boundsChanged = snapshot.getChanges(root)[HierarchySnapshot.CHANGED_BOUNDS]
            val isEnteringSplit = prevActiveCount == 0 && activeNodes.isNotEmpty()
            activeContainerCount[displayId] = activeNodes.size

            if (activeNodes.isNotEmpty() && (boundsChanged || isEnteringSplit)) {
                ProtoLog.d(
                    WM_SHELL_MODES,
                    "layoutChildren nodes=%d display=%d enter=%d bounds=%b entering=%b",
                    nodes.size,
                    displayId,
                    enteringForDisplay.size,
                    boundsChanged,
                    isEnteringSplit,
                )
                val wct = WindowContainerTransaction()
                layoutManager.layoutChildren(root, nodes, wct)
                hierarchyUpdater.wm("layout split children", WindowManager.TRANSIT_CHANGE, wct)
            }
        }
    }

    override fun createEnterModeTransaction(
        request: Mode.EnterModeParams
    ): WindowContainerTransaction {
        val wct = WindowContainerTransaction()
        val displayId = request.displayId
        val root =
            splitHierarchy.getRootForDisplay(displayId)
                ?: throw IllegalStateException("split root is null for display $displayId")
        val nodes =
            splitHierarchy.getNodesForRoot(root)
                ?: throw IllegalStateException("node roots are null for split root $root")

        if (nodes.isEmpty()) {
            throw IllegalStateException("nodes is empty for split root $root")
        }

        val task =
            request.tasks.firstOrNull() ?: throw IllegalStateException("tasks is empty in request")
        // Dynamically select the first empty node root container from the hierarchy,
        // defaulting to nodes[0].
        val targetNodeRoot = nodes.firstOrNull { it.children.isEmpty() } ?: nodes[0]
        wct.reparent(task.token, targetNodeRoot.token, true /* onTop */)
        wct.setBounds(task.token, Rect())
        wct.reorder(root.token, true /* onTop */)

        layoutManager.layoutChildren(root, listOf(targetNodeRoot), wct)
        return wct
    }

    /**
     * Creates a [WindowContainerTransaction] to enter split mode with a [SplitLaunchRequest] from
     * Launcher.
     */
    fun createEnterModeTransaction(
        displayId: Int,
        launchRequest: SplitLaunchRequest,
    ): WindowContainerTransaction {
        val wct = WindowContainerTransaction()
        populateEnterModeTransaction(displayId, launchRequest, wct)
        return wct
    }

    /** Populates the [wct] to enter split mode with a [SplitLaunchRequest] from Launcher. */
    fun populateEnterModeTransaction(
        displayId: Int,
        launchRequest: SplitLaunchRequest,
        wct: WindowContainerTransaction,
    ) {
        ProtoLog.d(
            WM_SHELL_MODES,
            "populateEnterModeTransaction: displayId=%d, launchRequest=%s",
            displayId,
            launchRequest.toString(),
        )

        val root =
            splitHierarchy.getRootForDisplay(displayId)
                ?: throw IllegalStateException(
                        "populateEnterModeTransaction: split root is null for display $displayId"
                    )
        val nodes =
            splitHierarchy.getNodesForRoot(root)
                ?: throw IllegalStateException(
                        "populateEnterModeTransaction: node roots are null for split root $root"
                    )

        if (nodes.isEmpty()) {
            throw IllegalStateException(
                "populateEnterModeTransaction: nodes is empty for split root $root"
            )
        }

        for (node in nodes) {
            wct.reparent(node.token, root.token, true /* onTop */)
        }
        val tokens = nodes.mapNotNull { it.token }.toTypedArray()
        if (tokens.size >= 2) {
            wct.setAdjacentRoots(*tokens)
        }
        nodes.getOrNull(1)?.token?.let { wct.setLaunchAdjacentFlagRoot(it) }

        val list = hierarchy.toContainerList()
        for (c in list) {
            ProtoLog.d(
                WM_SHELL_MODES,
                "populateEnterModeTransaction: hierarchy container: %s (type=%s)",
                c.name,
                c.props.javaClass.simpleName,
            )
        }

        val display = hierarchy.getDisplay(displayId)
            ?: throw IllegalStateException("populateEnterModeTransaction: display container is null for displayId $displayId")
        layoutManager.getDividerController(displayId).initializeForDisplay(display, root) { transaction, reason ->
            hierarchyUpdater.wm(reason, WindowManager.TRANSIT_CHANGE, transaction)
        }
        launchRequestExecutor.populateTransaction(launchRequest, nodes, root, wct)
    }

    override fun printShellCommandHelp(pw: PrintWriter, prefix: String) {
        pw.println("${prefix}launch_1x1")
        pw.println("${prefix}launch_2x1")
    }

    override fun onShellCommand(displayId: Int, args: MutableList<String>, pw: PrintWriter) {
        if (args.isEmpty()) return
        val action = args.removeFirst()
        when (action.lowercase()) {
            "launch_1x1" -> {
                val intent1 = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
                val intent2 = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)

                val pendingIntent1 =
                    android.app.PendingIntent.getActivity(
                        appContext,
                        0,
                        intent1,
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    )
                val pendingIntent2 =
                    android.app.PendingIntent.getActivity(
                        appContext,
                        0,
                        intent2,
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    )

                var weight1 = 0.5f
                var weight2 = 0.5f
                if (args.isNotEmpty()) {
                    val ratio = args.removeFirst()
                    val parts = ratio.split(":")
                    if (parts.size == 2) {
                        val r1 = parts[0].toFloatOrNull()
                        val r2 = parts[1].toFloatOrNull()
                        if (r1 != null && r2 != null) {
                            val sum = r1 + r2
                            weight1 = r1 / sum
                            weight2 = r2 / sum
                        }
                    }
                }

                val leaf1 = SplitLaunchRequest.Leaf.ByPendingIntent(pendingIntent1, weight1)
                val leaf2 = SplitLaunchRequest.Leaf.ByPendingIntent(pendingIntent2, weight2)

                val branch =
                    SplitLaunchRequest.Branch(
                        1 /* ORIENTATION_HORIZONTAL */,
                        listOf(leaf1, leaf2),
                        1.0f,
                    )

                val wct = createEnterModeTransaction(displayId, branch)
                hierarchyUpdater.wm("enter split mode", WindowManager.TRANSIT_TO_FRONT, wct)
                pw.println("Launched 1x1 split with ratio weights: $weight1 : $weight2")
            }
            "launch_2x1" -> {
                val intent1 = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_BROWSER)
                val intent2 = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL)
                val intent3 = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR)

                val pendingIntent1 =
                    android.app.PendingIntent.getActivity(
                        appContext,
                        0,
                        intent1,
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    )
                val pendingIntent2 =
                    android.app.PendingIntent.getActivity(
                        appContext,
                        0,
                        intent2,
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    )
                val pendingIntent3 =
                    android.app.PendingIntent.getActivity(
                        appContext,
                        0,
                        intent3,
                        android.app.PendingIntent.FLAG_IMMUTABLE,
                    )

                val leaf1 = SplitLaunchRequest.Leaf.ByPendingIntent(pendingIntent1, 0.5f)
                val leaf2 = SplitLaunchRequest.Leaf.ByPendingIntent(pendingIntent2, 0.5f)
                val leaf3 = SplitLaunchRequest.Leaf.ByPendingIntent(pendingIntent3, 0.5f)

                val nestedBranch =
                    SplitLaunchRequest.Branch(
                        0 /* ORIENTATION_VERTICAL */,
                        listOf(leaf1, leaf2),
                        0.5f,
                    )
                val parentBranch =
                    SplitLaunchRequest.Branch(
                        1 /* ORIENTATION_HORIZONTAL */,
                        listOf(nestedBranch, leaf3),
                        1.0f,
                    )

                val wct = createEnterModeTransaction(displayId, parentBranch)
                hierarchyUpdater.wm("enter split mode", WindowManager.TRANSIT_TO_FRONT, wct)
                pw.println("Launched 2x1 split")
            }
            else -> pw.println("Unknown action: $action")
        }
    }
}
