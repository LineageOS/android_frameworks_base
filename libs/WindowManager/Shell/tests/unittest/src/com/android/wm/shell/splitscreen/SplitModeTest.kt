/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.android.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.wm.shell.splitscreen

import android.app.ActivityManager
import android.platform.test.annotations.EnableFlags
import android.view.Display.DEFAULT_DISPLAY
import android.window.TaskCreationParams
import android.window.WindowContainerToken

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest

import com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.android.wm.shell.hierarchy.updates.HierarchyUpdateRequester
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot

import com.google.common.truth.Truth.assertThat

import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Unit tests for [SplitMode] layout manager and state tracker.
 *
 * Build/Install/Run: atest WMShellUnitTests:SplitModeTest
 */
@EnableFlags(FLAG_ENABLE_SHELL_MODES)
@SmallTest
@RunWith(AndroidJUnit4::class)
class SplitModeTest : ShellTestCase() {

    private lateinit var hierarchy: ContainerHierarchy
    private lateinit var layoutManager: SplitLayoutManager
    private lateinit var splitMode: SplitMode
    private lateinit var containerManager: SplitHierarchyManager

    @Before
    fun setUp() {
        hierarchy = ContainerHierarchy()

        val mockUpdateRequester = mock<HierarchyUpdateRequester>()
        whenever(mockUpdateRequester.createTask(any(), anyOrNull())).thenAnswer { invocation ->
            val params = invocation.arguments[0] as TaskCreationParams
            val nameStr = params.name ?: "dummy"
            val token = WindowContainerToken.createProxy(nameStr)
            Container(token, TaskContainerProperties(ActivityManager.RunningTaskInfo())).apply {
                name = nameStr
            }
        }

        containerManager = SplitHierarchyManager(context, mockUpdateRequester)
        layoutManager = mock()
        val mockDividerController = mock<SplitDividerController>()
        whenever(layoutManager.getDividerController(any())).thenReturn(mockDividerController)
        splitMode = SplitMode(context, hierarchy, mockUpdateRequester, containerManager,
            layoutManager)
    }

    @Test
    fun testOnDisplayAdded_createsRootAndChildContainers() {
        val displayToken = WindowContainerToken.createProxy("Display")
        val display =
            Container(displayToken, DisplayContainerProperties(DEFAULT_DISPLAY)).apply {
                parent = hierarchy.root
            }

        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display)



        val splitRoot = splitMode.getRootForDisplay(DEFAULT_DISPLAY)
        assertThat(splitRoot).isNotNull()
        assertThat(splitRoot!!.name).isEqualTo("SplitMode_0")

