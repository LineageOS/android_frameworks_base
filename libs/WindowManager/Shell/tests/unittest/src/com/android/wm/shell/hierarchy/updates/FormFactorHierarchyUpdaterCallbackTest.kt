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
package com.android.wm.shell.hierarchy.updates

import android.app.ActivityManager
import android.content.pm.UserInfo
import android.graphics.Rect
import android.platform.test.annotations.EnableFlags
import android.view.Display.DEFAULT_DISPLAY
import android.view.InsetsSource
import android.view.InsetsState
import android.view.SurfaceControl
import android.view.WindowInsets.Type.navigationBars
import android.window.DisplayAreaOrganizer
import android.window.WindowContainerToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.containers.StubContainer
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.StubMode
import com.android.wm.shell.hierarchy.modes.StubPresentationState
import com.android.wm.shell.hierarchy.properties.DeviceState
import com.android.wm.shell.hierarchy.properties.DisplayAreaContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_INSETS
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_IS_FOLDED
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_KEYGUARD
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_USER
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_USER_PROFILES
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

/**
 * Tests for [FormFactorHierarchyUpdaterCallback]. Tests that the updates to the
 * [com.android.wm.shell.hierarchy.modes.Mode] are propagated.
 *
 * Build/Install/Run: atest
 * WMShellUnitTests:com.android.wm.shell.hierarchy.updates.FormFactorHierarchyUpdaterCallbackTest
 */
@EnableFlags(Flags.FLAG_ENABLE_SHELL_MODES)
@SmallTest
@RunWith(AndroidJUnit4::class)
class FormFactorHierarchyUpdaterCallbackTest : ShellTestCase() {

    private val formFactorCapabilities = mock<FormFactorCapabilities>()
    private lateinit var callback: FormFactorHierarchyUpdaterCallback

