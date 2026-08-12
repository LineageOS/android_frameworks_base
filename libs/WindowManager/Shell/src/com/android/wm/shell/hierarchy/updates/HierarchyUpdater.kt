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
import com.android.wm.shell.hierarchy.containers.NULL_SURFACE
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.NULL_SURFACE_TRANSACTION
import com.android.wm.shell.hierarchy.properties.ActivityContainerProperties
import com.android.wm.shell.hierarchy.properties.ContainerProperties
import com.android.wm.shell.hierarchy.properties.DeviceState
import com.android.wm.shell.hierarchy.properties.DisplayAreaContainerProperties
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.properties.RootContainerProperties
import com.android.wm.shell.hierarchy.properties.TaskContainerProperties
import com.android.wm.shell.hierarchy.properties.WallpaperContainerProperties
import com.android.wm.shell.hierarchy.utils.HierarchyDebugUtils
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
    shellInit: ShellInit,
    @ShellMainThread private val mainExecutor: ShellExecutor,
    @ShellMainThread private val mainHandler: Handler,
) {
    var hierarchyUpdatedCallback: HierarchyUpdaterCallback? = null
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
    @VisibleForTesting lateinit var foldStateListener: DeviceStateManager.FoldStateListener

    // One-shot callbacks to be run for local transitions when the local transition is observed
    // (in order to ensure that ordering of changes to the hierarchy with other ongoing transitions)
    private val oneShotLocalTransitionCallbacks =
        mutableMapOf<IBinder, (affectedContainersOut: MutableList<Container>) -> Unit>()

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

    /** Called when we are updating the hierarchy w/ modes and mixpatcher. */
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
     * Adds a one-shot callback for when the given local transition plays. This callback is always
     * called before the modes are notified.
     */
    fun addOneShotLocalTransitionCallback(
        transitionToken: IBinder,
        callback: (affectedContainersOut: MutableList<Container>) -> Unit,
    ) {
        if (transitionToken in oneShotLocalTransitionCallbacks) {
            throw IllegalArgumentException("Unexpected pending local transition callback")
        }
        oneShotLocalTransitionCallbacks[transitionToken] = callback
    }

    /** Common logic for notifying modes, and MUST be called after the hierarchy is updated. */
    fun notifyModes(
        updateModeParams: Mode.UpdateModeParams,
        snapshot: HierarchySnapshot = lastUpdateSnapshot,
        animationPlan: AnimationPlan? = null,
    ) {
        // Always notify the updater hook if we aren't using modes
        updaterHook?.onHierarchyUpdated(updateModeParams.reason)

        // If a transaction was not provided, then create one now for convenience and apply it
        // after notifying the modes
        val applyStartTx = (updateModeParams.preTransitionTx == NULL_SURFACE_TRANSACTION)

        hierarchyUpdatedCallback?.onPostHierarchyUpdate(
            hierarchy,
            updateModeParams,
            snapshot,
            animationPlan,
        )

        // Update the last snapshot after we've notified the modes
        lastUpdateSnapshot = HierarchySnapshot(hierarchy.toContainerList())

        // Apply the tx created above if one was created inline above
        if (applyStartTx) {
            updateModeParams.preTransitionTx.apply()
        }

        // Dump the container requested, or the full hierarchy
        if (updateModeParams.dumpOnlyContainer != null) {
            HierarchyDebugUtils.dumpContainer(updateModeParams.dumpOnlyContainer!!, snapshot)
        } else {
            HierarchyDebugUtils.dumpHierarchy(hierarchy, snapshot)
        }
    }

    fun handleCreateRootTask(appearedInfo: TaskAppearedInfo, name: String): Container {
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
            appearedInfo.taskInfo.taskId,
        )

        // Create the task in the hierarchy
        val parentTaskId = appearedInfo.taskInfo.parentTaskId
        val displayId = appearedInfo.taskInfo.displayId
        val parentContainer =
            if (parentTaskId > 0) hierarchy.getTask(parentTaskId)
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
            container.leash.release()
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
                Mode.UpdateModeParams(
                    reason = "${container.name} info change",
                    dumpOnlyContainer = container,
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
        transitionToken: IBinder,
        plan: AnimationPlan,
        fullInfo: TransitionInfo,
        plannableInfo: TransitionInfo,
        startTransaction: SurfaceControl.Transaction,
    ) {
        ProtoLog.v(WM_SHELL_MODES, "Updating hierarchy from transition: %d", fullInfo.debugId)

        // Save the last update snapshot
        prevUpdateSnapshot = lastUpdateSnapshot

        hierarchyUpdatedCallback?.onPreHierarchyUpdate(
            prevUpdateSnapshot,
            hierarchy,
            fullInfo,
            plannableInfo,
        )

        // Update the hierarchy
        updateHierarchyFromTransition(fullInfo)

        // Notify the one-shot callbacks for local transitions if necessary
        val localTransitionCallback = oneShotLocalTransitionCallbacks.remove(transitionToken)
        if (localTransitionCallback != null) {
            val affectedContainers = mutableListOf<Container>()
            localTransitionCallback.invoke(affectedContainers)
            for (container in affectedContainers) {
                plannableInfo.addChange(TransitionInfo.Change(container.token, NULL_SURFACE))
            }
        }

        // Notify all the modes & states, at this point we are only updating from the transition and
        // should not set any animations in the animation plan, only detaching if necessary
        notifyModes(
            Mode.UpdateModeParams(
                reason = "Transition #${fullInfo.debugId}",
                preTransitionTx = startTransaction,
            ),
            animationPlan = plan,
        )
    }

    fun handleDisplayInsetsChanged(displayId: Int, insetsState: InsetsState) {
        val display = hierarchy.getDisplay(displayId) ?: return

        if (display.displayProps().updateInsetsState(insetsState)) {
            notifyModes(Mode.UpdateModeParams(reason = "${display.name} insets changed"))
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
        val changeContainersByState =
            plannableInfo.changes
                .filter { change -> change.container != null }
                .mapNotNull { change -> hierarchy.getContainer(change.container!!) }
                .groupBy { container -> container.state }
                .filterKeys { state -> state != null }
        for ((state, containers) in changeContainersByState) {
            val entering = containers.filter {
                val oldState = prevUpdateSnapshot.snapshots[it]?.state
                oldState == null || oldState != state
            }
            val changed = (containers - entering).filter { prevUpdateSnapshot.hasChanges(it) }
            ProtoLog.v(WM_SHELL_MODES, "\tNotifying %s to plan:", state!!.getId())
            if (entering.isNotEmpty()) {
                ProtoLog.v(WM_SHELL_MODES, "\t\tEntering: %s", entering)
            }
            if (changed.isNotEmpty()) {
                ProtoLog.v(WM_SHELL_MODES, "\t\tChanged: %s", changed)
            }
            state!!.planTransition(entering, changed, animationPlan)
        }

        schedulePostTransitionCleanup(fullInfo.debugId)
    }

    /** Schedules cleanup of temporary containers and released surfaces after transitions finish. */
    private fun schedulePostTransitionCleanup(transitionDebugId: Int) {
        // Schedule temporarily added containers to be cleaned up after all transitions finish
        val temporaryAnimatingContainers =
            hierarchy.toContainerList().filter { container ->
                container.isTemporaryAnimatingContainer
            }
        if (temporaryAnimatingContainers.isNotEmpty()) {
            transitions.runOnIdle {
                ProtoLog.v(
                    WM_SHELL_MODES,
                    "Cleaning up temporary animating containers from transition: %d",
                    transitionDebugId,
                )
                // Check the hierarchy state again as it may have since changed from intermediate
                // transitions
                hierarchy
                    .toContainerList()
                    .filter { container -> container.isTemporaryAnimatingContainer }
                    .forEach { container ->
                        container.parent = null
                        container.leash.release()
                    }
                notifyModes(
                    Mode.UpdateModeParams(reason = "Removing temporary animating containers")
                )
            }
        }

        // Schedule removed container's surfaces to be released after all transitions finish
        val removedContainers =
            prevUpdateSnapshot.preUpdateContainers.filter { container ->
                hierarchy.getContainer(container.token) == null
            }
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

    fun updateContainerFromWindowChange(
        parent: Container?,
        container: Container,
        change: TransitionInfo.Change,
    ) {
        val wasAlwaysOnTop = container.props.alwaysOnTop
        container.props.updateFromWindowChange(change)

        // Only update the parent after the other properties have been updated since those
        // properties affect how the parent is resolved
        container.parent = parent

        // Update the position of the child in the parent given the change
        val moveToFront =
            (change.mode == WindowManager.TRANSIT_TO_FRONT) ||
                (change.flags and TransitionInfo.FLAG_MOVED_TO_TOP) != 0
                // The transitions that affect always-on-top are not always OPEN or TO_TOP/FRONT
                || (!wasAlwaysOnTop && container.props.alwaysOnTop)
        val moveToBack = (change.mode == WindowManager.TRANSIT_TO_BACK)
        if (container.parent != null && (moveToFront || moveToBack)) {
            // Only reorder the child in the parent if necessary
            container.parent?.reorderChild(container, moveToFront)
        }

        container.updateSurfaceFromPropertyChanges()
        // Update the leash, we make a copy otherwise the transition system will release the surface
        // after the transition plays
        // TODO: Still need to clean up the last copy when the container is no longer used
        container.leash.release()
        container.leash = SurfaceControl(change.leash, "Container.updateFromWindowChange")

        // Update shell-only container's configurations as necessary
        for (child in container.children) {
            child.updateConfigurationFromParentIfNeeded(container.props.config)
        }
    }

    /** Returns the expected parent of the given container. */
    fun resolveParentForContainer(
        container: Container,
        parentToken: WindowContainerToken?,
        displayId: Int,
    ): Container? {
        when (container.props) {
            is RootContainerProperties -> {
                // Root container has no parent
                return null
            }

            is DisplayContainerProperties -> {
                // Display containers are always rooted to the root container
                return hierarchy.root
            }

            is DisplayAreaContainerProperties -> {
                // Display areas are rooted to the display
                // NOTE: We need this for now because a transition can result in an intermediate
                // temporary DA being reported which is technically the parent of the TDA.
                // We should
                return hierarchy.root.findContainer(Container.byDisplayId(displayId))
            }

            is TaskContainerProperties -> {
                // TODO(b/484363228): Remove this once we always set a valid parent token in the
                //  TransitionInfo
                return if (container.props.taskInfo.parentTaskId == INVALID_TASK_ID) {
                    hierarchy.getTaskDisplayArea(container.props.taskInfo.displayId)
                } else {
                    hierarchy.getTask(container.props.taskInfo.parentTaskId)
                }
            }

            else -> {
                if (parentToken != null) {
                    // Use the explicitly set parent token if provided
                    return hierarchy.root.findContainer(Container.byToken(parentToken))
                } else if (displayId >= 0) {
                    // Fall back to the valid display otherwise
                    return hierarchy.root.findContainer(Container.byDisplayId(displayId))
                } else {
                    // By default just return the container's current parent
                    return container.parent
                }
            }
        }
    }

    /**
     * Updates the containers in the hierarchy based on changes in the given transition.
     *
     * This is always called from top-down hierarchical order (ie. for a transition including
     * changes for both parents and children, the parents will be updated before the children).
     */
    private fun updateHierarchyFromChange(change: TransitionInfo.Change) {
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
        val parent = resolveParentForContainer(container, change.parent, change.endDisplayId)
        updateContainerFromWindowChange(parent, container, change)

        // Add a warning log if we somehow created an unparented container (this should never
        // happen outside of tests)
        if (isNewContainer && container.parent == null) {
            ProtoLog.e(
                WM_SHELL_MODES,
                "Error, unparented container: %s with props %s from change %s",
                container,
                container.props,
                change,
            )
        }
    }

    /**
     * Creates a container for the given change. Does NOT add the container to the hierarchy.
     *
     * TODO(b/484362829): Directly map this to the container type once we have explicit types in the
     *   info
     */
    private fun createContainerFromChange(change: TransitionInfo.Change): Container {
        val displayId = change.endDisplayId
        if (change.hasFlags(TransitionInfo.FLAG_IS_DISPLAY)) {
            return Container(change.container!!, DisplayContainerProperties(displayId))
        } else if (change.hasFlags(TransitionInfo.FLAG_IS_TASK_DISPLAY_AREA)) {
            return Container(
                change.container!!,
                DisplayAreaContainerProperties(DisplayAreaOrganizer.FEATURE_DEFAULT_TASK_CONTAINER),
            )
        } else if (change.taskInfo != null) {
            return Container(change.container!!, TaskContainerProperties(change.taskInfo!!))
        } else if ((change.flags and TransitionInfo.FLAG_IS_WALLPAPER) != 0) {
            // TODO(b/484362829): Certain containers (like wallpaper) don't have valid tokens yet,
            //  we should either fix that or map those specific containers by flag
            return Container(change.container!!, WallpaperContainerProperties())
        }

        // Other container types are temporary in the hierarchy
        if (change.activityTransitionInfo != null) {
            return Container(
                    change.container!!,
                    ActivityContainerProperties(change.activityTransitionInfo!!.taskId),
                )
                .apply { isTemporaryAnimatingContainer = true }
        } else {
            return Container(change.container!!, ContainerProperties()).apply {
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
        outWct: WindowContainerTransaction,
    ) {
        val display = hierarchy.getDisplay(displayId)!!
        ProtoLog.v(WM_SHELL_MODES, "Updating display: %s", display.name)

        // Apply the display changes to the hierarchy first
        val newDisplayProps = display.displayProps().copy()
        val chg =
            TransitionInfo.Change(display.token, display.leash).apply {
                setEndAbsBounds(Rect(0, 0, displayLayout.width(), displayLayout.height()))
                setRotation(display.props.rotation, displayLayout.rotation())
            }
        newDisplayProps.updateFromWindowChange(chg)

        // Notify the modes associated with this display (ancestors & descendants) of the change
        // FUTURE: This currently assumes the displays exist and are rooted to the hierarchy
        val containers = listOf(hierarchy.root) + display.toList()
        for (c in containers) {
            if (c.mode != null) {
                c.mode!!.requestUpdateForDisplayChange(
                    c,
                    display.displayProps(),
                    newDisplayProps,
                    outWct,
                )
            }
        }
    }

    /** Updates the hierarchy when the current user in the system changes. */
    fun handleUserChanged(newUserId: Int) {
        if (hierarchy.root.rootProps().userState.currentUserId == newUserId) {
            return
        }
        hierarchy.root.rootProps().userState.currentUserId = newUserId
        notifyModes(Mode.UpdateModeParams(reason = "Update current user: $newUserId"))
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
        notifyModes(Mode.UpdateModeParams(reason = "Update current user profiles"))
    }

    /** Updates the hierarchy whenever the keyguard visibility changes. */
    fun handleKeyguardVisibilityChanged(keyguardState: DeviceState.KeyguardState) {
        if (hierarchy.root.rootProps().deviceState.keyguardState == keyguardState) {
            return
        }
        hierarchy.root.rootProps().deviceState.keyguardState = keyguardState
        notifyModes(Mode.UpdateModeParams(reason = "Update keyguard state: $keyguardState"))
    }

    /** Updates the hierarchy whenever the folded state changes. */
    fun handleDeviceStateChanged(state: android.hardware.devicestate.DeviceState) {
        foldStateListener.onDeviceStateChanged(state)
        val isFolded = foldStateListener.folded ?: false

        if (hierarchy.root.rootProps().deviceState.isFolded == isFolded) {
            return
        }
        hierarchy.root.rootProps().deviceState.isFolded = isFolded
        notifyModes(Mode.UpdateModeParams(reason = "Update folded state: $isFolded"))
    }

    /** Updates the on-fold global setting. */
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
            startTransaction: SurfaceControl.Transaction,
        ) {
            // Note: the plannableInfo is necessary to add local transition changes
            observeTransition(transition, plan, fullInfo, plannableInfo, startTransaction)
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
            startTransaction: SurfaceControl.Transaction,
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
            finishTransaction: SurfaceControl.Transaction,
        ) {
            // Save the last update snapshot before updating
            prevUpdateSnapshot = lastUpdateSnapshot

            updateHierarchyFromTransition(info)

            notifyModes(Mode.UpdateModeParams(reason = "Transition #${info.debugId}"))

            schedulePostTransitionCleanup(info.debugId)

            // Dump the full hierarchy
            HierarchyDebugUtils.dumpHierarchy(hierarchy, EMPTY_SNAPSHOT)
        }
    }

    /** Hooks into ShellTaskOrganizer to listen for changes to root tasks. */
    private inner class ContainerHierarchyRootTaskHook :
        ShellTaskOrganizer.ContainerHierarchyRootTaskListener {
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
     *
     * TODO(b/463244329): Remove once a CLOSE transition is created for invisible tasks
     */
    private inner class ContainerHierarchyTaskVanishedListener : TaskVanishedListener {
        override fun onTaskVanished(taskInfo: ActivityManager.RunningTaskInfo?) {
            val container = hierarchy.getContainer(taskInfo!!.token)
            if (container != null) {
                ProtoLog.v(WM_SHELL_MODES, "\tVanished: %s", container.name)
                container.leash.release()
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
            animatingDismiss: Boolean,
        ) {
            val keyguardState =
                if (visible && occluded) {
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
    private inner class FoldSettingsUpdater(appContext: Context, mainHandler: Handler) :
        FoldLockSettingsObserver(mainHandler, appContext) {
        override fun onChange(selfChange: Boolean) {
            // The super implementation actually saves the last state
            super.onChange(selfChange)

            val onFoldSetting =
                if (isStayAwakeOnFold) {
                    DeviceState.OnFoldSetting.StayAwake
                } else if (isSelectiveStayAwake) {
                    DeviceState.OnFoldSetting.SelectiveStayAwake
                } else {
                    DeviceState.OnFoldSetting.Sleep
                }
            handleOnFoldSettingsChanged(onFoldSetting)
        }
    }

    /** Notifies callers of changes to the container hierarchy. */
    interface UpdaterHook {
        fun onHierarchyUpdated(reason: String) {}
    }

    /** A callback to notify events with respect to changes in the [ContainerHierarchy]. */
    interface HierarchyUpdaterCallback {
        /**
         * Notifies that the [ContainerHierarchy] is about to change because of a transition.
         *
         * @param prevUpdateSnapshot the previous state of the hierarchy.
         * @param containerHierarchy the current container hierarchy.
         * @param fullInfo the transition info.
         * @param plannableInfo an out parameter to add additional transition info if necessary.
         */
        fun onPreHierarchyUpdate(
            prevUpdateSnapshot: HierarchySnapshot,
            containerHierarchy: ContainerHierarchy,
            fullInfo: TransitionInfo,
            plannableInfo: TransitionInfo,
        )

        /**
         * Notifies that the [ContainerHierarchy] has changed.
         *
         * @param hierarchy the updated [ContainerHierarchy].
         * @param updateModeParams additional information about the update.
         * @param snapshot a snapshot of the previous [ContainerHierarchy].
         * @param animationPlan information related to the animation for the change.
         */
        fun onPostHierarchyUpdate(
            hierarchy: ContainerHierarchy,
            updateModeParams: Mode.UpdateModeParams,
            snapshot: HierarchySnapshot,
            animationPlan: AnimationPlan?,
        )
    }
}