        val nodes = splitMode.getNodesForRoot(splitRoot)
        assertThat(nodes).isNotNull()
    }

    @Test
    fun testOnDisplayRemoved_cleansUpTrackingMaps() {
        val displayToken = WindowContainerToken.createProxy("Display")
        val display =
            Container(displayToken, DisplayContainerProperties(DEFAULT_DISPLAY)).apply {
                parent = hierarchy.root
            }

        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display)
        assertThat(splitMode.getRootForDisplay(DEFAULT_DISPLAY)).isNotNull()

        splitMode.onDisplayRemoved(Mode.UpdateModeParams(), display)
        assertThat(splitMode.getRootForDisplay(DEFAULT_DISPLAY)).isNull()
    }

    @Test
    fun testContainersChanged_containerAdded_populatesCandidateNodes() {
        val displayToken = WindowContainerToken.createProxy("Display")
        val display =
            Container(displayToken, DisplayContainerProperties(DEFAULT_DISPLAY)).apply {
                parent = hierarchy.root
            }
        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display)

        val root = splitMode.getRootForDisplay(DEFAULT_DISPLAY)!!
        val nodes = splitMode.getNodesForRoot(root)!!
        assertThat(nodes).hasSize(3)

        val registeredNode = nodes[0]
        val dupNode1 =
            Container(registeredNode.token).apply {
                name = "SplitMode_NodeRoot_0_display_0"
            }
        splitMode.containersChanged(
            Mode.UpdateModeParams(),
            listOf(dupNode1),
            emptyList(),
            false,
            HierarchySnapshot()
        )

        assertThat(nodes).hasSize(3)
    }

    @Test
    fun testIsSplitNodeRoot_byToken_returnsTrue() {
        val displayToken = WindowContainerToken.createProxy("Display")
        val display =
            Container(displayToken, DisplayContainerProperties(DEFAULT_DISPLAY)).apply {
                parent = hierarchy.root
            }
        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display)

        val root = splitMode.getRootForDisplay(DEFAULT_DISPLAY)!!
        val registeredNode = splitMode.getNodesForRoot(root)!![0]

        // Create an incoming container with a different name but matching token
        val incomingNode = Container(registeredNode.token, TaskContainerProperties(ActivityManager.RunningTaskInfo())).apply {
            name = "DifferentName"
        }

        val isRoot = containerManager.isSplitNodeRoot(incomingNode, root)
        assertThat(isRoot).isEqualTo(true)
    }

    @Test
    fun testContainersChanged_updatesActiveContainerCount() {
        val displayToken = WindowContainerToken.createProxy("Display")
        val display =
            Container(displayToken, DisplayContainerProperties(DEFAULT_DISPLAY)).apply {
                parent = hierarchy.root
            }
        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display)

        val root = splitMode.getRootForDisplay(DEFAULT_DISPLAY)!!
        val nodes = splitMode.getNodesForRoot(root)!!

        // Initially, activeContainerCount is 0
        assertThat(splitMode.getActiveContainerCount()).isEqualTo(0)

        // 1. Add a child to the first node to make it active
        val childTask = Container(WindowContainerToken.createProxy("child1"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo()))
        nodes[0].children.add(childTask)
        childTask.parent = nodes[0]

        splitMode.containersChanged(
            Mode.UpdateModeParams(),
            emptyList(),
            emptyList(),
            false,
            HierarchySnapshot()
        )
        assertThat(splitMode.getActiveContainerCount()).isEqualTo(1)

        // 2. Add a child to the second node to make it active
        val childTask2 = Container(WindowContainerToken.createProxy("child2"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo()))
        nodes[1].children.add(childTask2)
        childTask2.parent = nodes[1]

        splitMode.containersChanged(
            Mode.UpdateModeParams(),
            emptyList(),
            emptyList(),
            false,
            HierarchySnapshot()
        )
        assertThat(splitMode.getActiveContainerCount()).isEqualTo(2)

        // 3. Remove child from the first node (deactivates it)
        nodes[0].children.clear()
        splitMode.containersChanged(
            Mode.UpdateModeParams(),
            emptyList(),
            emptyList(),
            false,
            HierarchySnapshot()
        )
        assertThat(splitMode.getActiveContainerCount()).isEqualTo(1)
    }

    @Test
    fun testContainersChanged_multipleDisplays_activeCountsAreIndependent() {
        val displayToken1 = WindowContainerToken.createProxy("Display1")
        val display1 =
            Container(displayToken1, DisplayContainerProperties(DEFAULT_DISPLAY)).apply {
                parent = hierarchy.root
            }
        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display1)

        val secondaryDisplayId = 1
        val displayToken2 = WindowContainerToken.createProxy("Display2")
        val display2 =
            Container(displayToken2, DisplayContainerProperties(secondaryDisplayId)).apply {
                parent = hierarchy.root
            }
        splitMode.onDisplayAdded(Mode.UpdateModeParams(), display2)

        val root1 = splitMode.getRootForDisplay(DEFAULT_DISPLAY)!!
        val nodes1 = splitMode.getNodesForRoot(root1)!!

        val root2 = splitMode.getRootForDisplay(secondaryDisplayId)!!
        val nodes2 = splitMode.getNodesForRoot(root2)!!

        // Add a child to the first node of Display 1
        val childTask1 = Container(WindowContainerToken.createProxy("child_d1"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo()))
        nodes1[0].children.add(childTask1)
        childTask1.parent = nodes1[0]

        // Trigger containersChanged
        splitMode.containersChanged(
            Mode.UpdateModeParams(),
            emptyList(),
            emptyList(),
            false,
            HierarchySnapshot()
        )

        // Verify active counts
        assertThat(splitMode.getActiveContainerCount(DEFAULT_DISPLAY)).isEqualTo(1)
        assertThat(splitMode.getActiveContainerCount(secondaryDisplayId)).isEqualTo(0)

        // Add a child to the first node of Display 2
        val childTask2 = Container(WindowContainerToken.createProxy("child_d2"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo()))
        nodes2[0].children.add(childTask2)
        childTask2.parent = nodes2[0]

        // Trigger containersChanged
        splitMode.containersChanged(
            Mode.UpdateModeParams(),
            emptyList(),
            emptyList(),
            false,
            HierarchySnapshot()
        )

        // Verify active counts
        assertThat(splitMode.getActiveContainerCount(DEFAULT_DISPLAY)).isEqualTo(1)
        assertThat(splitMode.getActiveContainerCount(secondaryDisplayId)).isEqualTo(1)
    }
}