    // Create a test hierarchy
    private val display =
        StubContainer(
                WindowContainerToken.createProxy("Display"),
                DisplayContainerProperties(DEFAULT_DISPLAY),
            )
            .apply { leash = mock<SurfaceControl>() }
    private val displayArea =
        StubContainer(
                WindowContainerToken.createProxy("DisplayArea"),
                DisplayAreaContainerProperties(DisplayAreaOrganizer.FEATURE_DEFAULT_TASK_CONTAINER),
            )
            .apply { leash = mock<SurfaceControl>() }
    private val child1 =
        StubContainer(
            WindowContainerToken.createProxy("Child1"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 1 }),
        )
    private val child1Mode = StubMode("Child1Mode")
    private val child2 =
        StubContainer(
            WindowContainerToken.createProxy("Child2"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 2 }),
        )
    private val child2Mode = StubMode("Child2Mode")
    private val hierarchy =
        ContainerHierarchy().apply {
            root.mode = StubMode("RootMode")
            display.parent = root
            displayArea.parent = display
            child1.parent = displayArea
            child1.mode = child1Mode
            child2.parent = child1
            child2.mode = child2Mode
        }

    @Before
    fun setup() {
        callback = FormFactorHierarchyUpdaterCallback(formFactorCapabilities)
    }

    @Test
    fun testOnHierarchyUpdated_onDisplaysAddedRemoved() {
        val displayId = 3
        val localMode = StubMode("LocalMode")
        val localModeDefaultState = localMode.defaultPresentationState
        val globalState = StubPresentationState("Global")

        whenever(formFactorCapabilities.getAvailableModesForDisplay(displayId))
            .doReturn(listOf(localMode))
        whenever(formFactorCapabilities.getAvailableStatesForDisplay(displayId))
            .doReturn(listOf(globalState))

        // Add a display
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())
        val newDisplay =
            Container(
                WindowContainerToken.createProxy("Display$displayId"),
                DisplayContainerProperties(displayId),
            )
        newDisplay.parent = hierarchy.root

        val context1 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context1, snapshot, null)

        assertThat(localMode.displaysAdded).containsExactly(newDisplay)
        assertThat(localMode.lastUpdateModeParams).isEqualTo(context1)
        assertThat(localModeDefaultState.displaysAdded).containsExactly(newDisplay)
        assertThat(globalState.displaysAdded).containsExactly(newDisplay)

        // Remove the display
        val snapshot2 = HierarchySnapshot(hierarchy.toContainerList())
        newDisplay.parent = null

        val context2 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context2, snapshot2, null)

        assertThat(localMode.displaysRemoved).containsExactly(newDisplay)
        assertThat(localMode.lastUpdateModeParams).isEqualTo(context2)
        assertThat(localModeDefaultState.displaysRemoved).containsExactly(newDisplay)
        assertThat(globalState.displaysRemoved).containsExactly(newDisplay)
    }

    @Test
    fun testOnHierarchyUpdated_onChildAdded() {
        // Create a new child
        val newChild =
            Container(
                WindowContainerToken.createProxy("new child"),
                TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 1234 }),
            )
        val defaultState = child2Mode.defaultPresentationState

        // Add it to the hierarchy and notify
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())
        newChild.parent = child2
        val context = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context, snapshot, null)

        // Verify the container was attached to the associated ancestor mode
        assertThat(child2Mode.enteringContainers).containsExactly(newChild)
        assertThat(child2Mode.changedContainers).containsExactly(child2)
        assertThat(child2Mode.lastUpdateModeParams).isEqualTo(context)
        assertThat(child2Mode.lastGlobalStateChanged).isFalse()
        assertThat(child1Mode.enteringContainers).isEmpty()

        // Verify the container was attached to the default state
        assertThat(defaultState.enteringContainers).containsExactly(newChild)
    }

    @Test
    fun testOnHierarchyUpdated_onChildRemoved() {
        // Create a new child
        val newChild =
            Container(
                WindowContainerToken.createProxy("new child"),
                TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 1234 }),
            )
        val defaultState = child2Mode.defaultPresentationState

        // Add it to the hierarchy and notify
        val snapshot1 = HierarchySnapshot(hierarchy.toContainerList())
        newChild.parent = child2
        val context1 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context1, snapshot1, null)

        // Reset modes for subsequent check
        child1Mode.clear()
        child2Mode.clear()
        defaultState.clear()

        // Remove it from the hierarchy and notify
        val snapshot2 = HierarchySnapshot(hierarchy.toContainerList())
        newChild.parent = null
        val context2 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context2, snapshot2, null)

        // Verify the container was detached from the associated ancestor mode
        assertThat(child2Mode.removedContainers).containsExactly(newChild)
        assertThat(child2Mode.leavingContainers).containsExactly(newChild)
        assertThat(child2Mode.lastUpdateModeParams).isEqualTo(context2)
        assertThat(child1Mode.removedContainers).isEmpty()

        // Verify default state cleanup
        assertThat(defaultState.leavingContainers).containsExactly(newChild)
        assertThat(defaultState.removedContainers).containsExactly(newChild)
    }

    @Test
    fun testOnHierarchyUpdated_onChildReparented() {
        // Create a new child
        val newChild =
            Container(
                WindowContainerToken.createProxy("new child"),
                TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 1234 }),
            )
        newChild.parent = child1
        val defaultState1 = child1Mode.defaultPresentationState

        // Add it to the hierarchy under child1 and notify
        val snapshot1 = HierarchySnapshot(hierarchy.toContainerList())
        val context1 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context1, snapshot1, null)

        // Move the child under child2 and notify
        val snapshot2 = HierarchySnapshot(hierarchy.toContainerList())
        newChild.parent = child2
        val defaultState2 = child2Mode.defaultPresentationState
        val context2 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context2, snapshot2, null)

        // Verify the container was detached from the previous mode, and attached to the new mode
        assertThat(child2Mode.enteringContainers).containsExactly(newChild)
        assertThat(child2Mode.changedContainers).containsExactly(child2)
        assertThat(child2Mode.lastUpdateModeParams).isEqualTo(context2)

        assertThat(child1Mode.leavingContainers).containsExactly(newChild)
        assertThat(child1Mode.removedContainers).isEmpty()
        assertThat(child1Mode.lastUpdateModeParams).isEqualTo(context2)

        // Verify default states changes
        assertThat(defaultState1.leavingContainers).containsExactly(newChild)
        assertThat(defaultState2.enteringContainers).containsExactly(newChild)
    }

    @Test
    fun testOnHierarchyUpdated_onUserProfilesChange() {
        // Setup snapshot where hierarchy root has changed
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        // Trigger a "change" on root that is interesting to descendants
        // In HierarchySnapshot, areInterestingChangesToChildren returns true if changeFlags has
        // at least one flag that isn't CHANGED_CHILDREN.

        // We'll simulate this by making a change that is NOT CHANGED_CHILDREN on root.
        hierarchy.root.props.config.windowConfiguration.setBounds(Rect(0, 0, 1000, 1000))

        val context = Mode.UpdateModeParams(reason = "Update current user profiles")
        callback.onPostHierarchyUpdate(hierarchy, context, snapshot, null)

        // Verify child1Mode received containersChanged with globalStateChanged = true
        assertThat(child1Mode.lastGlobalStateChanged).isTrue()
        assertThat(child1Mode.lastUpdateModeParams).isEqualTo(context)
        assertThat(child1Mode.globalStateSnapshot).isEqualTo(snapshot)

        assertThat(child2Mode.lastGlobalStateChanged).isTrue()
        assertThat(child2Mode.lastUpdateModeParams).isEqualTo(context)
        assertThat(child2Mode.globalStateSnapshot).isEqualTo(snapshot)
    }

    @Test
    fun testOnHierarchyUpdated_onStateChange_fromDefaultToGlobalState() {
        // Notify initial state
        val snapshot1 = HierarchySnapshot(hierarchy.toContainerList())
        val context1 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context1, snapshot1, null)

        // Reset the initial state for subsequent changes
        val defaultState = child1Mode.defaultPresentationState
        defaultState.clear()

        // Create a new global presentation state
        val globalState = StubPresentationState("Global")

        // Update child1 to use the new global state
        val snapshot2 = HierarchySnapshot(hierarchy.toContainerList())
        child1.state = globalState
        val context2 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context2, snapshot2, null)

        assertThat(defaultState.leavingContainers).containsExactly(child1)
        assertThat(defaultState.removedContainers).isEmpty()

        // Verify that the new state (global state) received containersChanged
        assertThat(globalState.enteringContainers).containsExactly(child1)

        // Reset the default state's lists and mock for the reverse check
        defaultState.clear()
        globalState.clear()

        // Update child1 to use the default state again
        val snapshot3 = HierarchySnapshot(hierarchy.toContainerList())
        child1.state = null
        val context3 = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context3, snapshot3, null)

        // Verify that the global state received containersRemoved
        assertThat(globalState.leavingContainers).containsExactly(child1)

        // Verify that the default state received containersChanged
        assertThat(defaultState.enteringContainers).containsExactly(child1)
    }

    @Test
    fun testOnHierarchyUpdated_onModeContainerChange() {
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())
        child1.setBounds(Rect(0, 0, 50, 50))
        val context = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context, snapshot, null)

        assertThat(child1Mode.changedContainers).containsExactly(child1)
        assertThat(child1Mode.lastUpdateModeParams).isEqualTo(context)
    }

    @Test
    fun testOnHierarchyUpdated_onDescendantContainerChange() {
        // Create containers
        val wct1 = WindowContainerToken.createProxy("test")
        val child1 = StubContainer(wct1)
        val mode1 = StubMode("child1 mode")
        child1.parent = hierarchy.root
        child1.mode = mode1

        val wct2 = WindowContainerToken.createProxy("test")
        val child2 = StubContainer(wct2)
        child2.parent = child1

        val snapshot = HierarchySnapshot(hierarchy.toContainerList())
        child2.setBounds(Rect(0, 0, 50, 50))
        val context = Mode.UpdateModeParams()
        callback.onPostHierarchyUpdate(hierarchy, context, snapshot, null)

        assertThat(mode1.changedContainers).containsExactly(child2)
        assertThat(mode1.lastUpdateModeParams).isEqualTo(context)
    }

    @Test
    fun testUpdateFromInsetsChange() {
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        // Create new insets
        val newInsets =
            InsetsState().apply {
                val id = InsetsSource.createId(null, 1, navigationBars())
                val source = InsetsSource(id, navigationBars()).apply { isVisible = true }
                this.addSource(source)
            }
        val display = hierarchy.getDisplay(DEFAULT_DISPLAY)!!
        assertThat(display.displayProps().updateInsetsState(newInsets)).isTrue()
        callback.onPostHierarchyUpdate(
            hierarchy,
            Mode.UpdateModeParams("Test insets changed"),
            snapshot,
            null,
        )

        assertGlobalStateChangeReportedToChildrenModes(display, CHANGED_INSETS)
    }

    @Test
    fun testUpdateFromUserChange() {
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        val newUserId = 1234
        hierarchy.root.rootProps().userState.currentUserId = newUserId
        callback.onPostHierarchyUpdate(
            hierarchy,
            Mode.UpdateModeParams("Test user changed"),
            snapshot,
            null,
        )

        assertGlobalStateChangeReportedToChildrenModes(hierarchy.root, CHANGED_USER)
    }

    @Test
    fun testUpdateFromUserProfilesChange() {
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        val profiles = listOf(mock<UserInfo>(), mock<UserInfo>())
        hierarchy.root.rootProps().userState.currentUserProfiles.clear()
        hierarchy.root.rootProps().userState.currentUserProfiles.addAll(profiles)
        callback.onPostHierarchyUpdate(
            hierarchy,
            Mode.UpdateModeParams("Test user profiles changed"),
            snapshot,
            null,
        )

        assertGlobalStateChangeReportedToChildrenModes(hierarchy.root, CHANGED_USER_PROFILES)
    }

    @Test
    fun testUpdateFromKeyguardChange() {
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        hierarchy.root.rootProps().deviceState.keyguardState = DeviceState.KeyguardState.Occluded
        callback.onPostHierarchyUpdate(
            hierarchy,
            Mode.UpdateModeParams("Test keyguard changed"),
            snapshot,
            null,
        )

        assertGlobalStateChangeReportedToChildrenModes(hierarchy.root, CHANGED_KEYGUARD)
    }

    @Test
    fun testUpdateFromFoldStateChange() {
        hierarchy.root.rootProps().deviceState.isFolded = false
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        hierarchy.root.rootProps().deviceState.isFolded = true
        callback.onPostHierarchyUpdate(
            hierarchy,
            Mode.UpdateModeParams("Test fold state changed"),
            snapshot,
            null,
        )

        assertGlobalStateChangeReportedToChildrenModes(hierarchy.root, CHANGED_IS_FOLDED)
    }

    /** Asserts that a global state has changed and that child modes should be notified. */
    private fun assertGlobalStateChangeReportedToChildrenModes(
        expectedContainer: Container,
        expectedChangeFlag: Int,
    ) {
        assertThat(child1Mode.globalStateSnapshot).isNotNull()
        assertThat(child1Mode.changedContainers).isEmpty()
        assertThat(child2Mode.globalStateSnapshot).isNotNull()
        assertThat(child2Mode.changedContainers).isEmpty()

        val expectedContainerChgs = child1Mode.globalStateSnapshot!!.getChanges(expectedContainer)
        assertThat(expectedContainerChgs[expectedChangeFlag]).isTrue()
    }
}
