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
import android.content.Context
import android.content.pm.UserInfo
import android.graphics.Rect
import android.hardware.devicestate.DeviceStateManager
import android.os.Handler
import android.os.IBinder
import android.util.Log
import android.view.InsetsState
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.DisplayAreaOrganizer
import android.window.TaskAppearedInfo
import android.window.TransitionInfo
import android.window.WindowContainerToken
import android.window.WindowContainerTransaction
import com.android.internal.annotations.VisibleForTesting
import com.android.internal.policy.FoldLockSettingsObserver
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags
import com.android.wm.shell.ShellTaskOrganizer
import com.android.wm.shell.ShellTaskOrganizer.TaskInfoChangedListener
import com.android.wm.shell.ShellTaskOrganizer.TaskVanishedListener
import com.android.wm.shell.common.DisplayInsetsController
import com.android.wm.shell.common.DisplayInsetsController.OnInsetsChangedListener
import com.android.wm.shell.common.DisplayLayout
import com.android.wm.shell.common.ShellExecutor
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.NO_ANIMATION_STATE
import com.android.wm.shell.hierarchy.modes.NULL_SURFACE_TRANSACTION
import com.android.wm.shell.hierarchy.modes.PresentationState
import com.android.wm.shell.hierarchy.properties.ActivityContainerProperties
import com.android.wm.shell.hierarchy.properties.ContainerProperties
import com.android.wm.shell.hierarchy.properties.DeviceState
import com.android.wm.shell.hierarchy.properties.DisplayAreaContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.android.wm.shell.hierarchy.properties.WallpaperContainerProperties
import com.android.wm.shell.hierarchy.utils.HierarchyDebugUtils
import com.android.wm.shell.hierarchy.utils.HierarchyUtils
import com.android.wm.shell.hierarchy.utils.HierarchyUtils.Companion.toContainersList
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import com.android.wm.shell.shared.TransitionUtil
import com.android.wm.shell.shared.annotations.ShellMainThread
import com.android.wm.shell.sysui.KeyguardChangeListener
import com.android.wm.shell.sysui.ShellController
import com.android.wm.shell.sysui.ShellInit
import com.android.wm.shell.sysui.UserChangeListener
import com.android.wm.shell.transition.AnimationPlan
import com.android.wm.shell.transition.ITransitionPlanner
import com.android.wm.shell.transition.Transitions
import com.android.wm.shell.transition.Transitions.TransitionObserver

/**
 * Helper class to update the container hierarchy from transitions or task organizer (for root tasks
 * only).
 */
