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
import android.app.ActivityTaskManager.INVALID_TASK_ID
import android.content.ComponentName
import android.content.Context
import android.content.pm.UserInfo
import android.graphics.Rect
import android.hardware.devicestate.DeviceStateManager
import android.hardware.display.DisplayManager
import android.os.Binder
import android.os.Handler
import android.platform.test.annotations.EnableFlags
import android.view.Display
import android.view.Display.DEFAULT_DISPLAY
import android.view.InsetsSource
import android.view.InsetsState
import android.view.Surface
import android.view.SurfaceControl
import android.view.WindowInsets.Type.navigationBars
import android.view.WindowManager.TRANSIT_CHANGE
import android.view.WindowManager.TRANSIT_CLOSE
import android.view.WindowManager.TRANSIT_OPEN
import android.view.WindowManager.TRANSIT_TO_BACK
import android.view.WindowManager.TRANSIT_TO_FRONT
import android.window.ActivityTransitionInfo
import android.window.DisplayAreaOrganizer.FEATURE_DEFAULT_TASK_CONTAINER
import android.window.TaskAppearedInfo
import android.window.TransitionInfo
import android.window.TransitionInfo.FLAG_IS_DISPLAY
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import com.android.server.testutils.spy
import com.android.wm.shell.Flags.FLAG_ENABLE_SHELL_MODES
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTestCase
import com.android.wm.shell.TestSyncExecutor
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.containers.StubContainer
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.StubMode
import com.android.wm.shell.hierarchy.properties.DeviceState
import com.android.wm.shell.hierarchy.properties.DisplayAreaContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_INSETS
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_IS_FOLDED
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_KEYGUARD
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_USER
import com.android.wm.shell.hierarchy.updates.HierarchySnapshot.Companion.CHANGED_USER_PROFILES
import com.android.wm.shell.hierarchy.updates.HierarchyUpdater.HierarchyUpdaterCallback
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.Transitions
import com.google.common.truth.Truth.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.any
import org.mockito.kotlin.argThat
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.isNull
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.stub
import org.mockito.kotlin.verify

/**
 * Tests for [HierarchyUpdater].
 *
 * Build/Install/Run: atest
 * WMShellUnitTests:com.android.wm.shell.hierarchy.updates.HierarchyUpdaterTest
 */
@EnableFlags(FLAG_ENABLE_SHELL_MODES)
@SmallTest
@RunWith(AndroidJUnit4::class)
class HierarchyUpdaterTest : ShellTestCase() {

