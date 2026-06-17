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

import android.view.SurfaceControl
import android.window.TransitionInfo
import com.android.internal.protolog.ProtoLog
import com.android.wm.shell.Flags
import com.android.wm.shell.hierarchy.ContainerHierarchy
import com.android.wm.shell.hierarchy.containers.Container
import com.android.wm.shell.hierarchy.modes.FormFactorCapabilities
import com.android.wm.shell.hierarchy.modes.Mode
import com.android.wm.shell.hierarchy.modes.NO_ANIMATION_STATE
import com.android.wm.shell.hierarchy.modes.NULL_SURFACE_TRANSACTION
import com.android.wm.shell.hierarchy.modes.PresentationState
import com.android.wm.shell.hierarchy.properties.DisplayContainerProperties
import com.android.wm.shell.hierarchy.utils.HierarchyUtils
import com.android.wm.shell.protolog.ShellProtoLogGroup.WM_SHELL_MODES
import com.android.wm.shell.transition.AnimationPlan
import kotlin.collections.iterator

class FormFactorHierarchyUpdaterCallback(
    private val formFactorCapabilities: FormFactorCapabilities
) : HierarchyUpdater.HierarchyUpdaterCallback {

    override fun onPreHierarchyUpdate(
        prevUpdateSnapshot: HierarchySnapshot,
        containerHierarchy: ContainerHierarchy,
        fullInfo: TransitionInfo,
        plannableInfo: TransitionInfo,
    ) {
        // If a transition affects a container that is in a state, then exit the state entirely.
        // Create a mapping of displayId -> containers with changes
        val changesPerDisplay =
            fullInfo.changes
                .filter { change -> change.container != null }
                .mapNotNull { change -> containerHierarchy.getContainer(change.container!!) }
                // Only consider containers that aren't changing state or we could get into a loop
                // where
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
            val states = containers.mapNotNull { container -> container.state }.distinct()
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
    }

    override fun onPostHierarchyUpdate(
        hierarchy: ContainerHierarchy,
        updateModeParams: Mode.UpdateModeParams,
        snapshot: HierarchySnapshot,
        animationPlan: AnimationPlan?,
    ) {
        if (!Flags.enableShellModes()) {
            ProtoLog.v(WM_SHELL_MODES, "Skipping notifying modes: %s", updateModeParams.reason)
            return
        }
        ProtoLog.v(WM_SHELL_MODES, "Hierarchy updated requested: %s", updateModeParams.reason)

        if (updateModeParams.preTransitionTx == NULL_SURFACE_TRANSACTION) {
            updateModeParams.preTransitionTx = SurfaceControl.Transaction()
        }

        // Detach affected containers from their rest states for the current transition
        val postUpdateContainers = hierarchy.toContainerList()
        val postUpdateContainersSet = postUpdateContainers.toSet()
        val leavingContainersByState =
            snapshot.preUpdateContainers
                // Ignore containers that aren't in a state
                .filter { container ->
                    val oldState = snapshot.snapshots[container]!!.state
                    oldState != null && oldState != container.state
                }
                .groupBy { container -> snapshot.snapshots[container]!!.state!! }
        val postUpdateContainersByState =
            postUpdateContainers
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
                            state.getId(),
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
            oldState.onContainersRemoved(leaving, removed)
        }

        // Notify previous modes that their descendants have been removed
        val leavingContainersByMode =
            snapshot.preUpdateContainers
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
            oldMode.containersRemoved(updateModeParams, leaving, removed, snapshot)
        }

        // After pre-existing containers' modes have been notified, notify the modes globally for
        // displays have been removed
        val preUpdateDisplays =
            snapshot.preUpdateContainers.filter { container ->
                container.props is DisplayContainerProperties
            }
        val postUpdateDisplays =
            postUpdateContainers.filter { container ->
                container.props is DisplayContainerProperties
            }
        val removedDisplays = preUpdateDisplays - postUpdateDisplays
        for (display in removedDisplays) {
            val displayId = display.displayProps().displayId
            for (mode in formFactorCapabilities.getAvailableModesForDisplay(displayId)) {
                mode.getDefaultState().onDisplayRemoved(display)
                mode.onDisplayRemoved(updateModeParams, display)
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
                mode.onDisplayAdded(updateModeParams, display)
                mode.getDefaultState().onDisplayAdded(display)
            }
            for (state in formFactorCapabilities.getAvailableStatesForDisplay(displayId)) {
                state.onDisplayAdded(display)
            }
        }

        // Update each mode with containers that have changed either along its ancestor path or
        // in the set of containers it manages
        val postUpdateContainersByMode =
            postUpdateContainers
                // Ignore containers that aren't in a mode (should generally not happen unless there
                // is no root)
                .filter { HierarchyUtils.getMode(it) != null }
                .groupBy { HierarchyUtils.getMode(it)!! }
        for ((mode, containers) in postUpdateContainersByMode) {
            val modeContainers = containers.groupBy { HierarchyUtils.getModeContainer(it) }.keys
            val globalStateChanged =
                modeContainers.any {
                    snapshot.snapshots.containsKey(it!!) &&
                        snapshot.getChangedAncestors(it).isNotEmpty()
                }
            if (globalStateChanged) {
                ProtoLog.v(WM_SHELL_MODES, "\tGlobal state changed: %s", mode.getId())
            }
            val entering =
                containers.filter {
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
                    updateModeParams,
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
            val entering =
                containers.filter {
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
                state.onContainersChanged(entering, changed)
            }
        }
    }

    companion object {
        /** Merges multiple maps of state -> containers into a single mapping. */
        private fun mergeStateContainersMap(
            vararg maps: Map<PresentationState, List<Container>>
        ): Map<PresentationState, MutableList<Container>> {
            val containersByState = mutableMapOf<PresentationState, MutableList<Container>>()
            for (map in maps) {
                map.forEach { (state, containers) ->
                    containersByState.getOrElse(state) { mutableListOf() }.addAll(containers)
                }
            }
            return containersByState
        }
    }
}