class HierarchyUpdater(
    // This is only used for reading FW resources & settings
    private val appContext: Context,
    private val shellController: ShellController,
    private val shellTaskOrganizer: ShellTaskOrganizer,
    private val transitions: Transitions,
    private val displayInsetsController: DisplayInsetsController,
    private val deviceStateManager: DeviceStateManager,
    private val hierarchy: ContainerHierarchy,
    private val formFactorCapabilities: FormFactorCapabilities,
    shellInit: ShellInit,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    @ShellMainThread private val mainHandler: Handler,
) {
    // Hooks into updates to the container hierarchy
    var updaterHook: UpdaterHook? = null

    // Used to ensure that the transition-phase has access to the pre-update-phase snapshot (for
    // internal use), and is only set to a valid snapshot upon update, and reset to EMPTY_SNAPSHOT
    // after the transition.
    var prevUpdateSnapshot = EMPTY_SNAPSHOT

    // This is the snapshot taken after the last update, and is updated after the update-phase, and
    // before the transition-phase.
    // Note: We only need to initialize it to the hierarchy state for tests in which the hierarchy
    //       may be prepopulated
    var lastUpdateSnapshot = HierarchySnapshot(hierarchy.toContainerList())

    // We only use this to calculate the folded state without duplicating DSM logic
    @VisibleForTesting
    lateinit var foldStateListener: DeviceStateManager.FoldStateListener

    init {
        if (Flags.enableShellModes()) {
            shellInit.addInitCallback(this::onInit, this)
        } else if (Flags.enableShellHierarchy()) {
            shellInit.addInitCallback(this::onInitNoModes, this)
        }
    }

    /**
     * Called when we are updating the hierarchy pre-modes and mixpatcher. In this state we only
     * update the basic hierarchy structure and task infos.
     */
    private fun onInitNoModes() {
        transitions.registerObserver(ContainerHierarchyNoModesTransitionObserver())
        shellTaskOrganizer.setContainerHierarchyCreateRootTaskListener(
            ContainerHierarchyRootTaskHook()
        )
        shellTaskOrganizer.addTaskInfoChangedListener(ContainerHierarchyTaskInfoListener())
        if (!com.android.window.flags.Flags.transitInvisibleExistenceChangeV2()) {
            shellTaskOrganizer.addTaskVanishedListener(ContainerHierarchyTaskVanishedListener())
        }
    }

    /**
     * Called when we are updating the hierarchy w/ modes and mixpatcher.
     */
    private fun onInit() {
        if (!com.android.window.flags.Flags.transitMixpatcherBase()) {
            Log.e("ShellModes", "Expected mixpatcher base flag to be enabled")
        }
        shellController.addUserChangeListener(UserChangeUpdater())
        shellController.addKeyguardChangeListener(KeyguardStateUpdater())
        transitions.setHierarchyObserverPlanner(ContainerHierarchyTransitionObserver())
        transitions.addPlanner(ContainerHierarchyAnimationPlanner())
        shellTaskOrganizer.setContainerHierarchyCreateRootTaskListener(
            ContainerHierarchyRootTaskHook()
        )
        shellTaskOrganizer.addTaskInfoChangedListener(ContainerHierarchyTaskInfoListener())
        displayInsetsController.addGlobalInsetsChangedListener(DisplayContainerInsetsUpdater())
        foldStateListener = DeviceStateManager.FoldStateListener(appContext)
        deviceStateManager.registerCallback(mainExecutor, DeviceStateUpdater())
        val foldSettings = FoldSettingsUpdater(appContext, mainHandler)
        foldSettings.register()
    }

    /**
     * Common logic for notifying modes, and MUST be called after the hierarchy is updated.
     */
    fun notifyModes(
        updateContext: Mode.UpdateContext,
        snapshot: HierarchySnapshot = lastUpdateSnapshot,
        animationPlan: AnimationPlan? = null,
    ) {
        // Always notify the updater hook if we aren't using modes
        updaterHook?.onHierarchyUpdated(updateContext.reason)

        if (!Flags.enableShellModes()) {
            ProtoLog.v(WM_SHELL_MODES, "Skipping notifying modes: %s", updateContext.reason)
            return
        }
        ProtoLog.v(WM_SHELL_MODES, "Hierarchy updated requested: %s", updateContext.reason)

        // If a transaction was not provided, then create one now for convenience and apply it
        // after notifying the modes
        val applyStartTx = (updateContext.preTransitionTx == NULL_SURFACE_TRANSACTION)
        if (updateContext.preTransitionTx == NULL_SURFACE_TRANSACTION) {
            updateContext.preTransitionTx = SurfaceControl.Transaction()
        }

        // Detach affected containers from their rest states for the current transition
        val postUpdateContainers = hierarchy.toContainerList()
        val postUpdateContainersSet = postUpdateContainers.toSet()
        val leavingContainersByState = snapshot.preUpdateContainers
            // Ignore containers that aren't in a state
            .filter { container ->
                val oldState = snapshot.snapshots[container]!!.state
                oldState != null && oldState != container.state
            }
            .groupBy { container -> snapshot.snapshots[container]!!.state!! }
        val postUpdateContainersByState = postUpdateContainers
            // Ignore containers that aren't in a state
            .filter { container -> container.state != null }
            .groupBy { container -> container.state!! }
        if (animationPlan != null) {
            val detachingContainersByState =
                mergeStateContainersMap(leavingContainersByState, postUpdateContainersByState)
            for ((state, containers) in detachingContainersByState) {
                // In preparation for the actual planners to play the transition, notify affected
                // container's states to detach the containers for animation
                for (container in containers) {
                    if (animationPlan.isDetached(container.token)) {
                        // If this container was in a transition and was already detached, then we
                        // can skip detaching from the rest state
                        continue
                    }
                    val animState = state.detachForTransition(container)
                    if (animState != NO_ANIMATION_STATE) {
                        ProtoLog.v(
                            WM_SHELL_MODES,
                            "\tDetaching: %s (%s)",
                            container.name,
                            state.getId()
                        )
                        animationPlan.detach(container.token, animState)
                    }
                }
            }
        }

        // Notify previous states that their containers have been removed
        for ((oldState, leaving) in leavingContainersByState) {
            val removed = leaving.filter { it !in postUpdateContainersSet }
            ProtoLog.v(WM_SHELL_MODES, "\tLeaving: %s from %s", leaving, oldState.getId())
            if (removed.isNotEmpty()) {
                ProtoLog.v(WM_SHELL_MODES, "\tRemoving: %s from %s", removed, oldState.getId())
            }
            oldState.onContainersRemoved(
                leaving,
                removed,
            )
        }

        // Notify previous modes that their descendants have been removed
        val leavingContainersByMode = snapshot.preUpdateContainers
            // Ignore containers that aren't in a mode (should generally not happen unless there
            // is no root)
            .filter {
                val oldMode = snapshot.snapshots[it]!!.mode
                oldMode != null && oldMode != HierarchyUtils.getMode(it)
            }
            .groupBy { snapshot.snapshots[it]!!.mode!! }
        for ((oldMode, leaving) in leavingContainersByMode) {
            val removed = leaving.filter { it !in postUpdateContainersSet }
            ProtoLog.v(WM_SHELL_MODES, "\tLeaving: %s from %s", leaving, oldMode.getId())
            if (removed.isNotEmpty()) {
                ProtoLog.v(WM_SHELL_MODES, "\tRemoving: %s from %s", removed, oldMode.getId())
            }
            oldMode.containersRemoved(
                updateContext,
                leaving,
                removed,
                snapshot,
            )
        }

        // After pre-existing containers' modes have been notified, notify the modes globally for
        // displays have been removed
        val preUpdateDisplays = snapshot.preUpdateContainers
            .filter { container -> container.props is DisplayContainerProperties }
        val postUpdateDisplays = postUpdateContainers
            .filter { container -> container.props is DisplayContainerProperties }
        val removedDisplays = preUpdateDisplays - postUpdateDisplays
        for (display in removedDisplays) {
            val displayId = display.displayProps().displayId
            for (mode in formFactorCapabilities.getAvailableModesForDisplay(displayId)) {
                mode.getDefaultState().onDisplayRemoved(display)
                mode.onDisplayRemoved(updateContext, display)
            }
            for (state in formFactorCapabilities.getAvailableStatesForDisplay(displayId)) {
                state.onDisplayRemoved(display)
            }
        }

        // Before new containers' modes  have been notified, notify the modes globally for displays
        // that have been added
        val addedDisplays = postUpdateDisplays - preUpdateDisplays
        for (display in addedDisplays) {
            val displayId = display.displayProps().displayId
            for (mode in formFactorCapabilities.getAvailableModesForDisplay(displayId)) {
                mode.onDisplayAdded(updateContext, display)
                mode.getDefaultState().onDisplayAdded(display)
            }
            for (state in formFactorCapabilities.getAvailableStatesForDisplay(displayId)) {
                state.onDisplayAdded(display)
            }
        }

        // Update each mode with containers that have changed either along its ancestor path or
        // in the set of containers it manages
        val postUpdateContainersByMode = postUpdateContainers
            // Ignore containers that aren't in a mode (should generally not happen unless there
            // is no root)
            .filter { HierarchyUtils.getMode(it) != null }
            .groupBy { HierarchyUtils.getMode(it)!! }
        for ((mode, containers) in postUpdateContainersByMode) {
            val modeContainers = containers.groupBy { HierarchyUtils.getModeContainer(it) }.keys
            val globalStateChanged = modeContainers
                .any {
                    snapshot.snapshots.containsKey(it!!) &&
                            snapshot.getChangedAncestors(it).isNotEmpty()
                }
            if (globalStateChanged) {
                ProtoLog.v(WM_SHELL_MODES, "\tGlobal state changed: %s", mode.getId())
            }
            val entering = containers.filter {
                val oldMode = snapshot.snapshots[it]?.mode
                oldMode == null || oldMode != mode
            }
            val changed = (containers - entering.toSet()).filter { snapshot.hasChanges(it) }
            if (!entering.isEmpty() || !changed.isEmpty() || globalStateChanged) {
                if (!entering.isEmpty()) {
                    ProtoLog.v(WM_SHELL_MODES, "\tAdding: %s to %s", entering, mode.getId())
                }
                if (!changed.isEmpty()) {
                    ProtoLog.v(WM_SHELL_MODES, "\tChanged: %s in %s", changed, mode.getId())
                }
                mode.containersChanged(
                    updateContext,
                    entering,
                    changed,
                    globalStateChanged,
                    snapshot,
                )
            }
        }

        // Update each state with containers that have changed (this differs from modes in that we
        // only care about directly set states)
        for ((state, containers) in postUpdateContainersByState) {
            val entering = containers.filter {
                val oldState = snapshot.snapshots[it]?.state
                oldState == null || oldState != state
            }
            val changed = (containers - entering.toSet()).filter { snapshot.hasChanges(it) }
            if (!entering.isEmpty() || !changed.isEmpty()) {
                if (!entering.isEmpty()) {
                    ProtoLog.v(WM_SHELL_MODES, "\tAdding: %s to %s", entering, state.getId())
                }
                if (!changed.isEmpty()) {
                    ProtoLog.v(WM_SHELL_MODES, "\tChanged: %s in %s", changed, state.getId())
                }
                state.onContainersChanged(
                    entering,
                    changed,
                )
            }
        }

        // Update the last snapshot after we've notified the modes
        lastUpdateSnapshot = HierarchySnapshot(hierarchy.toContainerList())

        // Apply the tx created above if one was created inline above
        if (applyStartTx) {
            updateContext.preTransitionTx.apply()
        }

        // Dump the container requested, or the full hierarchy
        if (updateContext.dumpOnlyContainer != null) {
            HierarchyDebugUtils.dumpContainer(updateContext.dumpOnlyContainer!!, snapshot)
        } else {
            HierarchyDebugUtils.dumpHierarchy(hierarchy, snapshot)
        }
    }

    fun handleCreateRootTask(
        appearedInfo: TaskAppearedInfo,
        name: String
    ): Container {
        val token = appearedInfo.taskInfo.token
        val existingContainer = hierarchy.getContainer(token)
        if (existingContainer != null) {
            // Skip if we've already updated the hierarchy for this window container. This happens
            // if we've already updated the hierarchy when creating the root task.
            return existingContainer
        }
        ProtoLog.v(
            WM_SHELL_MODES,
            "Adding root task into hierarchy: %d",
            appearedInfo.taskInfo.taskId
        )

        // Create the task in the hierarchy
        val parentTaskId = appearedInfo.taskInfo.parentTaskId
        val displayId = appearedInfo.taskInfo.displayId
        val parentContainer = if (parentTaskId > 0) hierarchy.getTask(parentTaskId)
        else hierarchy.getTaskDisplayArea(displayId)
        val createdTask =
            Container(token, TaskContainerProperties(appearedInfo.taskInfo)).apply {
                this.name += " ($name)"
                parent = parentContainer
                leash = SurfaceControl(appearedInfo.leash, "HierarchyUpdater.handleCreateRootTask")
                props.config.setTo(appearedInfo.taskInfo.configuration)
                if (mode != null) {
                    this.mode = mode
                }
            }
        createdTask.parent?.reorderChild(createdTask, true)
        return createdTask
    }

    fun handleRemoveRootTask(token: WindowContainerToken) {
        ProtoLog.v(WM_SHELL_MODES, "Removing root task from hierarchy: %s", token)

        // Remove the task from the hierarchy
        val container = hierarchy.getContainer(token)
        if (container != null) {
            container.parent = null
        }
    }

    fun handleTaskInfoChanged(taskInfo: ActivityManager.RunningTaskInfo) {
        val container = hierarchy.getContainer(taskInfo.token)
        if (container == null || container.props !is TaskContainerProperties) {
            return
        }

        if (container.taskProps().updateFromTaskInfoChanged(taskInfo)) {
            notifyModes(
                Mode.UpdateContext(
                    reason = "${container.name} info change",
                    dumpOnlyContainer = container
                )
            )
        }
    }

    private fun updateHierarchyFromTransition(info: TransitionInfo) {
        // Update the root first
        hierarchy.root.rootProps().updateFromTransition(info)

        // Update the rest of the hierarchy
        // We iterate the changes in reverse order to handle parent containers first (especially
        // when new containers are being added)
        val reversedChanges = info.changes.reversed()
        for (change in reversedChanges) {
            updateHierarchyFromChange(change)
        }
    }

    fun observeTransition(
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction
    ) {
        ProtoLog.v(WM_SHELL_MODES, "Updating hierarchy from transition: %d", fullInfo.debugId)

        // Save the last update snapshot
        prevUpdateSnapshot = lastUpdateSnapshot

        // If a transition affects a container that is in a state, then exit the state entirely.
        // Create a mapping of displayId -> containers with changes
        val changesPerDisplay = fullInfo.changes
            .filter { change -> change.container != null }
            .mapNotNull { change -> hierarchy.getContainer(change.container!!) }
            // Only consider containers that aren't changing state or we could get into a loop where
            // we create a transition to enter a state and then get kicked back to default state
            .filter { container ->
                prevUpdateSnapshot.snapshots[container]?.state == container.state
            }
            .groupBy { container ->
                HierarchyUtils.getAncestorDisplay(container)!!.displayProps().displayId
            }
        for ((displayId, containers) in changesPerDisplay) {
            // Filter distinct states from that list of containers (all states affect disjoint
            // set of containers so this is ok to call in any order)
            val states = containers
                .mapNotNull { container -> container.state }
                .distinct()
            for (state in states) {
                if (state !in formFactorCapabilities.getAvailableStatesForDisplay(displayId)) {
                    // We only care about states that can be requested
                    continue
                }
                ProtoLog.v(WM_SHELL_MODES, "Requesting exit on state %s", state.getId())
                // We use the plannableInfo here because this call may mutate the changes for
                // this transition
                val tmpInfo = TransitionInfo(plannableInfo.type, plannableInfo.flags)
                // TODO: Exit state, we'll also need to sort out how to merge these local changes
                plannableInfo.changes.addAll(tmpInfo.changes)
            }
        }

        // Update the hierarchy
        updateHierarchyFromTransition(fullInfo)

        // Notify all the modes & states, at this point we are only updating from the transition and
        // should not set any animations in the animation plan, only detaching if necessary
        notifyModes(
            Mode.UpdateContext(
                reason = "Transition #${fullInfo.debugId}",
                preTransitionTx = startTransaction
            ),
            animationPlan = plan
        )
    }

    fun handleDisplayInsetsChanged(displayId: Int, insetsState: InsetsState) {
        val display = hierarchy.getDisplay(displayId) ?: return

        if (display.displayProps().updateInsetsState(insetsState)) {
            notifyModes(Mode.UpdateContext(reason = "${display.name} insets changed"))
        }
    }

    fun planTransition(
        animationPlan: AnimationPlan,
        fullInfo: TransitionInfo,
        plannableInfo: TransitionInfo,
    ) {
        ProtoLog.v(WM_SHELL_MODES, "Planning transition: %d", fullInfo.debugId)

        // For each container in the transition, notify the current states to plan the animation if
        // desired
        val changeContainersByState = plannableInfo.changes
            .filter { change -> change.container != null }
            .mapNotNull { change -> hierarchy.getContainer(change.container!!) }
            .groupBy { container -> container.state }
            .filterKeys { state -> state != null }
        for ((state, containers) in changeContainersByState) {
            val entering = containers.filter {
                val oldState = prevUpdateSnapshot.snapshots[it]?.state
                oldState == null || oldState != state
            }
            val changed = (containers - entering).filter {
                prevUpdateSnapshot.hasChanges(it)
            }
            ProtoLog.v(WM_SHELL_MODES, "\tNotifying %s to plan:", state!!.getId())
            if (entering.isNotEmpty()) {
                ProtoLog.v(WM_SHELL_MODES, "\t\tEntering: %s", entering)
            }
            if (changed.isNotEmpty()) {
                ProtoLog.v(WM_SHELL_MODES, "\t\tChanged: %s", changed)
            }
            state!!.planTransition(entering, changed, animationPlan)
        }

        // Schedule temporarily added containers to be cleaned up after all transitions finish
        val temporaryAnimatingContainers = hierarchy.toContainerList()
            .filter { container -> container.isTemporaryAnimatingContainer }
        if (temporaryAnimatingContainers.isNotEmpty()) {
            transitions.runOnIdle {
                ProtoLog.v(
                    WM_SHELL_MODES,
                    "Cleaning up temporary animating containers from transition: %d",
                    fullInfo.debugId
                )
                // Check the hierarchy state again as it may have since changed from intermediate
                // transitions
                hierarchy.toContainerList()
                    .filter { container -> container.isTemporaryAnimatingContainer }
                    .forEach { container ->
                        container.parent = null
                        container.leash.release()
                    }
                notifyModes(Mode.UpdateContext(reason = "Removing temporary animating containers"))
            }
        }

        // Schedule removed container's surfaces to be released after all transitions finish
        val removedContainers = prevUpdateSnapshot.preUpdateContainers
            .filter { container -> hierarchy.getContainer(container.token) == null }
        if (removedContainers.isNotEmpty()) {
            transitions.runOnIdle {
                ProtoLog.v(WM_SHELL_MODES, "Releasing surfaces for removed containers")
                // Check the hierarchy state again as it may have since changed from intermediate
                // transitions
                removedContainers.forEach { container ->
                    if (hierarchy.getContainer(container.token) == null) {
                        container.leash.release()
                    }
                }
            }
        }

        // After we've observed and planned the transition, we can discard preUpdateSnapshot
        prevUpdateSnapshot = EMPTY_SNAPSHOT
    }

    /**
     * Updates the containers in the hierarchy based on changes in the given transition.
     *
     * This is always called from top-down hierarchical order (ie. for a transition including
     * changes for both parents and children, the parents will be updated before the children).
     */
    private fun updateHierarchyFromChange(
        change: TransitionInfo.Change,
    ) {
        // Validate the change
        val token = change.container
        if (token == null) {
            ProtoLog.v(WM_SHELL_MODES, "\tChange skipped (no window token): %s", change)
            return
        }

        var container = hierarchy.getContainer(token)

        // If the container is being removed, just remove it from the hierarchy without updating
        if (TransitionUtil.isClosingMode(change.mode)) {
            if (container != null && change.mode == WindowManager.TRANSIT_CLOSE) {
                container.parent = null
                ProtoLog.v(WM_SHELL_MODES, "\tRemoving: %s", container.name)
                return
            } else if (container == null) {
                // Already removed
                return
            }
        }

        // Create the container if necessary
        val isNewContainer = (container == null)
        if (container == null) {
            container = createContainerFromChange(change)
            ProtoLog.v(WM_SHELL_MODES, "\tAdding: %s", container.name)
        }

        // Apply the change to the container
        container.updateFromWindowChange(hierarchy.root, change)

        // Add a warning log if we somehow created an unparented container (this should never
        // happen outside of tests)
        if (isNewContainer && container.parent == null) {
            ProtoLog.e(
                WM_SHELL_MODES,
                "Error, unparented container: %s with props %s from change %s",
                container,
                container.props,
                change)
        }
    }

    /**
     * Creates a container for the given change.
     * Does NOT add the container to the hierarchy.
     * TODO(b/484362829): Directly map this to the container type once we have explicit types in the
     * info
     */
    private fun createContainerFromChange(
        change: TransitionInfo.Change,
    ): Container {
        val displayId = change.endDisplayId
        if (change.hasFlags(TransitionInfo.FLAG_IS_DISPLAY)) {
            return Container(
                change.container!!,
                DisplayContainerProperties(displayId)
            )
        } else if (change.hasFlags(TransitionInfo.FLAG_IS_TASK_DISPLAY_AREA)) {
            return Container(
                change.container!!,
                DisplayAreaContainerProperties(
                    DisplayAreaOrganizer.FEATURE_DEFAULT_TASK_CONTAINER
                )
            )
        } else if (change.taskInfo != null) {
            return Container(
                change.container!!,
                TaskContainerProperties(change.taskInfo!!)
            )
        } else if ((change.flags and TransitionInfo.FLAG_IS_WALLPAPER) != 0) {
            // TODO(b/484362829): Certain containers (like wallpaper) don't have valid tokens yet,
            //  we should either fix that or map those specific containers by flag
            return Container(
                change.container!!,
                WallpaperContainerProperties()
            )
        }

        // Other container types are temporary in the hierarchy
        if (change.activityTransitionInfo != null) {
            return Container(
                change.container!!,
                ActivityContainerProperties(change.activityTransitionInfo!!.taskId)
            ).apply {
                isTemporaryAnimatingContainer = true
            }
        } else {
            return Container(
                change.container!!,
                ContainerProperties()
            ).apply {
                isTemporaryAnimatingContainer = true
            }
        }
    }

    /**
     * Updates the hierarchy from a display change signal to give modes an opportunity to update
     * their tasks in final state before the display change completes.
     *
     * The caller is responsible for verifying that there is a given display container for the
     * provided displayId.
     */
    fun updateDisplay(
        displayId: Int,
        displayLayout: DisplayLayout,
        outWct: WindowContainerTransaction
    ) {
        val display = hierarchy.getDisplay(displayId)!!
        ProtoLog.v(WM_SHELL_MODES, "Updating display: %s", display.name)

        // Apply the display changes to the hierarchy first
        val newDisplayProps = display.displayProps().copy()
        val chg = TransitionInfo.Change(display.token, display.leash).apply {
            setEndAbsBounds(Rect(0, 0, displayLayout.width(), displayLayout.height()))
            setRotation(display.props.rotation, displayLayout.rotation())
        }
        newDisplayProps.updateFromWindowChange(chg)

        // Notify the modes associated with this display (ancestors & descendants) of the change
        // FUTURE: This currently assumes the displays exist and are rooted to the hierarchy
        val containers = listOf(hierarchy.root) + HierarchyUtils.toContainersList(display)
        for (c in containers) {
            if (c.mode != null) {
                c.mode!!.requestUpdateForDisplayChange(
                    c,
                    display.displayProps(),
                    newDisplayProps,
                    outWct
                )
            }
        }
    }

    /**
     * Updates the hierarchy when the current user in the system changes.
     */
    fun handleUserChanged(newUserId: Int) {
        if (hierarchy.root.rootProps().userState.currentUserId == newUserId) {
            return
        }
        hierarchy.root.rootProps().userState.currentUserId = newUserId
        notifyModes(Mode.UpdateContext(reason = "Update current user: $newUserId"))
    }

    /**
     * Updates the hierarchy when the set of profiles for the current user changes. This always
     * follows `handleUserChanged()` when switching users.
     */
    fun handleUserProfilesChanged(profiles: List<UserInfo>) {
        if (hierarchy.root.rootProps().userState.currentUserProfiles == profiles) {
            return
        }
        hierarchy.root.rootProps().userState.currentUserProfiles.clear()
        hierarchy.root.rootProps().userState.currentUserProfiles.addAll(profiles)
        notifyModes(Mode.UpdateContext(reason = "Update current user profiles"))
    }

    /**
     * Updates the hierarchy whenever the keyguard visibility changes.
     */
    fun handleKeyguardVisibilityChanged(keyguardState: DeviceState.KeyguardState) {
        if (hierarchy.root.rootProps().deviceState.keyguardState == keyguardState) {
            return
        }
        hierarchy.root.rootProps().deviceState.keyguardState = keyguardState
        notifyModes(Mode.UpdateContext(reason = "Update keyguard state: $keyguardState"))
    }

    /**
     * Updates the hierarchy whenever the folded state changes.
     */
    fun handleDeviceStateChanged(state: android.hardware.devicestate.DeviceState) {
        foldStateListener.onDeviceStateChanged(state)
        val isFolded = foldStateListener.folded ?: false

        if (hierarchy.root.rootProps().deviceState.isFolded == isFolded) {
            return
        }
        hierarchy.root.rootProps().deviceState.isFolded = isFolded
        notifyModes(Mode.UpdateContext(reason = "Update folded state: $isFolded"))
    }

    /**
     * Updates the on-fold global setting.
     */
    fun handleOnFoldSettingsChanged(setting: DeviceState.OnFoldSetting) {
        // This setting is generally used on demand and doesn't result in any immediate user-visible
        // changes, so for now we can just update the state for when it is next used
        hierarchy.root.rootProps().deviceState.onFoldSetting = setting
        ProtoLog.v(WM_SHELL_MODES, "Hierarchy updated requested: On fold setting=%s", setting)
    }

    //
    // Hooks
    //

    /** Hooks into Mixpatcher to update the hierarchy & notify modes for all changes. */
    private inner class ContainerHierarchyTransitionObserver : ITransitionPlanner {
        override fun plan(
            plan: AnimationPlan,
            fullInfo: TransitionInfo,
            transition: IBinder,
            plannableInfo: TransitionInfo,
            startTransaction: SurfaceControl.Transaction
        ) {
            // Note: the plannableInfo is necessary to add local transition changes
            observeTransition(plan, fullInfo, plannableInfo, startTransaction)
        }

        override fun getDebugName(): String {
            return "ContainerHierarchyTransitionObserver"
        }
    }

    /** Hooks into Mixpatcher to plan animations on containers in the hierarchy. */
    private inner class ContainerHierarchyAnimationPlanner : ITransitionPlanner {
        override fun plan(
            plan: AnimationPlan,
            fullInfo: TransitionInfo,
            transition: IBinder,
            plannableInfo: TransitionInfo,
            startTransaction: SurfaceControl.Transaction
        ) {
            planTransition(plan, fullInfo, plannableInfo)
        }

        override fun getDebugName(): String {
            return "ContainerHierarchyAnimationPlanner"
        }
    }

    /** Hooks into non-mixpatcher transitions to update the hierarchy when modes are disabled. */
    private inner class ContainerHierarchyNoModesTransitionObserver : TransitionObserver {
        override fun onTransitionReady(
            transition: IBinder,
            info: TransitionInfo,
            startTransaction: SurfaceControl.Transaction,
            finishTransaction: SurfaceControl.Transaction
        ) {
            updateHierarchyFromTransition(info)

            notifyModes(
                Mode.UpdateContext(
                    reason = "Transition #${info.debugId}"
                )
            )

            // Dump the full hierarchy
            HierarchyDebugUtils.dumpHierarchy(hierarchy, EMPTY_SNAPSHOT)
        }
    }

    /** Hooks into ShellTaskOrganizer to listen for changes to root tasks. */
    private inner class ContainerHierarchyRootTaskHook
        : ShellTaskOrganizer.ContainerHierarchyRootTaskListener {
        override fun onRootTaskCreated(appearedInfo: TaskAppearedInfo, name: String) {
            handleCreateRootTask(appearedInfo, name)
        }

        override fun onRootTaskRemoved(token: WindowContainerToken) {
            handleRemoveRootTask(token)
        }
    }

    /** Hooks into ShellTaskOrganizer to listen for task info changes. */
    private inner class ContainerHierarchyTaskInfoListener : TaskInfoChangedListener {
        override fun onTaskInfoChanged(taskInfo: ActivityManager.RunningTaskInfo?) {
            handleTaskInfoChanged(taskInfo!!)
        }
    }

    /**
     * Hooks into ShellTaskOrganizer to listen for task vanished, this is only used when the shell
     * hierarchy is enabled *without* modes.
     * TODO(b/463244329): Remove once a CLOSE transition is created for invisible tasks
     */
    private inner class ContainerHierarchyTaskVanishedListener : TaskVanishedListener {
        override fun onTaskVanished(taskInfo: ActivityManager.RunningTaskInfo?) {
            val container = hierarchy.getContainer(taskInfo!!.token)
            if (container != null) {
                ProtoLog.v(WM_SHELL_MODES, "\tVanished: %s", container.name)
                container.parent = null
            }
        }
    }

    /** Hooks into display insets updates from WM. */
    private inner class DisplayContainerInsetsUpdater : OnInsetsChangedListener {
        /** @see DisplayInsetsController.OnInsetsChangedListener.insetsChanged */
        override fun insetsChanged(displayId: Int, insetsState: InsetsState?) {
            handleDisplayInsetsChanged(displayId, insetsState!!)
        }
    }

    /** Hooks into user changes. */
    private inner class UserChangeUpdater : UserChangeListener {
        override fun onUserChanged(newUserId: Int, userContext: Context) {
            handleUserChanged(newUserId)
        }

        override fun onUserProfilesChanged(profiles: List<UserInfo?>) {
            handleUserProfilesChanged(profiles.filterNotNull())
        }
    }

    /** Hooks into lockscreen changes. */
    private inner class KeyguardStateUpdater : KeyguardChangeListener {
        override fun onKeyguardVisibilityChanged(
            visible: Boolean,
            occluded: Boolean,
            animatingDismiss: Boolean
        ) {
            val keyguardState = if (visible && occluded) {
                DeviceState.KeyguardState.Occluded
            } else if (visible) {
                DeviceState.KeyguardState.Locked
            } else {
                DeviceState.KeyguardState.Unlocked
            }
            handleKeyguardVisibilityChanged(keyguardState)
        }
    }

    /** Hooks into device state changes. */
    private inner class DeviceStateUpdater : DeviceStateManager.DeviceStateCallback {
        override fun onDeviceStateChanged(state: android.hardware.devicestate.DeviceState) {
            handleDeviceStateChanged(state)
        }
    }

    /** Hooks into fold-settings changes. */
    private inner class FoldSettingsUpdater(
        appContext: Context,
        mainHandler: Handler
    ) : FoldLockSettingsObserver(mainHandler, appContext) {
        override fun onChange(selfChange: Boolean) {
            // The super implementation actually saves the last state
            super.onChange(selfChange)

            val onFoldSetting = if (isStayAwakeOnFold) {
                DeviceState.OnFoldSetting.StayAwake
            } else if (isSelectiveStayAwake) {
                DeviceState.OnFoldSetting.SelectiveStayAwake
            } else {
                DeviceState.OnFoldSetting.Sleep
            }
            handleOnFoldSettingsChanged(onFoldSetting)
        }
    }

    /**
     * Notifies callers of changes to the container hierarchy.
     */
    interface UpdaterHook {
        fun onHierarchyUpdated(reason: String) {}
    }

    companion object {
        /**
         * Merges multiple maps of state -> containers into a single mapping.
         */
        private fun mergeStateContainersMap(vararg maps: Map<PresentationState, List<Container>>):
                Map<PresentationState, MutableList<Container>> {
            val containersByState = mutableMapOf<PresentationState, MutableList<Container>>()
            for (map in maps) {
                map.forEach { (state, containers) ->
                    containersByState.getOrElse(state) { mutableListOf() }
                        .addAll(containers)
                }
            }
            return containersByState
        }
    }
}