    private val shellController = mock<ShellController>()
    private val shellTaskOrganizer = mock<ShellTaskOrganizer>()
    private val transitions = mock<Transitions>()
    private val displayInsetsController = mock<DisplayInsetsController>()
    private val deviceStateManager = mock<DeviceStateManager>()
    private val shellInit = mock<ShellInit>()
    private val testExecutor = TestSyncExecutor()
    private val hierarchyUpdaterCallback = mock<HierarchyUpdaterCallback>()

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
                DisplayAreaContainerProperties(FEATURE_DEFAULT_TASK_CONTAINER),
            )
            .apply { leash = mock<SurfaceControl>() }
    private val child1 =
        StubContainer(
            WindowContainerToken.createProxy("Child1"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 1 }),
        )
    private val child1Mode = spy(StubMode("Child1Mode"))
    private val child2 =
        StubContainer(
            WindowContainerToken.createProxy("Child2"),
            TaskContainerProperties(ActivityManager.RunningTaskInfo().apply { taskId = 2 }),
        )
    private val child2Mode = spy(StubMode("Child2Mode"))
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

    private lateinit var updater: HierarchyUpdater

    @Before
    fun setup() {
        updater =
            HierarchyUpdater(
                context,
                shellController,
                shellTaskOrganizer,
                transitions,
                displayInsetsController,
                deviceStateManager,
                hierarchy,
                shellInit,
                testExecutor,
                mock<Handler>(),
            )
        updater.hierarchyUpdatedCallback = hierarchyUpdaterCallback
    }

    @Test
    fun testOpenTransition() {
        // Create an open transition
        val wct = WindowContainerToken.createProxy("test")
        val change =
            TransitionInfo.Change(wct, mock<SurfaceControl>()).apply {
                mode = TRANSIT_OPEN
                flags = FLAG_IS_DISPLAY
            }
        val info = TransitionInfo(TRANSIT_OPEN, 0).apply { addChange(change) }
        val animationPlan = mock<AnimationPlan>()

        // Notify the transition
        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Ensure that a container was added
        assertThat(hierarchy.getContainer(wct)).isNotNull()
    }

    @Test
    fun testCloseTransition() {
        // Add existing container in hierarchy
        val wct = WindowContainerToken.createProxy("test")
        val container = StubContainer(wct)
        container.parent = displayArea

        // Create a close transition
        val change =
            TransitionInfo.Change(wct, mock<SurfaceControl>()).apply { mode = TRANSIT_CLOSE }
        val info = TransitionInfo(TRANSIT_CLOSE, 0).apply { addChange(change) }
        val animationPlan = mock<AnimationPlan>()

        // Notify the transition
        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Ensure that a container was removed
        assertThat(hierarchy.getContainer(wct)).isNull()
        assertThat(container.parent).isNull()
    }

    @Test
    fun testToFrontTransition() {
        // Add two containers in hierarchy in order (1, 2)
        val token1 = WindowContainerToken.createProxy("test")
        val container1 = StubContainer(token1)
        val token2 = WindowContainerToken.createProxy("test")
        val container2 = StubContainer(token2)
        container1.parent = displayArea
        container2.parent = displayArea

        // Create a to-front transition
        val change =
            TransitionInfo.Change(token1, mock<SurfaceControl>()).apply {
                mode = TRANSIT_TO_FRONT
                flags = FLAG_IS_DISPLAY
            }
        val info = TransitionInfo(TRANSIT_TO_FRONT, 0).apply { addChange(change) }
        val animationPlan = mock<AnimationPlan>()

        // Notify the transition
        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify 1 moved to top
        assertThat(displayArea.children.indexOf(container1))
            .isGreaterThan(displayArea.children.indexOf(container2))
    }

    @Test
    fun testToBackTransition() {
        // Add two containers in hierarchy in order (1, 2)
        val token1 = WindowContainerToken.createProxy("test")
        val container1 = StubContainer(token1)
        val token2 = WindowContainerToken.createProxy("test")
        val container2 = StubContainer(token2)
        container1.parent = displayArea
        container2.parent = displayArea

        // Create a to-back transition
        val change =
            TransitionInfo.Change(token2, mock<SurfaceControl>()).apply {
                mode = TRANSIT_TO_BACK
                flags = FLAG_IS_DISPLAY
            }
        val info = TransitionInfo(TRANSIT_TO_BACK, 0).apply { addChange(change) }
        val animationPlan = mock<AnimationPlan>()

        // Notify the transition
        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify 2 moved to back
        assertThat(displayArea.children.indexOf(container2))
            .isLessThan(displayArea.children.indexOf(container1))
    }

    @Test
    fun testDisplayChangeInvalidatesContext() {
        val mockDisplayManager = mock<DisplayManager>()
        mockDisplayManager.stub { on { getDisplay(any()) } doAnswer { mock<Display>() } }
        val baseContext = mock<Context>()
        baseContext.stub {
            on { getSystemService(eq(DisplayManager::class.java)) } doAnswer { mockDisplayManager }
            on { createDisplayContext(any()) } doAnswer { mock<Context>() }
        }

        // Create a separate display container since we don't create display contexts for the
        // default display
        val otherDisplay =
            Container(
                    WindowContainerToken.createProxy("Display2"),
                    DisplayContainerProperties(12345),
                )
                .apply {
                    parent = hierarchy.root
                    leash = mock<SurfaceControl>()
                }

        // Get the old context instance
        val displayProps = otherDisplay.displayProps()
        val preChangeDisplayContext = displayProps.getDisplayContext(baseContext)
        // Just verify it's cached
        assertThat(displayProps.getDisplayContext(baseContext)).isEqualTo(preChangeDisplayContext)

        // Trigger a default display change
        val info =
            TransitionInfo(TRANSIT_CHANGE, 0).apply {
                val change =
                    TransitionInfo.Change(otherDisplay.token, otherDisplay.leash).apply {
                        mode = TRANSIT_CHANGE
                        setEndAbsBounds(Rect(0, 0, 500, 500))
                        setRotation(Surface.ROTATION_0, Surface.ROTATION_90)
                    }
                addChange(change)
            }
        val animationPlan = mock<AnimationPlan>()

        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify that the context has changed
        assertThat(displayProps.getDisplayContext(baseContext))
            .isNotEqualTo(preChangeDisplayContext)
    }

    @Test
    fun testUpdateChildOfParentPropsChanging() {
        // Update child1
        val change =
            TransitionInfo.Change(child1.token, mock<SurfaceControl>()).apply {
                mode = TRANSIT_CHANGE
                setEndAbsBounds(Rect(0, 0, 500, 500))
            }
        updater.updateContainerFromWindowChange(child1.parent, child1, change)

        // Verify that the children have changed
        for (child in child1.children) {
            assertThat((child as StubContainer).parentConfigChanged).isTrue()
        }
    }

    @Test
    fun testNotifyModeAndStates() {
        val snapshot = HierarchySnapshot(hierarchy.toContainerList())

        val context = Mode.UpdateModeParams()
        updater.notifyModes(context, snapshot)

        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(eq(hierarchy), eq(context), eq(snapshot), isNull())
    }

    @Test
    fun testNotifyMode_onAncestorContainerChange() {
        // Create containers
        val wct1 = WindowContainerToken.createProxy("test")
        val child1 = StubContainer(wct1)
        child1.parent = hierarchy.root

        val wct2 = WindowContainerToken.createProxy("test")
        val child2 = StubContainer(wct2)
        val mode2 = StubMode()
        child2.parent = child1
        child2.mode = mode2

        // Notify modes of the current state first
        val initialContext = Mode.UpdateModeParams()
        updater.notifyModes(initialContext)

        // Create a transition that updates focus (by starting a new task)
        val taskId = 10
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                this.taskId = taskId
                this.isFocused = true
                this.displayId = DEFAULT_DISPLAY
            }
        val wct = WindowContainerToken.createProxy("test")
        val change =
            TransitionInfo.Change(wct, mock<SurfaceControl>()).apply {
                mode = TRANSIT_OPEN
                this.taskInfo = taskInfo
            }
        val info = TransitionInfo(TRANSIT_OPEN, 0).apply { addChange(change) }
        val animationPlan = mock<AnimationPlan>()
        val startTransaction = mock<SurfaceControl.Transaction>()

        // Notify the transition
        updater.observeTransition(Binder(), animationPlan, info, info, startTransaction)

        val inOrder = inOrder(hierarchyUpdaterCallback)
        inOrder
            .verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(eq(hierarchy), eq(initialContext), any(), isNull())
        inOrder
            .verify(hierarchyUpdaterCallback)
            .onPreHierarchyUpdate(any(), eq(hierarchy), eq(info), eq(info))
        inOrder
            .verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat {
                    reason == "Transition #${info.debugId}" && preTransitionTx == startTransaction
                },
                any(),
                eq(animationPlan),
            )
    }

    @Test
    fun testHandleCreateRootTask() {
        // Create a new root task
        val wct = WindowContainerToken.createProxy("test")
        val taskInfo = ActivityManager.RunningTaskInfo().apply { token = wct }
        val originalLeash = mock<SurfaceControl>()
        val appearedInfo = TaskAppearedInfo(taskInfo, originalLeash)
        updater.handleCreateRootTask(appearedInfo, "test")

        // Ensure that a task container was added
        val container = hierarchy.getContainer(wct)
        assertThat(container).isNotNull()
        assertThat(container!!.props).isInstanceOf(TaskContainerProperties::class.java)
        assertThat(container.parent).isEqualTo(displayArea)

        // Verify that the leash is a copy, not the original instance
        assertThat(container.leash).isNotNull()
        assertThat(container.leash).isNotSameInstanceAs(originalLeash)
    }

    @Test
    fun testHandleRemoveRootTask() {
        // Add existing container in hierarchy
        val wct = WindowContainerToken.createProxy("test")
        val container = StubContainer(wct).apply { leash = mock<SurfaceControl>() }
        container.parent = hierarchy.root

        updater.handleRemoveRootTask(wct)

        // Ensure that a container was removed and leash is released
        assertThat(hierarchy.getContainer(wct)).isNull()
        assertThat(container.parent).isNull()
        verify(container.leash).release()
    }

    @Test
    fun testCreateTransientContainersInHierarchy() {
        val taskInfo = ActivityManager.RunningTaskInfo().apply { taskId = 1234 }
        val task =
            Container(WindowContainerToken.createProxy("test"), TaskContainerProperties(taskInfo))
        task.parent = display

        // Create a transition with a wallpaper and activity change
        val activityToken = WindowContainerToken.createProxy("test")
        val activityChange =
            TransitionInfo.Change(activityToken, mock<SurfaceControl>()).apply {
                mode = TRANSIT_OPEN
                activityTransitionInfo =
                    ActivityTransitionInfo(mock<ComponentName>(), task.taskProps().taskId)
                parent = task.token
            }
        val info = TransitionInfo(TRANSIT_OPEN, 0).apply { addChange(activityChange) }

        var hookCalled = false
        updater.updaterHook =
            object : HierarchyUpdater.UpdaterHook {
                override fun onHierarchyUpdated(reason: String) {
                    // Reset once hit
                    updater.updaterHook = null
                    hookCalled = true
                    // Verify transient containers exist
                    val activity = hierarchy.getContainer(activityToken)
                    assertThat(activity).isNotNull()
                    assertThat(activity!!.isActivity()).isTrue()
                }
            }

        // Have the transition complete immediately after the update
        transitions.stub {
            on { runOnIdle(any()) } doAnswer
                {
                    val callback = it.getArgument<Runnable>(0)
                    callback.run()
                }
        }
        val animationPlan = mock<AnimationPlan>()

        // Update the hierarchy from the transition
        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )
        updater.planTransition(animationPlan, info, info)

        // Verify the hook above was called and the transitions ran
        assertThat(hookCalled).isTrue()

        // Verify transient containers are removed
        assertThat(hierarchy.getContainer(activityToken)).isNull()
    }

    @Test
    fun testUpdateFocusedTask() {
        // Create a transition that updates focus
        val taskId = 10
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                this.taskId = taskId
                this.isFocused = true
                this.displayId = DEFAULT_DISPLAY
            }
        val wct = WindowContainerToken.createProxy("test")
        val change =
            TransitionInfo.Change(wct, mock<SurfaceControl>()).apply {
                mode = TRANSIT_OPEN
                this.taskInfo = taskInfo
            }
        val info = TransitionInfo(TRANSIT_OPEN, 0).apply { addChange(change) }
        val animationPlan = mock<AnimationPlan>()

        // Notify the transition
        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify the root container's focus state is updated
        val rootProps = hierarchy.root.rootProps()
        assertThat(rootProps.focusState.globallyFocusedTaskId).isEqualTo(taskId)
    }

    @Test
    fun testRequestUpdateForDisplayChange() {
        // Create two displays in the hierarchy with children that have modes
        val otherDisplay =
            Container(
                WindowContainerToken.createProxy("Display2"),
                DisplayContainerProperties(12345),
            )
        otherDisplay.parent = hierarchy.root
        val otherDisplayChild = StubContainer(WindowContainerToken.createProxy("OtherDispChild"))
        val otherDisplayChildMode = StubMode()
        otherDisplayChild.parent = otherDisplay
        otherDisplayChild.mode = otherDisplayChildMode

        // Trigger a default display change
        val wct = WindowContainerTransaction()
        val displayLayout =
            DisplayLayout().apply { rotateTo(mContext.resources, Surface.ROTATION_90) }
        updater.updateDisplay(DEFAULT_DISPLAY, displayLayout, wct)

        // Verify that the root & default display modes are notified, but not others
        assertThat((hierarchy.root.mode as StubMode).requestedDisplayChanges).isNotEmpty()
        assertThat(child1Mode.requestedDisplayChanges).isNotEmpty()
        assertThat(otherDisplayChildMode.requestedDisplayChanges).isEmpty()
    }

    @Test
    fun testUpdateFromTaskInfoChange() {
        // Trigger a task info change
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                token = child1.token
                taskDescription = ActivityManager.TaskDescription().apply { label = "test" }
            }
        updater.handleTaskInfoChanged(taskInfo)

        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat { reason == "${child1.name} info change" && dumpOnlyContainer == child1 },
                any(),
                isNull(),
            )
    }

    @Test
    fun testUpdateFromInsetsChange() {
        // Create new insets
        val newInsets =
            InsetsState().apply {
                val id = InsetsSource.createId(null, 1, navigationBars())
                val source = InsetsSource(id, navigationBars()).apply { isVisible = true }
                this.addSource(source)
            }

        // Trigger the update
        updater.handleDisplayInsetsChanged(DEFAULT_DISPLAY, newInsets)

        // Verify that the display container props have the latest insets
        assertThat(display.displayProps().insetsState.insetsState).isEqualTo(newInsets)
        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat { reason == "${display.name} insets changed" },
                argThat { snapshot: HierarchySnapshot ->
                    isGlobalSnapshot(snapshot, display, CHANGED_INSETS)
                },
                isNull(),
            )
    }

    @Test
    fun testUpdateFromUserChange() {
        val newUserId = 1234
        // Trigger the update
        updater.handleUserChanged(newUserId)

        // Verify that the display container props have the latest user
        assertThat(hierarchy.root.rootProps().userState.currentUserId).isEqualTo(newUserId)

        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat { reason == "Update current user: $newUserId" },
                argThat { snapshot: HierarchySnapshot ->
                    isGlobalSnapshot(snapshot, hierarchy.root, CHANGED_USER)
                },
                isNull(),
            )
    }

    @Test
    fun testUpdateFromUserProfilesChange() {
        val profiles = listOf(mock<UserInfo>(), mock<UserInfo>())
        // Trigger the update
        updater.handleUserProfilesChanged(profiles)

        // Verify that the display container props have the latest user profiles
        assertThat(hierarchy.root.rootProps().userState.currentUserProfiles).isEqualTo(profiles)

        // Verify that the children modes are updated when the user profile changes
        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat { reason == "Update current user profiles" },
                argThat { snapshot: HierarchySnapshot ->
                    isGlobalSnapshot(snapshot, hierarchy.root, CHANGED_USER_PROFILES)
                },
                isNull(),
            )
    }

    @Test
    fun testUpdateFromKeyguardChange() {
        // Trigger the update
        updater.handleKeyguardVisibilityChanged(DeviceState.KeyguardState.Occluded)

        // Verify that the display container props have the latest keyguard state
        assertThat(hierarchy.root.rootProps().deviceState.keyguardState)
            .isEqualTo(DeviceState.KeyguardState.Occluded)

        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat {
                    reason == "Update keyguard state: ${DeviceState.KeyguardState.Occluded}"
                },
                argThat { snapshot: HierarchySnapshot ->
                    isGlobalSnapshot(snapshot, hierarchy.root, CHANGED_KEYGUARD)
                },
                isNull(),
            )
    }

    @Test
    fun testUpdateFromFoldStateChange() {
        // Trigger the update
        updater.foldStateListener = mock<DeviceStateManager.FoldStateListener>()
        updater.foldStateListener.stub { on { folded } doAnswer { true } }
        updater.handleDeviceStateChanged(mock<android.hardware.devicestate.DeviceState>())

        // Verify that the display container props have the latest folded state
        assertThat(hierarchy.root.rootProps().deviceState.isFolded).isTrue()

        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat { reason == "Update folded state: true" },
                argThat { snapshot: HierarchySnapshot ->
                    isGlobalSnapshot(snapshot, hierarchy.root, CHANGED_IS_FOLDED)
                },
                isNull(),
            )
    }

    @Test
    fun testRemovedContainersLeashesReleasedAfterTransitionsIdle() {
        val token = WindowContainerToken.createProxy("removed")
        val container = StubContainer(token).apply { leash = mock<SurfaceControl>() }
        container.parent = displayArea
        updater.lastUpdateSnapshot = HierarchySnapshot(hierarchy.toContainerList())

        val info =
            TransitionInfo(TRANSIT_CLOSE, 0).apply {
                val change =
                    TransitionInfo.Change(token, container.leash).apply { mode = TRANSIT_CLOSE }
                addChange(change)
            }

        // Stub runOnIdle to NOT run immediately so we can verify it hasn't been released yet
        var idleCallback: Runnable? = null
        transitions.stub {
            on { runOnIdle(any()) } doAnswer { idleCallback = it.getArgument<Runnable>(0) }
        }
        val animationPlan = mock<AnimationPlan>()

        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify it is removed from hierarchy (but that we haven't released any surfaces yet
        // because the transitions are not idle)
        assertThat(hierarchy.getContainer(token)).isNull()
        verify(container.leash, never()).release()

        updater.planTransition(animationPlan, info, info)

        // Run the idle callback
        idleCallback!!.run()

        // Verify leash is released after idle
        verify(container.leash).release()
    }

    @Test
    fun testRemovedContainerReopenedMidTransitionNotReleased() {
        // Create a task that will be removed and then added back
        val taskId = 10
        val token = WindowContainerToken.createProxy("reopenedTask")
        val reopenedTaskInfo =
            ActivityManager.RunningTaskInfo().apply {
                this.parentTaskId = INVALID_TASK_ID
                this.taskId = taskId
                this.token = token
                this.isFocused = true
                this.displayId = DEFAULT_DISPLAY
            }
        val container = StubContainer(token).apply { leash = mock<SurfaceControl>() }
        container.parent = displayArea
        updater.lastUpdateSnapshot = HierarchySnapshot(hierarchy.toContainerList())

        val idleCallbacks = mutableListOf<Runnable>()
        transitions.stub {
            on { runOnIdle(any()) } doAnswer
                {
                    idleCallbacks.add(it.getArgument<Runnable?>(0)!!)
                    Unit
                }
        }
        val animationPlan = mock<AnimationPlan>()

        // Trigger the task to be removed via a transition
        val closeInfo =
            TransitionInfo(TRANSIT_CLOSE, 0).apply {
                val closeChange =
                    TransitionInfo.Change(token, container.leash).apply {
                        mode = TRANSIT_CLOSE
                        taskInfo = reopenedTaskInfo
                        setDisplayId(DEFAULT_DISPLAY, DEFAULT_DISPLAY)
                    }
                addChange(closeChange)
            }

        updater.observeTransition(
            Binder(),
            animationPlan,
            closeInfo,
            closeInfo,
            mock<SurfaceControl.Transaction>(),
        )
        updater.planTransition(animationPlan, closeInfo, closeInfo)

        // Verify it is removed from hierarchy
        assertThat(hierarchy.getContainer(token)).isNull()
        assertThat(idleCallbacks).isNotEmpty()

        // Trigger the task to be reopened (while the remove is still pending) via a transition.
        // We prevent calling back the transition-idle callback to simulate the transition being
        // "interrupted".
        val openInfo =
            TransitionInfo(TRANSIT_OPEN, 0).apply {
                val openChange =
                    TransitionInfo.Change(token, container.leash).apply {
                        mode = TRANSIT_OPEN
                        taskInfo = reopenedTaskInfo
                        setDisplayId(DEFAULT_DISPLAY, DEFAULT_DISPLAY)
                    }
                addChange(openChange)
            }

        updater.observeTransition(
            Binder(),
            animationPlan,
            openInfo,
            openInfo,
            mock<SurfaceControl.Transaction>(),
        )
        updater.planTransition(animationPlan, openInfo, openInfo)

        // Verify it is back in the hierarchy
        assertThat(hierarchy.getContainer(token)).isNotNull()

        // Transitions become idle, run the transition idle callbacks from above
        idleCallbacks.forEach { callback -> callback.run() }

        // Verify leash is NOT released because it was reopened
        verify(container.leash, never()).release()
    }

    @Test
    fun testTemporaryAnimatingContainersLeashesReleasedAfterTransitionsIdle() {
        val token = WindowContainerToken.createProxy("tempAnimating")
        val tempContainer =
            StubContainer(token).apply {
                leash = mock<SurfaceControl>()
                isTemporaryAnimatingContainer = true
            }
        tempContainer.parent = displayArea

        var idleCallback: Runnable? = null
        transitions.stub {
            on { runOnIdle(any()) } doAnswer { idleCallback = it.getArgument<Runnable>(0) }
        }

        val info = TransitionInfo(TRANSIT_CHANGE, 0)
        val animationPlan = mock<AnimationPlan>()
        updater.planTransition(animationPlan, info, info)

        // Verify leash is not released yet before transitions idle
        verify(tempContainer.leash, never()).release()

        // Trigger transitions idle callback
        idleCallback!!.run()

        // Verify leash is released and parent is cleared
        verify(tempContainer.leash).release()
        assertThat(tempContainer.parent).isNull()
        verify(hierarchyUpdaterCallback)
            .onPostHierarchyUpdate(
                eq(hierarchy),
                argThat { reason == "Removing temporary animating containers" },
                any(),
                isNull(),
            )
    }

    @Test
    fun testMultipleRemovedContainersLeashesReleasedAfterTransitionsIdle() {
        val token1 = WindowContainerToken.createProxy("removed1")
        val token2 = WindowContainerToken.createProxy("removed2")
        val container1 = StubContainer(token1).apply { leash = mock<SurfaceControl>() }
        val container2 = StubContainer(token2).apply { leash = mock<SurfaceControl>() }
        container1.parent = displayArea
        container2.parent = displayArea
        updater.lastUpdateSnapshot = HierarchySnapshot(hierarchy.toContainerList())

        val info =
            TransitionInfo(TRANSIT_CLOSE, 0).apply {
                val change1 =
                    TransitionInfo.Change(token1, container1.leash).apply { mode = TRANSIT_CLOSE }
                val change2 =
                    TransitionInfo.Change(token2, container2.leash).apply { mode = TRANSIT_CLOSE }
                addChange(change1)
                addChange(change2)
            }

        var idleCallback: Runnable? = null
        transitions.stub {
            on { runOnIdle(any()) } doAnswer { idleCallback = it.getArgument<Runnable>(0) }
        }
        val animationPlan = mock<AnimationPlan>()

        updater.observeTransition(
            Binder(),
            animationPlan,
            info,
            info,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify both are removed from hierarchy but not yet released
        assertThat(hierarchy.getContainer(token1)).isNull()
        assertThat(hierarchy.getContainer(token2)).isNull()
        verify(container1.leash, never()).release()
        verify(container2.leash, never()).release()

        updater.planTransition(animationPlan, info, info)

        // Run the idle callback
        idleCallback!!.run()

        // Verify both leashes are released
        verify(container1.leash).release()
        verify(container2.leash).release()
    }

    private fun isGlobalSnapshot(
        snapshot: HierarchySnapshot,
        expectedContainer: Container,
        expectedFlag: Int,
    ): Boolean {
        val modeContainers = listOf(child1, child2)

        return modeContainers.all { container ->
            snapshot.snapshots.containsKey(container) &&
                snapshot.getChangedAncestors(container).isNotEmpty()
        } && snapshot.getChanges(expectedContainer)[expectedFlag]
    }

    @Test
    fun testOneShotLocalTransitionCallbackCalledAndChangesAdded() {
        val transitionToken = mock<android.os.IBinder>()
        val animationPlan = mock<AnimationPlan>()
        var callbackCalled = false
        val affectedContainer = child1

        updater.addOneShotLocalTransitionCallback(transitionToken) { affectedContainersOut ->
            callbackCalled = true
            affectedContainersOut.add(affectedContainer)
        }

        val info = TransitionInfo(TRANSIT_OPEN, 0)
        val plannableInfo = TransitionInfo(TRANSIT_OPEN, 0)

        updater.observeTransition(
            transitionToken,
            animationPlan,
            info,
            plannableInfo,
            mock<SurfaceControl.Transaction>(),
        )

        // Verify callback was called
        assertThat(callbackCalled).isTrue()

        // Verify affected container was added to plannableInfo only
        assertThat(info.changes).isEmpty()
        assertThat(plannableInfo.changes).hasSize(1)
        val change = plannableInfo.changes[0]
        assertThat(change.container).isEqualTo(affectedContainer.token)
    }

    @Test
    fun testResolveParent_displayIsRoot() {
        val root = hierarchy.root
        val display =
            Container(
                WindowContainerToken.createProxy("test"),
                DisplayContainerProperties(DEFAULT_DISPLAY),
            )

        assertThat(updater.resolveParentForContainer(display, null, DEFAULT_DISPLAY))
            .isEqualTo(root)
    }

    @Test
    fun testResolveParent_displayAreaIsDisplay() {
        val root = hierarchy.root
        val testDisplay =
            Container(WindowContainerToken.createProxy("test"), DisplayContainerProperties(100))
                .apply { parent = root }
        val testDisplayArea =
            Container(WindowContainerToken.createProxy("test"), DisplayAreaContainerProperties(0))

        assertThat(updater.resolveParentForContainer(testDisplayArea, null, 100))
            .isEqualTo(testDisplay)
    }

    @Test
    fun testResolveParent_taskIsTaskDisplayArea() {
        val root = hierarchy.root
        val testDisplay =
            Container(WindowContainerToken.createProxy("test"), DisplayContainerProperties(100))
                .apply { parent = root }
        val testDisplayArea =
            Container(WindowContainerToken.createProxy("test"), DisplayAreaContainerProperties(0))
                .apply { parent = testDisplay }
        val taskInfo =
            ActivityManager.RunningTaskInfo().apply {
                displayId = 100
                parentTaskId = INVALID_TASK_ID
            }
        val task =
            Container(WindowContainerToken.createProxy("test"), TaskContainerProperties(taskInfo))

        assertThat(updater.resolveParentForContainer(task, null, 100)).isEqualTo(testDisplayArea)
    }

    @Test
    fun testResolveParent_taskIsParentTask() {
        val root = hierarchy.root
        val testDisplay =
            Container(WindowContainerToken.createProxy("test"), DisplayContainerProperties(100))
                .apply { parent = root }
        val testDisplayArea =
            Container(WindowContainerToken.createProxy("test"), DisplayAreaContainerProperties(0))
                .apply { parent = testDisplay }
        val parentTaskInfo = ActivityManager.RunningTaskInfo().apply { taskId = 500 }
        val parentTask =
            Container(
                    WindowContainerToken.createProxy("test"),
                    TaskContainerProperties(parentTaskInfo),
                )
                .apply { parent = testDisplayArea }
        val taskInfo = ActivityManager.RunningTaskInfo().apply { parentTaskId = 500 }
        val task =
            Container(WindowContainerToken.createProxy("test"), TaskContainerProperties(taskInfo))

        assertThat(updater.resolveParentForContainer(task, null, 100)).isEqualTo(parentTask)
    }

    @Test
    fun testResolveParent_rootContainerReturnsNull() {
        assertThat(updater.resolveParentForContainer(hierarchy.root, null, DEFAULT_DISPLAY))
            .isNull()
    }

    @Test
    fun testResolveParent_elseBranch_withParentToken() {
        val parentToken = WindowContainerToken.createProxy("parent")
        val parentContainer = StubContainer(parentToken)
        parentContainer.parent = hierarchy.root

        val childContainer = StubContainer()
        assertThat(updater.resolveParentForContainer(childContainer, parentToken, DEFAULT_DISPLAY))
            .isEqualTo(parentContainer)
    }

    @Test
    fun testResolveParent_elseBranch_fallbackToDisplayId() {
        val testDisplay =
            Container(WindowContainerToken.createProxy("test"), DisplayContainerProperties(100))
                .apply { parent = hierarchy.root }
        val container = StubContainer()

        assertThat(updater.resolveParentForContainer(container, null, 100)).isEqualTo(testDisplay)
    }

    @Test
    fun testResolveParent_elseBranch_fallbackToCurrentParent() {
        val existingParent = StubContainer()
        existingParent.parent = hierarchy.root
        val container = StubContainer().apply { parent = existingParent }

        assertThat(updater.resolveParentForContainer(container, null, -1)).isEqualTo(existingParent)
    }

    @Test
    fun testUpdateFromWindowChange_copiesLeashAndReleasesOld() {
        val root = createParentContainer()
        val container = StubContainer()
        container.parent = root

        // Set up an initial leash to verify it gets released
        val oldLeash = SurfaceControl()
        container.leash = oldLeash

        // Create a Transition Change with a new leash
        val changeLeash = SurfaceControl()
        val change = TransitionInfo.Change(container.token, changeLeash)

        updater.updateContainerFromWindowChange(root, container, change)

        // Verify the old leash was released to prevent resource leaks
        assertThat(oldLeash.isValid).isFalse()

        // Verify the new leash is a copy (different instance) of the transition leash
        assertThat(container.leash).isNotSameInstanceAs(changeLeash)
    }

    @Test
    fun testUpdateFromWindowChange_resolvesAndSetsParent() {
        val parent =
            StubContainer(WindowContainerToken.createProxy("parent")).apply {
                this.parent = hierarchy.root
            }
        val child = StubContainer()
        child.leash = SurfaceControl()

        val change =
            TransitionInfo.Change(child.token, SurfaceControl()).apply {
                this.parent = parent.token
            }

        updater.updateContainerFromWindowChange(parent, child, change)
        assertThat(child.parent).isEqualTo(parent)
    }

    @Test
    fun testUpdateFromWindowChange_transitToFront_reordersChildToTop() {
        val parent = createParentContainer()
        val child1 = StubContainer().apply { this.parent = parent }
        val child2 = StubContainer().apply { this.parent = parent }
        child1.leash = SurfaceControl()
        child2.leash = SurfaceControl()

        assertThat(parent.children).containsExactly(child1, child2).inOrder()

        val change =
            TransitionInfo.Change(child1.token, SurfaceControl()).apply { mode = TRANSIT_TO_FRONT }
        updater.updateContainerFromWindowChange(parent, child1, change)

        assertThat(parent.children).containsExactly(child2, child1).inOrder()
    }

    @Test
    fun testUpdateFromWindowChange_transitToBack_reordersChildToBottom() {
        val parent = createParentContainer()
        val child1 = StubContainer().apply { this.parent = parent }
        val child2 = StubContainer().apply { this.parent = parent }
        child1.leash = SurfaceControl()
        child2.leash = SurfaceControl()

        assertThat(parent.children).containsExactly(child1, child2).inOrder()

        val change =
            TransitionInfo.Change(child2.token, SurfaceControl()).apply { mode = TRANSIT_TO_BACK }
        updater.updateContainerFromWindowChange(parent, child2, change)

        assertThat(parent.children).containsExactly(child2, child1).inOrder()
    }

    private fun createParentContainer(): Container {
        val parent = StubContainer()
        parent.parent = hierarchy.root
        return parent
    }
}
